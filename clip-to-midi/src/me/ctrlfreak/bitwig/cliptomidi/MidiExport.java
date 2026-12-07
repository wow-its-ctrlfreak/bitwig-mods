package me.ctrlfreak.bitwig.cliptomidi;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import javax.sound.midi.InvalidMidiDataException;
import javax.sound.midi.MetaMessage;
import javax.sound.midi.MidiEvent;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.Sequence;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Track;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.zip.GZIPOutputStream;

final class MidiExport {
    private static final Gson JSON = new Gson();
    private static final int PPQ = 960;
    private static final int BEND_RANGE = 48;

    record Clip(String name, String source, double playStart, double playStop,
                double loopStart, double loopLength, boolean loopEnabled,
                double tempo, int numerator, int denominator, List<Note> notes) {}

    record Note(double start, double duration, int pitch, int sourceChannel,
                double velocity, double releaseVelocity, double velocitySpread,
                double pan, double timbre, double pressure, double gain, double transpose,
                boolean muted, boolean chanceEnabled, double chance, boolean occurrenceEnabled,
                String occurrence, boolean recurrenceEnabled, int recurrenceLength, int recurrenceMask,
                boolean repeatEnabled, int repeatCount, double repeatCurve, double repeatVelocityEnd,
                double repeatVelocityCurve) {
        double end() {
            return start + duration;
        }

        boolean needsMpe() {
            return Math.abs(transpose) > 1e-6 || Math.abs(timbre) > 1e-6
                    || Math.abs(pressure) > 1e-6 || Math.abs(pan) > 1e-6;
        }
    }

    record Result(byte[] bytes, int channelCollisions) {}

    record Placement(Clip clip, double start, double end) {}

    private record TimedNote(Note note, double start, double end, double occupiedUntil, int clipIndex) {}

    static Result encode(Clip clip) throws IOException, InvalidMidiDataException {
        List<TimedNote> notes = new ArrayList<>();
        appendNotes(notes, clip, clip.playStart, clip.playStop, 0, -1);
        return encode(clip, notes, clip.playStop - clip.playStart, List.of());
    }

    static Result encodeArrangement(List<Placement> selection) throws IOException, InvalidMidiDataException {
        List<Placement> placements = selection.stream()
                .sorted(Comparator.comparingDouble(Placement::start))
                .toList();
        Placement first = placements.getFirst();
        double origin = first.start;
        double end = placements.stream().mapToDouble(Placement::end).max().orElseThrow();
        List<TimedNote> notes = new ArrayList<>();
        for (int i = 0; i < placements.size(); i++) {
            Placement placement = placements.get(i);
            Clip clip = placement.clip;
            double offset = placement.start - origin;
            double length = placement.end - placement.start;
            double loopEnd = clip.loopStart + clip.loopLength;
            if (!clip.loopEnabled || !(clip.loopLength > 0)) {
                appendNotes(notes, clip, clip.playStart, Math.min(clip.playStop, clip.playStart + length), offset, i);
                continue;
            }

            double firstLength = Math.max(0, Math.min(length, loopEnd - clip.playStart));
            appendNotes(notes, clip, clip.playStart, clip.playStart + firstLength, offset, i);
            for (double elapsed = firstLength; elapsed < length; elapsed += clip.loopLength) {
                double segmentEnd = Math.min(loopEnd, clip.loopStart + length - elapsed);
                appendNotes(notes, clip, clip.loopStart, segmentEnd, offset + elapsed, i);
            }
        }
        return encode(first.clip, notes, end - origin, placements);
    }

    private static void appendNotes(List<TimedNote> out, Clip clip, double start, double end,
                                    double offset, int clipIndex) {
        if (!(end > start)) {
            return;
        }
        for (Note note : clip.notes) {
            if (note.start >= end || note.end() <= start) {
                continue;
            }
            double exportStart = offset + (Math.max(note.start, start) - start);
            double exportEnd = offset + (Math.min(note.end(), end) - start);
            double occupiedUntil = clipIndex < 0 ? note.end() - start : exportEnd;
            out.add(new TimedNote(note, exportStart, exportEnd, occupiedUntil, clipIndex));
        }
    }

    private static Result encode(Clip clip, List<TimedNote> notes, double length,
                                 List<Placement> placements) throws IOException, InvalidMidiDataException {
        notes.sort(Comparator.comparingDouble(TimedNote::start)
                .thenComparingDouble(note -> note.note.start)
                .thenComparingInt(note -> note.note.pitch));
        boolean usesMpe = notes.stream().anyMatch(note -> note.note.needsMpe());
        Sequence sequence = new Sequence(Sequence.PPQ, PPQ);
        Track track = sequence.createTrack();
        int micros = (int) Math.round(60_000_000 / clip.tempo);
        meta(track, 0x51, 0, (byte) (micros >> 16), (byte) (micros >> 8), (byte) micros);
        meta(track, 0x58, 0, (byte) clip.numerator,
                (byte) Integer.numberOfTrailingZeros(clip.denominator), (byte) 24, (byte) 8);
        meta(track, 0x03, 0, clip.name.getBytes(StandardCharsets.UTF_8));

        double[] freeAt = new double[16];
        Arrays.fill(freeAt, Double.NEGATIVE_INFINITY);
        if (usesMpe) {
            rpn(track, 0, 6, 15);
            for (int channel = 1; channel < 16; channel++) {
                rpn(track, channel, 0, BEND_RANGE);
            }
        }

        int collisions = 0;
        JsonArray archived = new JsonArray();
        for (TimedNote timed : notes) {
            Note note = timed.note;
            double exportStart = timed.start;
            double exportEnd = timed.end;
            int channel = clamp(note.sourceChannel, 15);
            if (usesMpe) {
                channel = note.muted ? 1 : mpeChannel(freeAt, exportStart);
                if (!note.muted) {
                    if (freeAt[channel] > exportStart) {
                        collisions++;
                    }
                    freeAt[channel] = timed.occupiedUntil;
                }
            }

            JsonObject entry = JSON.toJsonTree(note).getAsJsonObject();
            entry.addProperty("exportStart", exportStart);
            entry.addProperty("exportDuration", Math.max(0, exportEnd - exportStart));
            entry.addProperty("mpeChannel", channel + 1);
            if (timed.clipIndex >= 0) {
                entry.addProperty("clipIndex", timed.clipIndex);
            }
            archived.add(entry);

            if (note.muted) {
                continue;
            }
            long startTick = tick(exportStart);
            long endTick = Math.max(startTick + 1, tick(exportEnd));
            if (usesMpe) {
                expression(track, channel, note, startTick);
            }
            event(track, ShortMessage.NOTE_ON, channel, note.pitch, midi7(note.velocity), startTick);
            event(track, ShortMessage.NOTE_OFF, channel, note.pitch, midi7(note.releaseVelocity), endTick);
        }

        JsonObject metadata = new JsonObject();
        metadata.addProperty("schema", "me.ctrlfreak.bitwig-midi-clip/1");
        metadata.addProperty("source", clip.source);
        if (placements.isEmpty()) {
            addClipMetadata(metadata, clip);
        } else {
            metadata.addProperty("name", clip.name);
            metadata.addProperty("playStart", 0);
            metadata.addProperty("playStop", length);
            metadata.addProperty("loopStart", 0);
            metadata.addProperty("loopLength", length);
            metadata.addProperty("loopEnabled", false);
            JsonArray clips = new JsonArray();
            double origin = placements.getFirst().start;
            for (Placement placement : placements) {
                JsonObject item = new JsonObject();
                addClipMetadata(item, placement.clip);
                item.addProperty("exportStart", placement.start - origin);
                item.addProperty("exportDuration", placement.end - placement.start);
                clips.add(item);
            }
            metadata.add("clips", clips);
        }
        metadata.addProperty("tempo", clip.tempo);
        metadata.add("timeSignature", JSON.toJsonTree(new int[] {clip.numerator, clip.denominator}));
        metadata.addProperty("timingResolutionBeats", 1.0 / PPQ);
        metadata.addProperty("usesMpe", usesMpe);
        metadata.add("notes", archived);
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        payload.write("ctrlfreak.me\0gzip\0".getBytes(StandardCharsets.UTF_8));
        try (GZIPOutputStream gzip = new GZIPOutputStream(payload)) {
            gzip.write(JSON.toJson(metadata).getBytes(StandardCharsets.UTF_8));
        }
        meta(track, 0x7f, 0, payload.toByteArray());
        meta(track, 0x2f, tick(length));

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        if (MidiSystem.write(sequence, 1, output) <= 0) {
            throw new IOException("Standard MIDI File type 1 is unavailable");
        }
        return new Result(output.toByteArray(), collisions);
    }

    private static void addClipMetadata(JsonObject metadata, Clip clip) {
        metadata.addProperty("name", clip.name);
        metadata.addProperty("playStart", clip.playStart);
        metadata.addProperty("playStop", clip.playStop);
        metadata.addProperty("loopStart", clip.loopStart);
        metadata.addProperty("loopLength", clip.loopLength);
        metadata.addProperty("loopEnabled", clip.loopEnabled);
    }

    private static int mpeChannel(double[] freeAt, double start) {
        int earliest = 1;
        for (int channel = 1; channel < 16; channel++) {
            if (freeAt[channel] <= start) {
                return channel;
            }
            if (freeAt[channel] < freeAt[earliest]) {
                earliest = channel;
            }
        }
        return earliest;
    }

    private static void rpn(Track track, int channel, int parameter, int value)
            throws InvalidMidiDataException {
        cc(track, channel, 101, parameter >> 7, 0);
        cc(track, channel, 100, parameter & 127, 0);
        cc(track, channel, 6, value, 0);
        cc(track, channel, 38, 0, 0);
        cc(track, channel, 101, 127, 0);
        cc(track, channel, 100, 127, 0);
    }

    private static void expression(Track track, int channel, Note note, long tick)
            throws InvalidMidiDataException {
        int bend = clamp(Math.round(8192 + note.transpose * 8192 / BEND_RANGE), 16383);
        event(track, ShortMessage.PITCH_BEND, channel, bend & 127, bend >> 7, tick);
        cc(track, channel, 74, midi7((note.timbre + 1) / 2), tick);
        cc(track, channel, 10, midi7((note.pan + 1) / 2), tick);
        event(track, ShortMessage.CHANNEL_PRESSURE, channel, midi7(note.pressure), 0, tick);
    }

    private static void cc(Track track, int channel, int controller, int value, long tick)
            throws InvalidMidiDataException {
        event(track, ShortMessage.CONTROL_CHANGE, channel, controller, value, tick);
    }

    private static void event(Track track, int command, int channel, int a, int b, long tick)
            throws InvalidMidiDataException {
        track.add(new MidiEvent(new ShortMessage(command, channel, a, b), tick));
    }

    private static void meta(Track track, int type, long tick, byte... data)
            throws InvalidMidiDataException {
        track.add(new MidiEvent(new MetaMessage(type, data, data.length), tick));
    }

    private static long tick(double beat) {
        return Math.max(0, Math.round(beat * PPQ));
    }

    private static int midi7(double value) {
        return clamp(Math.round(value * 127), 127);
    }

    private static int clamp(long value, int max) {
        return (int) Math.max(0, Math.min(value, max));
    }
}
