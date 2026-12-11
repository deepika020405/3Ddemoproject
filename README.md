# 3Ddemoproject — Depth Parallax Live Wallpaper

An Android live wallpaper that turns a flat photo into a 3D scene. Each wallpaper ships
as an image plus a depth map, and an OpenGL ES shader shifts near and far pixels by
different amounts as you tilt the phone — so the scene appears to have real depth.

Comes with 15 wallpaper packs (cybercity, nature and water) and a built-in gallery and
live preview where every motion and effect value can be tuned with sliders.

## Features

- **Depth parallax** — per-pixel offset driven by a depth map (`white = near, black = far`),
  rendered in a single GLSL ES 1.00 fragment shader.
- **Sensor fusion** — gravity is the authority on where the phone points, and the
  gyroscope (when present) is layered on top for immediacy via a complementary filter.
  The rest pose slowly follows how you actually hold the phone, so the effect keeps its
  full range whether you are sitting up or lying down.
- **Auto-sway** — after ~2 s without input the wallpaper eases into a slow figure-of-eight
  so it never looks frozen.
- **Unlock zoom** — a short ease-out zoom each time the wallpaper becomes visible.
- **Atmospheric effects**, per pack: sheen, neon glow, fog, rain, surf, sparkle, falling
  leaves, fireflies and twinkling stars (each one off when its value is `0`).
- **Smart framing** — on phones whose aspect ratio differs from the image, `fit: "smart"`
  guarantees the declared subject rectangle stays on screen even at full tilt, zooming out
  and filling the gaps with a blurred, darkened mirror of the image. `fit: "cover"` always
  fills instead.
- **In-app gallery + live preview** — browse the packs, open one full-screen, tune it with
  sliders while the shader updates in real time, then apply it as the wallpaper.
- **Per-pack tuning that survives** — tuned values are stored as an override over the
  shipped config, and the running wallpaper picks up changes without being re-applied.
- **Battery-aware rendering** — frames are drawn only while the offset is actually moving,
  unless the pack has a self-animating effect enabled.

## Requirements

| | |
|---|---|
| Android | 7.0 Nougat (API 24) and up |
| Compiled / targeted against | API 37 |
| Hardware | OpenGL ES 2.0 required; accelerometer/gravity and gyroscope optional |
| Build | JDK 11+, Gradle 9.6 (via the wrapper), AGP 9.5.3, Kotlin 2.2.10 |

Without any motion sensor the wallpaper still runs — it falls back to auto-sway.

## Build and install

```bash
git clone https://github.com/<your-user>/3Ddemoproject.git
cd 3Ddemoproject

# debug APK -> app/build/outputs/apk/debug/
./gradlew assembleDebug

# build and install on a connected device
./gradlew installDebug
```

Or open the project folder in Android Studio and press Run.

### Setting it as the wallpaper

1. Launch the app and pick a wallpaper from the gallery.
2. Tap **Tune** to adjust motion and effects live (optional), then **Save tuning**.
3. Tap **Set as wallpaper** — this opens the system live-wallpaper preview.

The wallpaper runs best on a physical device; emulators often have no usable motion sensors.

## Project layout

```
app/src/main/
├── java/com/example/a3ddemoproject/
│   ├── MainActivity.kt              gallery ↔ preview navigation, applies the wallpaper
│   ├── ui/
│   │   ├── GalleryScreen.kt         Compose grid of pack thumbnails
│   │   ├── PreviewScreen.kt         full-screen live preview + tuning sliders
│   │   └── theme/                   Material 3 theme
│   └── wallpaper/
│       ├── DepthWallpaperService.kt the WallpaperService engine, sensor wiring
│       ├── DepthPreviewView.kt      the same renderer hosted in the app's preview
│       ├── DepthRenderer.kt         textures, uniforms, draw call
│       ├── GlRenderThread.kt        EGL setup and the render loop
│       ├── MotionController.kt      sensor fusion → smoothed uOffset
│       ├── ScreenAxes.kt            sensor axes → screen axes, per surface rotation
│       ├── WallpaperConfig.kt       config.json schema, defaults and derived uniforms
│       ├── WallpaperPacks.kt        reads assets/wallpapers/index.json
│       └── WallpaperStore.kt        selected pack + per-pack tuning overrides
└── assets/
    ├── shaders/parallax.frag        the depth parallax shader
    └── wallpapers/
        ├── index.json               the pack list
        └── <pack-id>/               image.webp, depth.png, thumb.webp, config.json
```

## Adding a wallpaper pack

Create `app/src/main/assets/wallpapers/<pack-id>/` containing:

| File | Purpose |
|---|---|
| `image.webp` | the wallpaper itself |
| `depth.png` | its depth map — white = near, black = far |
| `thumb.webp` | small gallery thumbnail (180×320) |
| `config.json` | motion and effect values |

Then add an entry to `assets/wallpapers/index.json` with the pack's `id`, `title`,
`width` and `height`.

### config.json

Every key is optional — missing keys fall back to the defaults in
`WallpaperConfig.kt`, and unknown keys are ignored, so old and new config files both
keep working.

```json
{
  "movement": 0.095,
  "zoom": 1.115,
  "smoothing": 0.1,
  "autoSway": true,
  "vertical": 0.2,
  "sensitivity": 1.5,
  "sheen": 0.5,
  "glow": 0,
  "fog": 0.4,
  "rain": 0,
  "surf": 0,
  "sparkle": 0,
  "leaves": 0.8,
  "fireflies": 0,
  "stars": 0,
  "unlockZoom": 0.1,
  "focusX": 0.5,
  "focusY": 0.5,
  "fit": "smart",
  "subject": [0.15, 0.22, 0.75, 0.64]
}
```

| Key | Meaning |
|---|---|
| `movement` | how far the nearest/farthest pixels shift at full tilt, in UV units |
| `zoom` | scale-up that keeps the shifted edges off-screen (`1` = none) |
| `smoothing` | fraction of the remaining distance covered per 60 fps frame |
| `autoSway` | gentle automatic motion when there has been no input |
| `vertical` | share of the movement used for up/down tilt (`0` = left/right only) |
| `sensitivity` | how little you tilt for the full effect |
| `sheen` … `stars` | effect strengths, `0` = off |
| `unlockZoom` | extra zoom the wallpaper settles from when it appears |
| `focusX` / `focusY` | image point the crop centres on, `0..1` from the top-left |
| `fit` | `"smart"` (never cut the subject off) or `"cover"` (always fill) |
| `subject` | `[x0, y0, x1, y1]`, `0..1` from the top-left — what smart fit keeps on screen |

`movement` and `zoom` interact: if the shift exceeds the margin the zoom leaves at each
edge, the image's last row of pixels stretches into view. `WallpaperConfig.edgeSafe` and
`minZoom` express that constraint, and the preview's sliders respect it.

## Notes

- `assets/shaders/parallax.frag` is written as GLSL ES 1.00 on purpose: it runs unchanged
  in both OpenGL ES 2.0/3.0 and WebGL, so a web preview and the Android wallpaper can
  share one shader. Keep them in sync when editing it.
- Shipped configs are read from each pack's `config.json` rather than hardcoded in Kotlin,
  which is what keeps the asset pipeline and the renderer from drifting apart.

## Tests

```bash
./gradlew test              # unit tests
./gradlew connectedAndroidTest   # instrumented tests (device/emulator required)
```

## License

No license has been chosen yet. Add a `LICENSE` file before sharing or reusing the code.
Wallpaper images and depth maps under `app/src/main/assets/wallpapers/` are assets of this
project — check their origin before redistributing.
