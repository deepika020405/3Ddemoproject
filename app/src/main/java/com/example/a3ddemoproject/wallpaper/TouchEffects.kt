package com.example.a3ddemoproject.wallpaper

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.ceil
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
        val smart = config.smartFit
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

    /** True while wiped frost is still refreezing or any firework is charging/active. */
    val isAnimating: Boolean
        get() = wiped || wipeDirty || charge != null || bursts.any { it.size > 0f }

    /** Clears wiped frost and active bursts (call when switching packs). */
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
    }

    /** Finger on the glass at `p`: wipes from the last point to here. */
    fun wipeTo(p: Point) {
        val from = lastWipe ?: p
        val steps = max(
            1,
            ceil(hypot(p.x - from.x, (p.y - from.y) * 2f) / (FINGER * 0.4f)).toInt(),
        )
        for (i in 1..steps) {
            val t = i.toFloat() / steps.toFloat()
            stamp(from.x + (p.x - from.x) * t, from.y + (p.y - from.y) * t)
        }
        lastWipe = p
    }

    fun endWipe() {
        lastWipe = null
    }

    /** Finger down on the sky: a spark that grows while it is held. */
    fun startCharge(p: Point, nowMs: Long) {
        charge = Charge(at = p, sinceMs = nowMs, slot = nextSlot)
        nextSlot = (nextSlot + 1) % MAX_BURSTS
    }

    fun moveCharge(p: Point) {
        charge?.at = p
    }

    /** Finger up: bursts right under the finger, bigger the longer it was held. */
    fun releaseCharge(nowMs: Long) {
        val c = charge ?: return
        val held = ((nowMs - c.sinceMs).toFloat() / CHARGE_MS).coerceIn(0f, 1f)
        bursts[c.slot] = Burst(
            x = c.at.x,
            y = c.at.y,
            age = FW_RISE,
            size = MIN_SIZE + (MAX_SIZE - MIN_SIZE) * held,
        )
        charge = null
    }

    /** Touch cancelled by the launcher/system gesture: leaves no spark hanging. */
    fun cancel() {
        charge?.let { bursts[it.slot].size = 0f }
        charge = null
        lastWipe = null
    }

    /**
     * Call once per frame. Returns true when [wipe] changed (or needs initial upload)
     * and must be uploaded to `uWipe`.
     */
    fun update(dt: Float, nowMs: Long): Boolean {
        val activeCharge = charge
        for (i in bursts.indices) {
            val b = bursts[i]
            if (activeCharge != null && activeCharge.slot == i) {
                val held = ((nowMs - activeCharge.sinceMs).toFloat() / CHARGE_MS).coerceIn(0f, 1f)
                b.x = activeCharge.at.x
                b.y = activeCharge.at.y
                b.age = -0.05f - 0.95f * held
                b.size = 1f
            } else if (b.size > 0f) {
                b.age += dt
                if (b.age > FW_RISE + FW_LIFE) {
                    b.size = 0f
                }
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
        val drop = dt / REFREEZE_SECONDS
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

    private fun stamp(x: Float, y: Float) {
        wiped = true
        wipeDirty = true
        val x0 = max(0, floor((x - FINGER) * WIPE_W).toInt())
        val x1 = min(WIPE_W - 1, ceil((x + FINGER) * WIPE_W).toInt())
        val y0 = max(0, floor((y - FINGER / 2f) * WIPE_H).toInt())
        val y1 = min(WIPE_H - 1, ceil((y + FINGER / 2f) * WIPE_H).toInt())
        for (j in y0..y1) {
            val dy = ((j + 0.5f) / WIPE_H - y) * 2f
            val row = j * WIPE_W
            for (i in x0..x1) {
                val dx = (i + 0.5f) / WIPE_W - x
                val d = hypot(dx, dy) / FINGER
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
        const val MIDNIGHT_MINUTES = 5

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
        data class Move(val sx: Float, val sy: Float) : Event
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

    fun drainTo(
        effects: TouchEffects,
        config: WallpaperConfig,
        offsetX: Float,
        offsetY: Float,
        screenAspect: Float,
        imageAspect: Float,
    ) {
        val batch = synchronized(lock) {
            if (queue.isEmpty()) return
            ArrayList(queue).also { queue.clear() }
        }
        for (event in batch) {
            when (event) {
                is Event.Down -> {
                    if (config.frost > 0f) {
                        effects.wipeTo(
                            TouchEffects.touchToImage(
                                event.sx,
                                event.sy,
                                TouchEffects.FROST_DEPTH,
                                offsetX,
                                offsetY,
                                screenAspect,
                                imageAspect,
                                config,
                            ),
                        )
                    }
                    if (config.fireworks > 0f) {
                        effects.startCharge(
                            TouchEffects.touchToImage(
                                event.sx,
                                event.sy,
                                TouchEffects.FIREWORK_DEPTH,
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
                    if (config.frost > 0f) {
                        effects.wipeTo(
                            TouchEffects.touchToImage(
                                event.sx,
                                event.sy,
                                TouchEffects.FROST_DEPTH,
                                offsetX,
                                offsetY,
                                screenAspect,
                                imageAspect,
                                config,
                            ),
                        )
                    }
                    if (config.fireworks > 0f) {
                        effects.moveCharge(
                            TouchEffects.touchToImage(
                                event.sx,
                                event.sy,
                                TouchEffects.FIREWORK_DEPTH,
                                offsetX,
                                offsetY,
                                screenAspect,
                                imageAspect,
                                config,
                            ),
                        )
                    }
                }
                is Event.Up -> {
                    effects.endWipe()
                    effects.releaseCharge(event.atMs)
                }
                Event.Cancel -> effects.cancel()
            }
        }
    }
}
