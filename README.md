# FZ Draw

A **100% offline, zero-ads, zero-tracking, zero-paywall** Adobe Photoshop & PhotoCraft-style image editor and 90 Hz stylus drawing studio built natively for Android tablets — tailored for the **Lenovo Idea Tab (11" 2.5K 90 Hz, Android 15)** and **Lenovo Tab Pen (4,096 pressure levels + tilt)**.

## Offline & Privacy Guarantee

- **Zero `INTERNET` permission** in `AndroidManifest.xml` — enforced by the Android OS.
- **Zero subscriptions, paywalls, accounts, or ads** — every tool, custom brush, `.ABR` importer, filter, mask, blend mode, and `.PSD` export runs 100% locally.
- **100% local files** — artworks and custom brushes autosave on-device, photos/PSDs/`.ABR` files open through Android's zero-permission document picker, images export to `Pictures/FZ Draw`, and layered `.PSD`s export to `Downloads/FZ Draw`.

## Photoshop & PhotoCraft Tablet Workstation (v4.1.0)

- **Authentic Adobe Photoshop Dark CC Workspace:** Full `File · Edit · Image · Layer · Select · Filter · View · Window` menu bar, contextual Tool Options Bar, collapsible 2-col/1-col **Left Toolbar** (18 tool slots / 35 tools with corner flyout triangles `◢`, FG/BG color squares, `X`/`D`, ColorDrop, Quick Mask `Q`), docked Right Panels (`Layers`, `Adjust`, `Color`, `Brushes`, `History`), and Bottom Status Bar.
- **35 Photoshop & PhotoCraft Tools:**
  - **Paint (`B`):** Brush Tool, **Pixel Pencil** (hard aliased pixel art), **Color Replacement Brush** (repaints hue/sat while preserving luminance/texture), **Mixer Brush** (live wet pigment pickup & blending).
  - **Retouch & History (`J`/`S`/`Y`/`R`/`O`):** Spot Healing Brush, Clone Stamp (moving source reticle), **History Brush (`Y`)** with custom snapshot, Blur, Sharpen, Smudge, **Liquify** (Push, Bloat, Pinch, Twirl), Dodge, Burn, Sponge.
  - **Erasers (`E`):** Eraser, **Background Eraser** (tolerance-matched edge-preserving erase), **Magic Eraser** (1-tap flood erase to transparency).
  - **Selections (`M`/`L`/`W`/`Q`):** Rectangular & Elliptical Marquee, Lasso, Polygonal Lasso, **Selection Brush** (paint-to-select in Add/Sub/New), Magic Wand, and Quick Mask (`Q`).
  - **Vector, Design & Measure (`P`/`T`/`U`/`G`/`I`):** **Pen Tool (`P`)** with cubic Bezier handles (`Make Selection`, `Stroke Path`, `Fill Shape`), Horizontal Type, **Shapes (`U`)** (Rect, Rounded, Ellipse, **Triangle**, **Polygon 3–12 sides**, **Star**, Line, Arrow), Linear & Radial Gradients, Paint Bucket, Eyedropper Loupe, and **Ruler Tool (`I`)** with 1-tap **Straighten Layer**.
  - **Navigation & Transform (`V`/`C`/`H`/`R`/`Z`):** Move / Free Transform, Crop (Rule-of-Thirds + aspect presets), Hand, **Rotate View Tool**, and Scrubby Zoom.
- **Custom Brush Studio (F5) & 18 Built-in Brushes:**
  - 18 built-in brushes across *General, Dry Media, Inking, Airbrushing, Wet Media, Texture & FX,* and *Special* (including *Charcoal Stick, Soft Pastel Chalk, Flat Bristle, Oil Impasto, Splatter Spray, Foliage & Leaves, Cloud & Smoke,* and *Hair / Rake*).
  - Full live **Brush Studio (F5)** with real-time stroke preview: Tip Shape (Hardness, Spacing, Roundness, Angle, Follow Stroke, Flip X/Y), Shape Dynamics (Pressure Size, Size/Angle/Roundness Jitter), Scattering (Scatter + 1–6× Dab Count), Color Dynamics (FG/BG Mix, Hue/Sat/Brightness Jitter), Transfer (Flow, Pressure Opacity, StreamLine, Pen Tilt).
  - **Custom Brush Creation & Importers:** `Edit → Define Brush Preset…` (turn any layer or selection into a brush tip!), **Import Image as Brush Tip** (PNG/JPG), and a pure-Kotlin offline **Photoshop `.ABR` Brush Importer** (v1/v2 & v6–v10).
- **Non-Destructive Layer Masks, Live `fx` Styles & Filters:** Grayscale Layer Masks, Clipping Masks, Alpha Lock, 16 PSD blend modes, live `fx` (**Drop Shadow, Stroke Outline, Outer Glow, Inner Shadow, Color Overlay**), real-time Adjustments (**Brightness, Contrast, Exposure, Levels, HSL, Warmth, Tint, StackBlur, Sharpen, Vignette, Film Grain, Posterize**), and 1-tap **Auto Tone, B&W, Sepia, Gradient Map (FG→BG),** and **Invert**.
- **Layered `.PSD` + Image Export:** Open & export layered `.PSD` files alongside PNG, Transparent PNG, JPG, and WebP.

### New in v4.1.0

- **Backup & Restore** (gallery → *Backup*): every drawing, brush, and palette in one `.zip`. Restoring never replaces a drawing that's already there.
- **Share:** send a picture or layered `.PSD` to another app from the studio or a gallery card.
- **Simple Mode:** shows only the 8 most-used tools. Switch it at the top of the studio.
- **Reference Photo** (*View* menu): a floating photo to look at while drawing.
- **Editable Text:** tap text with the Type tool to change it later. Painting on it turns it into normal pixels.
- **Layer Folders:** group layers, then hide or fade them together.
- **Perspective Guides:** 1-point and 2-point, with an adjustable horizon and vanishing points.
- **Gallery Search & Sorting.**
- **Time-lapse:** replays how a drawing was made and saves it as a video in `Movies/FZ Draw`.

## Gestures

| Gesture | Action |
| :--- | :--- |
| **Stylus drag** | Draw with 4,096 pressure & tilt (hover previews brush ring) |
| **Hold pen still at end of stroke** | **QuickShape** snap (Line, Circle, or Ellipse) |
| **2-finger pinch / drag / twist** | Smooth zoom, pan, and canvas rotation |
| **2-finger tap** | Undo · **3-finger tap:** Redo · **4-finger tap:** Fullscreen |
| **1-finger press & hold** | Eyedropper loupe |
| **Drag FG color square onto canvas** | ColorDrop flood fill |

## Installing on Your Lenovo Idea Tab

1. Download **`FZ-Draw-v4.0.0.apk`** from the **Releases** tab (or [`dist/FZ-Draw-v4.0.0.apk`](dist/FZ-Draw-v4.0.0.apk)).
2. Tap the APK in your tablet's **Files** app and tap **Install** (enable *Install unknown apps* once if prompted).

## Keyboard Shortcuts

`X` swap colors · `D` black/white · `Q` Quick Mask · `F5` Brush panel · tool letters shown above (press again to cycle) · `Ctrl+Z` Undo · `Ctrl+Shift+Z` Redo · `Ctrl+A` Select All · `Ctrl+D` Deselect · `Ctrl+J` Duplicate to layer

## App Signing Key: Back It Up

Android only installs an update if it is signed with the **same key** as the version already installed. Lose the key and the only way forward is uninstalling, **which deletes the artwork saved inside the app**.

By default, builds use the debug key of the computer that made them:

- Windows: `%USERPROFILE%\.android\debug.keystore`
- Mac / Linux: `~/.android/debug.keystore`

Copy that file somewhere safe and private, such as a USB stick. Never commit it to GitHub: anyone holding it can sign an app your tablet would accept as an update.

To sign with a specific key file, create `keystore.properties` in the project folder (git ignores it). For a copied debug key:

```properties
storeFile=C:/path/to/debug.keystore
storePassword=android
keyAlias=androiddebugkey
keyPassword=android
```

Before switching to a *different* key, export every artwork as `.PSD` first, because the old app has to be uninstalled.
