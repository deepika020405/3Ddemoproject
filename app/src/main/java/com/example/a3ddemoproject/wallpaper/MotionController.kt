package com.example.a3ddemoproject.wallpaper

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Turns device orientation into the smoothed `uOffset` the shader reads.
 *
 * Gravity is the authority: it says where the phone is actually pointing, so the
 * wallpaper holds its offset for as long as the phone is held there and returns to
 * centre only when the phone does. The gyroscope, when present, is layered on top
 * for immediacy — it reacts instantly but drifts, so gravity continuously corrects
 * it (a complementary filter).
 *
 * Both inputs are supplied in *screen* axes; see [ScreenAxes].
 */
class MotionController {

    /** Smoothed output: feed these to uOffset. */
    var offsetX = 0f
        private set
    var offsetY = 0f
        private set

    /** True while the offset is still travelling towards its target. */
    var isMoving = true
        private set

    /**
     * Fused tilt away from the rest pose, in degrees. +x = the screen's right edge has
     * swung away from the viewer, +y = its top edge has swung towards them.
     */
    private var tiltX = 0f
    private var tiltY = 0f

    /** Latest gravity reading, as the elevation of each screen axis above horizontal. */
    private var gravityX = 0f
    private var gravityY = 0f
    private var gravitySeen = false

    /** Last reading that was worth drawing a frame for, so slow drift still accumulates. */
    private var wakeX = 0f
    private var wakeY = 0f

    /** The pose the phone is habitually held in. Tilt is measured against this. */
    private var restX = 0f
    private var restY = 0f

    /** Smoothed rate of change of the fused tilt, deg/s — drives idle detection. */
    private var tiltSpeed = 0f

    private var swayWeight = 0f
    private var timeSec = 0f
    private var lastInputAtMs = -1L

    /** Spring mode: the spring's own position (before softLimit) and velocity. */
    private var springPosX = 0f
    private var springPosY = 0f
    private var springVelX = 0f
    private var springVelY = 0f

    /**
     * Absolute orientation, the primary input.
     *
     * Each axis is reduced to the elevation of that screen axis above the horizontal
     * plane. Unlike pitch/roll, that stays well-defined in every pose — including a
     * phone held upright, where roll about the gravity axis is simply unobservable.
     *
     * @return true if this reading moved far enough to be worth a frame.
     */
    fun onGravity(sx: Float, sy: Float, sz: Float): Boolean {
        val magnitude = sqrt(sx * sx + sy * sy + sz * sz)
        // Free fall, or a bogus reading: there is no "down" to measure against.
        if (magnitude < MIN_GRAVITY) return false

        val ax = elevationDeg(sx / magnitude)
        val ay = elevationDeg(sy / magnitude)
        gravityX = ax
        gravityY = ay

        if (!gravitySeen) {
            // Whatever pose the phone is in when the wallpaper appears is "centred".
            gravitySeen = true
            restX = ax
            restY = ay
            wakeX = ax
            wakeY = ay
            return true
        }

        val changed = abs(ax - wakeX) > GRAVITY_WAKE_DEG || abs(ay - wakeY) > GRAVITY_WAKE_DEG
        if (changed) {
            wakeX = ax
            wakeY = ay
        }
        return changed
    }

    /**
     * Optional: the gyroscope's rotation *speed*, in deg/s, already in screen axes.
     *
     * This only supplies the fast part of the motion — gravity pulls the result back
     * to the true orientation in [update], so any integration error is transient.
     *
     * @return true if the rotation was fast enough to be worth a frame.
     */
    fun onRotationRate(rateX: Float, rateY: Float, dt: Float): Boolean {
        val rx = if (abs(rateX) < GYRO_DEADZONE_DEG_S) 0f else rateX
        val ry = if (abs(rateY) < GYRO_DEADZONE_DEG_S) 0f else rateY
        if (rx == 0f && ry == 0f) return false
        tiltX = (tiltX + rx * dt).coerceIn(-TILT_RANGE_DEG, TILT_RANGE_DEG)
        tiltY = (tiltY + ry * dt).coerceIn(-TILT_RANGE_DEG, TILT_RANGE_DEG)
        return true
    }

    /** Advance by dt seconds and update the offset. Call once per frame, on the GL thread. */
    fun update(dt: Float, nowMs: Long, config: WallpaperConfig) {
        timeSec += dt
        if (lastInputAtMs < 0L) lastInputAtMs = nowMs

        val previousTiltX = tiltX
        val previousTiltY = tiltY

        if (gravitySeen) {
            // The rest pose follows how the phone is actually being held, slowly enough
            // to be imperceptible, so the effect keeps its full range whether the user is
            // sitting up or lying down — and so a long-held tilt eventually re-centres.
            val follow = 1f - exp(-dt / REST_FOLLOW_SECONDS)
            restX += (gravityX - restX) * follow
            restY += (gravityY - restY) * follow

            // Correct the gyro-integrated tilt towards what gravity says it really is.
            // With no gyroscope this is the only term, and the tilt simply eases into place.
            val pull = 1f - exp(-dt / FUSION_SECONDS)
            tiltX += ((gravityX - restX) - tiltX) * pull
            tiltY += ((gravityY - restY) - tiltY) * pull
        }

        // config "sensitivity": the higher it is, the less you tilt for the full effect.
        val range = TILT_RANGE_DEG / config.sensitivity.coerceIn(0.5f, 3f)
        val inputX = (tiltX / range).coerceIn(-1f, 1f)
        val inputY = (tiltY / range).coerceIn(-1f, 1f)

        // Idle detection runs on the fused tilt, so a slow, deliberate movement counts
        // as input even though no single sensor reading looks fast.
        if (dt > 0f) {
            val instant = hypot(tiltX - previousTiltX, tiltY - previousTiltY) / dt
            tiltSpeed += (instant - tiltSpeed) * (1f - exp(-dt / SPEED_SMOOTH_SECONDS))
        }
        if (tiltSpeed > ACTIVE_DEG_S) lastInputAtMs = nowMs

        // Fade to a slow figure-of-eight once input has been still. The weight itself is
        // eased, so resuming input fades the sway out instead of snapping away from it.
        val idleMs = (nowMs - lastInputAtMs).toFloat()
        val swayTarget = if (config.autoSway) {
            ((idleMs - IDLE_MS) / SWAY_FADE_MS).coerceIn(0f, 1f)
        } else {
            0f
        }
        swayWeight += (swayTarget - swayWeight) * (1f - exp(-dt / SWAY_BLEND_SECONDS))

        val swayX = sin(timeSec * 0.55f) * SWAY_X
        val swayY = sin(timeSec * 0.37f + 1.3f) * SWAY_Y
        var targetX = inputX * (1f - swayWeight) + swayX * swayWeight
        var targetY = inputY * (1f - swayWeight) + swayY * swayWeight

        // Up/down tilt is scaled down: mostly left/right motion feels calmer.
        targetY *= config.vertical.coerceIn(0f, 1f)

        if (config.spring > 0f) {
            stepSpring(targetX, targetY, dt, config)
            return
        }

        // Exponential easing, independent of frame rate: `smoothing` is the fraction of
        // the remaining distance covered in one 60 fps frame.
        val s = config.smoothing.coerceIn(0.001f, 1f)
        val a = 1f - (1f - s).pow(dt * 60f)
        offsetX += (targetX - offsetX) * a
        offsetY += (targetY - offsetY) * a
        // So switching to spring mode starts from here, at rest.
        springPosX = offsetX
        springPosY = offsetY
        springVelX = 0f
        springVelY = 0f

        isMoving = abs(targetX - offsetX) > SETTLED_EPSILON ||
            abs(targetY - offsetY) > SETTLED_EPSILON
    }

    /**
     * Damped spring towards `(targetX, targetY)` in fixed substeps (`stepSpring` in `lib/motion.ts`).
     */
    private fun stepSpring(targetX: Float, targetY: Float, dt: Float, config: WallpaperConfig) {
        val s = config.smoothing.coerceIn(0.001f, 0.999f)
        val tau = -1f / (60f * ln(1f - s))
        val omega = minOf(SPRING_SPEED / tau, SPRING_MAX_OMEGA)
        val omegaSq = omega * omega
        val damp = 2f * (1f - 0.8f * config.spring.coerceIn(0f, 1f)) * omega
        var left = dt
        while (left > 1e-6f) {
            val h = minOf(SPRING_STEP, left)
            left -= h
            springVelX += (omegaSq * (targetX - springPosX) - damp * springVelX) * h
            springVelY += (omegaSq * (targetY - springPosY) - damp * springVelY) * h
            springPosX += springVelX * h
            springPosY += springVelY * h
        }
        offsetX = softLimit(springPosX)
        offsetY = softLimit(springPosY)
        isMoving = abs(targetX - springPosX) > SETTLED_EPSILON ||
            abs(targetY - springPosY) > SETTLED_EPSILON ||
            abs(springVelX) > SETTLED_EPSILON ||
            abs(springVelY) > SETTLED_EPSILON
    }

    /** Elevation of a unit axis above horizontal, in degrees. */
    private fun elevationDeg(component: Float): Float =
        Math.toDegrees(asin(component.coerceIn(-1f, 1f).toDouble())).toFloat()

    companion object {
        /** Degrees of tilt away from the rest pose that give full offset (|offset| = 1). */
        const val TILT_RANGE_DEG = 25f

        /** How quickly the gyro-integrated tilt is corrected towards gravity. */
        private const val FUSION_SECONDS = 0.35f

        /** Time constant for the rest pose to follow where the phone is being held. */
        private const val REST_FOLLOW_SECONDS = 20f

        /** Gravity below this (m/s^2) means free fall: no usable "down". */
        private const val MIN_GRAVITY = 1f

        /** A reading closer than this to the last drawn one shifts the image sub-pixel. */
        private const val GRAVITY_WAKE_DEG = 0.15f

        /** Gyroscope readings below this (deg/s) are sensor noise. */
        private const val GYRO_DEADZONE_DEG_S = 1f

        /** Smoothing applied to the tilt-rate estimate before the idle test. */
        private const val SPEED_SMOOTH_SECONDS = 0.15f

        /** Tilt changing faster than this (deg/s) counts as "the user is moving". */
        private const val ACTIVE_DEG_S = 2f

        /** Input must be still this long before auto-sway blends in. */
        private const val IDLE_MS = 2000f

        /** Time for auto-sway to fade fully in. */
        private const val SWAY_FADE_MS = 1500f

        /** How fast the sway weight itself may change, in or out. */
        private const val SWAY_BLEND_SECONDS = 0.5f

        /** Auto-sway amplitudes matching `SWAY_X` / `SWAY_Y` in `lib/motion.ts`. */
        private const val SWAY_X = 0.85f
        private const val SWAY_Y = 0.35f

        /** Spring constants matching `lib/motion.ts`. */
        private const val SPRING_SPEED = 2f
        private const val SPRING_MAX_OMEGA = 200f
        private const val SPRING_STEP = 1f / 240f
        private const val SOFT_KNEE = 0.85f

        /** Below this, a shift is far under one pixel and not worth another frame. */
        private const val SETTLED_EPSILON = 1e-4f

        /** Linear up to `SOFT_KNEE`, then eases towards +/-1 without reaching it. */
        fun softLimit(v: Float): Float {
            val a = abs(v)
            if (a <= SOFT_KNEE) return v
            val tail = (1f - SOFT_KNEE) * tanh(((a - SOFT_KNEE) / (1f - SOFT_KNEE)).toDouble()).toFloat()
            val limited = SOFT_KNEE + tail
            return if (v < 0f) -limited else limited
        }

        /**
         * Gyro signs that match the gravity convention above, derived from the geometry:
         * rotating the phone about its screen-vertical axis so the right edge swings away
         * tilts gravity towards -x, so the gyro's rate about that axis must be negated;
         * the horizontal axis already agrees. Flip these only alongside [onGravity].
         */
        const val AXIS_SIGN_RATE_X = -1f
        const val AXIS_SIGN_RATE_Y = 1f
    }
}
