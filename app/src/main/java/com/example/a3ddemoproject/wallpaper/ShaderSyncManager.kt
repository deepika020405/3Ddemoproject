package com.example.a3ddemoproject.wallpaper

import android.content.Context
import android.util.Log
import com.example.a3ddemoproject.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Metadata returned by `GET /api/shader` describing how to verify and bind `parallax.frag`.
 *
 * Follows CLAUDE.md section 11:
 * - `version` matches `shaderVersion` in `/api/sync-state` and is sent as `If-None-Match`.
 * - `sha256` is verified against the raw downloaded bytes before activating.
 * - `minAppVersionCode` gates shaders requiring newer native Kotlin features.
 * - `defaults`, `animatedKeys`, and `uniforms` drive dynamic uniform binding and animation scheduling.
 */
data class ShaderMetadata(
    val version: String,
    val shaderUrl: String,
    val sha256: String,
    val minAppVersionCode: Int? = null,
    val defaults: Map<String, Float> = emptyMap(),
    val animatedKeys: Set<String> = emptySet(),
    val areaBoundsKeys: Set<String> = emptySet(),
    val areaCenterKeys: Set<String> = emptySet(),
    val pointKeys: Set<String> = emptySet(),
    val angleDegKeys: Set<String> = emptySet(),
    val wipeKeys: Set<String> = DEFAULT_WIPE_KEYS,
    val burstKeys: Set<String> = DEFAULT_BURST_KEYS,
    val touchKeys: Set<String> = DEFAULT_TOUCH_KEYS,
    val clockKeys: Set<String> = DEFAULT_CLOCK_KEYS,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("version", version)
        put("shaderUrl", shaderUrl)
        put("sha256", sha256)
        if (minAppVersionCode != null) put("minAppVersionCode", minAppVersionCode) else put("minAppVersionCode", JSONObject.NULL)
        put(
            "defaults",
            JSONObject().apply {
                defaults.forEach { (k, v) -> put(k, v.toDouble()) }
            },
        )
        put(
            "animatedKeys",
            JSONArray().apply {
                animatedKeys.sorted().forEach { put(it) }
            },
        )
        put(
            "interactive",
            JSONObject().apply {
                put("wipeKeys", JSONArray().apply { wipeKeys.sorted().forEach { put(it) } })
                put("burstKeys", JSONArray().apply { burstKeys.sorted().forEach { put(it) } })
                put("touchKeys", JSONArray().apply { touchKeys.sorted().forEach { put(it) } })
                put("clockKeys", JSONArray().apply { clockKeys.sorted().forEach { put(it) } })
            },
        )
        put(
            "uniforms",
            JSONObject().apply {
                put("areaBounds", JSONArray().apply { areaBoundsKeys.sorted().forEach { put(it) } })
                put("areaCenter", JSONArray().apply { areaCenterKeys.sorted().forEach { put(it) } })
                put("points", JSONArray().apply { pointKeys.sorted().forEach { put(it) } })
                put("anglesDeg", JSONArray().apply { angleDegKeys.sorted().forEach { put(it) } })
            },
        )
    }

    companion object {
        const val BUNDLED_VERSION = "bundled"

        private val DEFAULT_ANIMATED_KEYS = setOf(
            "glow", "fog", "rain", "surf", "sparkle", "leaves", "fireflies",
            "stars", "ripple", "dust", "drift", "spin", "fall", "flicker",
            "traffic", "glass", "wind", "petals", "snow", "fireworks", "clock",
            "mist", "hover",
        )

        private val DEFAULT_AREA_BOUNDS = setOf(
            "fallArea", "glassArea", "windArea", "frostArea",
            "mistArea", "powerArea", "puddleArea",
        )
        private val DEFAULT_AREA_CENTER = setOf(
            "spinArea", "clockArea",
            "lanternArea", "carArea",
        )
        private val DEFAULT_POINTS = setOf("flareAt")
        private val DEFAULT_ANGLES_DEG = setOf("spinAngle")

        private val DEFAULT_WIPE_KEYS = setOf("frost")
        private val DEFAULT_BURST_KEYS = setOf("fireworks")
        private val DEFAULT_TOUCH_KEYS = emptySet<String>()
        private val DEFAULT_CLOCK_KEYS = setOf("clock")

        private val DEFAULT_NUMERIC_DEFAULTS = mapOf(
            "movement" to 0.07f,
            "zoom" to 1.09f,
            "smoothing" to 0.1f,
            "vertical" to 0.2f,
            "sensitivity" to 1.5f,
            "focusDepth" to 0.5f,
            "sheen" to 0.5f,
            "glow" to 0.4f,
            "fog" to 0.4f,
            "snowFront" to 1.0f,
            "unlockZoom" to 0.1f,
            "focusX" to 0.5f,
            "focusY" to 0.5f,
            "wipeDepth" to TouchEffects.FROST_DEPTH,
            "wipeRefreezeSec" to TouchEffects.REFREEZE_SECONDS,
            "wipeRadius" to TouchEffects.FINGER,
            "burstDepth" to TouchEffects.FIREWORK_DEPTH,
            "burstRiseSec" to TouchEffects.FW_RISE,
            "burstLifeSec" to TouchEffects.FW_LIFE,
            "burstChargeMs" to TouchEffects.CHARGE_MS,
            "touchDepth" to TouchEffects.DEFAULT_TOUCH_DEPTH,
        )

        /** Metadata matching the bundled `assets/shaders/parallax.frag`. */
        fun bundled(): ShaderMetadata = ShaderMetadata(
            version = BUNDLED_VERSION,
            shaderUrl = "",
            sha256 = "",
            minAppVersionCode = null,
            defaults = DEFAULT_NUMERIC_DEFAULTS,
            animatedKeys = DEFAULT_ANIMATED_KEYS,
            areaBoundsKeys = DEFAULT_AREA_BOUNDS,
            areaCenterKeys = DEFAULT_AREA_CENTER,
            pointKeys = DEFAULT_POINTS,
            angleDegKeys = DEFAULT_ANGLES_DEG,
            wipeKeys = DEFAULT_WIPE_KEYS,
            burstKeys = DEFAULT_BURST_KEYS,
            touchKeys = DEFAULT_TOUCH_KEYS,
            clockKeys = DEFAULT_CLOCK_KEYS,
        )

        private const val TAG = "ShaderMetadata"
        private val SHA256_HEX_REGEX = Regex("^[0-9a-f]{64}$")

        fun parse(text: String): ShaderMetadata? {
            return try {
            val json = JSONObject(text)
            val version = json.nonBlankString("version") ?: return null
            val shaderUrl = json.nonBlankString("shaderUrl") ?: return null
            val sha256 = json.nonBlankString("sha256")?.lowercase(Locale.US) ?: return null
            if (!SHA256_HEX_REGEX.matches(sha256)) return null
            val minVersion = if (json.has("minAppVersionCode") && !json.isNull("minAppVersionCode")) {
                json.optInt("minAppVersionCode", -1).takeIf { it > 0 }
            } else {
                null
            }
            val defaultsObj = json.optJSONObject("defaults")
            val defaults = mutableMapOf<String, Float>()
            // Keep bundled non-zero defaults (e.g. snowFront = 1) unless explicitly overridden.
            defaults.putAll(DEFAULT_NUMERIC_DEFAULTS)
            if (defaultsObj != null) {
                val keys = defaultsObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val v = defaultsObj.optDouble(key, Double.NaN)
                    if (!v.isNaN()) defaults[key] = v.toFloat()
                }
            }
            val animatedArr = json.optJSONArray("animatedKeys")
            val animatedKeys = if (animatedArr != null) {
                buildSet {
                    for (i in 0 until animatedArr.length()) {
                        animatedArr.optString(i).trim().takeIf { it.isNotEmpty() }?.let(::add)
                    }
                }
            } else {
                DEFAULT_ANIMATED_KEYS
            }
            val interactiveObj = json.optJSONObject("interactive")
            val wipeKeys = interactiveObj?.stringSet("wipeKeys") ?: DEFAULT_WIPE_KEYS
            val burstKeys = interactiveObj?.stringSet("burstKeys") ?: DEFAULT_BURST_KEYS
            val touchKeys = interactiveObj?.stringSet("touchKeys") ?: DEFAULT_TOUCH_KEYS
            val clockKeys = interactiveObj?.stringSet("clockKeys") ?: DEFAULT_CLOCK_KEYS
            val uniformsObj = json.optJSONObject("uniforms")
            val areaBounds = uniformsObj?.stringSet("areaBounds")?.let { DEFAULT_AREA_BOUNDS + it } ?: DEFAULT_AREA_BOUNDS
            val areaCenter = uniformsObj?.stringSet("areaCenter")?.let { DEFAULT_AREA_CENTER + it } ?: DEFAULT_AREA_CENTER
            val points = uniformsObj?.stringSet("points")?.let { DEFAULT_POINTS + it } ?: DEFAULT_POINTS
            val anglesDeg = uniformsObj?.stringSet("anglesDeg")?.let { DEFAULT_ANGLES_DEG + it } ?: DEFAULT_ANGLES_DEG
            ShaderMetadata(
                version = version,
                shaderUrl = shaderUrl,
                sha256 = sha256,
                minAppVersionCode = minVersion,
                defaults = defaults,
                animatedKeys = animatedKeys,
                areaBoundsKeys = areaBounds,
                areaCenterKeys = areaCenter,
                pointKeys = points,
                angleDegKeys = anglesDeg,
                wipeKeys = wipeKeys,
                burstKeys = burstKeys,
                touchKeys = touchKeys,
                clockKeys = clockKeys,
            )
        } catch (e: Exception) {
            runCatching { Log.w(TAG, "could not parse /api/shader response", e) }
            null
        }
        }

        private fun JSONObject.nonBlankString(name: String): String? {
            if (!has(name) || isNull(name)) return null
            return optString(name, "").trim().takeIf { it.isNotEmpty() }
        }

        private fun JSONObject.stringSet(name: String): Set<String>? {
            val arr = optJSONArray(name) ?: return null
            return buildSet {
                for (i in 0 until arr.length()) {
                    arr.optString(i).trim().takeIf { it.isNotEmpty() }?.let(::add)
                }
            }
        }
    }
}

/**
 * Downloads, verifies, caches, and exposes `parallax.frag` from `<SUPPORT_WEBSITE_URL>/api/shader`,
 * keeping the bundled `assets/shaders/parallax.frag` as fallback.
 */
object ShaderSyncManager {

    private const val TAG = "ShaderSyncManager"
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val SHADERS_DIR = "shaders"
    private const val SHADER_FILE = "parallax.frag"
    private const val MANIFEST_FILE = "manifest.json"
    private const val LAST_GOOD_SHADER_FILE = "parallax.last_good.frag"
    private const val LAST_GOOD_MANIFEST_FILE = "manifest.last_good.json"
    private const val PREFS_NAME = "auradepth_shader"
    private const val KEY_BROKEN_VERSIONS = "broken_versions"
    private const val KEY_SHADER_ETAG = "shader_etag"
    private const val ASSET_SHADER_PATH = "shaders/parallax.frag"

    private val syncMutex = Mutex()

    @Volatile
    private var cachedMetadata: ShaderMetadata? = null

    data class ActiveShader(
        val version: String,
        val source: String,
        val metadata: ShaderMetadata,
        val isDownloaded: Boolean,
    )

    enum class SyncStatus {
        SKIPPED_NOT_CONFIGURED,
        NOT_MODIFIED,
        SYNCED,
        SKIPPED_MIN_VERSION,
        HASH_MISMATCH,
        ERROR,
    }

    data class SyncResult(
        val status: SyncStatus,
        val version: String? = null,
        val updated: Boolean = false,
    )

    fun shadersDir(context: Context): File = File(context.applicationContext.filesDir, SHADERS_DIR)

    fun shaderFile(context: Context): File = File(shadersDir(context), SHADER_FILE)

    fun manifestFile(context: Context): File = File(shadersDir(context), MANIFEST_FILE)

    fun lastGoodShaderFile(context: Context): File = File(shadersDir(context), LAST_GOOD_SHADER_FILE)

    fun lastGoodManifestFile(context: Context): File = File(shadersDir(context), LAST_GOOD_MANIFEST_FILE)

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val out = StringBuilder(digest.size * 2)
        for (b in digest) {
            val v = b.toInt() and 0xFF
            out.append(HEX_CHARS[v ushr 4])
            out.append(HEX_CHARS[v and 0x0F])
        }
        return out.toString()
    }

    fun isAllowedForAppVersion(meta: ShaderMetadata, appVersionCode: Int): Boolean {
        val min = meta.minAppVersionCode ?: return true
        return appVersionCode >= min
    }

    /** Current active metadata (in-memory cached), for animation checks without hitting disk every frame. */
    fun activeMetadata(context: Context): ShaderMetadata {
        return cachedMetadata ?: synchronized(this) {
            cachedMetadata ?: resolveMetadata(context).also { cachedMetadata = it }
        }
    }

    /** Identifier of the shader that should currently be active (for detecting hot reloads). */
    fun activeVersionToken(context: Context): String {
        val appContext = context.applicationContext
        val broken = brokenVersions(appContext)
        val currentMeta = readMetadata(manifestFile(appContext))
        if (currentMeta != null &&
            currentMeta.version !in broken &&
            isAllowedForAppVersion(currentMeta, BuildConfig.VERSION_CODE) &&
            shaderFile(appContext).isFile
        ) {
            return currentMeta.version
        }
        val goodMeta = readMetadata(lastGoodManifestFile(appContext))
        if (goodMeta != null &&
            goodMeta.version !in broken &&
            isAllowedForAppVersion(goodMeta, BuildConfig.VERSION_CODE) &&
            lastGoodShaderFile(appContext).isFile
        ) {
            return goodMeta.version
        }
        return ShaderMetadata.BUNDLED_VERSION
    }

    /** Loads the best usable shader source: current verified download, last-good download, or bundled asset. */
    fun loadActiveShader(context: Context): ActiveShader {
        val appContext = context.applicationContext
        val broken = brokenVersions(appContext)
        tryLoadDownloaded(shaderFile(appContext), manifestFile(appContext), broken)?.let {
            cachedMetadata = it.metadata
            return it
        }
        tryLoadDownloaded(lastGoodShaderFile(appContext), lastGoodManifestFile(appContext), broken)?.let {
            cachedMetadata = it.metadata
            return it
        }
        return loadBundledShader(appContext).also { cachedMetadata = it.metadata }
    }

    fun loadBundledShader(context: Context): ActiveShader {
        val source = context.applicationContext.assets.open(ASSET_SHADER_PATH)
            .use { it.readBytes().decodeToString() }
        return ActiveShader(
            version = ShaderMetadata.BUNDLED_VERSION,
            source = source,
            metadata = ShaderMetadata.bundled(),
            isDownloaded = false,
        )
    }

    /** Fallback candidate after a shader fails to compile/link on the current GPU. */
    fun loadFallbackShader(context: Context, failedVersion: String): ActiveShader {
        val appContext = context.applicationContext
        markVersionBroken(appContext, failedVersion)
        val broken = brokenVersions(appContext)
        tryLoadDownloaded(lastGoodShaderFile(appContext), lastGoodManifestFile(appContext), broken)?.let {
            cachedMetadata = it.metadata
            return it
        }
        return loadBundledShader(appContext).also { cachedMetadata = it.metadata }
    }

    /** Saves a downloaded shader as the last-known-good version after it compiles and links cleanly. */
    fun markVersionWorking(context: Context, shader: ActiveShader) {
        if (!shader.isDownloaded) return
        val appContext = context.applicationContext
        val dir = shadersDir(appContext)
        if (!dir.exists()) return
        try {
            val currentSrc = shaderFile(appContext)
            val currentMeta = manifestFile(appContext)
            if (currentSrc.isFile && currentMeta.isFile) {
                writeBytesAtomically(lastGoodShaderFile(appContext), currentSrc.readBytes())
                writeBytesAtomically(lastGoodManifestFile(appContext), currentMeta.readBytes())
            }
        } catch (e: Exception) {
            Log.w(TAG, "could not record last good shader", e)
        }
    }

    fun markVersionBroken(context: Context, version: String) {
        if (version == ShaderMetadata.BUNDLED_VERSION || version.isBlank()) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val current = prefs.getStringSet(KEY_BROKEN_VERSIONS, emptySet()).orEmpty()
        if (version !in current) {
            prefs.edit().putStringSet(KEY_BROKEN_VERSIONS, current + version).apply()
        }
        synchronized(this) { cachedMetadata = null }
    }

    fun savedVersion(context: Context): String? =
        readMetadata(manifestFile(context.applicationContext))?.version

    suspend fun sync(
        context: Context,
        baseUrl: String = BuildConfig.SUPPORT_WEBSITE_URL,
    ): SyncResult = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val normalizedBase = baseUrl.trim().trimEnd('/')
            if (!normalizedBase.startsWith("https://")) {
                return@withLock SyncResult(SyncStatus.SKIPPED_NOT_CONFIGURED)
            }
            val appContext = context.applicationContext
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val savedMeta = readMetadata(manifestFile(appContext))
            val savedEtag = prefs.getString(KEY_SHADER_ETAG, null) ?: savedMeta?.version

            val fetch = fetchMetadata(normalizedBase, savedEtag)
                ?: return@withLock SyncResult(SyncStatus.ERROR)
            if (fetch.notModified) {
                return@withLock SyncResult(SyncStatus.NOT_MODIFIED, version = savedMeta?.version)
            }

            val meta = fetch.body?.let(ShaderMetadata::parse)
                ?: return@withLock SyncResult(SyncStatus.ERROR)

            if (!isAllowedForAppVersion(meta, BuildConfig.VERSION_CODE)) {
                Log.i(
                    TAG,
                    "skipping shader ${meta.version}: requires appVersionCode >= ${meta.minAppVersionCode}",
                )
                return@withLock SyncResult(SyncStatus.SKIPPED_MIN_VERSION, version = meta.version)
            }

            val currentFile = shaderFile(appContext)
            if (savedMeta != null &&
                savedMeta.version == meta.version &&
                savedMeta.sha256 == meta.sha256 &&
                currentFile.isFile
            ) {
                // Metadata-only update (e.g. defaults/animatedKeys) or already synced.
                val dir = shadersDir(appContext)
                if (!dir.exists() && !dir.mkdirs()) return@withLock SyncResult(SyncStatus.ERROR)
                if (!writeBytesAtomically(manifestFile(appContext), meta.toJson().toString(2).toByteArray(Charsets.UTF_8))) {
                    return@withLock SyncResult(SyncStatus.ERROR)
                }
                prefs.edit()
                    .putString(KEY_SHADER_ETAG, fetch.etag ?: meta.version)
                    .apply()
                synchronized(this) { cachedMetadata = meta }
                WallpaperStore(appContext).recordShaderRevision(meta.version)
                return@withLock SyncResult(SyncStatus.SYNCED, version = meta.version, updated = true)
            }

            if (!meta.shaderUrl.startsWith("https://")) {
                Log.w(TAG, "refusing non-https shaderUrl")
                return@withLock SyncResult(SyncStatus.ERROR)
            }
            val bytes = downloadBytes(meta.shaderUrl) ?: return@withLock SyncResult(SyncStatus.ERROR)
            val actualHash = sha256Hex(bytes)
            if (actualHash != meta.sha256) {
                Log.w(TAG, "shader sha256 mismatch for ${meta.version}: expected ${meta.sha256}, got $actualHash")
                return@withLock SyncResult(SyncStatus.HASH_MISMATCH, version = meta.version)
            }

            val dir = shadersDir(appContext)
            if (!dir.exists() && !dir.mkdirs()) {
                return@withLock SyncResult(SyncStatus.ERROR)
            }
            val wroteShader = writeBytesAtomically(currentFile, bytes)
            val wroteMeta = wroteShader && writeBytesAtomically(
                manifestFile(appContext),
                meta.toJson().toString(2).toByteArray(Charsets.UTF_8),
            )
            if (!wroteShader || !wroteMeta) {
                return@withLock SyncResult(SyncStatus.ERROR)
            }

            // A newly downloaded version gets a fresh chance to compile even if an old attempt failed.
            val broken = prefs.getStringSet(KEY_BROKEN_VERSIONS, emptySet()).orEmpty()
            prefs.edit()
                .putString(KEY_SHADER_ETAG, fetch.etag ?: meta.version)
                .apply {
                    if (meta.version in broken) {
                        putStringSet(KEY_BROKEN_VERSIONS, broken - meta.version)
                    }
                }
                .apply()

            synchronized(this) { cachedMetadata = meta }
            WallpaperStore(appContext).recordShaderRevision(meta.version)
            SyncResult(SyncStatus.SYNCED, version = meta.version, updated = true)
        }
    }

    private fun resolveMetadata(context: Context): ShaderMetadata {
        val appContext = context.applicationContext
        val broken = brokenVersions(appContext)
        val currentMeta = readMetadata(manifestFile(appContext))
        if (currentMeta != null &&
            currentMeta.version !in broken &&
            isAllowedForAppVersion(currentMeta, BuildConfig.VERSION_CODE) &&
            shaderFile(appContext).isFile
        ) {
            return currentMeta
        }
        val goodMeta = readMetadata(lastGoodManifestFile(appContext))
        if (goodMeta != null &&
            goodMeta.version !in broken &&
            isAllowedForAppVersion(goodMeta, BuildConfig.VERSION_CODE) &&
            lastGoodShaderFile(appContext).isFile
        ) {
            return goodMeta
        }
        return ShaderMetadata.bundled()
    }

    private fun tryLoadDownloaded(
        file: File,
        metaFile: File,
        brokenVersions: Set<String>,
    ): ActiveShader? {
        if (!file.isFile || !metaFile.isFile) return null
        val meta = readMetadata(metaFile) ?: return null
        if (meta.version in brokenVersions) return null
        if (!isAllowedForAppVersion(meta, BuildConfig.VERSION_CODE)) return null
        return try {
            val bytes = file.readBytes()
            if (sha256Hex(bytes) != meta.sha256) {
                Log.w(TAG, "cached shader ${meta.version} failed sha256 check, ignoring")
                return null
            }
            ActiveShader(
                version = meta.version,
                source = bytes.decodeToString(),
                metadata = meta,
                isDownloaded = true,
            )
        } catch (e: Exception) {
            Log.w(TAG, "could not read cached shader ${file.name}", e)
            null
        }
    }

    private fun readMetadata(file: File): ShaderMetadata? {
        if (!file.isFile) return null
        return try {
            ShaderMetadata.parse(file.readText(Charsets.UTF_8))
        } catch (e: Exception) {
            Log.w(TAG, "could not read shader manifest ${file.name}", e)
            null
        }
    }

    private fun brokenVersions(context: Context): Set<String> =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getStringSet(KEY_BROKEN_VERSIONS, emptySet())
            .orEmpty()

    private data class FetchResult(
        val notModified: Boolean,
        val etag: String?,
        val body: String?,
    )

    private fun fetchMetadata(baseUrl: String, etag: String?): FetchResult? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL("$baseUrl/api/shader").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
                if (!etag.isNullOrBlank()) {
                    setRequestProperty("If-None-Match", etag)
                }
            }
            when (val code = connection.responseCode) {
                HttpURLConnection.HTTP_NOT_MODIFIED -> FetchResult(
                    notModified = true,
                    etag = connection.getHeaderField("ETag") ?: etag,
                    body = null,
                )
                HttpURLConnection.HTTP_OK -> {
                    val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    FetchResult(
                        notModified = false,
                        etag = connection.getHeaderField("ETag"),
                        body = body,
                    )
                }
                else -> {
                    Log.w(TAG, "/api/shader returned HTTP $code")
                    null
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "/api/shader request failed", e)
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun downloadBytes(urlString: String): ByteArray? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
            }
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                Log.w(TAG, "shader download returned HTTP $code")
                return null
            }
            val expectedLength = connection.contentLengthLong
            val bytes = connection.inputStream.use { it.readBytes() }
            if (bytes.isEmpty() || (expectedLength > 0L && bytes.size.toLong() != expectedLength)) {
                Log.w(TAG, "incomplete shader download: read=${bytes.size} expected=$expectedLength")
                return null
            }
            bytes
        } catch (e: Exception) {
            Log.w(TAG, "shader download failed", e)
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun writeBytesAtomically(target: File, bytes: ByteArray): Boolean {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        return try {
            FileOutputStream(tmp).use { output ->
                output.write(bytes)
                output.fd.sync()
            }
            if (!tmp.renameTo(target)) {
                target.delete()
                if (!tmp.renameTo(target)) {
                    throw IOException("could not rename ${tmp.name} to ${target.name}")
                }
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "could not write ${target.name}", e)
            tmp.delete()
            false
        }
    }

    private val SHA256_HEX_REGEX = Regex("^[0-9a-f]{64}$")
    private const val HEX_CHARS = "0123456789abcdef"
}

/**
 * Pure Kotlin coordinate and naming conversions for dynamic shader uniforms (`GET /api/shader`).
 * Kept GL-free so it can be unit-tested on the JVM.
 */
object ShaderUniformMath {

    /** Reserved uniforms owned exclusively by Kotlin code (never overwritten by dynamic config binding). */
    val RESERVED_UNIFORMS: Set<String> = setOf(
        "uImage", "uDepth", "uBlur", "uBg", "uHasBg",
        "uWipe", "uBursts", "uTouch", "uTouchVel", "uTimeOfDay", "uClockHands", "uFireworks",
        "uDrone", "uPower", "uLantern", "uRings",
        "uCar", "uDrive", "uPaint", "uCarLights", "uHover",
        "uOffset", "uCover", "uFocus", "uFit", "uSubject",
        "uUnlock", "uTime", "uStress",
    )

    /** Config keys that do not map straight to a shader uniform (framing/motion/app-managed). */
    val NON_DYNAMIC_CONFIG_KEYS: Set<String> = setOf(
        "fit", "focusX", "focusY", "subject",
        "autoSway", "smoothing", "spring", "vertical", "sensitivity",
        "unlockZoom", "fireworks", "midnight",
        "wipeRefreezeSec", "wipeRadius", "burstChargeMs",
        "drone", "overcharge", "lantern", "puddles",
        "hover", "engine", "boost", "paint", "carLights",
    )

    /** Maps a config key `foo` to GLSL uniform name `uFoo`. */
    fun uniformNameForKey(key: String): String =
        if (key.isEmpty()) "" else "u${key[0].uppercaseChar()}${key.substring(1)}"

    /** `[x0, y0, x1, y1]` (top-left) -> `vec4(x0, 1 - y1, x1, 1 - y0)` (bottom-left UV). */
    fun areaBoundsToUv(arr: FloatArray): FloatArray =
        floatArrayOf(arr[0], 1f - arr[3], arr[2], 1f - arr[1])

    /** `[x0, y0, x1, y1]` (top-left) -> `vec4((x0+x1)/2, 1-(y0+y1)/2, (x1-x0)/2, (y1-y0)/2)`. */
    fun areaCenterToUv(arr: FloatArray): FloatArray =
        floatArrayOf(
            (arr[0] + arr[2]) / 2f,
            1f - (arr[1] + arr[3]) / 2f,
            (arr[2] - arr[0]) / 2f,
            (arr[3] - arr[1]) / 2f,
        )

    /** `[x, y]` (top-left) -> `vec2(x, 1 - y)` (bottom-left UV). */
    fun pointToUv(arr: FloatArray): FloatArray =
        floatArrayOf(arr[0], 1f - arr[1])

    /** Degrees clockwise on screen -> radians counter-clockwise in texture UV. */
    fun angleDegToRad(deg: Float): Float = (-deg * Math.PI.toFloat()) / 180f
}
