# Ctrl+Freak's Bitwig Mods

Mods for Bitwig Studio's interface, built for [Patchbay Mod Loader (BML)](https://github.com/shaboogen-dev/Patchbay) and managed via Patchbay Launcher.

Built on macOS against Bitwig Studio **6.1.10** (universal). Patchbay adapts mods to other supported Bitwig versions via its map packs when loading.

## Mods

| Mod | Area | What it does | Download |
| --- | --- | --- | --- |
| [**Transport: Show Time of Selection & Loop**](show-time-of-selection) | Transport | Replaces the transport time display when a **Time Selection** is active or **Arranger Loop** is enabled: real tempo-mapped duration across BPM automation curves, elapsed time from Loop start on Play, optional negative countdown, native orange icons, and optional orange accent digits. | [zip](../../releases/download/downloads/show-time-of-selection-0.1.0.zip) |
| [**Clip to MIDI**](clip-to-midi) | Clips | Adds **Export as .midi** to the clip right-click context menu in Arranger (single `.mid` preserving timeline gaps & loop repetitions) and Clip Launcher (one `.mid` per clip by name). Writes 960 PPQ SMF Type 1 with MPE support. | [zip](../../releases/download/downloads/clip-to-midi-0.1.0.zip) |
| [**Painter**](painter) | Editing | Fast track & clip coloring: live **Brightness / Hue** controls and **HEX** input in Info, keyboard shortcuts, and a **cycling colour stack** with `Shift+Click` jumps and palette import from any image or plain-text file with hex codes. | [zip](../../releases/download/downloads/painter-0.1.0.zip) |

All downloads: [Releases (`downloads`)](../../releases/tag/downloads).

## Installing with Patchbay Launcher

1. Open **Patchbay Launcher** → **Sources** → add this GitHub repository (`group: mods`, filter: `*.zip`).
2. Enable the mods you want (Patchbay Launcher will also indicate any required frameworks such as `Framework: Settings`, `Framework: Action Menu`, or `Framework: Inspector`).
3. Launch Bitwig Studio via Patchbay.

## Building from source

Each mod folder ships its full Java source (`src/`), `mod.json`, `build.json`, `README.md`, and screenshots (`images/`). On macOS with Patchbay installed:

```sh
python3 tools/build_mod.py show-time-of-selection --install --zip --check
python3 tools/build_mod.py clip-to-midi --install --zip --check
python3 tools/build_mod.py painter --install --zip --check
```

---

### Transport: Show Time of Selection & Loop

![Active Loop with orange accent](show-time-of-selection/images/loop-orange.png) ![Time Selection split mode](show-time-of-selection/images/selection-split.png) ![Time Selection standard color](show-time-of-selection/images/selection-default.png)

See [show-time-of-selection/README.md](show-time-of-selection/README.md) for full details and settings.

### Clip to MIDI

![Export as .midi in clip context menu](clip-to-midi/images/export-menu.png)

See [clip-to-midi/README.md](clip-to-midi/README.md) for full details.

### Painter

![Painter block in Info panel](painter/images/info-panel.png)

See [painter/README.md](painter/README.md) for full details, shortcuts, and palette import formats.
