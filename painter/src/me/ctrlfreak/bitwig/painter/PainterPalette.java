package me.ctrlfreak.bitwig.painter;

import bitwig.obf.NgO; // Built-in fallback swatches used by Bitwig's palette
import bitwig.obf.WCV; // Colour adjustment used by Bitwig's native palette PNG reader
import bitwig.obf.aYS; // Info widget exposing the native palette's project
import bitwig.obf.cGB; // Observable text for the native paste dialog
import bitwig.obf.dBm; // Native dialog action button
import bitwig.obf.dXW; // Native row and column layout
import bitwig.obf.dqY; // Native UI event dispatcher and palette resource lookup
import bitwig.obf.dvH; // Native multiline text editor
import bitwig.obf.dvk; // Native dialog with OK and Cancel
import bitwig.obf.dvl; // Native dialog result codes
import bitwig.obf.dws; // Native widget owning dialogs
import bitwig.obf.eeL; // Native multiline text field
import bitwig.obf.foD; // Relative path in Bitwig's palette resources
import bitwig.obf.iK; // Native colour
import bitwig.obf.SAo; // Fixed native widget dimension
import bml.preferences.Preferences;
import bml.preferences.Section;
import com.bitwig.flt.app.ZCd;
import com.bitwig.flt.document.core.master.nB3;
import com.bitwig.windowing_system.fSU;

import javax.imageio.ImageIO;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

final class PainterPalette {
    private static final String CUSTOM = "custom_palette";
    private static final String SOURCE = "palette_stack";
    private static final String JUMP = "palette_jump";
    private static final PaletteCursor CURSOR = new PaletteCursor();
    private static List<Integer> custom;
    private static List<Integer> nativeColors = List.of();
    private static String nativeName;
    private static long nativeModified;
    private static long importRequest;

    private PainterPalette() {}

    static void declare(Preferences preferences, Section section) {
        // The Settings framework has no action buttons. The row hook supplies the native pair.
        preferences.dropdown("palette_import", PainterSettingsRow.IMPORT_LABEL, "Choose…", "File", "Text")
                .in(section).value(() -> 0, choice -> {});
        preferences.dropdown(SOURCE, "Colour stack", "Bitwig palette", "Custom palette").in(section)
                .value(() -> useCustom() ? 1 : 0, choice -> {
                    Painter.MOD.settings().putBoolean(SOURCE, choice == 1);
                    reset();
                });
        preferences.number(JUMP, "Jump by colours", 1, PaletteImport.CAPACITY).wholeNumbers().in(section)
                .value(PainterPalette::jump, value -> Painter.MOD.settings().putInt(JUMP, (int) Math.round(value)));
        preferences.dropdown("palette_export", PainterSettingsRow.EXPORT_LABEL, "Save…")
                .in(section).value(() -> 0, choice -> {});
    }

    static void openImport(dws owner, boolean fromFile) {
        dqY.qXe().runAtEndOfCurrentEvent(() -> {
            try {
                if (fromFile) {
                    chooseFile(owner);
                } else {
                    paste(owner);
                }
            } catch (RuntimeException error) {
                Painter.MOD.log("Could not open palette import", error);
                notify("Could not open palette import.");
            }
        });
    }

    static void openExport(dws owner) {
        dqY.qXe().runAtEndOfCurrentEvent(() -> {
            try {
                nB3 project = useCustom() ? null : activeProject(owner);
                if (!useCustom() && project == null) {
                    notify("Open a project to export the Bitwig palette.");
                    return;
                }
                List<Integer> colors = colors(project);
                if (colors.isEmpty()) {
                    notify("The active palette is empty.");
                    return;
                }
                fSU dialog = owner.uRT();
                dialog.sxw("Export Painter Palette");
                dialog.PDZ(true);
                dialog.sxw(new File(System.getProperty("user.home"), "Documents/Painter palette.txt"));
                dialog.sxw(ignored -> {
                    File file = dialog.cyM();
                    if (!dialog.hHo() && file != null) {
                        Thread.startVirtualThread(() -> exportFile(file.toPath(), colors));
                    }
                });
                dialog.Cwy();
            } catch (RuntimeException error) {
                Painter.MOD.log("Could not open palette export", error);
                notify("Could not open palette export.");
            }
        });
    }

    private static nB3 activeProject(dws owner) {
        dws window = owner.jg_();
        nB3 project = projectIn(window);
        if (project != null) {
            return project;
        }
        for (Object widget : dqY.qXe().SYm().reversed()) {
            if (widget instanceof dws root && root != window) {
                project = projectIn(root);
                if (project != null) {
                    return project;
                }
            }
        }
        return null;
    }

    private static nB3 projectIn(dws root) {
        if (root == null || root.L_()) {
            return null;
        }
        Stream<?> panels = root.KvU(aYS.class);
        return panels.map(panel -> ((aYS) panel).rnQ()).filter(nB3.class::isInstance)
                .map(nB3.class::cast).findFirst().orElse(null);
    }

    private static void exportFile(Path path, List<Integer> colors) {
        try {
            PaletteImport.writeText(path, colors);
            dqY.qXe().asyncExec(() -> notify(colors.size() + " colours exported."));
        } catch (IOException | RuntimeException error) {
            Painter.MOD.log("Could not export the palette", error);
            dqY.qXe().asyncExec(() -> notify("Could not export palette. " + error.getMessage()));
        }
    }

    private static void chooseFile(dws owner) {
        fSU dialog = owner.uRT();
        dialog.sxw("Load Painter Palette");
        dialog.sxw(ignored -> {
            File file = dialog.cyM();
            if (!dialog.hHo() && file != null) {
                long request = ++importRequest;
                // Image decoding and colour analysis must not block Bitwig's UI thread.
                Thread.startVirtualThread(() -> loadFile(file, request));
            }
        });
        dialog.Cwy();
    }

    private static void loadFile(File file, long request) {
        try {
            List<Integer> colors = PaletteImport.file(file.toPath());
            dqY.qXe().asyncExec(() -> {
                if (request == importRequest) {
                    store(colors);
                }
            });
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException error) {
            Painter.MOD.log("Could not import a palette file", error);
            dqY.qXe().asyncExec(() -> {
                if (request == importRequest) {
                    notify("Could not import palette. " + error.getMessage());
                }
            });
        }
    }

    private static void paste(dws owner) {
        cGB text = new cGB("");
        cGB status = new cGB("Paste text containing #HEX colours.");
        eeL editor = eeL.sxw(text);
        editor.a_(new SAo(360L));
        editor.PDZ(new SAo(130L));
        dXW content = dXW.cyM(6);
        content.gs(dvH.PDZ(status));
        content.gs(editor);

        dvk dialog = dvk.ibR();
        dialog.f_("Paste Painter Palette");
        dialog.sPF(true);
        dialog.beK(true);
        content.gs(dBm.sxw("Import palette", () -> {
            try {
                List<Integer> colors = PaletteImport.text(text.getValue().toString());
                if (colors.isEmpty()) {
                    status.setValue("No colours found. Paste #HEX values.");
                    return;
                }
                dialog.sxw(dvl.sxw.ordinal());
                store(colors);
            } catch (IllegalArgumentException error) {
                status.setValue(error.getMessage());
            }
        }));
        // The dXW overload lays out a stock button; only the dws overload mounts the body.
        dialog.FUU((dws) content);
        dialog.upb(owner);
    }

    private static void notify(String message) {
        ZCd app = ZCd.z31();
        if (app != null) {
            app.t3("Painter: " + message);
        }
    }

    private static void store(List<Integer> colors) {
        if (colors.isEmpty()) {
            notify("No colours found. Paste #HEX values or choose a supported image.");
            return;
        }
        Painter.MOD.settings().put(CUSTOM, PaletteImport.encode(colors));
        importRequest++;
        custom = colors;
        if (useCustom()) {
            reset();
        }
        notify(colors.size() + " colours loaded." + (useCustom() ? "" : " Select Custom palette in Colour stack to use them."));
    }

    static boolean useCustom() {
        return Painter.MOD.settings().getBoolean(SOURCE, false);
    }

    static int jump() {
        return Math.clamp(Painter.MOD.settings().getInt(JUMP, 5), 1, PaletteImport.CAPACITY);
    }

    static List<Integer> colors(nB3 project) {
        if (!useCustom()) {
            return nativeColors(project);
        }
        if (custom == null) {
            custom = PaletteImport.text(Painter.MOD.settings().get(CUSTOM, ""));
        }
        return custom;
    }

    private static List<Integer> nativeColors(nB3 project) {
        // This is the same palette preference and resource lookup used by the native cHR popup.
        String name = project.stE().oFb().getValue().toString();
        if (name.isBlank()) {
            name = "Classic";
        }
        File file = dqY.qXe().Ksx().sxw(foD.sxw(name + ".png"));
        long modified = file == null ? 0 : file.lastModified();
        if (Objects.equals(name, nativeName) && modified == nativeModified) {
            return nativeColors;
        }
        List<Integer> colors = new ArrayList<>();
        if (file != null && file.isFile()) {
            try {
                var image = ImageIO.read(file);
                if (image != null) {
                    for (int y = 0; y < Math.min(image.getHeight(), NgO.PDZ); y++) {
                        for (int x = 0; x < Math.min(image.getWidth(), NgO.sxw); x++) {
                            iK color = WCV.sxw(iK.oUy(image.getRGB(x, y)));
                            colors.add(Integer.parseInt(color.Jib(), 16));
                        }
                    }
                }
            } catch (IOException error) {
                Painter.MOD.log("Could not read the active Bitwig palette", error);
            }
        }
        if (colors.isEmpty()) {
            for (Object swatch : NgO.upb) {
                colors.add(Integer.parseInt(((iK) swatch).Jib(), 16));
            }
        }
        nativeName = name;
        nativeModified = modified;
        nativeColors = List.copyOf(colors);
        if (!useCustom()) {
            // Loading a different native palette establishes a new first colour.
            CURSOR.reset();
        }
        return nativeColors;
    }

    static int next(int size) {
        return CURSOR.next(size);
    }

    static void selectNext(int index, int size) {
        CURSOR.selectNext(index, size);
        PainterInspector.refreshPalettes();
    }

    static void paint(nB3 project, List<Painter.Target> targets, String label, int direction, boolean jump) {
        List<Integer> colors = colors(project);
        if (targets.isEmpty() || colors.isEmpty()) {
            return;
        }
        int index = CURSOR.move(colors.size(), direction, jump, jump());
        try {
            Painter.paintColor(project, targets, label, swatch(colors.get(index)));
        } finally {
            PainterInspector.refreshPalettes();
        }
    }

    static iK swatch(int rgb) {
        return iK.sxw(rgb >> 16, rgb >> 8 & 255, rgb & 255);
    }

    static void reset() {
        CURSOR.reset();
        PainterInspector.refreshPalettes();
    }
}
