package me.ctrlfreak.bitwig.painter;

import bitwig.obf.cJm; // Bitwig's Settings row builder
import bitwig.obf.dBm; // Native action button
import bitwig.obf.dDf; // The dropdown used to reserve the row in BML Settings
import bitwig.obf.dXW; // Native horizontal layout
import bitwig.obf.dws; // Native widget
import bitwig.obf.JcO; // Native control dimensions
import bml.api.Arg;
import bml.api.At;
import bml.api.Hook;
import bml.api.Return;

import java.util.function.Consumer;

public final class PainterSettingsRow {
    static final String IMPORT_LABEL = "Set palette by";
    static final String EXPORT_LABEL = "Export palette";

    private PainterSettingsRow() {}

    // Replace only Painter's two action rows. Reuse the stock builder for column alignment.
    @Hook(id = "painter-palette-import-buttons", target = cJm.class,
            method = "FUU(Ljava/lang/String;Ldws;)Ldws;", at = At.WRAP_RETURN, allReturns = true)
    public static dws paletteButtons(@Return dws original, @Arg(0) String label, @Arg(1) dws widget) {
        if (!(widget instanceof dDf) || (!IMPORT_LABEL.equals(label) && !EXPORT_LABEL.equals(label))) {
            return original;
        }
        try {
            dXW buttons = dXW.FUU(4);
            if (IMPORT_LABEL.equals(label)) {
                buttons.gs(button("File", owner -> PainterPalette.openImport(owner, true)));
                buttons.gs(button("Text", owner -> PainterPalette.openImport(owner, false)));
            } else {
                buttons.gs(button("Save…", PainterPalette::openExport));
            }
            return cJm.FUU(label, buttons);
        } catch (Throwable error) {
            Painter.MOD.log("Could not build palette settings buttons", error);
            return original;
        }
    }

    private static dBm button(String label, Consumer<dws> action) {
        dBm button = dBm.dKC(label);
        button.PDZ(JcO.PDZ);
        button.oUy(() -> action.accept(button));
        return button;
    }
}
