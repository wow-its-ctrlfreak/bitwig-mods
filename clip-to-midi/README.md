# Clip to MIDI

Adds **Export as .midi** to the right-click context menu of clips in both the **Arranger** and the **Clip Launcher**.

![Export as .midi in clip context menu](images/export-menu.png)

## How it works

- **Arranger:** exports all selected note clips into a **single `.mid` file**, preserving their timeline positions, gaps, and loop repetitions on one MIDI track named after the earliest selected clip. The save dialog suggests that clip's name.
- **Clip Launcher:** exports each selected note clip to its **own `.mid` file** named after the clip (with automatic numeric suffixes if filenames collide when exporting multiple clips to a folder).
- Audio-only clips in a mixed selection are safely skipped.

## Technical details

- Writes Standard MIDI File **Type 1** at **960 PPQ** using the current project tempo and time signature.
- Reads exact note positions from clips before rounding to MIDI ticks, trims notes to the clip's play range, and preserves original MIDI channels (switching to MPE automatically when note expressions require it).
- Embeds compressed Ctrl+Freak metadata preserving muted notes, note-expression values, and Bitwig's chance, occurrence, recurrence, and repeat operators for tools that understand it — while standard MIDI players play the note events and initial MPE expressions cleanly.

## Requirements

- Built for Bitwig Studio **6.1.10** on macOS (universal).
- Requires **Framework: Action Menu** (`action-menu-composition-framework`).
