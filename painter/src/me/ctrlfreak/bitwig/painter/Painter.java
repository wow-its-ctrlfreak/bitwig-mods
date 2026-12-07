package me.ctrlfreak.bitwig.painter;

import bitwig.obf.GrV; // Instrument and audio clip model
import bitwig.obf.EPY; // The object selection displayed by Info
import bitwig.obf.aYS; // Bitwig’s Info panel
import bitwig.obf.dlX; // Native Track Inspector properties
import bitwig.obf.qyL; // Native Clip Inspector properties
import bitwig.obf.bkY; // Native hue, saturation and lightness
import bitwig.obf.dws; // Widget at the shortcut binding
import bitwig.obf.hCU; // Clip model with Bitwig's colour accessors
import bitwig.obf.iK; // Native colour
import bml.actions.ActionContext;
import bml.actions.ActionProvider;
import bml.actions.Actions;
import bml.api.Bml;
import bml.preferences.PreferenceProvider;
import bml.preferences.Preferences;
import bml.preferences.Section;
import com.bitwig.flt.document.core.master.OMF;
import com.bitwig.flt.document.core.master.nB3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.stream.Stream;

public final class Painter implements ActionProvider, PreferenceProvider {
    private static final String CATEGORY = "painter";
    static final Bml.Mod MOD = Bml.mod(CATEGORY);
    private static final String LIGHTNESS_STEP = "lightness_step_percent";
    private static final String HUE_STEP = "hue_step_percent";

    @Override
    public void declare(Actions actions) {
        actions.category(CATEGORY, "Painter");
        action(actions, "darker", "Darker", -1, 0);
        action(actions, "lighter", "Lighter", 1, 0);
        action(actions, "hue_right", "Hue Wheel Right", 0, 1);
        action(actions, "hue_left", "Hue Wheel Left", 0, -1);
        paletteAction(actions, "palette_next", "Paint Next Colour", 1, false);
        paletteAction(actions, "palette_previous", "Paint Previous Colour", -1, false);
        paletteAction(actions, "palette_jump_forward", "Jump Forward and Paint", 1, true);
        paletteAction(actions, "palette_jump_backward", "Jump Backward and Paint", -1, true);
    }

    private static void action(Actions actions, String id, String label, int lightness, int hue) {
        actions.action("me.ctrlfreak.bitwig.painter." + id, label)
                .category(CATEGORY)
                .onRun(context -> withSelection(context, (project, targets) -> {
                    double lightnessDelta = lightness == 0 ? 0 : lightness * step(LIGHTNESS_STEP, 8) / 100.0;
                    double hueDelta = hue == 0 ? 0 : hue * step(HUE_STEP, 5) / 100.0;
                    paint(project, targets, label, lightnessDelta, hueDelta);
                }));
    }

    private static void paletteAction(Actions actions, String id, String label, int direction, boolean jump) {
        actions.action("me.ctrlfreak.bitwig.painter." + id, label).category(CATEGORY)
                .onRun(context -> withSelection(context,
                        (project, targets) -> PainterPalette.paint(project, targets, label, direction, jump)));
    }

    @Override
    public void declare(Preferences preferences) {
        Section section = preferences.section(preferences.page("mods", "Mods"), "painter", "Painter");
        stepControl(preferences, section, LIGHTNESS_STEP, "Lightness step (%)", 8);
        stepControl(preferences, section, HUE_STEP, "Hue step (%)", 5);
        preferences.checkbox("show_in_info", "Show Painter in Info").in(section)
                .value(PainterInspector::isShown, PainterInspector::setShown);
        PainterPalette.declare(preferences, section);
    }

    private static void stepControl(Preferences preferences, Section section, String key, String label, int fallback) {
        preferences.number(key, label, 1, 100).wholeNumbers().in(section)
                .value(() -> step(key, fallback), value -> MOD.settings().putInt(key, (int) Math.round(value)));
    }

    private static int step(String key, int fallback) {
        return Math.clamp(MOD.settings().getInt(key, fallback), 1, 100);
    }

    private static void withSelection(ActionContext context, BiConsumer<nB3, List<Target>> run) {
        if (!(context.widget() instanceof dws widget)) {
            return;
        }
        try {
            Stream<?> panels = widget.KvU(aYS.class);
            aYS info = panels.map(aYS.class::cast).findFirst().orElse(null);
            if (info == null || !(info.rnQ() instanceof nB3 project)) {
                return;
            }

            run.accept(project, targets(info.TWe()));
        } catch (RuntimeException error) {
            MOD.log("Could not change the selected colours", error);
        }
    }

    record Target(iK color, iK storedColor, Consumer<iK> setter) {}
    private record Change(Consumer<iK> setter, iK color) {}

    static List<Target> targets(EPY selection) {
        List<Target> targets = new ArrayList<>();
        if (selection instanceof qyL) {
            // Alias clips can share one colour property. Change it once per action.
            Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            for (Object item : selection.bJ_()) {
                if (item instanceof hCU clip && seen.add(clip.Dmn())) {
                    iK stored = clip.gs();
                    iK color = stored;
                    if (color.pHP() && clip instanceof GrV content && content.Skk() != null) {
                        color = content.Skk().E1x();
                    }
                    targets.add(new Target(visible(color), stored, clip::a_));
                }
            }
        } else if (selection instanceof dlX) {
            for (Object item : selection.bJ_()) {
                if (item instanceof OMF track) {
                    iK color = track.Rik();
                    targets.add(new Target(visible(color.pHP() ? track.E1x() : color), color, track::sxw));
                }
            }
        }
        return targets;
    }

    private static iK visible(iK color) {
        return color.pHP() ? iK.oUy : color;
    }

    static void paint(nB3 project, List<Target> targets, String label, double lightness, double hue) {
        List<Change> changes = new ArrayList<>();
        for (Target item : targets) {
            iK changed = adjust(item.color(), lightness, hue);
            if (!changed.equals(item.color())) {
                changes.add(new Change(item.setter(), changed));
            }
        }
        apply(project, label, changes);
    }

    static void paintColor(nB3 project, List<Target> targets, String label, iK color) {
        List<Change> changes = targets.stream().filter(target -> !color.equals(target.storedColor()))
                .map(target -> new Change(target.setter(), color)).toList();
        apply(project, label, changes);
    }

    private static void apply(nB3 project, String label, List<Change> changes) {
        if (changes.isEmpty()) {
            return;
        }
        project.sxw("Painter: " + label, false);
        try {
            for (Change change : changes) {
                change.setter().accept(change.color());
            }
        } finally {
            project.sxw(false);
        }
    }

    static iK adjust(iK color, double lightness, double hue) {
        return adjust(color, lightness, hue, false);
    }

    static iK adjust(iK color, double lightness, double hue, boolean tintNeutral) {
        bkY hsl = color.KvU();
        double nextLightness = Math.clamp(hsl.oUy() + lightness, 0, 1);
        boolean neutral = hsl.PDZ() < 1e-5;
        if (nextLightness == hsl.oUy() && (hue == Math.rint(hue) || neutral && !tintNeutral)) {
            return color;
        }
        double turn = (neutral ? 0 : hsl.sxw()) + hue;
        double saturation = neutral && tintNeutral && hue != 0 ? 0.45 : hsl.PDZ();
        return iK.sxw(turn - Math.floor(turn), saturation,
                nextLightness, color.t3());
    }
}
