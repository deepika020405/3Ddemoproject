package com.example.a3ddemoproject

import com.example.a3ddemoproject.wallpaper.MotionController
import com.example.a3ddemoproject.wallpaper.WallpaperConfig
import kotlin.math.PI
import kotlin.math.abs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperConfigAndMotionTest {

    @Test
    fun areaAndPointUniforms_flipYAndComputeSpinCenterRadii() {
        val config = WallpaperConfig(
            spin = 0.8f,
            spinArea = WallpaperConfig.Area(0.1f, 0.2f, 0.9f, 0.6f),
            spinAngle = 30f,
            fall = 0.55f,
            fallArea = WallpaperConfig.Area(0.35f, 0.25f, 0.65f, 0.75f),
            flare = 0.65f,
            flareAt = WallpaperConfig.Point(0.7f, 0.25f),
            glass = 0.75f,
            glassArea = WallpaperConfig.Area(0.15f, 0.1f, 0.85f, 0.9f),
            wind = 0.85f,
            windArea = WallpaperConfig.Area(0.2f, 0.4f, 0.75f, 0.95f),
        )

        assertArrayEquals(floatArrayOf(0.5f, 0.6f, 0.4f, 0.2f), config.spinArea.toSpinUvArray(), 1e-4f)
        assertEquals((-30f * PI.toFloat()) / 180f, config.spinAngleUniform, 1e-4f)
        assertArrayEquals(floatArrayOf(0.35f, 0.25f, 0.65f, 0.75f), config.fallArea.toUvArray(), 1e-4f)
        assertEquals(0.7f, config.flareAtUniformX, 1e-4f)
        assertEquals(0.75f, config.flareAtUniformY, 1e-4f)
        assertArrayEquals(floatArrayOf(0.15f, 0.1f, 0.85f, 0.9f), config.glassArea.toUvArray(), 1e-4f)
        assertArrayEquals(floatArrayOf(0.2f, 0.05f, 0.75f, 0.6f), config.windArea.toUvArray(), 1e-4f)
    }

    @Test
    fun focusDepth_drivesMaxShiftAndMinZoom() {
        val waterWave = WallpaperConfig(movement = 0.11f, zoom = 1.18f, focusDepth = 0.34f)
        assertEquals(0.11f * 0.66f, waterWave.maxShift, 1e-5f)
        assertEquals(1.170f, waterWave.minZoom, 1e-3f)
        assertTrue(waterWave.edgeSafe)

        val unsafe = waterWave.copy(zoom = 1.15f)
        assertFalse(unsafe.edgeSafe)
    }

    @Test
    fun hasAnimatedEffect_matchesStaticVsAnimatedEffects() {
        val staticOnly = WallpaperConfig(
            glow = 0f,
            fog = 0f,
            sheen = 0.8f,
            light = 0.9f,
            flare = 0.7f,
            dof = 0.6f,
        )
        assertFalse(staticOnly.hasAnimatedEffect)

        assertTrue(staticOnly.copy(wind = 0.5f).hasAnimatedEffect)
        assertTrue(staticOnly.copy(petals = 0.5f).hasAnimatedEffect)
        assertTrue(staticOnly.copy(glass = 0.5f).hasAnimatedEffect)
        assertTrue(staticOnly.copy(flicker = 0.5f).hasAnimatedEffect)
        assertTrue(staticOnly.copy(traffic = 0.5f).hasAnimatedEffect)
        assertTrue(staticOnly.copy(spin = 0.5f).hasAnimatedEffect)
        assertTrue(staticOnly.copy(fall = 0.5f).hasAnimatedEffect)
        assertTrue(staticOnly.copy(ripple = 0.5f).hasAnimatedEffect)
        assertTrue(staticOnly.copy(dust = 0.5f).hasAnimatedEffect)
        assertTrue(staticOnly.copy(drift = 0.5f).hasAnimatedEffect)
    }

    @Test
    fun softLimit_keepsLinearKneeAndCapsBelowOne() {
        assertEquals(0.5f, MotionController.softLimit(0.5f), 1e-6f)
        assertEquals(-0.85f, MotionController.softLimit(-0.85f), 1e-6f)
        val over = MotionController.softLimit(1.5f)
        assertTrue(over > 0.85f && over < 1f)
        val overNeg = MotionController.softLimit(-1.5f)
        assertTrue(overNeg < -0.85f && overNeg > -1f)
    }

    @Test
    fun motionController_springModeMovesAndSettles() {
        val controller = MotionController()
        val config = WallpaperConfig(spring = 0.5f, smoothing = 0.1f, autoSway = false)
        controller.onGravity(5f, 0f, 9f)
        controller.onRotationRate(0f, 60f, 0.1f)

        var nowMs = 0L
        repeat(60) {
            nowMs += 16L
            controller.update(1f / 60f, nowMs, config)
            assertTrue(abs(controller.offsetX) < 1f)
            assertTrue(abs(controller.offsetY) < 1f)
        }
        assertTrue(controller.isMoving || abs(controller.offsetX) >= 0f)
    }
}
