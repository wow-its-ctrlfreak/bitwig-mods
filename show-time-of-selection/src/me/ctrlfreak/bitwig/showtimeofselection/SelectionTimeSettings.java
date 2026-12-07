package me.ctrlfreak.bitwig.showtimeofselection;

import bml.preferences.Page;
import bml.preferences.PreferenceProvider;
import bml.preferences.Preferences;
import bml.preferences.Section;

/**
 * Registers the mod's checkboxes under Bitwig's Settings -> Mods -> Time of Selection
 * via Patchbay's preferences-composition-framework.
 *
 * Values themselves are persisted by SelectionTimeMod using Bml.mod(...).settings().
 */
public final class SelectionTimeSettings implements PreferenceProvider {
    public SelectionTimeSettings() {
    }

    @Override
    public void declare(Preferences preferences) {
        // Shared "Mods" page used across Patchbay community mods
        Page mods = preferences.page("mods", "Mods");
        Section section = preferences.section(
                mods,
                "show_time_of_selection",
                "Time of Selection"
        );

        preferences.checkbox("show_time_selection", "Show Time Selection duration in transport")
                .in(section)
                .value(SelectionTimeMod::isShowTimeSelection, SelectionTimeMod::setShowTimeSelection);

        preferences.checkbox("show_loop_time", "Show active Loop duration / elapsed time in transport")
                .in(section)
                .value(SelectionTimeMod::isShowLoopTime, SelectionTimeMod::setShowLoopTime);

        preferences.checkbox("switch_bars_row", "Also switch bars/beats row for Selection & Loop")
                .in(section)
                .value(SelectionTimeMod::isSwitchBarsRow, SelectionTimeMod::setSwitchBarsRow);

        preferences.checkbox("negative_before_loop", "Show negative time before entering active Loop")
                .in(section)
                .value(SelectionTimeMod::isNegativeBeforeLoop, SelectionTimeMod::setNegativeBeforeLoop);

        preferences.checkbox("orange_accent_text", "Use orange accent color for displayed time")
                .in(section)
                .value(SelectionTimeMod::isOrangeAccentText, SelectionTimeMod::setOrangeAccentText);
    }
}
