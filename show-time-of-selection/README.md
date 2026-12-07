# Transport: Show Time of Selection & Loop

Replaces Bitwig Studio's transport time display when a **Time Selection** is active or the **Arranger Loop** is enabled, showing real tempo-mapped durations computed through Bitwig's own tempo-map integrator (accounting for all BPM changes and tempo automation curves).

When neither a Time Selection nor an active Loop is in use, or while master recording is active, Bitwig's stock interactive transport display is shown untouched.

## Features

![Active Loop with orange accent](images/loop-orange.png) ![Time Selection with split cursor & duration](images/selection-split.png) ![Time Selection with standard digit color](images/selection-default.png)

- **Time Selection (Stop or Play):** shows the exact real-time duration (`M:SS.mmm`) and bar/beat length of the active Time Selection in any editor (Arranger, Note, Audio, Automation), with Bitwig's native Time Selection icon in orange.
- **Active Loop Region (Stop):** shows the full Loop duration when toggled/resized or when the playhead is at Loop start; moving the cursor switches to the cursor's offset from Loop start.
- **Active Loop Region (Play):** shows elapsed time from Loop start with Bitwig's native Loop icon in orange, plus an optional negative countdown before entering the Loop region.
- **Orange accent toggle:** optionally highlights the overridden transport digits in Bitwig's native orange accent color (matching the icon) so it is immediately obvious when the display is showing selection/loop time instead of song position.

## Settings

Configured under **Settings → Mods → Time of Selection**:

![Time of Selection settings](images/settings.png)

- **Show Time Selection duration in transport** — enable/disable Time Selection duration override.
- **Show active Loop duration / elapsed time in transport** — enable/disable Loop Region override.
- **Also switch bars/beats row for Selection & Loop** — switch the top bars/beats row as well (when disabled, the top row keeps showing the regular cursor position).
- **Show negative time before entering active Loop** — display a negative countdown when playback/cursor is before Loop start.
- **Use orange accent color for displayed time** — highlight overridden transport numbers in Bitwig's orange accent color.

## Requirements

- Built for Bitwig Studio **6.1.10** on macOS (universal).
- Requires **Framework: Settings** (`preferences-composition-framework`) for the Settings UI.
