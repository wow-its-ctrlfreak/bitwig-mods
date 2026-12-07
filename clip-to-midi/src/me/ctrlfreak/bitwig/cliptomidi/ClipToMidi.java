package me.ctrlfreak.bitwig.cliptomidi;

import bitwig.obf.GrV;
import bitwig.obf.OfM;
import bitwig.obf.aGL;
import bitwig.obf.biY;
import bitwig.obf.d2F;
import bitwig.obf.dqY;
import bitwig.obf.dws;
import bml.actions.ActionContext;
import bml.actions.ActionProvider;
import bml.actions.Actions;
import bml.actions.Menu;
import bml.api.Bml;
import com.bitwig.flt.control_surface.proxy.NoteStep;
import com.bitwig.flt.document.core.master.nB3;
import com.bitwig.windowing_system.IBR;
import com.bitwig.windowing_system.fSU;

import javax.sound.midi.InvalidMidiDataException;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

public final class ClipToMidi implements ActionProvider {
    private static final String LABEL = "Export as .midi";
    private static final String EXTENSION = ".midi";
    private static final Bml.Mod MOD = Bml.mod("clip-to-midi");

    @Override
    public void declare(Actions actions) {
        actions.action("me.ctrlfreak.bitwig.clip-to-midi.export", LABEL)
                .menuOnly()
                .in(Menu.selection("arranger_clip"), Menu.selection("launcher_clip"))
                .visibleWhen(context -> selectedClips(context).findAny().isPresent())
                .onRun(ClipToMidi::chooseDestination);
    }

    private static Stream<GrV> selectedClips(ActionContext context) {
        if (!(context.selection() instanceof biY selection) || selection.cyM() == null) {
            return Stream.empty();
        }
        List<?> selected = selection.cyM().upb();
        return selected.stream()
                .map(item -> item instanceof OfM compRegion ? compRegion.DIG() : item)
                .filter(GrV.class::isInstance)
                .map(GrV.class::cast)
                .distinct()
                .filter(clip -> notes(clip).findAny().isPresent());
    }

    private static Stream<d2F> notes(GrV clip) {
        Stream<?> events = clip.bli().KvU();
        return events.filter(d2F.class::isInstance).map(d2F.class::cast);
    }

    private static void chooseDestination(ActionContext context) {
        if (!(context.widget() instanceof dws widget)) {
            MOD.log("Export requires a Bitwig widget");
            return;
        }
        try {
            boolean arranger = "arranger_clip".equals(context.selectionKind());
            List<MidiExport.Placement> clips = selectedClips(context)
                    .map(clip -> new MidiExport.Placement(snapshot(clip),
                            arranger ? clip.rTt() : 0, arranger ? clip.nOX() : 0))
                    .sorted(Comparator.comparingDouble(MidiExport.Placement::start))
                    .toList();
            if (clips.isEmpty()) {
                return;
            }

            fSU dialog = widget.uRT();
            dialog.sxw(LABEL);
            File music = new File(System.getProperty("user.home"), "Documents/Bitwig Studio");
            File exports = new File(music, "MIDI Exports");
            File initial = exports.isDirectory() ? exports : music;
            if (initial.isDirectory()) {
                dialog.PDZ(initial);
            }
            if (arranger || clips.size() == 1) {
                dialog.PDZ(true);
                dialog.sxw(new File(initial, safeName(clips.getFirst().clip().name()) + EXTENSION));
            } else {
                dialog.sxw(IBR.oUy);
            }
            dialog.sxw(ignored -> {
                if (!dialog.hHo() && dialog.cyM() != null) {
                    Path destination = dialog.cyM().toPath();
                    Thread.startVirtualThread(() -> export(widget, clips, destination, arranger));
                }
            });
            dialog.Cwy();
        } catch (RuntimeException error) {
            MOD.log("Could not read the selected clips", error);
            dqY.qXe().sxw(widget, "MIDI export failed. " + error.getMessage());
        }
    }

    private static MidiExport.Clip snapshot(GrV clip) {
        var loop = clip.gou();
        double loopStart = loop.ugg().rTt();
        double loopLength = loop.ugg().xnp();
        double start = Math.max(0, clip.dC_());
        double stop = clip.nRx();
        if (!(stop > start)) {
            start = Math.max(0, loopStart);
            stop = start + Math.max(0, loopLength);
        }
        if (!(stop > start)) {
            throw new IllegalArgumentException("The selected clip has no playable length");
        }

        nB3 project = (nB3) clip.FUU(nB3.class);
        var transport = project.Vyi();
        var signature = transport.Yvp();
        String name = clip.Hg1().KBl();
        return new MidiExport.Clip(name == null || name.isBlank() ? "Clip" : name,
                clip instanceof aGL ? "launcher" : "arranger",
                start, stop, loopStart, loopLength, loop.Dmn(),
                Math.clamp(transport.bUi().t3(), 1, 999), signature.byo(), signature.gou(),
                notes(clip).map(ClipToMidi::snapshotNote).toList());
    }

    private static MidiExport.Note snapshotNote(d2F note) {
        // Bitwig's Controller API uses this factory to read its NoteStep values.
        // Its proxy and grid positions are only needed when editing or addressing a step.
        NoteStep step = NoteStep.createNoteStep(null, 0, note.sxw(), note.DDn(), note, false, 1);
        return new MidiExport.Note(note.rTt(), step.duration(), step.y(), step.channel(),
                step.velocity(), step.releaseVelocity(), step.velocitySpread(),
                step.pan(), step.timbre(), step.pressure(), step.gain(), step.transpose(),
                step.isMuted(), step.isChanceEnabled(), step.chance(), step.isOccurrenceEnabled(),
                step.occurrence().toString(), step.isRecurrenceEnabled(), step.recurrenceLength(),
                step.recurrenceMask(), step.isRepeatEnabled(), step.repeatCount(), step.repeatCurve(),
                step.repeatVelocityEnd(), step.repeatVelocityCurve());
    }

    private static void export(dws widget, List<MidiExport.Placement> clips, Path destination, boolean arranger) {
        if (arranger && clips.size() > 1) {
            try {
                MidiExport.Result midi = MidiExport.encodeArrangement(clips);
                MOD.log("Exported " + writeSingle(destination, midi.bytes()));
                if (midi.channelCollisions() > 0) {
                    dqY.qXe().sxw(widget, "MPE channel collisions: " + midi.channelCollisions());
                }
            } catch (IOException | InvalidMidiDataException | RuntimeException error) {
                MOD.log("Could not export the arranger selection", error);
                dqY.qXe().sxw(widget, "MIDI export failed. " + error.getMessage());
            }
            return;
        }

        List<String> failures = new ArrayList<>();
        int collisions = 0;
        for (MidiExport.Placement placement : clips) {
            MidiExport.Clip clip = placement.clip();
            try {
                MidiExport.Result midi = MidiExport.encode(clip);
                Path file = clips.size() == 1
                        ? writeSingle(destination, midi.bytes())
                        : writeNew(destination, safeName(clip.name()), midi.bytes());
                MOD.log("Exported " + file);
                collisions += midi.channelCollisions();
            } catch (IOException | InvalidMidiDataException | RuntimeException error) {
                MOD.log("Could not export " + clip.name(), error);
                failures.add(clip.name() + " (" + error.getMessage() + ")");
            }
        }
        String message = failures.isEmpty() ? ""
                : "Could not export " + String.join(", ", failures) + ".";
        if (collisions > 0) {
            message += (message.isEmpty() ? "" : "\n") + "MPE channel collisions: " + collisions;
        }
        if (!message.isEmpty()) {
            dqY.qXe().sxw(widget, message);
        }
    }

    private static Path writeSingle(Path selected, byte[] bytes) throws IOException {
        String name = selected.getFileName().toString().toLowerCase(Locale.ROOT);
        if (!name.endsWith(EXTENSION) && !name.endsWith(".mid")) {
            Path file = selected.resolveSibling(selected.getFileName() + EXTENSION);
            writeExclusive(file, bytes);
            return file;
        }

        Path temp = Files.createTempFile(selected.toAbsolutePath().getParent(), ".clip-to-midi-", ".tmp");
        try {
            Files.write(temp, bytes);
            Files.move(temp, selected, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
        return selected;
    }

    private static Path writeNew(Path directory, String name, byte[] bytes) throws IOException {
        for (int number = 1; ; number++) {
            String suffix = number == 1 ? "" : " (" + number + ")";
            Path file = directory.resolve(name + suffix + EXTENSION);
            try {
                writeExclusive(file, bytes);
                return file;
            } catch (FileAlreadyExistsException ignored) {
                // Pick the next name even if another export is writing to the same folder.
            }
        }
    }

    private static void writeExclusive(Path file, byte[] bytes) throws IOException {
        OutputStream output = Files.newOutputStream(file, StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE);
        try (output) {
            output.write(bytes);
        } catch (IOException error) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException cleanupError) {
                error.addSuppressed(cleanupError);
            }
            throw error;
        }
    }

    private static String safeName(String name) {
        String safe = name == null ? "" : name.replaceAll("[/\\\\:\\p{Cntrl}]", "_").strip();
        return safe.isEmpty() || safe.matches("\\.+") ? "Clip" : safe;
    }
}
