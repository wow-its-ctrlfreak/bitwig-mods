package me.ctrlfreak.bitwig.painter;

import bitwig.obf.BVh; // Observable value listener
import bitwig.obf.EPY; // Bitwig’s Info selection
import bitwig.obf.aML; // Inspector panel and native row layout
import bitwig.obf.cGB; // Observable text behind the HEX field
import bitwig.obf.cHR; // Native colour palette
import bitwig.obf.dBm; // Compact palette button
import bitwig.obf.dAP; // Individual swatch in the native palette grid
import bitwig.obf.dEq; // The swatch grid used by the native colour palette
import bitwig.obf.dMg; // Popup menu
import bitwig.obf.dOZ; // Native value-field drag lifecycle
import bitwig.obf.dPb; // Native Inspector number field
import bitwig.obf.dQD; // Popup position relative to a widget
import bitwig.obf.dQu; // Popup alignment
import bitwig.obf.dXW; // Widget container
import bitwig.obf.dZm; // Theme-coloured horizontal separator
import bitwig.obf.dlX; // Track properties
import bitwig.obf.doR; // Outer frame of Bitwig’s Inspector section
import bitwig.obf.dqY; // UI event dispatcher
import bitwig.obf.iK; // Native colour value
import bitwig.obf.dws; // Inspector block widget
import bitwig.obf.eeP; // Native single-line Inspector editor
import bitwig.obf.egT; // Native theme colour for HEX text
import bitwig.obf.ejV; // Native text-field style, copied per widget
import bitwig.obf.efr; // Submitted text event
import bitwig.obf.JcO; // Native control dimensions
import bitwig.obf.qyL; // Clip properties
import bitwig.obf.r1w; // Flexible field width
import bml.inspector.BlockContext;
import bml.inspector.Blocks;
import bml.inspector.Context;
import bml.inspector.InspectorProvider;
import bml.inspector.Rows;
import com.bitwig.base.geom.hGj;
import com.bitwig.flt.document.core.master.nB3;
import com.bitwig.ramona.core.hZn;
import com.bitwig.ramona.core.jQN;
import com.bitwig.ramona.core.vWa;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.regex.Pattern;

public final class PainterInspector implements InspectorProvider {
    private static final String SHOW_IN_INFO = "show_in_info";
    private static final Pattern RGB_HEX = Pattern.compile("#?([0-9A-Fa-f]{6}|[0-9A-Fa-f]{3})");
    private static final Set<dws> SECTIONS = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<Controls> PALETTE_CONTROLS = Collections.newSetFromMap(new WeakHashMap<>());

    @Override
    public void declare(Blocks blocks) {
        blocks.block("controls", "Painter")
                .in(Context.TRACK, Context.ARRANGER_CLIP, Context.LAUNCHER_CLIP)
                .content(PainterInspector::content);
        blocks.onBlockBuilt(block -> {
            if ("painter".equals(block.modId()) && "controls".equals(block.blockId())
                    && block.widget() instanceof dws widget) {
                SECTIONS.add(widget);
                if (!isShown()) {
                    // The native section builder adds the outer frame after this callback.
                    widget.t_(false);
                    dqY.qXe().runAtEndOfCurrentEvent(() -> showSection(widget, isShown()));
                }
            }
        });
    }

    static boolean isShown() {
        return Painter.MOD.settings().getBoolean(SHOW_IN_INFO, true);
    }

    static iK parseHex(String text) {
        var match = RGB_HEX.matcher(text.strip());
        return match.matches() ? iK.PDZ(match.group(1)) : null;
    }

    static String formatHex(iK color) {
        return "#" + color.Jib().toUpperCase(Locale.ROOT);
    }

    static void setShown(boolean value) {
        Painter.MOD.settings().putBoolean(SHOW_IN_INFO, value);
        for (dws section : List.copyOf(SECTIONS)) {
            showSection(section, value);
        }
    }

    static void refreshPalettes() {
        for (Controls controls : List.copyOf(PALETTE_CONTROLS)) {
            controls.refreshPalette();
        }
    }

    private static void showSection(dws section, boolean show) {
        if (section.L_()) {
            return;
        }
        if (section.alq() instanceof doR frame) {
            frame.t_(show);
            section.t_(true);
        } else {
            section.t_(show);
        }
    }

    private static dws content(BlockContext context) {
        aML panel = (aML) context.panel();
        if (panel.akW() instanceof nB3 project) {
            return new Controls(context, project, panel.TYk());
        }
        return dXW.cyM(3);
    }

    private static final class Controls extends dXW {
        private final BlockContext context;
        private final nB3 project;
        private final EPY selection;
        private final hZn selectedColor;
        private final jQN mixedColor;
        private final cGB hexText = new cGB("");
        private final eeP hexField;
        private final BVh colorChanged = event -> refresh();
        private final BVh paletteChanged = event -> refresh();
        private final cGB nextText = new cGB("");
        private final dBm nextPalette = dBm.Hg1();
        private final dBm nextButton = dBm.Hg1();
        private final dBm previousButton = dBm.Hg1();
        private final vWa palettePreference;
        private final Editor brightness = new Editor(false);
        private final Editor hue = new Editor(true);
        private boolean refreshQueued;

        Controls(BlockContext context, nB3 project, EPY selection) {
            this.context = context;
            this.project = project;
            this.selection = selection;
            this.palettePreference = project.stE().oFb();
            this.selectedColor = switch (selection) {
                case qyL clips -> clips.eQ_();
                case dlX tracks -> tracks.upb();
                case null, default -> null;
            };
            this.mixedColor = switch (selection) {
                case qyL clips -> clips.dKC();
                case dlX tracks -> tracks.FUU();
                case null, default -> null;
            };
            upb(hGj.PDZ);
            H_();
            VWV(3);
            gs(brightness.row());
            gs(hue.row());
            hexField = eeP.PDZ(hexText);
            if (selectedColor != null) {
                gs(hexRow());
                gs(dZm.MdY());
                addPaletteControls();
                PALETTE_CONTROLS.add(this);
                refreshHex();
                refreshPalette();
                selectedColor.addListener(colorChanged);
                mixedColor.addListener(colorChanged);
                palettePreference.addListener(paletteChanged);
            }
        }

        private void addPaletteControls() {
            configureButton(nextButton, "Next", "Paint next colour. Shift-click to jump forward.",
                    () -> paletteStep(1));
            configureButton(previousButton, "Prev", "Paint previous colour. Shift-click to jump backward.",
                    () -> paletteStep(-1));
            eeP nextField = eeP.PDZ(nextText);
            nextField.cGX(false);
            gs(paletteRow("Next", "Colour to apply on the next step", nextField, nextPalette, this::openPalettePreview));
            dXW row = dXW.FUU(2);
            row.sxw(previousButton, 1.0f);
            row.sxw(nextButton, 1.0f);
            gs(aML.sxw("Paint", "Paint with a stack colour. Shift-click to jump.", row));
        }

        private static void configureButton(dBm button, String text, String tooltip, Runnable click) {
            button.FUU(text);
            button.VhU(tooltip);
            button.a_(r1w.sxw());
            button.PDZ(JcO.PDZ);
            button.oUy(click);
        }

        private void paletteStep(int direction) {
            // Read Shift from the pointer event before deferring the Undo transaction.
            boolean jump = dqY.qXe().QAA().sxw();
            String label = direction > 0 ? (jump ? "Jump Forward and Paint" : "Paint Next Colour")
                    : (jump ? "Jump Backward and Paint" : "Paint Previous Colour");
            dqY.qXe().runAtEndOfCurrentEvent(() -> {
                if (!L_()) {
                    try {
                        PainterPalette.paint(project, Painter.targets(selection), label, direction, jump);
                    } catch (RuntimeException error) {
                        Painter.MOD.log("Could not paint from the colour stack", error);
                    }
                }
            });
        }

        private void refreshPalette() {
            if (L_()) {
                return;
            }
            List<Integer> colors = PainterPalette.colors(project);
            boolean available = !colors.isEmpty();
            nextText.setValue(available ? PaletteImport.hex(colors.get(PainterPalette.next(colors.size()))) : "No palette");
            nextPalette.cGX(available);
            boolean canPaint = available && !Painter.targets(selection).isEmpty();
            nextButton.cGX(canPaint);
            previousButton.cGX(canPaint);
        }

        private void openPalettePreview(dMg popup) {
            List<Integer> colors = PainterPalette.colors(project);
            if (colors.isEmpty()) {
                return;
            }
            int current = PainterPalette.next(colors.size());
            int count = Math.min(colors.size(), 27); // Three rows in Bitwig's nine-column swatch grid.
            List<iK> window = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                int index = Math.floorMod(current + i - count / 2, colors.size());
                window.add(PainterPalette.swatch(colors.get(index)));
            }
            dEq palette = dEq.sxw(window);
            palette.FUU(PainterPalette.swatch(colors.get(current)));
            java.util.stream.Stream<?> swatches = palette.KvU(dAP.class);
            List<dAP> cells = swatches.map(dAP.class::cast).toList();
            for (int i = 0; i < cells.size(); i++) {
                int index = Math.floorMod(current + i - count / 2, colors.size());
                dAP cell = cells.get(i);
                cell.VhU(PaletteImport.hex(colors.get(index)) + "  ·  " + (index + 1) + " / " + colors.size());
                // Use the clicked cell's index so duplicates in a text palette retain their positions.
                cell.TYk(event -> dqY.qXe().runAtEndOfCurrentEvent(() -> {
                    if (colors == PainterPalette.colors(project)) {
                        PainterPalette.selectNext(index, colors.size());
                    }
                    if (!popup.L_()) {
                        popup.EEN();
                    }
                }));
            }
            popup.VWV(palette);
            popup.xIQ();
            popup.sxw("To start", PainterPalette::reset);
        }

        private dws hexRow() {
            hexField.FUU("#RRGGBB");
            hexField.FUU((BVh) event -> {
                if (event instanceof efr submitted) {
                    iK color = parseHex(submitted.oUy());
                    dqY.qXe().runAtEndOfCurrentEvent(() -> {
                        if (!L_()) {
                            if (color != null) {
                                selectedColor.sxw(color);
                            }
                            refresh();
                        }
                    });
                }
            });

            return paletteRow("HEX", "Enter a colour as #RGB or #RRGGBB", hexField, dBm.Hg1(),
                    popup -> popup.VWV(cHR.sxw(popup, selectedColor, mixedColor, palettePreference, true)));
        }

        private dws paletteRow(String label, String tooltip, eeP field, dBm button, Consumer<dMg> content) {
            field.a_(r1w.sxw());
            field.PDZ(JcO.PDZ);
            // Use the same theme colour Bitwig uses to draw the Brightness numeric value.
            ejV style = field.Caa().o1j();
            egT valueColour = brightness.valueColour();
            if (valueColour != null) {
                style.Ac(valueColour);
            }
            field.oUy(style);
            button.VWV("stepper_arrow_right.svg");
            button.VhU(label.equals("HEX") ? "Open colour palette" : "Open colour stack and choose the next colour");
            button.a_(JcO.PDZ);
            button.PDZ(JcO.PDZ);
            button.oUy(() -> {
                dMg popup = dMg.upb(button);
                content.accept(popup);
                popup.sxw(new dQD(button, dQu.FUU, dQu.PDZ), true);
            });
            dXW row = dXW.FUU(2);
            row.sxw(field, 1.0f);
            row.gs(button);
            return aML.sxw(label, tooltip, row);
        }

        private void refreshHex() {
            List<Painter.Target> targets = Painter.targets(selection);
            if (targets.isEmpty()) {
                hexText.setValue("");
                return;
            }
            String hex = formatHex(targets.getFirst().color());
            boolean mixed = targets.stream().anyMatch(target -> !hex.equals(formatHex(target.color())));
            hexField.FUU(mixed ? "Mixed" : "#RRGGBB");
            hexText.setValue(mixed ? "" : hex);
        }

        private void refresh() {
            if (!refreshQueued) {
                refreshQueued = true;
                dqY.qXe().runAtEndOfCurrentEvent(() -> {
                    refreshQueued = false;
                    if (!L_()) {
                        Rows.refresh(context);
                        if (selectedColor != null) {
                            refreshHex();
                            refreshPalette();
                        }
                    }
                });
            }
        }

        @Override
        public void iy_() {
            brightness.dispose();
            hue.dispose();
            if (selectedColor != null) {
                selectedColor.removeListener(colorChanged);
                mixedColor.removeListener(colorChanged);
                palettePreference.removeListener(paletteChanged);
                PALETTE_CONTROLS.remove(this);
            }
            super.iy_();
        }

        private final class Editor implements dOZ {
            private final boolean rotatesHue;
            private Gesture drag;
            private Double shownValue;
            private dPb numberField;

            Editor(boolean rotatesHue) {
                this.rotatesHue = rotatesHue;
            }

            private String label() {
                return rotatesHue ? "Hue" : "Brightness";
            }

            dws row() {
                dws row = (dws) Rows.number(context, label(), 0, 100, rotatesHue ? 0 : 50, " %", false,
                        this::read, this::write, () -> !Painter.targets(selection).isEmpty());
                java.util.stream.Stream<?> fields = row.KvU(dPb.class);
                numberField = fields.map(dPb.class::cast).findFirst().orElse(null);
                if (numberField != null) {
                    numberField.sxw((dOZ) this);
                }
                return row;
            }

            private egT valueColour() {
                if (numberField == null) {
                    return null;
                }
                egT override = numberField.SgU();
                return override == null ? numberField.Szc().Nr() : override;
            }

            private double position(List<Painter.Target> targets) {
                if (targets.isEmpty()) {
                    return 0;
                }
                var hsl = targets.getLast().color().KvU();
                return rotatesHue && hsl.PDZ() < 1e-5 ? 0 : 100 * (rotatesHue ? hsl.sxw() : hsl.oUy());
            }

            private double read() {
                return shownValue != null ? shownValue : position(Painter.targets(selection));
            }

            private void write(double value) {
                Gesture edit = drag != null ? drag : new Gesture(Painter.targets(selection), false);
                shownValue = value;
                // The native field notifies its bindings before it finishes handling the pointer event.
                dqY.qXe().runAtEndOfCurrentEvent(() -> {
                    if (L_()) {
                        return;
                    }
                    try {
                        edit.apply(value);
                    } catch (RuntimeException error) {
                        Painter.MOD.log("Could not change " + label() + " from Info", error);
                        edit.finish(false);
                    } finally {
                        if (edit != drag) {
                            edit.finish(false);
                            shownValue = null;
                            Rows.refresh(context);
                        }
                    }
                });
            }

            @Override
            public void sxw(double value) {
                drag = new Gesture(Painter.targets(selection), true);
                shownValue = value;
            }

            @Override
            public void PDZ(double value) {
                // Rows.number delivers changes through its bound value, including fine drag steps.
            }

            @Override
            public void sxw() {
                finishDrag(false);
            }

            @Override
            public void PDZ() {
                finishDrag(true);
            }

            private void finishDrag(boolean cancel) {
                Gesture edit = drag;
                if (edit != null) {
                    // Apply the final queued value before closing the gesture’s Undo entry.
                    dqY.qXe().runAtEndOfCurrentEvent(() -> {
                        edit.finish(cancel);
                        if (drag == edit) {
                            drag = null;
                            shownValue = null;
                        }
                        if (!L_()) {
                            Rows.refresh(context);
                        }
                    });
                }
            }

            void dispose() {
                if (drag != null) {
                    drag.finish(false);
                    drag = null;
                }
            }

            private final class Gesture {
                private final List<Painter.Target> targets;
                private final List<iK> colors;
                private final double start;
                private final boolean continuous;
                private boolean open;

                Gesture(List<Painter.Target> targets, boolean continuous) {
                    this.targets = targets;
                    this.continuous = continuous;
                    this.start = Math.round(position(targets));
                    this.colors = new ArrayList<>(targets.stream().map(Painter.Target::storedColor).toList());
                }

                void apply(double value) {
                    double delta = (value - start) / 100;
                    for (int i = 0; i < targets.size(); i++) {
                        Painter.Target target = targets.get(i);
                        var changed = Painter.adjust(target.color(), rotatesHue ? 0 : delta,
                                rotatesHue ? delta : 0, rotatesHue);
                        var next = changed.equals(target.color()) ? target.storedColor() : changed;
                        if (!next.equals(colors.get(i))) {
                            if (!open) {
                                // Bitwig closes instantaneous edits in the same event. A drag spans several events.
                                project.sxw("Painter: " + label(), continuous);
                                open = true;
                            }
                            target.setter().accept(next);
                            colors.set(i, next);
                        }
                    }
                }

                void finish(boolean cancel) {
                    if (open) {
                        try {
                            if (cancel) {
                                apply(start);
                            }
                        } finally {
                            open = false;
                            project.sxw(continuous);
                        }
                    }
                }
            }
        }
    }
}
