package com.example.a3ddemoproject.wallpaper

import android.content.res.AssetManager
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * A pack's `config.json`, as shipped in `assets/wallpapers/<id>/config.json`.
 *
 * The defaults here are the contract from the web repo (`DEFAULT_CONFIG` in `lib/motion.ts`,
 * documented in `android-dev/CLAUDE.md` section 3). Missing keys fall back to them and
 * unknown keys are ignored, so older and newer config files both keep working.
 */
data class WallpaperConfig(
    /** How far the nearest/farthest pixels shift at full tilt, in UV units. */
    val movement: Float = 0.07f,
    /** Scale-up so the shifted edges stay off-screen. 1 = no zoom. */
    val zoom: Float = 1.09f,
    /** Per-frame easing factor at 60 fps, 0..1. Lower = smoother and slower. */
    val smoothing: Float = 0.1f,
    /** Gentle automatic motion when there has been no input for a moment. */
    val autoSway: Boolean = true,
    /** Share of the movement used for up/down tilt, 0..1. 0 = left/right only. */
    val vertical: Float = 0.2f,
    /** How little you tilt for the full effect: full at `TILT_RANGE_DEG / sensitivity`. */
    val sensitivity: Float = 1.5f,
    val sheen: Float = 0.5f,
    val glow: Float = 0.4f,
    val fog: Float = 0.4f,
    val rain: Float = 0f,
    val surf: Float = 0f,
    val sparkle: Float = 0f,
    val leaves: Float = 0f,
    val fireflies: Float = 0f,
    val stars: Float = 0f,
    /** Extra zoom the wallpaper settles from when it appears. 0 = off. */
    val unlockZoom: Float = 0.1f,
    /** Image point the crop centres on, 0..1 with 0 = left / top. */
    val focusX: Float = 0.5f,
    val focusY: Float = 0.5f,
    /** true = "smart" (never cut the subject off), false = "cover" (always fill). */
    val smartFit: Boolean = true,
    /** What smart fit keeps on screen. */
    val subject: Subject = Subject(),
) {
    /** `subject` from config.json: `[x0, y0, x1, y1]`, 0..1 from the top-left. */
    data class Subject(
        val x0: Float = 0f,
        val y0: Float = 0f,
        val x1: Float = 1f,
        val y1: Float = 1f,
    )

    /**
     * These effects animate on their own, so every frame has to be drawn.
     * With all of them at 0 the image only changes while the offset is moving.
     */
    val hasAnimatedEffect: Boolean
        get() = glow > 0f || fog > 0f || rain > 0f || surf > 0f || sparkle > 0f ||
            leaves > 0f || fireflies > 0f || stars > 0f

    /** `uFit`: 1 = smart, 0 = cover. */
    val fitUniform: Float get() = if (smartFit) 1f else 0f

    /** `uFocus`: the shader's texture UV has (0,0) at the bottom-left, so y is flipped. */
    val focusUniformX: Float get() = focusX
    val focusUniformY: Float get() = 1f - focusY

    /** `uSubject`: `vec4(x0, 1 - y1, x1, 1 - y0)`, for the same reason. */
    val subjectUniform: FloatArray
        get() = floatArrayOf(subject.x0, 1f - subject.y1, subject.x1, 1f - subject.y0)

    /**
     * Largest shift of any pixel vs. the margin the zoom leaves at each edge.
     * If the shift is bigger, the image's last row of pixels stretches into view.
     * Mirrors `edgeCheck` in lib/motion.ts.
     */
    val maxShift: Float get() = movement * 0.5f
    val edgeMargin: Float get() = (1f - 1f / zoom) / 2f
    val edgeSafe: Boolean get() = maxShift <= edgeMargin

    /** The smallest zoom that keeps this movement off the edges. */
    val minZoom: Float get() = 1f / (1f - movement)

    /** The same shape the web repo's config.json uses, so values move both ways. */
    fun toJson(): JSONObject = JSONObject().apply {
        put("movement", movement.round())
        put("zoom", zoom.round())
        put("smoothing", smoothing.round())
        put("autoSway", autoSway)
        put("vertical", vertical.round())
        put("sensitivity", sensitivity.round())
        put("sheen", sheen.round())
        put("glow", glow.round())
        put("fog", fog.round())
        put("rain", rain.round())
        put("surf", surf.round())
        put("sparkle", sparkle.round())
        put("leaves", leaves.round())
        put("fireflies", fireflies.round())
        put("stars", stars.round())
        put("unlockZoom", unlockZoom.round())
        put("focusX", focusX.round())
        put("focusY", focusY.round())
        put("fit", if (smartFit) "smart" else "cover")
        put(
            "subject",
            JSONArray().apply {
                put(subject.x0.round())
                put(subject.y0.round())
                put(subject.x1.round())
                put(subject.y1.round())
            },
        )
    }

    fun toPrettyJson(): String = toJson().toString(2)

    companion object {
        private const val TAG = "WallpaperConfig"

        /** Length of the unlock-zoom animation, in ms. */
        const val UNLOCK_ZOOM_MS = 900f

        /**
         * `uUnlock` `ms` after the wallpaper appears: `1 + unlockZoom * (1 - t)^3`,
         * easing out to 1 (CLAUDE.md section 4).
         */
        fun unlockZoomFactor(unlockZoom: Float, ms: Float): Float {
            if (unlockZoom <= 0f) return 1f
            val t = (ms / UNLOCK_ZOOM_MS).coerceIn(0f, 1f)
            val remaining = 1f - t
            return 1f + unlockZoom * remaining * remaining * remaining
        }

        /**
         * The pack's shipped config, straight from the web repo's `config.json`.
         *
         * Shipping the file itself rather than hardcoding the numbers here is what keeps
         * the two sides from drifting apart — see CLAUDE.md rule 2.
         */
        fun forPack(assets: AssetManager, packId: String): WallpaperConfig {
            val path = WallpaperPacks.configPath(packId)
            val text = try {
                assets.open(path).use { it.readBytes().decodeToString() }
            } catch (e: Exception) {
                Log.w(TAG, "no $path, using the defaults", e)
                return WallpaperConfig()
            }
            return parse(text, WallpaperConfig())
        }

        /** Merges a config document over `base`. Unknown or missing keys keep the base value. */
        fun parse(text: String, base: WallpaperConfig): WallpaperConfig {
            val json = try {
                JSONObject(text)
            } catch (e: Exception) {
                return base
            }
            return merge(json, base)
        }

        fun merge(json: JSONObject, base: WallpaperConfig) = WallpaperConfig(
            movement = json.float("movement", base.movement),
            zoom = json.float("zoom", base.zoom),
            smoothing = json.float("smoothing", base.smoothing),
            autoSway = json.optBoolean("autoSway", base.autoSway),
            vertical = json.float("vertical", base.vertical),
            sensitivity = json.float("sensitivity", base.sensitivity),
            sheen = json.float("sheen", base.sheen),
            glow = json.float("glow", base.glow),
            fog = json.float("fog", base.fog),
            rain = json.float("rain", base.rain),
            surf = json.float("surf", base.surf),
            sparkle = json.float("sparkle", base.sparkle),
            leaves = json.float("leaves", base.leaves),
            fireflies = json.float("fireflies", base.fireflies),
            stars = json.float("stars", base.stars),
            unlockZoom = json.float("unlockZoom", base.unlockZoom),
            focusX = json.float("focusX", base.focusX),
            focusY = json.float("focusY", base.focusY),
            smartFit = when (json.optString("fit", "")) {
                "smart" -> true
                "cover" -> false
                else -> base.smartFit
            },
            subject = json.optJSONArray("subject")
                ?.takeIf { it.length() == 4 }
                ?.let {
                    Subject(
                        x0 = it.optDouble(0, base.subject.x0.toDouble()).toFloat(),
                        y0 = it.optDouble(1, base.subject.y0.toDouble()).toFloat(),
                        x1 = it.optDouble(2, base.subject.x1.toDouble()).toFloat(),
                        y1 = it.optDouble(3, base.subject.y1.toDouble()).toFloat(),
                    )
                }
                ?: base.subject,
        )

        private fun JSONObject.float(name: String, fallback: Float) =
            optDouble(name, fallback.toDouble()).toFloat()

        /** Keeps exported JSON readable instead of writing 0.07000000104308128. */
        private fun Float.round(): Double = Math.round(this * 1000.0) / 1000.0
    }
}
