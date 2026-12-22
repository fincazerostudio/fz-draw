# FZ Draw

A **100% offline, zero-ads, zero-tracking, zero-paywall** Procreate-style native Android drawing studio built specifically for the **Lenovo Idea Tab (11" 2.5K 90 Hz, Android 15)** and **Lenovo Tab Pen (4,096 pressure levels + tilt)** — and compatible with any Android 10+ tablet or phone.

## Offline & Privacy Guarantee

- **Zero `INTERNET` permission** in `AndroidManifest.xml` — the Android OS enforces that the app cannot send telemetry, fetch ads, or phone home.
- **Zero subscriptions or paywalls** — every brush, blend mode, layer tool, and export format is unlocked locally.
- **100% local storage** — layered artworks autosave directly to on-device storage, and PNG/JPG exports write straight to `Pictures/FZ Draw` via Android MediaStore.

## Features

- **90 Hz Stylus Pipeline:** Reads raw Android `MotionEvent` stylus pressure (4,096 levels), `AXIS_TILT` + `AXIS_ORIENTATION`, and batched historical points (`getHistoricalX/Y/Pressure`) with Catmull-Rom interpolation and adjustable **StreamLine** smoothing.
- **True Palm Rejection:** Stylus-Only drawing mode enabled by default (`TOOL_TYPE_STYLUS`), so you can rest your hand directly on the screen while fingers control zoom, rotation, and undo/redo.
- **8 Procedural Brushes + Smudge + Matching Eraser:**
  - *6B Pencil* (paper grain + tilt-to-shade widening)
  - *Studio Ink* (pressure-tapered ink + StreamLine)
  - *Technical Fineliner*
  - *Soft Airbrush*
  - *Round Acrylic*
  - *Watercolor Wash*
  - *Calligraphy Nib* (angled chisel stroke)
  - *Chisel Marker*
- **Full Layer Stack:** Unlimited local layers, live thumbnails, 11 Blend Modes (`Normal`, `Multiply`, `Screen`, `Overlay`, `Soft Light`, `Darken`, `Lighten`, `Add`, `Color Burn`, `Color Dodge`, `Difference`), per-layer Opacity, **Alpha Lock**, **Clipping Masks**, Duplicate, Reorder, Merge Down, Fill, Clear, Lock, and Background Color / Transparent PNG toggle.
- **Color Studio & ColorDrop:** Interactive HSV Color Disc (Hue ring + SV square), HSB/RGB sliders, Hex input, Recent Colors, Custom Saved Palettes, and **ColorDrop** (drag the top-right Color Circle straight onto any closed area on the canvas to flood-fill).
- **QuickShape & Guides:** Hold the pen still at the end of a stroke to snap clean Lines, Circles, and Ellipses. Built-in 2D Grid and live Vertical, Horizontal, Quadrant, and 8-Way Radial Symmetry.
- **Left- & Right-Handed Studio Layout:** Flip the vertical Brush Size & Opacity slider rail to either edge.

## Procreate Gesture Cheat Sheet

| Gesture | Action |
| :--- | :--- |
| **Stylus drag** | Draw with pressure & tilt (hover shows brush size ring) |
| **Hold pen still at end of stroke** | **QuickShape** snap (Line, Circle, or Ellipse) |
| **2-finger pinch / drag / twist** | Smooth zoom, pan, and free canvas rotation (snaps near 0°/90°) |
| **2-finger tap** | Undo (up to 50 steps) |
| **3-finger tap** | Redo |
| **4-finger tap** | Toggle distraction-free Fullscreen |
| **1-finger press & hold** | Procreate-style Eyedropper Loupe |
| **Drag top-right Color Circle onto canvas** | **ColorDrop** flood fill |

## Installing on Your Lenovo Idea Tab

1. Download `FZ-Draw-v1.0.0.apk` from the **Releases** tab of this repository directly on your tablet (or transfer it via USB-C).
2. Tap the APK in your tablet's **Files** app.
3. If prompted once, enable **Install unknown apps** for Chrome/Files, then tap **Install**.

## Building from Source

```bash
./gradlew assembleRelease
```

The compiled APK will be generated at `app/build/outputs/apk/release/app-release.apk`.
