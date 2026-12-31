package com.example.a3ddemoproject.wallpaper

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure Kotlin port of `lib/interact.ts` and `cropWindow` from `lib/crop.ts`.
 *
 * No Android/GL dependencies so it stays unit-testable on the JVM.
 * Points are in image UV with v running up (`(0, 0)` = bottom-left), matching `parallax.frag`.
 */
object WallpaperFraming {

    data class Rect(val x: Float, val y: Float, val w: Float, val h: Float)

    data class Cover(val x: Float, val y: Float)

    /** `uCover` in the shader: the share of the image width/height that fills the screen at zoom 1. */
    fun cover(screenAspect: Float, imageAspect: Float): Cover =
        if (screenAspect > imageAspect) {
            Cover(1f, imageAspect / screenAspect)
        } else {
            Cover(screenAspect / imageAspect, 1f)
        }

    /**
     * The visible part of the image at rest (top-down UV, matching `cropWindow` in `lib/crop.ts`).
     * With `fit = "smart"` the window may extend past `0..1` where the shader draws blurred fill.
     */
    fun cropWindow(
        screenAspect: Float,
        imageAspect: Float,
        config: WallpaperConfig,
        unlock: Float = 1f,
    ): Rect {
        val safeZoom = max(config.zoom, 0.001f)
        val safeUnlock = max(unlock, 0.001f)
        val c = cover(screenAspect, imageAspect)
        val smart = config.smartFit && config.hover <= 0f
        val s = config.subject
        val shift = config.maxShift

        var winX = c.x / safeZoom
        var winY = c.y / safeZoom
        val keepLoX = max(s.x0 - shift, 0f)
        val keepLoY = max(s.y0 - shift, 0f)
        val keepHiX = min(s.x1 + shift, 1f)
        val keepHiY = min(s.y1 + shift, 1f)
        val zoomOut = if (smart) {
            max(1f, max((keepHiX - keepLoX) / winX, (keepHiY - keepLoY) / winY))
        } else {
            1f
        }
        winX = (winX * zoomOut) / safeUnlock
        winY = (winY * zoomOut) / safeUnlock
        val halfX = 0.5f * winX
        val halfY = 0.5f * winY

        val limitX = min(halfX + shift, 0.5f)
        val limitY = min(halfY + shift, 0.5f)
        var centerX = config.focusX.coerceIn(limitX, 1f - limitX)
        var centerY = config.focusY.coerceIn(limitY, 1f - limitY)
        if (smart) {
            centerX = keep(centerX, keepLoX, keepHiX, halfX)
            centerY = keep(centerY, keepLoY, keepHiY, halfY)
        }
        return Rect(centerX - halfX, centerY - halfY, winX, winY)
    }

    private fun keep(v: Float, k0: Float, k1: Float, half: Float): Float {
        val lo = k1 - half
        val hi = k0 + half
        return if (lo > hi) 0.5f * (k0 + k1) else v.coerceIn(lo, hi)
    }
}

class TouchEffects {

    data class Point(val x: Float, val y: Float)

    /** Per-pack / per-shader channel tuning resolved from `config.json` and `/api/shader`. */
    data class Params(
        val wipeRefreezeSec: Float = REFREEZE_SECONDS,
        val wipeRadius: Float = FINGER,
        val burstRiseSec: Float = FW_RISE,
        val burstLifeSec: Float = FW_LIFE,
        val burstChargeMs: Float = CHARGE_MS,
    )

    /** `x, y` in image UV (v up); `age` `< 0` while charging; `size == 0` = unused. */
    data class Burst(
        var x: Float = 0f,
        var y: Float = 0f,
        var age: Float = 0f,
        var size: Float = 0f,
    )

    private data class Charge(var at: Point, val sinceMs: Long, val slot: Int)

    /** Wipe mask bytes (`uWipe`): 0 = frost, 255 = wiped clear. Row 0 = bottom of the image. */
    val wipe: ByteArray = ByteArray(WIPE_W * WIPE_H)

    val bursts: Array<Burst> = Array(MAX_BURSTS) { Burst() }

    private val level: FloatArray = FloatArray(WIPE_W * WIPE_H)
    private var wiped = false
    private var wipeDirty = true
    private var lastWipe: Point? = null
    private var charge: Charge? = null
    private var nextSlot = 0

    // Live pointer state for `uTouch = (x, y, presence, age)` and `uTouchVel = (vx, vy)`.
    private var pointerActive = false
    private var pointerX = 0f
    private var pointerY = 0f
    private var pointerDown = 0f
    private var pointerAge = 0f
    private var pointerVelX = 0f
    private var pointerVelY = 0f
    private var pointerLastMs = 0L

    // Day/night swipe state for `uTimeOfDay` (-1 = night, 0 = sunset, +1 = day).
    var timeOfDay: Float = 0f
        private set
    var timeTarget: Float = 0f
        private set
    private var daySwipe: Point? = null

    /** True while wiped frost is refreezing, a burst is active, the pointer is down/fading, or day/night is easing. */
    val isAnimating: Boolean
        get() = wiped || wipeDirty || charge != null || pointerActive || pointerDown > 0f ||
            abs(timeTarget - timeOfDay) > 0f ||
            bursts.any { it.size > 0f }

    /** Clears wiped mask, active bursts, live pointer, and day/night state (call when switching packs). */
    fun reset() {
        level.fill(0f)
        wipe.fill(0)
        wiped = false
        wipeDirty = true
        lastWipe = null
        charge = null
        nextSlot = 0
        for (i in bursts.indices) {
            bursts[i].x = 0f
            bursts[i].y = 0f
            bursts[i].age = 0f
            bursts[i].size = 0f
        }
        clearPointer()
        timeOfDay = 0f
        timeTarget = 0f
        daySwipe = null
    }

    /** Finger on the glass/trail layer at `p`: wipes from the last point to here. */
    fun wipeTo(p: Point, radius: Float = FINGER) {
        val safeRadius = radius.coerceIn(0.01f, 0.4f)
        val from = lastWipe ?: p
        val steps = max(
            1,
            ceil(hypot(p.x - from.x, (p.y - from.y) * 2f) / (safeRadius * 0.4f)).toInt(),
        )
        for (i in 1..steps) {
            val t = i.toFloat() / steps.toFloat()
            stamp(from.x + (p.x - from.x) * t, from.y + (p.y - from.y) * t, safeRadius)
        }
        lastWipe = p
    }

    fun endWipe() {
        lastWipe = null
    }

    /** Finger down for a tap/hold burst slot. Picks an empty or weakest burst slot so taps don't cut off a charged hold. */
    fun startCharge(p: Point, nowMs: Long, params: Params = DEFAULT_PARAMS) {
        val slot = weakestSlot(params)
        charge = Charge(at = p, sinceMs = nowMs, slot = slot)
        nextSlot = (slot + 1) % MAX_BURSTS
    }

    fun moveCharge(p: Point) {
        charge?.at = p
    }

    /** Drops any in-progress burst charge without firing (used by cancel and day/night swipes). */
    fun dropCharge() {
        charge?.let { bursts[it.slot].size = 0f }
        charge = null
    }

    /** Finger up: bursts right under the finger, bigger the longer it was held. */
    fun releaseCharge(nowMs: Long, params: Params = DEFAULT_PARAMS) {
        val c = charge ?: return
        val chargeMs = max(params.burstChargeMs, 1f)
        val held = ((nowMs - c.sinceMs).toFloat() / chargeMs).coerceIn(0f, 1f)
        bursts[c.slot] = Burst(
            x = c.at.x,
            y = c.at.y,
            age = max(0f, params.burstRiseSec),
            size = MIN_SIZE + (MAX_SIZE - MIN_SIZE) * held,
        )
        charge = null
    }

    /** Begins tracking a day/night swipe in screen coordinates (`0..1` top-left). */
    fun startDaySwipe(sx: Float, sy: Float) {
        daySwipe = Point(sx, sy)
    }

    /** Advances day/night swipe tracking; triggers once per drag and drops any pending burst charge. */
    fun moveDaySwipe(sx: Float, sy: Float) {
        val start = daySwipe ?: return
        val dx = sx - start.x
        val dy = sy - start.y
        if (abs(dx) < DAY_SWIPE_MIN && abs(dy) < DAY_SWIPE_MIN) return
        val dir = if (abs(dx) >= abs(dy)) {
            if (dx > 0f) 1f else -1f
        } else {
            // Screen y grows downward: down -> night (-1), up -> day (+1).
            if (dy > 0f) -1f else 1f
        }
        swipeDay(dir)
        daySwipe = null
    }

    /** Steps `timeTarget` toward day (`+1`) or night (`-1`) and drops the burst a tap would have fired. */
    fun swipeDay(dir: Float) {
        val step = if (dir > 0f) 1f else -1f
        timeTarget = (timeTarget + step).coerceIn(-1f, 1f)
        dropCharge()
    }

    fun endDaySwipe() {
        daySwipe = null
    }

    /** Live pointer down (`uTouch = (x, y, presence, 0)`). */
    fun pointerDown(p: Point, nowMs: Long) {
        pointerActive = true
        pointerX = p.x
        pointerY = p.y
        pointerDown = 1f
        pointerAge = 0f
        pointerVelX = 0f
        pointerVelY = 0f
        pointerLastMs = nowMs
    }

    /** Live pointer move: updates position and smoothed UV/s velocity (`uTouchVel`). */
    fun pointerMove(p: Point, nowMs: Long) {
        if (!pointerActive) {
            pointerDown(p, nowMs)
            return
        }
        val dtSec = if (nowMs > pointerLastMs) (nowMs - pointerLastMs).toFloat() / 1000f else 0f
        if (dtSec > 0.001f) {
            val rawVx = ((p.x - pointerX) / dtSec).coerceIn(-MAX_POINTER_VEL, MAX_POINTER_VEL)
            val rawVy = ((p.y - pointerY) / dtSec).coerceIn(-MAX_POINTER_VEL, MAX_POINTER_VEL)
            pointerVelX += (rawVx - pointerVelX) * POINTER_VEL_SMOOTH
            pointerVelY += (rawVy - pointerVelY) * POINTER_VEL_SMOOTH
            pointerLastMs = nowMs
        }
        pointerX = p.x
        pointerY = p.y
    }

    /** Live pointer up: fades presence smoothly to 0 over [POINTER_FADE_SECONDS] while keeping `age` counting. */
    fun pointerUp() {
        if (!pointerActive) return
        pointerActive = false
    }

    /** Touch cancelled by the launcher/system gesture: leaves no burst hanging, fades `uTouch.z`, keeps `timeOfDay`. */
    fun cancel() {
        dropCharge()
        lastWipe = null
        daySwipe = null
        pointerUp()
    }

    /**
     * Call once per frame. Returns true when [wipe] changed (or needs initial upload)
     * and must be uploaded to `uWipe`.
     */
    fun update(dt: Float, nowMs: Long, params: Params = DEFAULT_PARAMS): Boolean {
        val activeCharge = charge
        val chargeMs = max(params.burstChargeMs, 1f)
        val totalLife = max(0f, params.burstRiseSec) + max(0.05f, params.burstLifeSec)
        for (i in bursts.indices) {
            val b = bursts[i]
            if (activeCharge != null && activeCharge.slot == i) {
                val held = ((nowMs - activeCharge.sinceMs).toFloat() / chargeMs).coerceIn(0f, 1f)
                b.x = activeCharge.at.x
                b.y = activeCharge.at.y
                b.age = -0.05f - 0.95f * held
                b.size = 1f
            } else if (b.size > 0f) {
                b.age += dt
                if (b.age > totalLife) {
                    b.size = 0f
                }
            }
        }

        if (pointerActive || pointerDown > 0f) {
            pointerAge += dt
            if (pointerActive) {
                pointerDown = 1f
            } else {
                pointerDown = max(0f, pointerDown - dt / POINTER_FADE_SECONDS)
            }
            val velDecay = exp(-dt * POINTER_VEL_DECAY)
            pointerVelX *= velDecay
            pointerVelY *= velDecay
            if (!pointerActive && pointerDown == 0f) {
                pointerVelX = 0f
                pointerVelY = 0f
                pointerLastMs = 0L
            }
        }

        val dayDiff = timeTarget - timeOfDay
        if (abs(dayDiff) > 0f) {
            val k = 1f - exp(-dt * DAY_EASE_RATE)
            timeOfDay += dayDiff * k
            if (abs(timeTarget - timeOfDay) < DAY_EPS) {
                timeOfDay = timeTarget
            }
        }

        if (!wiped) {
            if (wipeDirty) {
                wipeDirty = false
                return true
            }
            return false
        }

        var any = false
        val drop = dt / max(0.1f, params.wipeRefreezeSec)
        for (i in level.indices) {
            val v = level[i]
            if (v <= 0f) {
                wipe[i] = 0
                continue
            }
            val next = max(0f, v - drop)
            level[i] = next
            wipe[i] = (next * 255f).roundToInt().coerceIn(0, 255).toByte()
            any = true
        }
        wiped = any
        wipeDirty = false
        return true
    }

    /** Writes `uBursts` as 4 consecutive vec4s `(x, y, age, size)` into [out]. */
    fun copyBurstsTo(out: FloatArray) {
        for (i in bursts.indices) {
            val b = bursts[i]
            val o = i * 4
            out[o] = b.x
            out[o + 1] = b.y
            out[o + 2] = b.age
            out[o + 3] = b.size
        }
    }

    /** Writes `uTouch` `(x, y, down, age)` and `uTouchVel` `(vx, vy)`. */
    fun copyTouchTo(outTouch: FloatArray, outVel: FloatArray) {
        outTouch[0] = pointerX
        outTouch[1] = pointerY
        outTouch[2] = pointerDown
        outTouch[3] = pointerAge
        outVel[0] = pointerVelX
        outVel[1] = pointerVelY
    }

    private fun weakestSlot(params: Params): Int {
        for (i in bursts.indices) {
            if (bursts[i].size <= 0f) return i
        }
        val activeCharge = charge
        val totalLife = max(0f, params.burstRiseSec) + max(0.05f, params.burstLifeSec)
        var best = 0
        var bestScore = Float.MAX_VALUE
        for (i in bursts.indices) {
            if (activeCharge != null && activeCharge.slot == i) continue
            val b = bursts[i]
            val remaining = if (b.age < 0f) totalLife else max(0f, totalLife - b.age)
            val score = b.size * (remaining / totalLife)
            if (score < bestScore) {
                bestScore = score
                best = i
            }
        }
        return best
    }

    private fun clearPointer() {
        pointerActive = false
        pointerX = 0f
        pointerY = 0f
        pointerDown = 0f
        pointerAge = 0f
        pointerVelX = 0f
        pointerVelY = 0f
        pointerLastMs = 0L
    }

    private fun stamp(x: Float, y: Float, radius: Float) {
        wiped = true
        wipeDirty = true
        val x0 = max(0, floor((x - radius) * WIPE_W).toInt())
        val x1 = min(WIPE_W - 1, ceil((x + radius) * WIPE_W).toInt())
        val y0 = max(0, floor((y - radius / 2f) * WIPE_H).toInt())
        val y1 = min(WIPE_H - 1, ceil((y + radius / 2f) * WIPE_H).toInt())
        for (j in y0..y1) {
            val dy = ((j + 0.5f) / WIPE_H - y) * 2f
            val row = j * WIPE_W
            for (i in x0..x1) {
                val dx = (i + 0.5f) / WIPE_W - x
                val d = hypot(dx, dy) / radius
                val v = ((1f - d) * 2.5f).coerceIn(0f, 1f)
                if (v > level[row + i]) {
                    level[row + i] = v
                }
            }
        }
    }

    companion object {
        const val WIPE_W = 64
        const val WIPE_H = 128
        const val REFREEZE_SECONDS = 9f
        const val FINGER = 0.075f

        const val MAX_BURSTS = 4
        const val FW_RISE = 0.7f
        const val FW_LIFE = 2.4f
        const val CHARGE_MS = 1500f
        const val MIN_SIZE = 0.7f
        const val MAX_SIZE = 2f

        const val FROST_DEPTH = 0.65f
        const val FIREWORK_DEPTH = 0.02f
        const val DEFAULT_TOUCH_DEPTH = 0.5f
        const val MIDNIGHT_MINUTES = 5

        const val POINTER_FADE_SECONDS = 0.6f
        private const val POINTER_VEL_DECAY = 8f
        private const val POINTER_VEL_SMOOTH = 0.5f
        private const val MAX_POINTER_VEL = 10f

        const val DAY_SWIPE_MIN = 0.06f
        private const val DAY_EASE_RATE = 2.8f
        private const val DAY_EPS = 0.002f

        val DEFAULT_PARAMS = Params()

        /** Builds channel tuning params from pack `config.json` over `/api/shader` defaults. */
        fun paramsFrom(config: WallpaperConfig, metadata: ShaderMetadata): Params = Params(
            wipeRefreezeSec = config.floatValue("wipeRefreezeSec", metadata, REFREEZE_SECONDS)
                .coerceAtLeast(0.1f),
            wipeRadius = config.floatValue("wipeRadius", metadata, FINGER)
                .coerceIn(0.01f, 0.4f),
            burstRiseSec = config.floatValue("burstRiseSec", metadata, FW_RISE)
                .coerceAtLeast(0f),
            burstLifeSec = config.floatValue("burstLifeSec", metadata, FW_LIFE)
                .coerceAtLeast(0.1f),
            burstChargeMs = config.floatValue("burstChargeMs", metadata, CHARGE_MS)
                .coerceAtLeast(100f),
        )

        /**
         * Image point at `depth` under a touch at `(sx, sy)` (`0..1` from top-left).
         * Matches `touchToImage` in `lib/interact.ts`.
         */
        fun touchToImage(
            sx: Float,
            sy: Float,
            depth: Float,
            offsetX: Float,
            offsetY: Float,
            screenAspect: Float,
            imageAspect: Float,
            config: WallpaperConfig,
        ): Point {
            val view = WallpaperFraming.cropWindow(screenAspect, imageAspect, config)
            val k = config.movement * (depth - config.focusDepth)
            return Point(
                x = view.x + sx * view.w + offsetX * k,
                y = 1f - (view.y + sy * view.h) + offsetY * k,
            )
        }

        /** Hour, minute and second hands in turns (`0..1`, clockwise from 12) for `uClockHands`. */
        fun clockHands(cal: Calendar = Calendar.getInstance(TimeZone.getDefault())): FloatArray =
            clockHands(
                hour24 = cal.get(Calendar.HOUR_OF_DAY),
                minute = cal.get(Calendar.MINUTE),
                second = cal.get(Calendar.SECOND),
            )

        fun clockHands(hour24: Int, minute: Int, second: Int): FloatArray {
            val s = second.toFloat()
            val m = minute.toFloat() + s / 60f
            val h = (hour24 % 12).toFloat() + m / 60f
            return floatArrayOf(h / 12f, m / 60f, s / 60f)
        }

        /** Strength of `uFireworks` right now: `fireworks`, or `max(fireworks, midnight)` at 00:00-00:04. */
        fun fireworksNow(
            config: WallpaperConfig,
            cal: Calendar = Calendar.getInstance(TimeZone.getDefault()),
        ): Float = fireworksNow(
            config = config,
            hour24 = cal.get(Calendar.HOUR_OF_DAY),
            minute = cal.get(Calendar.MINUTE),
        )

        fun fireworksNow(config: WallpaperConfig, hour24: Int, minute: Int): Float {
            val isMidnight = hour24 == 0 && minute < MIDNIGHT_MINUTES
            return if (isMidnight) max(config.fireworks, config.midnight) else config.fireworks
        }
    }
}

/**
 * Thread-safe queue bridging UI-thread touch events to the GL thread so [TouchEffects]
 * and renderer state (`offset`, `surfaceAspect`, `imageAspect`) are only touched on one thread.
 */
class TouchInputQueue {

    sealed interface Event {
        data class Down(val sx: Float, val sy: Float, val atMs: Long) : Event
        data class Move(val sx: Float, val sy: Float, val atMs: Long = 0L) : Event
        data class Up(val atMs: Long) : Event
        data object Cancel : Event
    }

    private val lock = Any()
    private val queue = ArrayDeque<Event>()

    fun enqueue(event: Event) = synchronized(lock) {
        queue.addLast(event)
    }

    fun clear() = synchronized(lock) {
        queue.clear()
    }

    /** Atomically drains all queued events so multiple effect handlers can share one stream. */
    fun drainBatch(): List<Event> = synchronized(lock) {
        if (queue.isEmpty()) return emptyList()
        ArrayList(queue).also { queue.clear() }
    }

    /** Backwards-compatible overload using bundled defaults. */
    fun drainTo(
        effects: TouchEffects,
        config: WallpaperConfig,
        offsetX: Float,
        offsetY: Float,
        screenAspect: Float,
        imageAspect: Float,
    ) {
        drainTo(
            effects = effects,
            config = config,
            offsetX = offsetX,
            offsetY = offsetY,
            screenAspect = screenAspect,
            imageAspect = imageAspect,
            wipeEnabled = config.frost > 0f,
            burstEnabled = config.fireworks > 0f,
            pointerEnabled = false,
            wipeDepth = TouchEffects.FROST_DEPTH,
            burstDepth = TouchEffects.FIREWORK_DEPTH,
            pointerDepth = TouchEffects.DEFAULT_TOUCH_DEPTH,
            params = TouchEffects.DEFAULT_PARAMS,
        )
    }

    fun drainTo(
        effects: TouchEffects,
        config: WallpaperConfig,
        offsetX: Float,
        offsetY: Float,
        screenAspect: Float,
        imageAspect: Float,
        wipeEnabled: Boolean,
        burstEnabled: Boolean,
        pointerEnabled: Boolean,
        wipeDepth: Float,
        burstDepth: Float,
        pointerDepth: Float,
        params: TouchEffects.Params,
        dayNightEnabled: Boolean = false,
        preDrained: List<Event>? = null,
    ) {
        val batch = preDrained ?: drainBatch()
        if (batch.isEmpty()) return
        for (event in batch) {
            when (event) {
                is Event.Down -> {
                    if (dayNightEnabled) {
                        effects.startDaySwipe(event.sx, event.sy)
                    }
                    if (wipeEnabled) {
                        effects.wipeTo(
                            TouchEffects.touchToImage(
                                event.sx,
                                event.sy,
                                wipeDepth,
                                offsetX,
                                offsetY,
                                screenAspect,
                                imageAspect,
                                config,
                            ),
                            radius = params.wipeRadius,
                        )
                    }
                    if (burstEnabled) {
                        effects.startCharge(
                            TouchEffects.touchToImage(
                                event.sx,
                                event.sy,
                                burstDepth,
                                offsetX,
                                offsetY,
                                screenAspect,
                                imageAspect,
                                config,
                            ),
                            event.atMs,
                            params,
                        )
                    }
                    if (pointerEnabled) {
                        effects.pointerDown(
                            TouchEffects.touchToImage(
                                event.sx,
                                event.sy,
                                pointerDepth,
                                offsetX,
                                offsetY,
                                screenAspect,
                                imageAspect,
                                config,
                            ),
                            event.atMs,
                        )
                    }
                }
                is Event.Move -> {
                    if (dayNightEnabled) {
                        effects.moveDaySwipe(event.sx, event.sy)
                    }
                    if (wipeEnabled) {
                        effects.wipeTo(
                            TouchEffects.touchToImage(
                                event.sx,
                                event.sy,
                                wipeDepth,
                                offsetX,
                                offsetY,
                                screenAspect,
                                imageAspect,
                                config,
                            ),
                            radius = params.wipeRadius,
                        )
                    }
                    if (burstEnabled) {
                        effects.moveCharge(
                            TouchEffects.touchToImage(
                                event.sx,
                                event.sy,
                                burstDepth,
                                offsetX,
                                offsetY,
                                screenAspect,
                                imageAspect,
                                config,
                            ),
                        )
                    }
                    if (pointerEnabled) {
                        effects.pointerMove(
                            TouchEffects.touchToImage(
                                event.sx,
                                event.sy,
                                pointerDepth,
                                offsetX,
                                offsetY,
                                screenAspect,
                                imageAspect,
                                config,
                            ),
                            event.atMs,
                        )
                    }
                }
                is Event.Up -> {
                    effects.endDaySwipe()
                    effects.endWipe()
                    effects.releaseCharge(event.atMs, params)
                    effects.pointerUp()
                }
                Event.Cancel -> effects.cancel()
            }
        }
    }
}
