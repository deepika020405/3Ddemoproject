# Android handoff package

> **Read this first.** This file comes from the web repo as part of a zip package
> (commit `9a9e8e1` plus uncommitted changes, 2026-12-24). The web repo is the source of truth; you don't have it, so in this package:
>
> - Paths below are web repo paths. Here: `public/shaders/parallax.frag` → `assets/shaders/parallax.frag`,
>   `public/packs/…` → `assets/packs/…`, `lib/…` and `components/…` → `reference/lib/…`, `reference/components/…`.
> - **Compare with `reference/frames/<id>/`**, not the `/preview` links below (the web preview
>   isn't part of this package). They are the web preview's own renders of each pack with its
>   `config.json`, at **1080 × 2400** (a 20:9 phone), unlock zoom finished:
>   - `rest.webp`: no tilt, `uOffset = (0, 0)`.
>   - `left.webp` / `right.webp`: full tilt, `uOffset = (-1, vertical)` / `(1, vertical)`
>     (`vertical` from the pack's config.json).
>   - These three have the animated effects off (every effect the handoff marks as animating
>     all the time is 0; `uSheen`, `uLight`, `uFlare` and `uDof` stay on), so they don't depend on time. Render the same on Android and they should
>     match closely: same crop, orientation, colours, and the same near/far shift at the edges.
>     Frost stays on (nothing wiped), and the clock shows 10:10:00: set the same time to compare.
>   - `effects.webp`: no tilt, effects on, to show the intended look. These animate, so compare
>     the look, not the pixels.
> - Section 2's sync options (submodule, download) don't apply: a newer zip replaces this
>   package's files as a whole. Report mismatches to the web side instead of changing the shader.

---

# Android handoff: depth live wallpaper

This file is for the Android developer and their coding assistant. Put it in the Android repo as
`CLAUDE.md` (or link it from there). It describes everything the app has to match. The web repo
is the source of truth: when this file and the web code disagree, the web code wins.

**Goal:** the live wallpaper looks and moves exactly like the web preview (`/preview`) for the
same pack, `config.json` and screen shape.

---

## Start here (24 December 2026): winter pack, touch, clock

**Needs a new APK, wanted before 31 December.** Five new wallpapers (`winter-*`) use effects that aren't in
the released app. Work in this order; each step can ship on its own.

1. **Shader, packs and uniforms (do this first).** Replace `parallax.frag` and the packs, then set the new
   uniforms (section 4, "Winter uniforms"). This alone brings the snow, the frost and the fireworks that go off by
   themselves. Two easy mistakes: `uSnowFront` must be **1.0** when the key is missing (0 puts all the snow behind everything), and
   `uWipe` must be bound to an all-zero texture (a wrong one can hide the frost).
2. **Clock:** `uClockArea` and `uClockHands` for `winter-clocktower`, and the midnight show.
3. **Touch:** a finger wipes the frost off, a tap sets off a firework, holding makes it bigger.

Steps 2 and 3: "Touch, clock and snow" in section 7. The checks are in section 9, "Winter pack".

| Pack | Uses | On the live website |
|---|---|---|
| `winter-window` | frost, snow (outside the window only), touch | yes |
| `winter-santa` | snow. Santa hides behind the chimney and shows only at a tilt: `autoSway` is off on purpose | yes |
| `winter-couple` | fireworks, snow, touch | yes |
| `winter-skyline` | fireworks behind the towers, snow, touch | yes |
| `winter-clocktower` | clock, fireworks for 5 minutes after midnight, snow | **no: waits for the APK with step 2** |

Released apps ignore the new keys: they get the four live packs through the sync, without snow, frost or
fireworks. In them `winter-clocktower` would have an empty clock face. **Tell the web side when the APK with
step 2 is out**, so it can publish that pack.

## New (22 December 2026): content sync and app updates

The website now has three public endpoints: the app can get new wallpapers without a new APK, and tell
users when there is a new APK. What to build: **section 11**. Rendering and the shader don't change.

## Update of 18 December 2026: what to pick up

Take the whole update at once: make a fresh export (**Getting the files** in section 2: you can run
it yourself with `--no-frames`) and replace the shader, the packs and this file.

1. **New shader.** Copy `parallax.frag` again, byte for byte (rule 1). New in it:
   - **Background layer:** `uBg` (a fourth texture) and `uHasBg`. See **Textures** in section 4.
   - **New effects:** `uWind` + `uWindArea` (hair, cloth and leaves sway in a box, with gusts) and
     `uPetals` (cherry blossom petals at three depths). Uniforms in section 4, keys in section 3.
   - **Fixes that need nothing on the Kotlin side:** star twinkle and flicker leave the moon and sun
     alone (they used to show blocks on the moon's rim); star twinkle only touches point-like
     lights (it used to cut neon strips into blocks); the flicker's neon glitch dims soft patches
     instead of square blocks, and only gently: small patches, a short shallow dip, and only lights
     that glow against a darker area (it used to dim lit flowers and walls next to lamps, which read as
     the picture dimming and parts vanishing); warm lamps waver slower and softer; the tilt light no longer draws a thin
     bright ring around every object; past the image edge (smart fit) the image is read mirrored,
     so there are no streaks before the blurred fill. Keep `GL_CLAMP_TO_EDGE`: the shader mirrors
     by itself.
2. **New pack files.** All 25 packs now have `bg.webp` (`index.json` has `"bg": true` for each).
   No pack has `loop.mp4` yet (no `"loop": true`), but build the video path (**Video loop** in
   section 4) now, so a loop plays as soon as a pack gets one. How loops are made: `VIDEO_LOOPS.md`.
3. **New config keys:** `wind`, `windArea`, `petals` (section 3). A missing key is the default.
4. **New config values in every pack:**
   - Effects are raised to the strongest level that still looks right for each scene, and some
     are new (stars in night skies, more fireflies, falling leaves and petals at full).
   - `movement` goes up to **0.12** (it is capped there: at 0.16 the painted gaps looked smeared
     at full tilt). Packs whose near objects are thin (railings, lanterns, hair, balconies) sit at
     0.08 to 0.09. **These values still assume the background layer:** most of them are above the
     safe movement without it, so without `uBg` they show streaks next to near objects at full
     tilt. Ship `uBg` together with these configs, not after.
   - The values per pack: `WALLPAPER_PARAMS.md` (sections 2 and 3), or each `config.json`.
5. **Cost:** 4 textures and about 45 uniforms now; `wind` and `petals` animate (section 8).
6. **Checks:** in section 9, the full-tilt check compares with and without the background layer
   (`/preview?pack=<id>&tilt=right` and the same with `&bg=0`).

The live website's database already has these configs and every `bg.webp` (uploaded 18 December
2026). To download packs at runtime, use `/api/packs` (section 11), not the site's `/packs/` files.

---

## 1. Rules

1. **Never edit `parallax.frag`.** Use it byte for byte. If something looks wrong, the bug is in
   the Kotlin side (uniforms, textures, motion). If the shader really needs a change, it's made in
   the web repo first and copied over.
2. **Port the maths, don't redesign it.** Constants, formulas and their order are below. Use the
   same values even where a different one seems nicer. Tuning happens in `config.json`.
3. **Missing config keys fall back to the defaults** (section 3). Older packs don't have every key.
4. **When something doesn't match the web preview, report it** (what, which pack, which device)
   instead of working around it on one side only.

## 2. Files to take from the web repo

| Web repo path | Android use |
|---|---|
| `public/shaders/parallax.frag` | Fragment shader, as-is (e.g. `assets/shaders/parallax.frag`) |
| `public/packs/<id>/image.webp` | Wallpaper image |
| `public/packs/<id>/depth.png` | Depth map, same size as the image. White = near, black = far |
| `public/packs/<id>/config.json` | Settings for that wallpaper |
| `public/packs/<id>/bg.webp` | Optional background layer (only where `index.json` has `"bg": true`): the image with the edges of near objects painted over by what's behind them. Smaller than the image (720 px wide) |
| `public/packs/<id>/loop.mp4` | Optional video loop (only where `index.json` has `"loop": true`): the same picture with things moving, played in place of the image (see **Video loop** in section 4) |
| `public/packs/index.json` | List of packs: `id`, `title`, `width`, `height`, and `bg: true` / `loop: true` when the pack has `bg.webp` / `loop.mp4` |
| `lib/motion.ts` | Reference for the motion port (section 5) |
| `lib/interact.ts` | Port to Kotlin: wiping frost, tap fireworks, clock hands, the midnight show (section 7) |
| `lib/crop.ts` | Reference for the framing maths (section 6) |
| `components/DepthViewer.tsx` | Reference for how the web sets uniforms and textures |

`thumb.webp` isn't exported here. `/api/packs` (section 11) gives its URL, for the wallpaper picker.

**Getting the files.** `npm run android:export` in the web repo writes all of the above into
`android-dev/` (`assets/` ready for `app/src/main/assets/`, plus `reference/`). Two ways:

- **Yourself, without reference frames** (needs only Node.js and git, no keys):
  ```bash
  git clone <web repo> && cd <web repo>
  npm install
  npm run android:export -- --no-frames
  ```
  Use the latest commit: the export copies what's committed there (shader, packs with `bg.webp`,
  configs). Don't run `npm run bg` or `npm run depth`: their output is already in the repo.
  Without frames, compare with `/preview` by eye (section 6).
- **With reference frames** (`reference/frames/<id>/rest.webp`, `left.webp`, `right.webp`,
  `effects.webp`): ask the web side for the full export as a zip. The frames need a production
  build of the website, which connects to its database while building; that needs the web
  side's `.env` (database and ImageKit keys), which isn't in the repo and isn't shared.

Run it again (or ask again) after every web update to the shader, packs or this file.

**Keep them in sync automatically.** Copying by hand makes the two apps drift apart. Either:
- add the web repo as a git submodule and have a Gradle task copy the shader and packs into
  `assets/` before each build, or
- download packs at runtime from the website's `/api/packs` (section 11). The shader still has to be
  copied into the APK.

Load from `assets/` or files, **not** `res/drawable`: drawables are rescaled for screen density.

## 3. config.json

```json
{
  "movement": 0.07, "zoom": 1.09, "smoothing": 0.1, "spring": 0, "autoSway": true,
  "vertical": 0.2, "sensitivity": 1.5, "focusDepth": 0.5, "dof": 0,
  "sheen": 0.5, "glow": 0.4, "fog": 0.4,
  "rain": 0, "surf": 0, "sparkle": 0, "leaves": 0, "fireflies": 0, "stars": 0,
  "light": 0, "ripple": 0, "dust": 0, "drift": 0,
  "spin": 0, "spinArea": [0.2, 0.3, 0.8, 0.45], "spinAngle": 0,
  "fall": 0, "fallArea": [0.4, 0.4, 0.6, 0.7],
  "flicker": 0, "traffic": 0, "flare": 0, "flareAt": [0.5, 0.2],
  "glass": 0, "glassArea": [0, 0, 1, 1],
  "wind": 0, "windArea": [0.3, 0.3, 0.7, 0.7], "petals": 0,
  "snow": 0, "snowFront": 1, "frost": 0, "frostArea": [0, 0, 1, 1],
  "fireworks": 0, "midnight": 0, "clock": 0, "clockArea": [0.35, 0.45, 0.65, 0.6],
  "unlockZoom": 0.1,
  "focusX": 0.5, "focusY": 0.5,
  "fit": "smart", "subject": [0, 0, 1, 1]
}
```

These are the defaults. Merge the file over them.

| Key | Meaning |
|---|---|
| `movement` | Parallax shift at full tilt, in image UV units. Goes to `uMovement` |
| `zoom` | Scale-up so shifted edges stay off-screen. Goes to `uZoom` |
| `smoothing` | Easing per 60 fps frame, 0–1 (section 5) |
| `spring` | 0 = plain easing. Above 0: a damped spring instead, with overshoot (section 5) |
| `autoSway` | Slow automatic motion after 2 s without input |
| `vertical` | Share of the motion used for up/down tilt. Multiplies the y offset before the shader |
| `sensitivity` | Full effect at `8 / sensitivity` degrees of rotation (section 5) |
| `focusDepth` | The depth that stays still (0 = far, 1 = near, default 0.5). Goes to `uFocusDepth` |
| `dof` | Depth of field strength 0–1, 0 = off. Goes to `uDof` |
| `sheen`, `glow`, `fog`, `rain`, `surf`, `sparkle`, `leaves`, `fireflies`, `stars` | Effect strengths 0–1, straight to `uSheen` … `uStars` (`leaves` → `uLeaves`, `fireflies` → `uFireflies`, `stars` → `uStars`). 0 = off. A missing key is 0 |
| `light`, `ripple`, `dust`, `drift`, `spin`, `fall`, `flicker`, `traffic`, `flare`, `glass`, `wind`, `petals` | More effect strengths 0–1, straight to `uLight`, `uRipple`, `uDust`, `uDrift`, `uSpin`, `uFall`, `uFlicker`, `uTraffic`, `uFlare`, `uGlass`, `uWind`, `uPetals`. 0 = off. A missing key is 0. What each does: the shader header |
| `snow`, `snowFront`, `frost`, `fireworks`, `midnight`, `clock` | See "Touch, clock and snow" in section 7. `snow` → `uSnow`, `snowFront` → `uSnowFront` (default 1), `frost` → `uFrost`, `clock` → `uClock` |
| `frostArea`, `clockArea` | `frostArea` → `uFrostArea` like `glassArea`. `clockArea` → `uClockArea` (centre and radii) like `spinArea` |
| `spinArea` | `[x0, y0, x1, y1]`: the disk `spin` turns, before `spinAngle`. Goes to `uSpinArea = ((x0 + x1) / 2, 1 − (y0 + y1) / 2, (x1 − x0) / 2, (y1 − y0) / 2)` (centre and radii) |
| `spinAngle` | Degrees, −90..90, + = clockwise on screen. Goes to `uSpinAngle = −spinAngle · π / 180` |
| `fallArea`, `glassArea`, `windArea` | `[x0, y0, x1, y1]`: where `fall` / `glass` / `wind` happen. Go to `uFallArea` / `uGlassArea` / `uWindArea = (x0, 1 − y1, x1, 1 − y0)` |
| `flareAt` | `[x, y]`: the sun or moon the flare comes from. Goes to `uFlareAt = (x, 1 − y)` |
| `unlockZoom` | Extra zoom at appearance, eases out over 0.9 s. Goes to `uUnlock` (the shader also gives it depth) |
| `focusX`, `focusY` | Framing: image point (0–1, 0 = left / top) the crop centres on. Goes to `uFocus` (section 6) |
| `fit` | `"smart"`: never cut the subject off (section 6). `"cover"`: always fill the screen. Goes to `uFit` (1 / 0) |
| `subject` | `[x0, y0, x1, y1]`, 0–1 from the top-left: what smart fit keeps on screen. Goes to `uSubject` |

## 4. Rendering

**Vertex shader:** a full-screen quad, two triangles, `aPosition` in −1..1:

```glsl
attribute vec2 aPosition;
varying vec2 vUv;
void main() { vUv = aPosition * 0.5 + 0.5; gl_Position = vec4(aPosition, 0.0, 1.0); }
```

`vUv` = (0,0) at the bottom-left of the screen. Don't flip it here (see Textures).

**Textures**
- Decode with `BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888; inScaled = false }`.
  Do this for `depth.png` too, so a grey PNG isn't decoded as `ALPHA_8`.
- **Flip each bitmap vertically before upload** (`Matrix().apply { preScale(1f, -1f) }`), so texture
  v = 0 is the bottom of the image. The web does the same. Don't flip `vUv` in the vertex shader
  instead: then `uFocus` and the light sweep would be mirrored.
- Upload with `GLUtils.texImage2D`, then `recycle()` the bitmaps.
- `GL_CLAMP_TO_EDGE` on S and T. `GL_LINEAR` mag filter.
- The images are **not power-of-two** (e.g. 941×1672). On **OpenGL ES 2.0**: min filter
  `GL_LINEAR`, no mipmaps, no `GL_REPEAT`, or the texture is incomplete and draws black.
  On **ES 3.0** the image may use `GL_LINEAR_MIPMAP_LINEAR` with `glGenerateMipmap` (the web does).
  The depth map always uses `GL_LINEAR`, no mipmaps.
  **Packs with `dof` > 0 need the image mipmaps** (ES 3.0) to match the web: the blur reads the
  image 9 times with a mip bias that blends the reads into one soft disc. Without mipmaps it still
  works, but bright points (stars, lights) show as small clusters of dots instead of soft discs.
- No sRGB conversion: upload the bytes as they are.
- **Third texture, `uBlur`** (for the smart-fit fill): from the flipped image bitmap, halve it with
  `Bitmap.createScaledBitmap(b, max(1, w / 2), max(1, h / 2), true)` again and again until it's at most
  32 px wide. Upload with `GL_LINEAR`, `GL_CLAMP_TO_EDGE`, no mipmaps. The web does exactly this.
- **Fourth texture, `uBg`** (the background layer): `bg.webp` when the pack has one, flipped and
  uploaded like the image (same filters: mipmaps on ES 3.0 where the image has them). It's
  smaller than the image; that's fine, the shader samples it in UV. **A pack without `bg.webp`:**
  bind the image texture to this unit too and set `uHasBg = 0.0` (an unbound sampler is an
  error on some drivers). Without it, tilting fills the gaps next to near objects by stretching
  pixels (streaks at full tilt), which is why packs with `bg.webp` can have more `movement`.

**Video loop (`loop.mp4`, optional)**

When `index.json` has `"loop": true` for a pack, play `loop.mp4` in place of the image. It's an
H.264 MP4 of the same picture (same framing, still camera, ~5 s, loops seamlessly, no audio). The
depth map, `uBlur` and `bg.webp` stay the still's: only `uImage` changes.

- Play it muted and looping (`MediaPlayer` with `isLooping = true` and `setVolume(0f, 0f)`, or
  ExoPlayer with `REPEAT_MODE_ONE`) into a `SurfaceTexture` on a `GL_TEXTURE_EXTERNAL_OES` texture.
- **Don't change the shader** (`uImage` is a `sampler2D`): on each new frame (`onFrameAvailable`,
  then `updateTexImage()` on the GL thread), draw it into a normal 2D texture of the video's size
  through a framebuffer, with this copy shader, and bind that texture as `uImage`:
  ```glsl
  #extension GL_OES_EGL_image_external : require
  precision mediump float;
  uniform samplerExternalOES uVideo;
  uniform mat4 uTexMatrix;   // SurfaceTexture.getTransformMatrix()
  varying vec2 vUv;
  void main() { gl_FragColor = texture2D(uVideo, (uTexMatrix * vec4(vUv, 0.0, 1.0)).xy); }
  ```
  The 2D texture must come out the same way up as the flipped image bitmap (v = 0 = bottom): the
  first frame should line up exactly with `image.webp`. `GL_LINEAR`, `GL_CLAMP_TO_EDGE`, no mipmaps.
- Show the still (`image.webp`) until the first frame arrives, and keep it if the video can't play.
- Pause the player when the wallpaper is hidden, resume when it's shown, release it with the engine.
- A loop decodes video all the time: render at 30 fps while it plays, and give users a setting
  to turn loops off (battery saver: then use the still).

**Uniforms, every frame**

| Uniform | Value |
|---|---|
| `uImage`, `uDepth`, `uBlur`, `uBg` | texture units 0, 1, 2 and 3 |
| `uHasBg` | `1.0` when the pack has `bg.webp` (`index.json` `"bg": true`), else `0.0` |
| `uOffset` | smoothed offset from section 5 (`vertical` already applied) |
| `uMovement` | `movement` |
| `uFocusDepth` | `focusDepth` (default 0.5). **Must be set**: an unset uniform is 0, which keeps the far sky still and moves near objects twice as far |
| `uDof` | `dof` |
| `uZoom` | `zoom` |
| `uUnlock` | `1 + unlockZoom * (1 - t)^3`, `t = clamp(msSinceShown / 900, 0, 1)` |
| `uCover` | see below, from the surface size and the image size |
| `uFocus` | `(focusX, 1 - focusY)` |
| `uFit` | `1.0` if `fit == "smart"`, else `0.0` |
| `uSubject` | `(x0, 1 - y1, x1, 1 - y0)` from `subject` |
| `uTime` | `(SystemClock.elapsedRealtime() / 1000.0) % 1000.0` |
| `uSheen`, `uGlow`, `uFog`, `uRain`, `uSurf`, `uSparkle`, `uLeaves`, `uFireflies`, `uStars` | the config values. Set them all every frame: an unset uniform is 0, which hides the effect without an error |
| `uLight`, `uRipple`, `uDust`, `uDrift`, `uSpin`, `uFall`, `uFlicker`, `uTraffic`, `uFlare`, `uGlass`, `uWind`, `uPetals` | the config values, the same way |
| `uSpinArea`, `uSpinAngle`, `uFallArea`, `uFlareAt`, `uGlassArea`, `uWindArea` | from `spinArea`, `spinAngle`, `fallArea`, `flareAt`, `glassArea`, `windArea` (section 3). Only read when their effect is above 0 |
| `uStress` | always `0.0` (a preview-only debug view) |

**Winter uniforms** (24 December 2026):

| Uniform | Type | Value |
|---|---|---|
| `uSnow`, `uFrost`, `uClock` | float | `snow`, `frost`, `clock` |
| `uSnowFront` | float | `snowFront`, default **1.0** |
| `uFrostArea` | vec4 | `frostArea` as `(x0, 1 − y1, x1, 1 − y0)` |
| `uWipe` | sampler2D | the wiped part of the frost, 64 × 128. All zeros until there's touch code. Give it its own texture unit |
| `uFireworks` | float | `fireworks`; with the clock step `fireworksNow(config, localTime)`, which adds `midnight` |
| `uBursts` | vec4[4] | touch fireworks. All zeros until there's touch code. Location: `glGetUniformLocation(program, "uBursts")` |
| `uClockArea` | vec4 | `clockArea` as centre and radii: `((x0 + x1) / 2, 1 − (y0 + y1) / 2, (x1 − x0) / 2, (y1 − y0) / 2)` |
| `uClockHands` | vec3 | hour, minute and second hand in turns (0–1, clockwise from 12) |

```kotlin
val screenAspect = surfaceWidth.toFloat() / surfaceHeight
val imageAspect = imageWidth.toFloat() / imageHeight
val cover = if (screenAspect > imageAspect) floatArrayOf(1f, imageAspect / screenAspect)
            else floatArrayOf(screenAspect / imageAspect, 1f)
```

Recompute `uCover` and call `glViewport` in `onSurfaceChanged`.

## 5. Motion (port of `lib/motion.ts`)

Constants:

| Name | Value |
|---|---|
| `TILT_RANGE_DEG` | 8 (degrees of rotation for full offset at sensitivity 1) |
| `SWAY_X`, `SWAY_Y` | 0.85, 0.35 |
| `RECENTER_SECONDS` | 5 |
| `GYRO_DEADZONE_DEG_S` | 1 |
| `GYRO_ACTIVE_DEG_S` | 4 |
| `IDLE_MS` | 2000 |
| `SWAY_FADE_MS` | 1500 |
| `UNLOCK_ZOOM_MS` | 900 |

State: `rot = (0,0)` degrees, `input = (0,0)`, `offset = (0,0)`, `lastActive = (0,0)`,
`lastInputAt = -infinity` (ms), `time = 0` (s).

**Gyroscope** (`Sensor.TYPE_GYROSCOPE`, rad/s, convert to deg/s; `SENSOR_DELAY_GAME`). On each event,
with `dt` = seconds since the previous event, capped at 0.1:

```
dz(v) = if |v| < 1 then 0 else v
rateX = sensor x (deg/s)   // up/down tilt   (web: beta)
rateY = sensor y (deg/s)   // left/right tilt (web: gamma)
range = 8 / clamp(sensitivity, 0.5, 3)
rot.x = clamp(rot.x + dz(rateY) * dt, -range, range)
rot.y = clamp(rot.y + dz(rateX) * dt, -range, range)
if hypot(rateX, rateY) > 4: lastInputAt = now
```

**Every frame** (`dt` = seconds since the last frame, capped at 0.1; `now` in ms):

```
time += dt

// Re-centre: the wallpaper drifts back when the phone is held still.
decay = exp(-dt / 5)
rot *= decay
input = rot / range

target = input
if autoSway:
    w = clamp((now - lastInputAt - 2000) / 1500, 0, 1)
    sway = (sin(time * 0.55) * 0.85, sin(time * 0.37 + 1.3) * 0.35)
    target = input * (1 - w) + sway * w

target.y *= clamp(vertical, 0, 1)

if spring > 0:                      // spring mode, see below
    stepSpring(target, dt)
else:
    s = clamp(smoothing, 0.001, 1)
    a = 1 - (1 - s)^(dt * 60)          // frame-rate independent
    offset += (target - offset) * a     // -> uOffset
    springPos = offset; springVel = (0, 0)   // so switching to spring mode starts at rest
```

**Spring mode** (`spring` > 0): a damped spring towards `target`, integrated in fixed steps so it
behaves the same at any frame rate. State: `springPos = (0,0)`, `springVel = (0,0)`.

```
stepSpring(target, dt):
    s     = clamp(smoothing, 0.001, 0.999)
    tau   = -1 / (60 * ln(1 - s))          // the plain easing's time constant
    omega = min(2 / tau, 200)              // rad/s
    zeta  = 1 - 0.8 * clamp(spring, 0, 1)  // damping ratio: 0.5 -> 0.6, ~9% overshoot
    left = dt
    while left > 1e-6:
        h = min(1 / 240, left);  left -= h
        springVel += (omega^2 * (target - springPos) - 2 * zeta * omega * springVel) * h
        springPos += springVel * h
    offset = (softLimit(springPos.x), softLimit(springPos.y))   // -> uOffset

softLimit(v):                              // overshoot never passes full tilt
    a = |v|
    if a <= 0.85: return v
    return sign(v) * (0.85 + 0.15 * tanh((a - 0.85) / 0.15))
```

**No gyroscope** (fallback): use absolute tilt angles (`TYPE_ROTATION_VECTOR`, or accelerometer +
magnetometer) as `beta` (front/back) and `gamma` (left/right), in degrees:

```
first reading: rest = (beta, gamma)
every frame:   k = 1 - exp(-dt / 5)
               rest += ((beta, gamma) - rest) * k
               x = clamp((gamma - rest.gamma) / range, -1, 1)
               y = clamp((beta  - rest.beta)  / range, -1, 1)
               input = (x, y)
               if distance((x, y), lastActive) > 0.03: lastActive = (x, y); lastInputAt = now
```

…then continue from `target = input` as above.

**Sign:** +x = viewer moved right. Far pixels move with the viewer, near pixels against. If it feels
backwards on a device, report it so the web is fixed the same way. Don't flip only on Android.

**Orientation:** the axes assume portrait. If the launcher rotates to landscape, swap the gyro axes
by `Display.getRotation()`.

## 6. Framing (why the sides get cut)

Most phones are about 20:9 (e.g. 1080×2400), but the images are 9:16. To fill the screen without
stretching, the image is scaled to cover it, so the sides are cut off. With `zoom 1.09`, a
20:9 phone shows about **73% of the image's width and 92% of its height**. A foldable's inner
screen shows only about **60% of the height**. This is expected, not a bug.

`focusX` / `focusY` slide the visible window towards the subject. The shader keeps it far enough
from the edges that the tilt never runs off the image, so a focus near the edge stops early.

**Smart fit** (`fit: "smart"`, the default) guarantees that the `subject` box is never cut off, on any
screen, even at full tilt. If it doesn't fit, the view zooms out just enough and the screen past the
image edges shows a blurred, darkened mirror of the image (from `uBlur`). If it fits, the result is
identical to cover. All of this happens in the shader: pass `uFit`, `uSubject` and `uBlur`, nothing else.

To compare a screen shape directly, open `/preview?pack=<id>&screen=<9x16|9x19.5|9x20|9x21|fold|tablet>`
(add `&safe=1` for the safe zone, `&lock=1` for the lock screen overlay, `&tilt=left` or `&tilt=right`
to hold full tilt, `&stress=1` to tint stretched pixels red).

To check a device: open `/preview` on a desktop, pick the same shape under **Framing → Screen**,
and compare. The crop map shows exactly what's visible. `lib/crop.ts` has the same maths on the
CPU if you need it (e.g. for a picker thumbnail that shows the real crop).

## 7. Live wallpaper service

- A `WallpaperService` whose `Engine` runs an EGL context (ES 2.0, or 3.0 if available) on the
  engine's `SurfaceHolder`. `GLSurfaceView` doesn't attach to a wallpaper surface by itself: use
  the usual subclass whose `getHolder()` returns the engine's holder, or manage EGL yourself.
- **`onVisibilityChanged(true)`:** register the sensor, start rendering, set `shownAt = now` (plays
  the unlock zoom). Also reset `lastFrameTime`, so the first `dt` isn't huge.
- **`onVisibilityChanged(false)`:** unregister the sensor and stop rendering. This saves the most battery.
- **`onOffsetsChanged`:** ignore it. Home-screen page scrolling must not move the wallpaper.
- **`onSurfaceChanged`:** viewport + `uCover`.
- Loading a new pack: read `config.json`, merge over the defaults, upload both textures, set `shownAt = now`.
- The system wallpaper picker's preview (`isPreview()`) should behave the same.

### Touch, clock and snow

Port `lib/interact.ts` (no web dependencies, tested in `tests/interact.test.ts`). Snow needs only its two uniforms.

- **Touches:** call `setTouchEventsEnabled(true)` in the engine when `frost` or `fireworks` is above 0, and handle
  `onTouchEvent` on the render thread. Many launchers keep long presses and page swipes for themselves and send
  `ACTION_CANCEL`: call `cancel()` then. The lock screen usually sends no touches at all.
- **Where a touch lands:** `touchToImage(x / width, y / height, depth, uOffset, …)`, with `FROST_DEPTH` for frost and
  `FIREWORK_DEPTH` for fireworks. It needs `cropWindow` from `lib/crop.ts`.
- **Frost:** `ACTION_DOWN` / `ACTION_MOVE` → `wipeTo`, `ACTION_UP` → `endWipe`. When `update()` returns true, upload
  `wipe` to `uWipe`: a fifth texture, 64 × 128, `GL_LUMINANCE` / `GL_UNSIGNED_BYTE`, `GL_LINEAR`, `GL_CLAMP_TO_EDGE`,
  row 0 = bottom of the image (don't flip it). Always bind it, all zeros at first.
- **Fireworks:** down → `startCharge`, move → `moveCharge`, up → `releaseCharge`. Every frame set `uBursts[4]` with
  `glUniform4fv`: `(x, y, age, size)`. `uFireworks = fireworksNow(config, localTime)`.
- **Clock:** `uClockHands = clockHands(localTime)`, every frame. A wallpaper with only a clock can draw once a second.
  Use the phone's local time, and read the time zone again when it changes (`ACTION_TIMEZONE_CHANGED`).
- **Every frame**, call `update(dt, now)` once, also when nothing is touched: it freezes the frost over again and
  ages the fireworks. When the pack changes, start with a new `TouchEffects`, so no wiped patch carries over.

## 8. Performance and battery

- **Frame rate:** 30 fps is enough. Render continuously while any of `glow`, `fog`, `rain`, `surf`,
  `sparkle`, `leaves`, `fireflies`, `stars`, `ripple`, `dust`, `drift`, `spin`, `fall`, `flicker`,
  `traffic`, `glass`, `wind`, `petals`, `snow`, `fireworks` or `clock` is above 0 (or wiped frost or a touch's firework is still changing), or while `autoSway` is on (it never stops moving). `light`, `flare`,
  `sheen` and `dof` don't animate. Otherwise, stop
  drawing once `|target − offset|` is below ~0.0005 and redraw when the sensor moves it again.
- **Uniform count:** the shader has about 55 uniforms (~90 floats) and 5 textures (ES 2.0 guarantees 8). Every current phone allows far
  more, but a GPU at the bare ES 2.0 minimum (16 vec4s) could fail to link it: check the link log.
- **Video loops** cost more battery than any shader effect (a hardware video decoder runs the whole
  time): see **Video loop** in section 4.
- **Slow phones:** the shader does a ray-march per pixel: 12 steps, 5 more to pin down the edge and 2 for the gap fill (up to 20 depth reads). The
  newer effects add a few reads each, only when on: `light` 4 depth reads, `stars` 4 image reads, `ripple` / `spin` /
  `fall` / `drift` / `glass` / `wind` one extra image read (two for `spin` and `fall`, which cross-fade
  two reads, doubled again with `dof`); the background layer (`uHasBg`) one `bg.webp` read.
  If a low-end phone drops frames,
  first render at a lower resolution with `holder.setFixedSize(w * 3 / 4, h * 3 / 4)` (the system
  scales it up). Lowering `STEPS` to 8 in the shader also works, but agree it with the web side
  first (rule 1).
- Use `highp` where available. The shader already picks it. With `mediump`, the image can look
  slightly stair-stepped on some GPUs.

## 9. Done when

On at least three phones (a budget one, a flagship, and a 20:9 or taller one):

- [ ] Every pack looks the same as `/preview` with the same screen shape. Check orientation, colours
      and that near objects hide what's behind them.
- [ ] *Show depth map* on the web and a debug toggle on Android (`uImage = depth`) show the same picture.
- [ ] Tilting left/right moves near and far layers the way the web does with the mouse.
- [ ] Full effect at about 5° of tilt (sensitivity 1.5), not 8°.
- [ ] At full tilt, edges of near objects look like `/preview?pack=<id>&tilt=right` (no extra smears).
      Packs with `bg.webp` show background next to them, not streaks (compare `&bg=0` on the web).
- [ ] Holding still: the wallpaper drifts back to centre within a few seconds, then auto-sway starts.
- [ ] Unlock: the zoom-out plays on every unlock.
- [ ] Home-screen page swipes don't move the wallpaper.
- [ ] No black textures on an ES 2.0 device.
- [ ] Smart fit: `/preview?pack=cybercity-hovercar&screen=9x21` (a pack that zooms out) shows the
      whole car with soft blurred bands, and so does a 21:9 phone.
- [ ] Smooth at 30 fps on the budget phone, and no rendering while the wallpaper is hidden.

Winter pack (compare with `reference/frames/winter-*`):

- [ ] `winter-window`: frost on the glass, not on the frame, the lantern or the pine branch. No snow inside the room.
- [ ] `winter-santa`: no Santa at rest. He looks out at the right of the chimney at one full tilt, not the other.
- [ ] `winter-couple`, `winter-skyline`: fireworks go off by themselves, behind the couple, the mountains and the towers.
- [ ] `winter-clocktower`: the hands match the phone's clock and stay on the face at full tilt. Set the phone to
      23:59: fireworks start at 00:00 and stop at 00:05.
- [ ] Touch: a finger wipes the frost exactly where it is, also while tilted, and it's back after about 9 s. A tap
      sets off a firework right there, holding 1.5 s a much bigger one.
- [ ] A page swipe or a long press on the launcher leaves no spark hanging in the sky (`ACTION_CANCEL`).
- [ ] The other packs look the same as before (their new keys are all off).

## 10. Not done yet (web side)

- **Reference frames for every screen shape:** `npm run android:export` writes the web preview's
  own renders of each pack (`reference/frames/<id>/rest.webp`, `left.webp`, `right.webp`,
  `effects.webp`), at 1080 × 2400 only. Other screen shapes: compare by eye with `/preview`.
- **Video loops:** the app and the website can play them, but no pack has one yet (they're made
  with an AI video tool outside this repo: `VIDEO_LOOPS.md`).
- **`version` key in `config.json`:** not added yet. Treat unknown keys as "ignore", missing keys as "default".

## 11. Content sync and app updates (website API)

New wallpapers and new APKs reach installed apps through three public endpoints on the website. No
key or login: **the app needs only the website's address**, `https://auradepth.me`.
Don't put Supabase or ImageKit keys in the APK; the database refuses the public key anyway.

| Endpoint | For |
|---|---|
| `GET /api/sync-state` | Did anything change? Ask this first |
| `GET /api/packs` | All published wallpapers: new, changed and removed ones, without a new APK |
| `GET /api/app-update` | The latest APK: update dialog and notification |

A shader or Kotlin change still needs a new APK. Wallpapers, titles, categories and config don't.
The class names below are suggestions; fit them to the app.

### `GET /api/sync-state`

```json
{
  "packsVersion": "bedbe785eb088ec6",
  "appVersionCode": 6,
  "notBefore": "2026-12-23T10:35:00.000Z"
}
```

- Send the saved `ETag` as `If-None-Match`. `304` (no body) means nothing changed: stop there.
- `packsVersion` differs from the last synced one: fetch `/api/packs` (its `version` is the same
  string). It is an opaque string, not a date: compare it only for equality.
- `appVersionCode` is higher than `BuildConfig.VERSION_CODE`: fetch `/api/app-update`. It and
  `notBefore` are `null` while no release is published.

All three endpoints answer `500` when the database is unreachable: keep what's on the phone.

### `GET /api/packs`

```json
{
  "version": "bedbe785eb088ec6",
  "packs": [
    {
      "id": "cybercity-overlook",
      "title": "Cybercity Overlook",
      "category": "cybercity",
      "width": 941,
      "height": 1671,
      "config": { "movement": 0.12, "zoom": 1.147, "...": "every key of section 3" },
      "updatedAt": "2026-12-18T06:41:51.972Z",
      "files": {
        "image": "https://ik.imagekit.io/.../image_x.webp?tr=orig-true",
        "depth": "https://ik.imagekit.io/.../depth_x.png?tr=orig-true",
        "thumb": "https://ik.imagekit.io/.../thumb_x.webp?tr=orig-true",
        "bg": "https://ik.imagekit.io/.../bg_x.webp?tr=orig-true",
        "loop": null
      }
    }
  ]
}
```

- `packs` is in display order. `category` is a lowercase id and new ones can appear: build the
  category list from the data.
- `config` is the pack's `config.json`, inline. Merge it over the defaults and ignore unknown keys.
- `bg` and `loop` can be `null`. They replace the `bg` / `loop` flags of `index.json`: no `bg` means
  `uHasBg = 0`. Wallpapers added in the admin dashboard start without a `bg`.
- `version` changes when a pack is added, edited, reordered, hidden or deleted.
- **Use the file URLs exactly as given.** Without `?tr=orig-true` ImageKit re-compresses the depth map
  and the parallax breaks.
- **ETag:** save the response's `ETag` and send it back as `If-None-Match`. `304` (no body) means
  nothing changed. Save it only after the whole sync succeeded, or a failed download is never retried.

### Syncing packs (`PackSyncManager`)

Run it in the background on app start and from the worker below. Never block the UI on it.

1. Fetch `/api/packs`. On `304`, no network or any error: stop and keep what's on the phone.
2. For each pack, compare with the local manifest (`filesDir/wallpapers/manifest.json`):
   - `updatedAt` is the same: nothing to do.
   - `updatedAt` changed: save the new title, category and config, and download **only the files whose
     URL changed**. Every upload gets a new URL, so the same URL is always the same file. Most edits
     only change the config, and need no download.
   - New pack: download `image`, `depth`, `thumb`, and `bg` / `loop` when not `null`.
3. Download to a temporary file, check it (HTTP 200, full length, image decodes), then rename it into
   place. Update a pack's manifest entry only once all its files are there, so a pack never mixes old
   and new files.
4. Packs that came from the server and are no longer listed: remove them, **except the one set as the
   wallpaper now** (keep it until the user picks another). An empty `packs` list is an error, not
   "delete everything".
5. Tell the picker to refresh. If the active pack changed, reload it on the GL thread (section 7).

**Loading a pack.** Give the renderer one helper that opens a pack file from
`filesDir/wallpapers/<id>/` if it's there, else from `assets/`. The same id in both: the downloaded one
wins. The packs in `assets/` are the offline fallback, so keep them in the APK. A bundled pack that the
server no longer lists should be hidden from the picker too, once a sync has succeeded.

Decode images as in section 4, at full size (no density scaling, no `inSampleSize` on the depth map).

### `GET /api/app-update`

```json
{
  "versionCode": 6,
  "versionName": "1.1.4",
  "apkUrl": "https://github.com/deepika020405/3Ddemoproject/releases/download/v1.1.4/Auradepth-v1.1.4.apk",
  "apkSize": "28 MB",
  "apkSha256": "<64 lowercase hex digits>",
  "notBefore": "2026-12-23T10:35:00.000Z",
  "releaseNotes": "New wallpapers and smoother motion.",
  "forceUpdate": false
}
```

Until a complete release is entered in the admin dashboard, every field except `forceUpdate` is
`null`. After that only `apkSize` and `releaseNotes` can be. `apkSize` is display text and `releaseNotes` can have several lines.

**There is an update only when** `versionCode` and `apkUrl` are both set and
`versionCode > BuildConfig.VERSION_CODE`, and only from `notBefore` on (5 minutes after publishing).
Install only a download whose SHA-256 is `apkSha256`. Compare the code, never `versionName`.

- **Dialog** on app start: `versionName`, `apkSize`, `releaseNotes`, and the buttons **Update now** and
  **Later**. With `forceUpdate: true`, no Later button and the dialog can't be dismissed.
- **Update now** downloads `apkUrl`, checks `apkSha256` and opens Android's installer.
- A failed check shows nothing and never blocks the app.

### Background check and notifications (`UpdateCheckWorker`)

- WorkManager, unique periodic work every 12 hours, `NetworkType.CONNECTED`. It checks the update
  endpoint and syncs the packs.
- Notify once per release and once per new set of packs: remember the last notified `versionCode` and
  pack ids. Notify for **new pack ids**, not for every `version` change (that also changes when a title
  is edited). On the first sync after install, save the ids without notifying.
- Notification channel `app_updates`; tapping opens `MainActivity`.
- Manifest: `INTERNET` and `POST_NOTIFICATIONS`. On Android 13+ ask for the notification permission
  once, after launch. Everything else must work if the user says no.
- `BuildConfig.VERSION_CODE` needs `buildFeatures { buildConfig = true }` in `app/build.gradle.kts`.

### Releasing an APK

1. Raise `versionCode` (whole number, higher every time) and `versionName`.
2. Build the release APK **with the same keystore as before**. Android refuses to install an update
   signed with another key, so back the keystore up and never commit it.
3. Publish it on the GitHub releases of `deepika020405/3Ddemoproject` with its `.apk.sha256` file. The
   repo must stay public. The dashboard accepts only links from there or from the website itself.
4. Send the web side the link, `versionName`, `versionCode`, SHA-256, size and release notes. They enter them in
   `/admin` → **APK & site**. Do this last: apps offer the update 5 minutes after it's saved.

### Done when

- [ ] A wallpaper published in `/admin` appears in the app after a restart, with correct parallax, no new APK
- [ ] A config edit in `/admin` reaches the app without downloading the images again
- [ ] A hidden wallpaper disappears from the picker; if it's the active one, it keeps running
- [ ] Airplane mode: bundled and downloaded wallpapers work, on a fresh install too
- [ ] Connection cut in the middle of a sync: no broken pack, and the next sync completes it
- [ ] Higher `versionCode` in `/admin`: dialog and one notification. Same or `null`: nothing
- [ ] The new APK installs over the old one and keeps the downloaded packs
