# Painter

Fast color workflow for Bitwig Studio tracks and clips: live **Brightness / Hue** controls, direct **HEX** input, keyboard shortcuts, and a **cycling colour stack** with palette import from any image or text file.

![Painter block in Bitwig Info panel](images/info-panel.png)

## Inspector controls (**Info → Painter**)

Painter operates on Bitwig's current **Info** selection (all selected clips or all selected tracks):

- **Brightness** & **Hue:** drag or type values to adjust colors in real time; with multiple items selected, shifts are applied relative to each item's color. A completed drag or shortcut creates a single Undo step.
- **HEX:** displays the current `#RRGGBB` color (or **Mixed** for multi-color selections). Enter a 3- or 6-digit hex code (with or without `#`) and press Enter, or click the arrow button to open Bitwig's native color palette.
- **Next** & **Paint (Prev / Next):** step through your active colour stack (see below).
- Visibility of the Inspector block can be toggled via **Settings → Mods → Painter → Show Painter in Info**.

## Cycling colour stack & Shift+Click jumps

Painter treats your active palette (either Bitwig's live palette or a custom imported palette) as a **wrapping circular stack** of up to 1,000,000 colors:

- **Why a stack with jumps?** Large palettes (especially palettes extracted from images or gradient ramps) usually group related shades together — for example, 5 shades of blue followed by 5 shades of green and 5 shades of orange.
  - **Click `Next` / `Prev`** moves **1 color at a time** — ideal for coloring related clips, takes, or sibling tracks in adjacent shades.
  - **`Shift+Click` on `Next` / `Prev`** (or the jump shortcuts) **jumps by N colors** (`Jump by colours`, default `5`) — letting you skip straight across shade groups to a different hue family without clicking through every intermediate tone.
- The **Next** field previews the upcoming `#RRGGBB` color; click its arrow to jump directly to any swatch or choose **To start** to reset the pointer to the first color.
- The stack wraps around in both directions. **Three consecutive backward jumps** (`Shift+Click` on `Prev` three times) paint the first color and reset the pointer to the start.

## Importing & exporting palettes

Under **Settings → Mods → Painter**:

![Painter settings](images/settings.png)

- **Set palette by → File:** load **either an image file** (PNG, JPEG, etc.) **or any plain-text file in an arbitrary format** (`.txt`, `.css`, `.json`, `.csv`, `.gpl`, etc.) containing hex colors.
  - **Text files:** Painter scans the file and extracts all hex codes (`#RGB`, `#RRGGBB`, `#RGBA`, or 5-digit zero-padded codes) in their original order, preserving duplicates and ignoring surrounding text or syntax.
  - **Image files:** flat swatch sheets preserve their exact ramp order while ignoring surrounding matte borders. For photos and general artwork, Painter extracts colors by detected grid cells or coarse color blocks, grouping by hue and ordering from light to dark while skipping mostly transparent pixels.
- **Set palette by → Text:** paste raw text with hex colors directly.
- **Colour stack:** switch between Bitwig's live palette and your saved custom palette.
- **Export palette → Save…:** exports the active colour stack as a plain-text list (`#RRGGBB`, one per line).

## Shortcuts & Settings

Under **Settings → Shortcuts → Painter** (also available in Commander):

- **Darker** / **Lighter** / **Hue Wheel Right** / **Hue Wheel Left**
- **Paint Next Colour** / **Paint Previous Colour**
- **Jump Forward and Paint** / **Jump Backward and Paint**

Under **Settings → Mods → Painter**:

- **Lightness step (%)** (1–100, default `8`) & **Hue step (%)** (1–100, default `5` = 18°).
- **Jump by colours** (default `5`).
- **Show Painter in Info** toggle.

> Clips inheriting their track color start adjustments from that track color; uncolored items start lightness shifts from neutral grey.

## Requirements

- Built for Bitwig Studio **6.1.10** on macOS (universal).
- Requires **Framework: Action Menu** (`action-menu-composition-framework`), **Framework: Settings** (`preferences-composition-framework`), and **Framework: Inspector** (`inspector-composition-framework`).
