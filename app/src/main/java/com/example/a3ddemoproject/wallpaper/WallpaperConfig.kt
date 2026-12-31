package com.example.a3ddemoproject.wallpaper

import android.content.Context
import android.content.res.AssetManager
import android.util.Log
import kotlin.math.ceil
import org.json.JSONArray
import org.json.JSONObject

/**
 * A pack's `config.json`, as shipped in `assets/wallpapers/<id>/config.json`.
 *
 * The defaults here are the contract from the web repo (`DEFAULT_CONFIG` in `lib/motion.ts`,
 * documented in `ANDROID_HANDOFF.md` section 3). Missing keys fall back to them and
 * unknown keys are ignored, so older and newer config files both keep working.
 */
data class WallpaperConfig(
    /** How far the nearest/farthest pixels shift at full tilt, in UV units. */
    val movement: Float = 0.07f,
    /** Scale-up so the shifted edges stay off-screen. 1 = no zoom. */
    val zoom: Float = 1.09f,
    /** Per-frame easing factor at 60 fps, 0..1. Lower = smoother and slower. */
    val smoothing: Float = 0.1f,
    /** 0 = plain easing; >0 = damped spring with overshoot inside full tilt. */
    val spring: Float = 0f,
    /** Gentle automatic motion when there has been no input for a moment. */
    val autoSway: Boolean = true,
    /** Share of the movement used for up/down tilt, 0..1. 0 = left/right only. */
    val vertical: Float = 0.2f,
    /** How little you tilt for the full effect: full at `TILT_RANGE_DEG / sensitivity`. */
    val sensitivity: Float = 1.5f,
    /** Depth (0 = far, 1 = near) that stays still while everything else moves around it. */
    val focusDepth: Float = 0.5f,
    /** Depth of field strength, 0..1. 0 = off. */
    val dof: Float = 0f,
    val sheen: Float = 0.5f,
    val glow: Float = 0.4f,
    val fog: Float = 0.4f,
    val rain: Float = 0f,
    val surf: Float = 0f,
    val sparkle: Float = 0f,
    val leaves: Float = 0f,
    val fireflies: Float = 0f,
    val stars: Float = 0f,
    val light: Float = 0f,
    val ripple: Float = 0f,
    val dust: Float = 0f,
    val drift: Float = 0f,
    val spin: Float = 0f,
    val spinArea: Area = Area(0.2f, 0.3f, 0.8f, 0.45f),
    val spinAngle: Float = 0f,
    val fall: Float = 0f,
    val fallArea: Area = Area(0.4f, 0.4f, 0.6f, 0.7f),
    val flicker: Float = 0f,
    val traffic: Float = 0f,
    val flare: Float = 0f,
    val flareAt: Point = Point(0.5f, 0.2f),
    val glass: Float = 0f,
    val glassArea: Area = Area(0f, 0f, 1f, 1f),
    val wind: Float = 0f,
    val windArea: Area = Area(0.3f, 0.3f, 0.7f, 0.7f),
    val petals: Float = 0f,
    val snow: Float = 0f,
    /** Depth of the nearest flakes (0..1). Defaults to 1 so missing key doesn't hide snow behind everything. */
    val snowFront: Float = 1f,
    val frost: Float = 0f,
    val frostArea: Area = Area(0f, 0f, 1f, 1f),
    val fireworks: Float = 0f,
    val midnight: Float = 0f,
    val clock: Float = 0f,
    val clockArea: Area = Area(0.35f, 0.45f, 0.65f, 0.6f),
    val mist: Float = 0f,
    val mistArea: Area = Area(0f, 0.4f, 1f, 1f),
    val drone: Float = 0f,
    val overcharge: Float = 0f,
    val powerArea: Area = Area(0f, 0.2f, 1f, 1f),
    val lantern: Float = 0f,
    val lanternArea: Area = Area(0.35f, 0.3f, 0.65f, 0.5f),
    val puddles: Float = 0f,
    val puddleArea: Area = Area(0f, 0.6f, 1f, 1f),
    val hover: Float = 0f,
    val carArea: Area = Area(0.1f, 0.4f, 0.9f, 0.7f),
    val carLights: List<Float> = DEFAULT_CAR_LIGHTS,
    val engine: Float = 0f,
    val boost: Float = 0f,
    val paint: Float = 0f,
    /** Extra zoom the wallpaper settles from when it appears. 0 = off. */
    val unlockZoom: Float = 0.1f,
    /** Image point the crop centres on, 0..1 with 0 = left / top. */
    val focusX: Float = 0.5f,
    val focusY: Float = 0.5f,
    /** true = "smart" (never cut the subject off), false = "cover" (always fill). */
    val smartFit: Boolean = true,
    /** What smart fit keeps on screen. */
    val subject: Subject = Subject(),
    /** Extra numeric keys from `config.json` not yet hardcoded (bound dynamically for OTA shaders). */
    val extraFloats: Map<String, Float> = emptyMap(),
    /** Extra numeric array keys (vec2/vec4) from `config.json` not yet hardcoded. */
    val extraArrays: Map<String, FloatArray> = emptyMap(),
) {
    /** `subject` from config.json: `[x0, y0, x1, y1]`, 0..1 from the top-left. */
    data class Subject(
        val x0: Float = 0f,
        val y0: Float = 0f,
        val x1: Float = 1f,
        val y1: Float = 1f,
    )

    /** Normalized box `[x0, y0, x1, y1]` in top-left image coordinates (0..1). */
    data class Area(
        val x0: Float,
        val y0: Float,
        val x1: Float,
        val y1: Float,
    ) {
        /** Converts to texture UV bounds `(x0, 1 - y1, x1, 1 - y0)`. */
        fun toUvArray(): FloatArray = floatArrayOf(x0, 1f - y1, x1, 1f - y0)

        /** Converts to centre and radii `(cx, cy, rx, ry)` in texture UV for `uSpinArea`. */
        fun toSpinUvArray(): FloatArray = floatArrayOf(
            (x0 + x1) / 2f,
            1f - (y0 + y1) / 2f,
            (x1 - x0) / 2f,
            (y1 - y0) / 2f,
        )

        fun toJsonArray(): JSONArray = JSONArray().apply {
            put(x0.round())
            put(y0.round())
            put(x1.round())
            put(y1.round())
        }
    }

    /** Normalized point `[x, y]` in top-left image coordinates (0..1). */
    data class Point(
        val x: Float,
        val y: Float,
    ) {
        fun toJsonArray(): JSONArray = JSONArray().apply {
            put(x.round())
            put(y.round())
        }
    }

    /**
     * These effects animate on their own, so every frame has to be drawn.
     * `light`, `flare`, `sheen`, and `dof` do not animate.
     */
    val hasAnimatedEffect: Boolean
        get() = glow > 0f || fog > 0f || rain > 0f || surf > 0f || sparkle > 0f ||
            leaves > 0f || fireflies > 0f || stars > 0f || ripple > 0f || dust > 0f ||
            drift > 0f || spin > 0f || fall > 0f || flicker > 0f || traffic > 0f ||
            glass > 0f || wind > 0f || petals > 0f || snow > 0f || fireworks > 0f ||
            mist > 0f || hover > 0f

    /** Animation check driven by `/api/shader`'s `animatedKeys` (covers future OTA effects too). */
    fun hasAnimatedEffect(animatedKeys: Set<String>): Boolean {
        if (hasAnimatedEffect) return true
        for (key in animatedKeys) {
            val v = numericValue(key) ?: continue
            if (v > 0f) return true
        }
        return false
    }

    /** Looks up a numeric config value by JSON key (known typed field or dynamic extra). */
    fun numericValue(key: String): Float? = when (key) {
        "movement" -> movement
        "zoom" -> zoom
        "smoothing" -> smoothing
        "spring" -> spring
        "vertical" -> vertical
        "sensitivity" -> sensitivity
        "focusDepth" -> focusDepth
        "dof" -> dof
        "sheen" -> sheen
        "glow" -> glow
        "fog" -> fog
        "rain" -> rain
        "surf" -> surf
        "sparkle" -> sparkle
        "leaves" -> leaves
        "fireflies" -> fireflies
        "stars" -> stars
        "light" -> light
        "ripple" -> ripple
        "dust" -> dust
        "drift" -> drift
        "spin" -> spin
        "spinAngle" -> spinAngle
        "fall" -> fall
        "flicker" -> flicker
        "traffic" -> traffic
        "flare" -> flare
        "glass" -> glass
        "wind" -> wind
        "petals" -> petals
        "snow" -> snow
        "snowFront" -> snowFront
        "frost" -> frost
        "fireworks" -> fireworks
        "midnight" -> midnight
        "clock" -> clock
        "mist" -> mist
        "drone" -> drone
        "overcharge" -> overcharge
        "lantern" -> lantern
        "puddles" -> puddles
        "hover" -> hover
        "engine" -> engine
        "boost" -> boost
        "paint" -> paint
        "unlockZoom" -> unlockZoom
        "focusX" -> focusX
        "focusY" -> focusY
        else -> extraFloats[key]
    }

    /** Looks up a vec2/vec4 config value by JSON key (known typed field or dynamic extra). */
    fun arrayValue(key: String): FloatArray? = when (key) {
        "spinArea" -> floatArrayOf(spinArea.x0, spinArea.y0, spinArea.x1, spinArea.y1)
        "fallArea" -> floatArrayOf(fallArea.x0, fallArea.y0, fallArea.x1, fallArea.y1)
        "glassArea" -> floatArrayOf(glassArea.x0, glassArea.y0, glassArea.x1, glassArea.y1)
        "windArea" -> floatArrayOf(windArea.x0, windArea.y0, windArea.x1, windArea.y1)
        "frostArea" -> floatArrayOf(frostArea.x0, frostArea.y0, frostArea.x1, frostArea.y1)
        "clockArea" -> floatArrayOf(clockArea.x0, clockArea.y0, clockArea.x1, clockArea.y1)
        "mistArea" -> floatArrayOf(mistArea.x0, mistArea.y0, mistArea.x1, mistArea.y1)
        "powerArea" -> floatArrayOf(powerArea.x0, powerArea.y0, powerArea.x1, powerArea.y1)
        "lanternArea" -> floatArrayOf(lanternArea.x0, lanternArea.y0, lanternArea.x1, lanternArea.y1)
        "puddleArea" -> floatArrayOf(puddleArea.x0, puddleArea.y0, puddleArea.x1, puddleArea.y1)
        "carArea" -> floatArrayOf(carArea.x0, carArea.y0, carArea.x1, carArea.y1)
        "flareAt" -> floatArrayOf(flareAt.x, flareAt.y)
        else -> extraArrays[key]
    }

    /** All config keys that can map dynamically to shader uniforms (`u<Key>`). */
    fun dynamicUniformKeys(): Set<String> = KNOWN_UNIFORM_KEYS + extraFloats.keys + extraArrays.keys

    /** True when any Dec 27-28 cybercity interactive effect is enabled. */
    val hasCybercityTouch: Boolean
        get() = mist > 0f || drone > 0f || overcharge > 0f || lantern > 0f || puddles > 0f ||
            (hover > 0f && (engine > 0f || boost > 0f || paint > 0f))

    /** Converts `carLights` (5 top-left points) to texture UV (`vec2[5]`, v up). */
    fun carLightsUniform(): FloatArray {
        val out = FloatArray(10)
        for (i in 0 until 5) {
            val idx = i * 2
            val x = carLights.getOrElse(idx) { DEFAULT_CAR_LIGHTS[idx] }
            val y = carLights.getOrElse(idx + 1) { DEFAULT_CAR_LIGHTS[idx + 1] }
            out[idx] = x
            out[idx + 1] = 1f - y
        }
        return out
    }

    /** True when the wallpaper enables day/night swiping (`dayNight > 0`). */
    val hasDayNight: Boolean
        get() = (numericValue("dayNight") ?: 0f) > 0f

    /** True when the wallpaper accepts touch input (frost, fireworks, day/night, or cybercity effects). */
    val hasInteractiveTouch: Boolean
        get() = frost > 0f || fireworks > 0f || hasDayNight || hasCybercityTouch

    /** True when any key in [keys] has a positive numeric value (typed field or dynamic extra). */
    fun hasAnyPositive(keys: Set<String>): Boolean {
        for (key in keys) {
            val v = numericValue(key) ?: continue
            if (v > 0f) return true
        }
        return false
    }

    /** True when any wipe-channel key declared by `/api/shader` is enabled in this config. */
    fun hasWipeTouch(metadata: ShaderMetadata): Boolean = hasAnyPositive(metadata.wipeKeys)

    /** True when any burst-channel key declared by `/api/shader` is enabled in this config. */
    fun hasBurstTouch(metadata: ShaderMetadata): Boolean = hasAnyPositive(metadata.burstKeys)

    /** True when any live-pointer key declared by `/api/shader` is enabled in this config. */
    fun hasPointerTouch(metadata: ShaderMetadata): Boolean = hasAnyPositive(metadata.touchKeys)

    /** True when any clock-input key declared by `/api/shader` is enabled in this config. */
    fun hasClockInput(metadata: ShaderMetadata): Boolean = hasAnyPositive(metadata.clockKeys)

    /** True when any interactive touch channel declared by `/api/shader` is enabled. */
    fun hasInteractiveTouch(metadata: ShaderMetadata): Boolean =
        hasWipeTouch(metadata) || hasBurstTouch(metadata) || hasPointerTouch(metadata) ||
            hasDayNight || hasCybercityTouch

    /** Resolves a tuning float: pack config value -> shader metadata default -> hardcoded fallback. */
    fun floatValue(key: String, metadata: ShaderMetadata, fallback: Float): Float {
        val v = numericValue(key) ?: metadata.defaults[key] ?: fallback
        return if (v.isFinite()) v else fallback
    }

    /** `uFit`: 1 = smart, 0 = cover. */
    val fitUniform: Float get() = if (smartFit) 1f else 0f

    /** `uFocus`: the shader's texture UV has (0,0) at the bottom-left, so y is flipped. */
    val focusUniformX: Float get() = focusX
    val focusUniformY: Float get() = 1f - focusY

    /** `uSubject`: `vec4(x0, 1 - y1, x1, 1 - y0)`, for the same reason. */
    val subjectUniform: FloatArray
        get() = floatArrayOf(subject.x0, 1f - subject.y1, subject.x1, 1f - subject.y0)

    /** `uSpinAngle`: degrees clockwise on screen -> radians counter-clockwise in texture UV. */
    val spinAngleUniform: Float get() = (-spinAngle * Math.PI.toFloat()) / 180f

    val flareAtUniformX: Float get() = flareAt.x
    val flareAtUniformY: Float get() = 1f - flareAt.y

    /**
     * Largest shift of any pixel vs. the margin the zoom leaves at each edge.
     * Mirrors `maxShift` / `edgeCheck` in `lib/motion.ts`.
     */
    val maxShift: Float
        get() {
            val fd = focusDepth.coerceIn(0f, 1f)
            return movement * maxOf(fd, 1f - fd)
        }
    val edgeMargin: Float get() = (1f - 1f / zoom) / 2f
    val edgeSafe: Boolean get() = maxShift <= edgeMargin

    /** The smallest zoom that keeps this movement off the edges (`minZoom` in `lib/motion.ts`). */
    val minZoom: Float
        get() {
            val denom = 1f - 2f * maxShift
            if (denom <= 0.001f) return Float.POSITIVE_INFINITY
            return ceil((1f / denom) * 1000f) / 1000f
        }

    /** The same shape the web repo's config.json uses, so values move both ways. */
    fun toJson(): JSONObject = JSONObject().apply {
        put("movement", movement.round())
        put("zoom", zoom.round())
        put("smoothing", smoothing.round())
        put("spring", spring.round())
        put("autoSway", autoSway)
        put("vertical", vertical.round())
        put("sensitivity", sensitivity.round())
        put("focusDepth", focusDepth.round())
        put("dof", dof.round())
        put("sheen", sheen.round())
        put("glow", glow.round())
        put("fog", fog.round())
        put("rain", rain.round())
        put("surf", surf.round())
        put("sparkle", sparkle.round())
        put("leaves", leaves.round())
        put("fireflies", fireflies.round())
        put("stars", stars.round())
        put("light", light.round())
        put("ripple", ripple.round())
        put("dust", dust.round())
        put("drift", drift.round())
        put("spin", spin.round())
        put("spinArea", spinArea.toJsonArray())
        put("spinAngle", spinAngle.round())
        put("fall", fall.round())
        put("fallArea", fallArea.toJsonArray())
        put("flicker", flicker.round())
        put("traffic", traffic.round())
        put("flare", flare.round())
        put("flareAt", flareAt.toJsonArray())
        put("glass", glass.round())
        put("glassArea", glassArea.toJsonArray())
        put("wind", wind.round())
        put("windArea", windArea.toJsonArray())
        put("petals", petals.round())
        put("snow", snow.round())
        put("snowFront", snowFront.round())
        put("frost", frost.round())
        put("frostArea", frostArea.toJsonArray())
        put("fireworks", fireworks.round())
        put("midnight", midnight.round())
        put("clock", clock.round())
        put("clockArea", clockArea.toJsonArray())
        put("mist", mist.round())
        put("mistArea", mistArea.toJsonArray())
        put("drone", drone.round())
        put("overcharge", overcharge.round())
        put("powerArea", powerArea.toJsonArray())
        put("lantern", lantern.round())
        put("lanternArea", lanternArea.toJsonArray())
        put("puddles", puddles.round())
        put("puddleArea", puddleArea.toJsonArray())
        put("hover", hover.round())
        put("carArea", carArea.toJsonArray())
        put(
            "carLights",
            JSONArray().apply {
                carLights.forEach { put(it.round()) }
            },
        )
        put("engine", engine.round())
        put("boost", boost.round())
        put("paint", paint.round())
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
        extraFloats.forEach { (k, v) -> put(k, v.round()) }
        extraArrays.forEach { (k, arr) ->
            put(
                k,
                JSONArray().apply {
                    arr.forEach { put(it.round()) }
                },
            )
        }
    }

    fun toPrettyJson(): String = toJson().toString(2)

    companion object {
        private const val TAG = "WallpaperConfig"

        /** Length of the unlock-zoom animation, in ms. */
        const val UNLOCK_ZOOM_MS = 900f

        val DEFAULT_CAR_LIGHTS: List<Float> = listOf(
            0.2f, 0.65f,
            0.5f, 0.7f,
            0.8f, 0.65f,
            0.4f, 0.6f,
            0.7f, 0.6f,
        )

        /**
         * `uUnlock` `ms` after the wallpaper appears: `1 + unlockZoom * (1 - t)^3`,
         * easing out to 1 (ANDROID_HANDOFF.md section 4).
         */
        fun unlockZoomFactor(unlockZoom: Float, ms: Float): Float {
            if (unlockZoom <= 0f) return 1f
            val t = (ms / UNLOCK_ZOOM_MS).coerceIn(0f, 1f)
            val remaining = 1f - t
            return 1f + unlockZoom * remaining * remaining * remaining
        }

        /**
         * The pack's config, cache-first (`filesDir/wallpapers/<id>/config.json` before
         * bundled `assets/wallpapers/<id>/config.json`).
         */
        fun forPack(context: Context, packId: String): WallpaperConfig {
            val path = WallpaperPacks.configPath(packId)
            val text = try {
                WallpaperPacks.openPackStream(context, path).use { it.readBytes().decodeToString() }
            } catch (e: Exception) {
                Log.w(TAG, "no $path, using the defaults", e)
                return WallpaperConfig()
            }
            return parse(text, WallpaperConfig())
        }

        /**
         * The pack's shipped config, straight from the web repo's `config.json`.
         *
         * Shipping the file itself rather than hardcoding the numbers here is what keeps
         * the two sides from drifting apart.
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
            spring = json.float("spring", base.spring),
            autoSway = json.optBoolean("autoSway", base.autoSway),
            vertical = json.float("vertical", base.vertical),
            sensitivity = json.float("sensitivity", base.sensitivity),
            focusDepth = json.float("focusDepth", base.focusDepth),
            dof = json.float("dof", base.dof),
            sheen = json.float("sheen", base.sheen),
            glow = json.float("glow", base.glow),
            fog = json.float("fog", base.fog),
            rain = json.float("rain", base.rain),
            surf = json.float("surf", base.surf),
            sparkle = json.float("sparkle", base.sparkle),
            leaves = json.float("leaves", base.leaves),
            fireflies = json.float("fireflies", base.fireflies),
            stars = json.float("stars", base.stars),
            light = json.float("light", base.light),
            ripple = json.float("ripple", base.ripple),
            dust = json.float("dust", base.dust),
            drift = json.float("drift", base.drift),
            spin = json.float("spin", base.spin),
            spinArea = json.area("spinArea", base.spinArea),
            spinAngle = json.float("spinAngle", base.spinAngle),
            fall = json.float("fall", base.fall),
            fallArea = json.area("fallArea", base.fallArea),
            flicker = json.float("flicker", base.flicker),
            traffic = json.float("traffic", base.traffic),
            flare = json.float("flare", base.flare),
            flareAt = json.point("flareAt", base.flareAt),
            glass = json.float("glass", base.glass),
            glassArea = json.area("glassArea", base.glassArea),
            wind = json.float("wind", base.wind),
            windArea = json.area("windArea", base.windArea),
            petals = json.float("petals", base.petals),
            snow = json.float("snow", base.snow),
            snowFront = json.float("snowFront", base.snowFront),
            frost = json.float("frost", base.frost),
            frostArea = json.area("frostArea", base.frostArea),
            fireworks = json.float("fireworks", base.fireworks),
            midnight = json.float("midnight", base.midnight),
            clock = json.float("clock", base.clock),
            clockArea = json.area("clockArea", base.clockArea),
            mist = json.float("mist", base.mist),
            mistArea = json.area("mistArea", base.mistArea),
            drone = json.float("drone", base.drone),
            overcharge = json.float("overcharge", base.overcharge),
            powerArea = json.area("powerArea", base.powerArea),
            lantern = json.float("lantern", base.lantern),
            lanternArea = json.area("lanternArea", base.lanternArea),
            puddles = json.float("puddles", base.puddles),
            puddleArea = json.area("puddleArea", base.puddleArea),
            hover = json.float("hover", base.hover),
            carArea = json.area("carArea", base.carArea),
            carLights = json.optJSONArray("carLights")
                ?.takeIf { it.length() == 10 }
                ?.let { arr ->
                    List(10) { i ->
                        arr.optDouble(i, base.carLights.getOrElse(i) { DEFAULT_CAR_LIGHTS[i] }.toDouble()).toFloat()
                    }
                }
                ?: base.carLights,
            engine = json.float("engine", base.engine),
            boost = json.float("boost", base.boost),
            paint = json.float("paint", base.paint),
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
            extraFloats = mergeExtraFloats(json, base.extraFloats),
            extraArrays = mergeExtraArrays(json, base.extraArrays),
        )

        private val KNOWN_UNIFORM_KEYS = setOf(
            "movement", "zoom", "focusDepth", "dof",
            "sheen", "glow", "fog", "rain", "surf", "sparkle", "leaves", "fireflies", "stars",
            "light", "ripple", "dust", "drift", "spin", "spinArea", "spinAngle",
            "fall", "fallArea", "flicker", "traffic", "flare", "flareAt",
            "glass", "glassArea", "wind", "windArea", "petals",
            "snow", "snowFront", "frost", "frostArea", "clock", "clockArea",
            "mist", "mistArea", "powerArea", "lanternArea", "puddleArea", "hover", "carArea",
        )

        private val KNOWN_ALL_KEYS = KNOWN_UNIFORM_KEYS + setOf(
            "smoothing", "spring", "autoSway", "vertical", "sensitivity",
            "fireworks", "midnight", "unlockZoom", "focusX", "focusY", "fit", "subject",
            "drone", "overcharge", "lantern", "puddles", "carLights", "engine", "boost", "paint",
        )

        private fun mergeExtraFloats(json: JSONObject, base: Map<String, Float>): Map<String, Float> {
            val out = if (base.isEmpty()) mutableMapOf() else base.toMutableMap()
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (key in KNOWN_ALL_KEYS) continue
                val value = json.opt(key)
                if (value is Number) {
                    val f = value.toDouble().toFloat()
                    if (f.isFinite()) out[key] = f
                }
            }
            return if (out.isEmpty()) emptyMap() else out
        }

        private fun mergeExtraArrays(json: JSONObject, base: Map<String, FloatArray>): Map<String, FloatArray> {
            val out = if (base.isEmpty()) mutableMapOf() else base.toMutableMap()
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (key in KNOWN_ALL_KEYS) continue
                val arr = json.optJSONArray(key) ?: continue
                if (arr.length() !in 2..4) continue
                val floats = FloatArray(arr.length())
                var valid = true
                for (i in 0 until arr.length()) {
                    val v = arr.optDouble(i, Double.NaN)
                    if (v.isNaN() || v.isInfinite()) {
                        valid = false
                        break
                    }
                    floats[i] = v.toFloat()
                }
                if (valid) out[key] = floats
            }
            return if (out.isEmpty()) emptyMap() else out
        }

        private fun JSONObject.float(name: String, fallback: Float) =
            optDouble(name, fallback.toDouble()).toFloat()

        private fun JSONObject.area(name: String, fallback: Area): Area {
            val arr = optJSONArray(name)?.takeIf { it.length() == 4 } ?: return fallback
            return Area(
                x0 = arr.optDouble(0, fallback.x0.toDouble()).toFloat(),
                y0 = arr.optDouble(1, fallback.y0.toDouble()).toFloat(),
                x1 = arr.optDouble(2, fallback.x1.toDouble()).toFloat(),
                y1 = arr.optDouble(3, fallback.y1.toDouble()).toFloat(),
            )
        }

        private fun JSONObject.point(name: String, fallback: Point): Point {
            val arr = optJSONArray(name)?.takeIf { it.length() == 2 } ?: return fallback
            return Point(
                x = arr.optDouble(0, fallback.x.toDouble()).toFloat(),
                y = arr.optDouble(1, fallback.y.toDouble()).toFloat(),
            )
        }

        /** Keeps exported JSON readable instead of writing 0.07000000104308128. */
        private fun Float.round(): Double = Math.round(this * 1000.0) / 1000.0
    }
}
