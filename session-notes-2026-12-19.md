# AuraDepth Session Notes — 19 December 2026

Complete summary of today's sync work, architecture discussion, concepts, 15-day implementation plan, Android setup checklist, and release keystore guide.

---

## 1. Sync Completed: `threeDworld` → `3Ddemoproject`

Compared `/Users/agastyaaansh/threeDworld` (commit `15b8374`, `dim-light-glitch-fix`, and its re-exported `android-dev/` bundle) against `/Users/agastyaaansh/3Ddemoproject`.

### Already up to date (from commit `1e2812d`, synced to `198f8d9`)
- **All 25 wallpaper packs** under `app/src/main/assets/wallpapers/` (`image.webp`, `depth.png`, `bg.webp`, `config.json`, `index.json`, `thumb.webp`) matched `threeDworld/public/packs` (only `.DS_Store` differed).
- **All shader uniforms and config keys** matched `parallax.frag` and `DEFAULT_CONFIG` (`uBg`, `uHasBg`, `uFocusDepth`, `uDof`, `uWind`, `uWindArea`, `uPetals`, etc.) in `DepthRenderer.kt`, `WallpaperConfig.kt`, and `PreviewScreen.kt`.
- **Spring motion & `focusDepth` edge math** were already implemented in `MotionController.kt` and `WallpaperConfig.kt`.

### Updated today
- Copied `app/src/main/assets/shaders/parallax.frag` byte-for-byte from `threeDworld/android-dev/assets/shaders/parallax.frag`.
- Picked up the `15b8374` (`dim-light-glitch-fix`) changes in `uFlicker`:
  - Neon glitch now targets only small soft patches of *emissive* lights (`luma - aroundLuma` vs. `uBlur`), runs every 4s (instead of 2.5s) for a shorter window, and dips to `0.6` (instead of `0.3`) at 12 Hz (instead of 24 Hz).
  - Warm lamp waver is slower and softer (`uTime * 3.0 / 5.0`, amplitudes `0.25 / 0.08`).

### Verification
- `cmp` confirmed `parallax.frag` matches `threeDworld/android-dev/assets/shaders/parallax.frag` byte-for-byte.
- `./gradlew testDebugUnitTest --offline` — `BUILD SUCCESSFUL`.
- `./gradlew assembleDebug --offline` — `BUILD SUCCESSFUL`.

### Remaining handoff note
- `threeDworld/android-dev/CLAUDE.md` also describes an optional `loop.mp4` video-loop path (`MediaPlayer` + `SurfaceTexture` + `GL_TEXTURE_EXTERNAL_OES` copy pass). No pack ships `loop.mp4` yet (`hasLoop` is `false` for all 25 packs), though `WallpaperPacks.kt` already parses `hasLoop` and exposes `loopPath`.
- Visual/device verification on physical phones (including ES 2.0 fallback and full-tilt edges) was not run in this session.

---

## 2. Connecting Website (`threeDworld`) and APK (`3Ddemoproject`)

### Why you can't inject files into an installed APK
An APK is a **cryptographically signed ZIP file**. Its `assets/` folder is read-only on devices. Changing a single byte breaks the signature.

- **Pure data** (wallpapers, categories, `image.webp`, `depth.png`, `bg.webp`, `thumb.webp`, `config.json`) → download at runtime into private writable storage (`context.filesDir`). No APK rebuild needed.
- **Code & shaders** (Kotlin/Compose UI, `DepthRenderer.kt`, `parallax.frag`) → must ship in a new signed APK with a higher `versionCode`.

### Recommended setup for 2 separate repos + 15-day timeline
Keep both repos separate and connect them through **one base URL (`SUPPORT_WEBSITE_URL`) and two public read-only JSON APIs**:

1. **`GET <website>/api/packs`**
   - Published wallpapers (`published = true`), categories, `width`, `height`, `config`, `updatedAt`, and ImageKit URLs.
   - Serve `depth.png` with **`?tr=orig-true`** so ImageKit does not lossily re-encode it.
2. **`GET <website>/api/app-update`**
   - Latest `versionCode` (integer), `versionName` (string), `apkUrl` (`https://...`), `apkSize`, `releaseNotes`, `forceUpdate`, `updatedAt`.

*(Already in place: `threeDworld` has `site_settings` with `apk_url`, `apk_version`, `apk_size` in `supabase/migrations/0001_site.sql` and `app/api/admin/settings/route.ts`. `3Ddemoproject` has `SUPPORT_WEBSITE_URL`, `versionCode`, and `versionName` in `app/build.gradle.kts`.)*

### Alternative repo option: Monorepo
If you ever want one single Git repo later:
```text
auradepth/
├── web/          (threeDworld — Next.js, Vercel Root Directory = web)
├── android/      (3Ddemoproject — Kotlin/Gradle)
└── shared/
    └── shaders/parallax.frag
```
*(Even in a monorepo, Android still needs `/api/packs` and `/api/app-update` for live updates on installed phones.)*

---

## 3. Core Concepts in Depth

| Concept | Key takeaway |
|---|---|
| **APK immutability & signing** | Android identifies an app by `(applicationId, signingCertificate)`. Keep the exact same `.jks` keystore for every release, or Android rejects updates with *"App not installed / conflicting package"*. |
| **RLS security boundary** | Supabase `wallpapers` and `site_settings` have RLS enabled with no public policies. Android talks **only** to Next.js API routes — never directly to Supabase tables. |
| **`versionCode` vs. `versionName`** | Always compare integers (`remote.versionCode > BuildConfig.VERSION_CODE`), not strings (`"1.10" < "1.2"` alphabetically). |
| **Lossless `depth.png` (`?tr=orig-true`)** | Depth pixels encode 3D distance coordinates. Lossy compression causes tearing, halos, and parallax glitches in `parallax.frag`. |
| **Layered storage & delta sync** | Check `filesDir/wallpapers/<id>/` first, fall back to built-in `assets/wallpapers/<id>/`. Compare `updatedAt` against a local `manifest.json` so only new/changed packs download. |
| **Atomic writes** | Download to `.tmp`, verify decode, then atomically rename to the final filename so dropped connections never corrupt a wallpaper. |
| **OpenGL threading** | Network & disk I/O run on `Dispatchers.IO`; `GLUtils.texImage2D` / `glDeleteTextures` must run on the GL thread (`GlRenderThread`). |
| **Next.js cache revalidation** | Saving in `/admin` calls `revalidateTag(SITE_TAG, { expire: 0 })`, updating `/api/packs` and `/api/app-update` immediately without redeploying Vercel. Optional `ETag` / `304 Not Modified` saves bandwidth. |
| **WorkManager vs. FCM** | **WorkManager (pull):** simple, no Firebase, OS-managed periodic check (min 15 min, e.g., every 12h). **FCM (push):** instant even when app is closed, requires Firebase project + server credentials. |
| **Android notifications** | Requires `POST_NOTIFICATIONS` in `AndroidManifest.xml` + runtime permission request on Android 13+ + notification channel (Android 8+). Store `lastNotifiedVersionCode` in `SharedPreferences` to avoid spam. |
| **APK install flow** | **Browser (`Intent.ACTION_VIEW`):** simplest, no install permissions. **In-app (`DownloadManager` + `FileProvider`):** needs `REQUEST_INSTALL_PACKAGES`; user must still tap Install. |
| **Cloud builds (low-spec laptop)** | **Vercel** builds the website in the cloud. **GitHub Actions** builds signed APKs in the cloud and attaches them to GitHub Releases. Test on a real phone instead of an emulator. |

### Quick Mental Model

| What changed? | Where you edit it | How it reaches users | Needs new APK? |
|---|---|---|---|
| New wallpaper, title, category, `config.json` | `/admin` (browser) | `GET /api/packs` → `filesDir` | **No** (once API sync is built) |
| `bg.webp` (for high movement) | Local or Colab `npm run bg` → `packs:upload` | `GET /api/packs` → `filesDir` | **No** (once API sync is built) |
| Shader (`parallax.frag`) or Kotlin/UI code | Git push / tag in `3Ddemoproject` | GitHub Actions APK → paste link + `versionCode` in `/admin` → `GET /api/app-update` | **Yes** (notifies user & links to download) |
| Website UI / admin dashboard | Git push in `threeDworld` | Vercel auto-deploy | **No** |

---

## 4. Simple 15-Day Roadmap

| Days | Focus |
|---|---|
| **1–3** | **Website (`threeDworld`):** Add `GET /api/packs`, `GET /api/app-update`, and `apk_version_code` / release notes fields in `/admin`. |
| **4–8** | **Android (`3Ddemoproject`):** Implement `filesDir/wallpapers/` cache, `PackSyncManager`, and cache-first reads in `WallpaperPacks`, `WallpaperConfig`, and `DepthRenderer`. |
| **9–11** | **Notifications & Update Dialog:** Add `POST_NOTIFICATIONS`, WorkManager periodic check, and in-app update dialog opening the website/APK URL. |
| **12–15** | **Test & Release:** Test live pack sync, offline fallback, `versionCode` update prompt/notification, and ship on real phones. |

---

## 5. Step-by-Step Implementation Order

### Step 1: Website & backend (`threeDworld`)
1. Add SQL migration (e.g., `supabase/migrations/0003_app_updates.sql`) adding `apk_version_code integer`, `apk_release_notes text`, and `apk_force_update boolean not null default false` to `site_settings`. Run `npm run db:migrate`.
2. Update `app/api/admin/settings/route.ts` and `app/admin/AdminDashboard.tsx` to edit those fields.
3. Add `app/api/app-update/route.ts` (`GET /api/app-update`) returning `versionCode`, `versionName`, `apkUrl`, `apkSize`, `releaseNotes`, `forceUpdate`, `updatedAt` (cached with `SITE_TAG`).
4. Add `app/api/packs/route.ts` (`GET /api/packs`) returning published packs with `config`, `updatedAt`, and ImageKit URLs (`depth` with `?tr=orig-true`), plus a top-level `version`.
5. Push to GitHub → Vercel deploys automatically.

### Step 2: Release signing & cloud APK build (`3Ddemoproject`)
1. Create one release `.jks` keystore **outside** the Git repo and back it up safely.
2. Add GitHub Secrets in `3Ddemoproject`: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`, `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `SUPPORT_WEBSITE_URL`.
3. Add `.github/workflows/build-apk.yml` to build the signed release APK on release tags (e.g., `v1.1`) and attach it to a GitHub Release.
4. Configure release `signingConfig` in `app/build.gradle.kts` to read from environment variables during CI builds.

### Step 3: Dynamic wallpaper sync (`3Ddemoproject`)
1. Store cached packs under `context.filesDir/wallpapers/<id>/` with a `manifest.json`.
2. Build `PackSyncManager` (runs on `Dispatchers.IO`, atomic `.tmp` writes + rename, delta check via `updatedAt`).
3. Update `WallpaperPacks.kt` to merge remote packs over bundled `assets/` and expose a cache-first file opener.
4. Update `DepthRenderer.kt` and `WallpaperConfig.kt` to read through that helper (keeping GL uploads on the GL thread).
5. Trigger sync on app launch with graceful offline fallback.

### Step 4: APK update check & notifications (`3Ddemoproject`)
1. Add `<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />` to `AndroidManifest.xml`.
2. Add WorkManager dependency to `gradle/libs.versions.toml` and `app/build.gradle.kts`.
3. Build `AppUpdateChecker` (`remote.versionCode > BuildConfig.VERSION_CODE`).
4. Build `UpdateCheckWorker` (every 12h with `NetworkType.CONNECTED`), deduplicating with `lastNotifiedVersionCode` and `lastNotifiedPacksVersion` in `SharedPreferences`, posting on an `"app_updates"` channel.
5. Request `POST_NOTIFICATIONS` at runtime on Android 13+.
6. Add an in-app update dialog in `MainActivity` opening `apkUrl` via `Intent.ACTION_VIEW`.

### Step 5: End-to-end test on a real phone
1. Push tag `v1.0` → GitHub Actions builds APK → paste link in `/admin` (`versionCode = 1`).
2. Install on your phone; allow notifications and "install unknown apps" when prompted.
3. Add/edit a wallpaper in `/admin` → reopen app → verify it appears with proper 3D depth (no APK rebuild).
4. Bump `versionCode` to `2` in `/admin` → verify notification + update dialog + browser download link.
5. Test offline mode (airplane mode) → verify built-in and cached wallpapers still render.

---

## 6. What You Need to Prepare (Android Side)

- **Live website URL:** `SUPPORT_WEBSITE_URL` (Vercel `https://...` URL), plus `SUPABASE_URL` and `SUPABASE_ANON_KEY`.
- **One release keystore (`.jks`)** + keystore password + key alias + key password (backed up safely, never committed to Git).
- **APK hosting:** GitHub Releases (free, automatic with GitHub Actions).
- **GitHub Secrets** in `3Ddemoproject` repo settings.
- **Firebase:** *Not required* if using WorkManager (only needed later if you want instant FCM push).
- **On-device testing:** Allow notifications (Android 13+), allow browser "Install unknown apps" on first update, keep `versionCode` increasing on every release.

---

## 7. How to Create the Release Signing Keystore (`.jks`) on macOS

The `.jks` file is your app's permanent digital ID stamp. Every future APK must be signed with the exact same file so Android lets it install cleanly over older versions.

### Method 1: Terminal (recommended, lightweight)
Run **outside** the `3Ddemoproject` folder:

```bash
cd ~
keytool -genkeypair -v -keystore auradepth-release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias auradepth
```

Answer the prompts:
- Enter & confirm a strong **keystore password** (hidden while typing).
- Enter name, org/app (`AuraDepth`), city/state, two-letter country code (e.g., `IN`), confirm with `yes`.
- Press Enter for **key password** to reuse the keystore password (or set a separate one).

### Method 2: Android Studio UI
1. **Build → Generate Signed App Bundle or APK...** → **APK** → **Next**.
2. Click **Create new...** under *Key store path*.
3. Save **outside** `3Ddemoproject` as `auradepth-release.jks`, set password, alias `auradepth`, validity `25` years, and name/country code → **OK**.

### After creating it
1. Back up `auradepth-release.jks`, passwords, and alias (`auradepth`) in a password manager / private encrypted backup.
2. **Never commit it to Git.**
3. Copy it as base64 on macOS for GitHub Secret `KEYSTORE_BASE64`:
   ```bash
   base64 -i ~/auradepth-release.jks | pbcopy
   ```
   Paste into GitHub → **Settings → Secrets and variables → Actions → New repository secret**.
