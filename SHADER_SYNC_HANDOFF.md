# Dynamic Shader Sync API — Web Handoff Spec

This spec describes the small API addition on `https://auradepth.me` so the Android app (`versionCode >= 8`, currently `1.1.6`) can receive **new shader-only effects** over the air—without shipping a new APK every time a pure GLSL effect is added.

---

## Scope: what this automates vs. what still needs an APK

| Change type | Needs new APK? |
|---|---|
| Tuning/enabling existing effects in `config.json` | No (already works via `/api/packs`) |
| New pure-shader effects (`float`, `vec2` points, `vec4` boxes/areas) like `snow`, `rain`, `petals`, `wind`, `fog`, `aurora`, etc. | **No** (covered by this spec) |
| New touch interactions (e.g. `uWipe`, `uBursts`), device/system inputs (e.g. clock + timezone), new CPU textures, or new media pipelines | Yes (gate via `minAppVersionCode` below) |

---

## 1. Update `GET /api/sync-state`

Add an optional `shaderVersion` string (opaque hash/version, same pattern as `packsVersion`). Keep existing fields unchanged so older APKs keep working.

```json
{
  "packsVersion": "bedbe785eb088ec6",
  "shaderVersion": "9f2c1ab7e4012d38",
  "appVersionCode": 8,
  "notBefore": "2026-12-26T10:35:00.000Z"
}
```

- Continue supporting `ETag` / `If-None-Match` → `304 Not Modified`.
- `shaderVersion` should change whenever `parallax.frag` or the shader metadata below changes.
- Compare only for equality on Android (opaque string).

---

## 2. Add `GET /api/shader`

Returns the latest shader metadata and download URL (or inline source). Using `shaderUrl` keeps responses cacheable and clean.

```json
{
  "version": "9f2c1ab7e4012d38",
  "shaderUrl": "https://auradepth.me/shaders/parallax.frag",
  "sha256": "<64 lowercase hex digits of parallax.frag UTF-8 bytes>",
  "minAppVersionCode": 8,
  "defaults": {
    "snowFront": 1.0,
    "sheen": 0.5,
    "glow": 0.4,
    "fog": 0.4,
    "movement": 0.07,
    "zoom": 1.09,
    "smoothing": 0.1,
    "spring": 0.0,
    "vertical": 0.2,
    "sensitivity": 1.5,
    "focusDepth": 0.5,
    "unlockZoom": 0.1,
    "focusX": 0.5,
    "focusY": 0.5
  },
  "animatedKeys": [
    "glow", "fog", "rain", "surf", "sparkle", "leaves", "fireflies",
    "stars", "ripple", "dust", "drift", "spin", "fall", "flicker",
    "traffic", "glass", "wind", "petals", "snow", "fireworks", "clock"
  ],
  "uniforms": {
    "areaBounds": ["fallArea", "glassArea", "windArea", "frostArea"],
    "areaCenter": ["spinArea", "clockArea"],
    "points": ["flareAt"],
    "anglesDeg": ["spinAngle"]
  }
}
```

### Field rules
- **`version`**: matches `shaderVersion` in `/api/sync-state`.
- **`shaderUrl`**: HTTPS URL serving the raw GLSL ES 1.00 `parallax.frag` (`text/plain; charset=utf-8`), unmodified.
- **`sha256`**: lowercase 64-char hex SHA-256 of the exact file served at `shaderUrl`. Android rejects the file on mismatch.
- **`minAppVersionCode`**: lowest Android `versionCode` whose runtime supports this shader's native inputs (reserved uniforms/textures). Older apps stay on their bundled shader.
- **`defaults`**: default values for any numeric keys where `0` is not the right fallback (e.g. `snowFront: 1.0`). Keys omitted here default to `0`.
- **`animatedKeys`**: config keys that require continuous rendering when `> 0`. Without this, new effects would pause after the phone stops tilting to save battery.
- **`uniforms`**: tells Android how to convert top-left config coordinates into bottom-left texture UV before binding:
  - `areaBounds`: `[x0, y0, x1, y1]` → `vec4(x0, 1 - y1, x1, 1 - y0)`
  - `areaCenter`: `[x0, y0, x1, y1]` → `vec4((x0 + x1) / 2, 1 - (y0 + y1) / 2, (x1 - x0) / 2, (y1 - y0) / 2)`
  - `points`: `[x, y]` → `vec2(x, 1 - y)`
  - `anglesDeg`: degrees clockwise on screen → `-angle * PI / 180` (radians CCW in UV)
  - All other keys map straight by naming convention: `foo` → `uFoo` (`float`).
- Support `ETag` / `If-None-Match` → `304 Not Modified`.
- Return `500` on backend errors; Android keeps its cached/bundled shader.

---

## 3. Update `GET /api/packs` (optional per pack)

Add an optional `minAppVersionCode` integer to each pack object:

```json
{
  "id": "winter-clocktower",
  "title": "Winter Clocktower",
  "minAppVersionCode": 8,
  "config": { "...": "..." },
  "files": { "...": "..." }
}
```

- Omit or set `null` for packs that only use shader-driven effects (safe on any app supporting remote shaders).
- Set it to the first APK version that implements a required native feature (touch interaction, clock, new texture, etc.). Android hides packs whose `minAppVersionCode > BuildConfig.VERSION_CODE` so users never see a half-broken wallpaper.

---

## 4. Compatibility & safety guarantees

1. **Keep existing reserved uniform names stable** (`uImage`, `uDepth`, `uBlur`, `uBg`, `uHasBg`, `uWipe`, `uBursts`, `uClockHands`, `uOffset`, `uCover`, `uFocus`, `uFit`, `uSubject`, `uUnlock`, `uTime`, `uStress`).
2. **Keep GLSL ES 1.00 compatible** (no ES 3.0-only syntax), and keep uniform count/cost safe for budget ES 2.0 GPUs.
3. **Never rely on the shader download succeeding**: Android always keeps the bundled `assets/shaders/parallax.frag` as fallback and rolls back automatically if download, SHA-256 verification, compile, or link fails.
4. **Backward compatibility**: existing APKs ignore unknown JSON keys (`shaderVersion`, `minAppVersionCode`), so adding these fields is safe immediately.
5. **Versioning note**: this intentionally updates `CLAUDE.md` rule 1 for OTA shader updates—the web repo remains the single source of truth for `parallax.frag`, and Android still never edits the shader file locally.

---

## 5. Checklist for the web side

- [ ] Add `shaderVersion` to `GET /api/sync-state` (included in ETag calculation)
- [ ] Add `GET /api/shader` returning `version`, `shaderUrl`, `sha256`, `minAppVersionCode`, `defaults`, `animatedKeys`, and `uniforms`
- [ ] Serve `parallax.frag` over HTTPS with exact matching `sha256` and `ETag`
- [ ] Add optional `minAppVersionCode` per pack in `GET /api/packs`
- [ ] Share a test URL / confirm when deployed so Android can implement and verify the client side
