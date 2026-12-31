package com.example.a3ddemoproject.wallpaper

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Pure Kotlin state machine for the Dec 27-28 cybercity interactive effects in `parallax.frag`:
 * - `cybercity-overlook`: `uMist` (uses `uWipe` at [MIST_DEPTH]), `uDrone`, `uPower`
 * - `cybercity-street`: `uPower`, `uLantern`, `uRings[6]`
 * - `cybercity-hovercar`: `uCar`, `uDrive`, `uPaint` (plus `uCarLights[5]` from config)
 *
 * Kept Android/GL-free so it stays unit-testable on the JVM.
 */
class CybercityEffects {

    /** Reusable flat buffers uploaded straight to `DepthRenderer.draw`. */
    class FrameState {
        val drone = FloatArray(4)
        val power = FloatArray(2)
        val lantern = FloatArray(2)
        val rings = FloatArray(MAX_RINGS * 4)
        val car = FloatArray(4)
        val drive = FloatArray(4)
        val paint = FloatArray(4)
    }

    private data class Ring(
        var x: Float = 0f,
        var y: Float = 0f,
        var age: Float = 0f,
        var strength: Float = 0f,
    )

    // ---- Drone (`uDrone`) ----
    private var droneActive = false
    private var droneElapsed = 0f
    private var droneStartX = -0.2f
    private var droneStartY = 0.85f
    private var droneTargetX = 0.5f
    private var droneTargetY = 0.72f
    private var droneExitX = 1.2f
    private var droneExitY = 0.9f
    private var droneX = 0f
    private var droneY = 0f
    private var dronePrevX = 0f
    private var droneLight = 0f
    private var droneBank = 0f

    // ---- City power (`uPower`) ----
    private var powerHolding = false
    private var powerHoldStartMs = 0L
    private var powerCharge = 0f
    private var powerOutage = 0f

    // ---- Lantern (`uLantern`) ----
    private var lanternOut = false
    private var lanternState = 0f // 0 = burning, 1 = out, <0 = flaring up

    // ---- Puddle rings (`uRings[6]`) ----
    private val rings = Array(MAX_RINGS) { Ring() }
    private var nextRingSlot = 0
    private var lastRingAtMs = 0L
    private var lastRingSx = -1f
    private var lastRingSy = -1f

    // ---- Hovercar (`uCar`, `uDrive`, `uPaint`) ----
    private var carHolding = false
    private var carHoldStartMs = 0L
    private var carHoldStartX = 0f
    private var carHoldMoved = false
    private var carEngineState = 0 // 0 = normal, 1 = full, -1 = asleep
    private var carEngine = 0f
    private var carHeadlights = 0f
    private var headlightBlinkElapsed = -1f // >= 0 while playing the double-blink startup
    private var carBoostCharge = 0f
    private var carBoost = 0f
    private var carShiftX = 0f
    private var carShiftY = 0f
    private var carRoll = 0f
    private var carGrowth = 0f
    private var paintPrev = 0
    private var paintCurr = 0
    private var paintSpread = 1f
    private var paintDir = 1f

    // ---- Pointer gesture tracking ----
    private var downAtMs = 0L
    private var downSx = 0f
    private var downSy = 0f
    private var lastSx = 0f
    private var lastSy = 0f
    private var downActive = false

    val isAnimating: Boolean
        get() = droneActive ||
            powerHolding ||
            powerCharge > 0.001f ||
            powerOutage > 0.001f ||
            abs(lanternState - (if (lanternOut) 1f else 0f)) > 0.005f ||
            carHolding ||
            carBoostCharge > 0.001f ||
            carBoost > 0.001f ||
            headlightBlinkElapsed >= 0f ||
            paintSpread < 1f ||
            rings.any { it.strength > 0f }

    fun reset() {
        droneActive = false
        droneElapsed = 0f
        droneX = 0f
        droneY = 0f
        dronePrevX = 0f
        droneLight = 0f
        droneBank = 0f

        powerHolding = false
        powerHoldStartMs = 0L
        powerCharge = 0f
        powerOutage = 0f

        lanternOut = false
        lanternState = 0f

        for (r in rings) {
            r.x = 0f
            r.y = 0f
            r.age = 0f
            r.strength = 0f
        }
        nextRingSlot = 0
        lastRingAtMs = 0L
        lastRingSx = -1f
        lastRingSy = -1f

        carHolding = false
        carHoldStartMs = 0L
        carHoldStartX = 0f
        carHoldMoved = false
        carEngineState = 0
        carEngine = 0f
        carHeadlights = 0f
        headlightBlinkElapsed = -1f
        carBoostCharge = 0f
        carBoost = 0f
        carShiftX = 0f
        carShiftY = 0f
        carRoll = 0f
        carGrowth = 0f
        paintPrev = 0
        paintCurr = 0
        paintSpread = 1f
        paintDir = 1f

        downActive = false
    }

    fun onTouchBatch(
        batch: List<TouchInputQueue.Event>,
        config: WallpaperConfig,
        offsetX: Float,
        offsetY: Float,
        screenAspect: Float,
        imageAspect: Float,
    ) {
        if (!config.hasCybercityTouch) return
        for (event in batch) {
            when (event) {
                is TouchInputQueue.Event.Down -> onDown(
                    sx = event.sx,
                    sy = event.sy,
                    nowMs = event.atMs,
                    config = config,
                    offsetX = offsetX,
                    offsetY = offsetY,
                    screenAspect = screenAspect,
                    imageAspect = imageAspect,
                )
                is TouchInputQueue.Event.Move -> onMove(
                    sx = event.sx,
                    sy = event.sy,
                    nowMs = event.atMs,
                    config = config,
                    offsetX = offsetX,
                    offsetY = offsetY,
                    screenAspect = screenAspect,
                    imageAspect = imageAspect,
                )
                is TouchInputQueue.Event.Up -> onUp(
                    nowMs = event.atMs,
                    config = config,
                    offsetX = offsetX,
                    offsetY = offsetY,
                    screenAspect = screenAspect,
                    imageAspect = imageAspect,
                )
                TouchInputQueue.Event.Cancel -> cancel()
            }
        }
    }

    fun cancel() {
        downActive = false
        powerHolding = false
        powerCharge = 0f
        carHolding = false
        carBoostCharge = 0f
        carHoldMoved = false
    }

    fun update(dt: Float, nowMs: Long, timeSec: Float, config: WallpaperConfig) {
        val safeDt = dt.coerceIn(0f, 0.1f)
        updateDrone(safeDt)
        updatePower(safeDt, nowMs)
        updateLantern(safeDt)
        updateRings(safeDt)
        updateHovercar(safeDt, nowMs, timeSec, config)
    }

    fun copyTo(out: FrameState, config: WallpaperConfig) {
        if (droneActive && config.drone > 0f) {
            out.drone[0] = droneX
            out.drone[1] = droneY
            out.drone[2] = droneLight
            out.drone[3] = 1f + droneBank
        } else {
            out.drone[0] = 0f
            out.drone[1] = 0f
            out.drone[2] = 0f
            out.drone[3] = 0f
        }

        if (config.overcharge > 0f) {
            out.power[0] = powerCharge.coerceIn(0f, 1f)
            out.power[1] = powerOutage.coerceIn(0f, 1f)
        } else {
            out.power[0] = 0f
            out.power[1] = 0f
        }

        if (config.lantern > 0f) {
            out.lantern[0] = config.lantern
            out.lantern[1] = lanternState
        } else {
            out.lantern[0] = 0f
            out.lantern[1] = 0f
        }

        for (i in rings.indices) {
            val r = rings[i]
            val o = i * 4
            if (config.puddles > 0f && r.strength > 0f) {
                out.rings[o] = r.x
                out.rings[o + 1] = r.y
                out.rings[o + 2] = r.age
                out.rings[o + 3] = r.strength * config.puddles
            } else {
                out.rings[o] = 0f
                out.rings[o + 1] = 0f
                out.rings[o + 2] = 0f
                out.rings[o + 3] = 0f
            }
        }

        if (config.hover > 0f) {
            out.car[0] = carShiftX
            out.car[1] = carShiftY
            out.car[2] = carRoll
            out.car[3] = carGrowth
            out.drive[0] = if (config.engine > 0f) carEngine else 0f
            out.drive[1] = if (config.engine > 0f) carHeadlights else 0f
            out.drive[2] = if (config.boost > 0f) carBoostCharge * config.boost else 0f
            out.drive[3] = if (config.boost > 0f) carBoost * config.boost else 0f
            if (config.paint > 0f) {
                out.paint[0] = paintPrev.toFloat()
                out.paint[1] = paintCurr.toFloat()
                out.paint[2] = paintSpread.coerceIn(0f, 1f)
                out.paint[3] = paintDir
            } else {
                out.paint[0] = 0f
                out.paint[1] = 0f
                out.paint[2] = 1f
                out.paint[3] = 1f
            }
        } else {
            out.car.fill(0f)
            out.drive.fill(0f)
            out.paint[0] = 0f
            out.paint[1] = 0f
            out.paint[2] = 1f
            out.paint[3] = 1f
        }
    }

    private fun onDown(
        sx: Float,
        sy: Float,
        nowMs: Long,
        config: WallpaperConfig,
        offsetX: Float,
        offsetY: Float,
        screenAspect: Float,
        imageAspect: Float,
    ) {
        downActive = true
        downAtMs = nowMs
        downSx = sx
        downSy = sy
        lastSx = sx
        lastSy = sy

        // Hovercar boost charges on a hold anywhere on screen.
        if (config.hover > 0f && config.boost > 0f) {
            carHolding = true
            carHoldStartMs = nowMs
            carHoldStartX = sx
            carHoldMoved = false
            return
        }

        val inLantern = config.lantern > 0f && inAreaUv(
            TouchEffects.touchToImage(
                sx, sy, 0.4f, offsetX, offsetY, screenAspect, imageAspect, config,
            ),
            config.lanternArea,
        )

        // Finger on the wet street makes ripples immediately (not on top of the lantern).
        if (config.puddles > 0f && !inLantern) {
            maybeSpawnPuddleRing(sx, sy, nowMs, config, offsetX, offsetY, screenAspect, imageAspect, force = true)
        }

        // Overcharge holds anywhere outside the lantern.
        if (config.overcharge > 0f && !inLantern) {
            powerHolding = true
            powerHoldStartMs = nowMs
        }
    }

    private fun onMove(
        sx: Float,
        sy: Float,
        nowMs: Long,
        config: WallpaperConfig,
        offsetX: Float,
        offsetY: Float,
        screenAspect: Float,
        imageAspect: Float,
    ) {
        if (!downActive) return
        lastSx = sx
        lastSy = sy
        if (carHolding && abs(sx - carHoldStartX) > PAINT_SWIPE_THRESHOLD) {
            carHoldMoved = true
        }
        if (config.puddles > 0f) {
            maybeSpawnPuddleRing(sx, sy, nowMs, config, offsetX, offsetY, screenAspect, imageAspect, force = false)
        }
    }

    private fun onUp(
        nowMs: Long,
        config: WallpaperConfig,
        offsetX: Float,
        offsetY: Float,
        screenAspect: Float,
        imageAspect: Float,
    ) {
        if (!downActive) return
        downActive = false
        val heldMs = (nowMs - downAtMs).coerceAtLeast(0L)
        val dx = lastSx - downSx
        val dy = lastSy - downSy
        val isSwipeX = abs(dx) > PAINT_SWIPE_THRESHOLD && abs(dx) > abs(dy) * 1.2f
        val isTap = heldMs < LONG_HOLD_MS && abs(dx) < TAP_SLOP && abs(dy) < TAP_SLOP

        // 1. Hovercar interactions (`paint` swipe over car, `boost` release, `engine` tap)
        if (config.hover > 0f) {
            val ptCarDown = TouchEffects.touchToImage(
                downSx, downSy, CAR_DEPTH, offsetX, offsetY, screenAspect, imageAspect, config,
            )
            val ptCarUp = TouchEffects.touchToImage(
                lastSx, lastSy, CAR_DEPTH, offsetX, offsetY, screenAspect, imageAspect, config,
            )
            val ptCarMid = TouchEffects.Point(
                (ptCarDown.x + ptCarUp.x) * 0.5f,
                (ptCarDown.y + ptCarUp.y) * 0.5f,
            )
            val wasCarDown = inAreaUv(ptCarDown, config.carArea)
            val swipedOverCar = wasCarDown ||
                inAreaUv(ptCarUp, config.carArea) ||
                inAreaUv(ptCarMid, config.carArea)
            val wasBoostHolding = carHolding
            val charge = carBoostCharge
            carHolding = false
            carHoldMoved = false

            if (config.paint > 0f && isSwipeX && swipedOverCar) {
                paintPrev = paintCurr
                val dir = if (dx > 0f) 1 else -1
                paintCurr = (paintCurr + dir + PAINT_COUNT) % PAINT_COUNT
                paintDir = dir.toFloat()
                paintSpread = 0f
                carBoostCharge = 0f
                powerHolding = false
                powerCharge = 0f
                return
            }
            if (wasBoostHolding && config.boost > 0f && heldMs >= LONG_HOLD_MS && charge > 0.1f) {
                carBoost = 1f
                carBoostCharge = 0f
                powerHolding = false
                powerCharge = 0f
                return
            }
            carBoostCharge = 0f
            if (wasCarDown && config.engine > 0f && isTap) {
                val prevState = carEngineState
                carEngineState = when (carEngineState) {
                    0 -> 1
                    1 -> -1
                    else -> 0
                }
                // Blink headlights twice when the engine starts / wakes up.
                if (carEngineState == 1 || (prevState == -1 && carEngineState == 0)) {
                    headlightBlinkElapsed = 0f
                } else if (carEngineState == -1) {
                    headlightBlinkElapsed = -1f
                }
                return
            }
        }

        // 2. City overcharge hold -> outage
        val wasPowerHolding = powerHolding
        val prevCharge = powerCharge
        powerHolding = false
        if (wasPowerHolding && config.overcharge > 0f && heldMs >= LONG_HOLD_MS && prevCharge > 0.15f) {
            powerCharge = 0f
            powerOutage = 1f
            return
        }
        powerCharge = 0f

        if (!isTap) return

        // 3. Lantern tap toggle
        if (config.lantern > 0f) {
            val pt = TouchEffects.touchToImage(
                lastSx, lastSy, 0.4f, offsetX, offsetY, screenAspect, imageAspect, config,
            )
            if (inAreaUv(pt, config.lanternArea)) {
                lanternOut = !lanternOut
                lanternState = if (lanternOut) 0.15f else -0.6f
                return
            }
        }

        // 4. Puddle tap fallback (if not already spawned on down)
        if (config.puddles > 0f) {
            val spawned = maybeSpawnPuddleRing(
                lastSx, lastSy, nowMs, config, offsetX, offsetY, screenAspect, imageAspect, force = false,
            )
            if (spawned) return
        }

        // 5. Drone tap summon (upper area / sky)
        if (config.drone > 0f) {
            val pt = TouchEffects.touchToImage(
                lastSx, lastSy, DRONE_DEPTH, offsetX, offsetY, screenAspect, imageAspect, config,
            )
            summonDrone(pt.x.coerceIn(0.12f, 0.88f), pt.y.coerceIn(0.32f, 0.9f))
        }
    }

    private fun summonDrone(tx: Float, ty: Float) {
        droneActive = true
        droneElapsed = 0f
        val fromLeft = tx < 0.5f
        droneStartX = if (fromLeft) -0.18f else 1.18f
        droneStartY = min(0.96f, ty + 0.12f)
        droneTargetX = tx
        droneTargetY = ty
        droneExitX = if (fromLeft) 1.18f else -0.18f
        droneExitY = min(0.98f, ty + 0.18f)
        droneX = droneStartX
        droneY = droneStartY
        dronePrevX = droneStartX
        droneLight = 0f
        droneBank = 0f
    }

    private fun maybeSpawnPuddleRing(
        sx: Float,
        sy: Float,
        nowMs: Long,
        config: WallpaperConfig,
        offsetX: Float,
        offsetY: Float,
        screenAspect: Float,
        imageAspect: Float,
        force: Boolean,
    ): Boolean {
        if (!force && nowMs > 0L && nowMs - lastRingAtMs < RING_MOVE_MIN_MS) return false
        val dx = sx - lastRingSx
        val dy = sy - lastRingSy
        if (!force && lastRingSx >= 0f && (dx * dx + dy * dy) < RING_MOVE_MIN_DIST_SQ) return false

        val pArea = config.puddleArea.toUvArray() // x0, y0(bottom), x1, y1(top)
        val approxPt = TouchEffects.touchToImage(
            sx, sy, PUDDLE_NEAR * 0.5f, offsetX, offsetY, screenAspect, imageAspect, config,
        )
        val f = ((pArea[3] - approxPt.y) / max(pArea[3] - pArea[1], 0.001f)).coerceIn(0f, 1f)
        val pt = TouchEffects.touchToImage(
            sx, sy, PUDDLE_NEAR * f, offsetX, offsetY, screenAspect, imageAspect, config,
        )
        if (!inAreaUv(pt, config.puddleArea)) return false
        spawnRing(pt.x, pt.y)
        lastRingAtMs = nowMs
        lastRingSx = sx
        lastRingSy = sy
        return true
    }

    private fun spawnRing(x: Float, y: Float) {
        rings[nextRingSlot] = Ring(x = x, y = y, age = 0f, strength = 1f)
        nextRingSlot = (nextRingSlot + 1) % MAX_RINGS
    }

    private fun updateDrone(dt: Float) {
        if (!droneActive) return
        droneElapsed += dt
        val prevX = droneX
        when {
            droneElapsed < DRONE_FLY_IN_SEC -> {
                val u = (droneElapsed / DRONE_FLY_IN_SEC).coerceIn(0f, 1f)
                val e = 1f - (1f - u) * (1f - u) * (1f - u)
                droneX = droneStartX + (droneTargetX - droneStartX) * e
                droneY = droneStartY + (droneTargetY - droneStartY) * e
                droneLight = (u * 1.4f - 0.4f).coerceIn(0f, 1f)
            }
            droneElapsed < DRONE_FLY_IN_SEC + DRONE_HOVER_SEC -> {
                val t = droneElapsed - DRONE_FLY_IN_SEC
                droneX = droneTargetX + sin(t * 0.9f) * 0.04f
                droneY = droneTargetY + sin(t * 1.7f) * 0.015f
                droneLight = 1f
            }
            droneElapsed < DRONE_TOTAL_SEC -> {
                val u = ((droneElapsed - DRONE_FLY_IN_SEC - DRONE_HOVER_SEC) / DRONE_FLY_OUT_SEC)
                    .coerceIn(0f, 1f)
                val e = u * u * u
                droneX = droneTargetX + (droneExitX - droneTargetX) * e
                droneY = droneTargetY + (droneExitY - droneTargetY) * e
                droneLight = (1f - u * 1.5f).coerceIn(0f, 1f)
            }
            else -> {
                droneActive = false
                droneLight = 0f
                droneBank = 0f
                return
            }
        }
        val vx = if (dt > 0.001f) (droneX - prevX) / dt else 0f
        val targetBank = (-vx * 0.35f).coerceIn(-0.35f, 0.35f)
        val k = 1f - exp(-dt * 8f)
        droneBank += (targetBank - droneBank) * k
        dronePrevX = prevX
    }

    private fun updatePower(dt: Float, nowMs: Long) {
        if (powerHolding) {
            val heldSec = ((nowMs - powerHoldStartMs).coerceAtLeast(0L)).toFloat() / 1000f
            powerCharge = (heldSec / POWER_CHARGE_SEC).coerceIn(0f, 1f)
        } else {
            powerCharge = max(0f, powerCharge - dt * 3f)
        }
        if (powerOutage > 0f) {
            powerOutage = max(0f, powerOutage - dt / POWER_OUTAGE_SEC)
        }
    }

    private fun updateLantern(dt: Float) {
        val target = if (lanternOut) 1f else 0f
        if (lanternState < 0f) {
            lanternState = min(0f, lanternState + dt * 1.2f)
        } else {
            val k = 1f - exp(-dt * 5f)
            lanternState += (target - lanternState) * k
            if (abs(lanternState - target) < 0.003f) {
                lanternState = target
            }
        }
    }

    private fun updateRings(dt: Float) {
        for (r in rings) {
            if (r.strength <= 0f) continue
            r.age += dt
            if (r.age >= RING_LIFE) {
                r.strength = 0f
                r.age = 0f
            }
        }
    }

    private fun updateHovercar(dt: Float, nowMs: Long, timeSec: Float, config: WallpaperConfig) {
        if (config.hover <= 0f) return
        if (carHolding && !carHoldMoved) {
            val heldSec = ((nowMs - carHoldStartMs).coerceAtLeast(0L)).toFloat() / 1000f
            carBoostCharge = (heldSec / BOOST_CHARGE_SEC).coerceIn(0f, 1f)
        } else {
            carBoostCharge = max(0f, carBoostCharge - dt * 3f)
        }
        if (carBoost > 0f) {
            carBoost = max(0f, carBoost - dt / BOOST_DECAY_SEC)
        }
        val k = 1f - exp(-dt * 6f)
        val engineTarget = carEngineState.toFloat()
        carEngine += (engineTarget - carEngine) * k
        if (headlightBlinkElapsed >= 0f) {
            headlightBlinkElapsed += dt
            val t = headlightBlinkElapsed
            carHeadlights = when {
                t < 0.12f -> 1f
                t < 0.24f -> 0f
                t < 0.36f -> 1f
                t < 0.48f -> 0f
                t < HEADLIGHT_BLINK_SEC -> 1f
                else -> {
                    headlightBlinkElapsed = -1f
                    engineTarget
                }
            }
        } else {
            carHeadlights += (engineTarget - carHeadlights) * k
        }

        if (paintSpread < 1f) {
            paintSpread = min(1f, paintSpread + dt / PAINT_SPREAD_SEC)
        }

        // Gentle continuous hover motion matching the car's depth layer.
        carShiftX = sin(timeSec * 0.65f) * 0.006f
        carShiftY = sin(timeSec * 1.35f) * 0.011f - carBoostCharge * 0.008f
        carRoll = sin(timeSec * 0.85f + 0.6f) * 0.018f
        carGrowth = carBoostCharge * 0.035f + carBoost * 0.075f
    }

    private fun inAreaUv(uv: TouchEffects.Point, area: WallpaperConfig.Area): Boolean {
        val bounds = area.toUvArray() // x0, y0(bottom), x1, y1(top)
        return uv.x in bounds[0]..bounds[2] && uv.y in bounds[1]..bounds[3]
    }

    companion object {
        const val MIST_DEPTH = 0.12f
        const val DRONE_DEPTH = 0.3f
        const val PUDDLE_NEAR = 0.86f
        const val CAR_DEPTH = 0.85f
        const val RING_LIFE = 2.4f
        const val MAX_RINGS = 6

        private const val DRONE_FLY_IN_SEC = 1.2f
        private const val DRONE_HOVER_SEC = 4.5f
        private const val DRONE_FLY_OUT_SEC = 1.8f
        private const val DRONE_TOTAL_SEC = DRONE_FLY_IN_SEC + DRONE_HOVER_SEC + DRONE_FLY_OUT_SEC

        private const val POWER_CHARGE_SEC = 1.3f
        private const val POWER_OUTAGE_SEC = 5.5f

        private const val BOOST_CHARGE_SEC = 1.1f
        private const val BOOST_DECAY_SEC = 1.4f
        private const val HEADLIGHT_BLINK_SEC = 0.72f
        private const val PAINT_SPREAD_SEC = 0.85f
        private const val PAINT_COUNT = 5 // 0 = original + 4 chameleon tints in parallax.frag

        private const val RING_MOVE_MIN_MS = 180L
        private const val RING_MOVE_MIN_DIST_SQ = 0.035f * 0.035f

        private const val LONG_HOLD_MS = 250L
        private const val PAINT_SWIPE_THRESHOLD = 0.09f
        private const val TAP_SLOP = 0.04f
    }
}
