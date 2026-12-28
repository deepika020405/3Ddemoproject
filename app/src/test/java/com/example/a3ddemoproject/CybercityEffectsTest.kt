package com.example.a3ddemoproject

import com.example.a3ddemoproject.wallpaper.CybercityEffects
import com.example.a3ddemoproject.wallpaper.ShaderUniformMath
import com.example.a3ddemoproject.wallpaper.TouchEffects
import com.example.a3ddemoproject.wallpaper.TouchInputQueue
import com.example.a3ddemoproject.wallpaper.WallpaperConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CybercityEffectsTest {

    @Test
    fun shaderUniformMath_reservesAllCybercityUniforms() {
        for (name in listOf("uDrone", "uPower", "uLantern", "uRings", "uCar", "uDrive", "uPaint", "uCarLights")) {
            assertTrue("expected $name in RESERVED_UNIFORMS", name in ShaderUniformMath.RESERVED_UNIFORMS)
        }
    }

    @Test
    fun carLightsUniform_flipsYToBottomLeftUv() {
        val cfg = WallpaperConfig(
            hover = 1f,
            carLights = listOf(0.14f, 0.604f, 0.445f, 0.692f, 0.845f, 0.674f, 0.6f, 0.612f, 0.93f, 0.6f),
        )
        val uv = cfg.carLightsUniform()
        assertEquals(10, uv.size)
        assertEquals(0.14f, uv[0], 1e-5f)
        assertEquals(0.396f, uv[1], 1e-5f)
        assertEquals(0.93f, uv[8], 1e-5f)
        assertEquals(0.4f, uv[9], 1e-5f)
    }

    @Test
    fun overlook_tapSummonsDroneAndHoldTriggersOutage() {
        val cfg = WallpaperConfig(mist = 0.8f, drone = 1f, overcharge = 1f)
        assertTrue(cfg.hasCybercityTouch)
        assertTrue(cfg.hasInteractiveTouch)
        assertTrue(cfg.hasAnimatedEffect)

        val fx = CybercityEffects()
        val state = CybercityEffects.FrameState()

        // Quick tap summons drone
        fx.onTouchBatch(
            listOf(
                TouchInputQueue.Event.Down(0.5f, 0.25f, 1000L),
                TouchInputQueue.Event.Up(1080L),
            ),
            cfg, 0f, 0f, 9f / 16f, 9f / 16f,
        )
        repeat(20) { fx.update(0.05f, 1080L + it * 50L, it * 0.05f, cfg) }
        fx.copyTo(state, cfg)
        assertTrue(state.drone[3] > 0f)
        assertTrue(state.drone[2] > 0f)

        // Hold over powerArea surges and triggers outage on release
        fx.onTouchBatch(
            listOf(TouchInputQueue.Event.Down(0.5f, 0.5f, 5000L)),
            cfg, 0f, 0f, 9f / 16f, 9f / 16f,
        )
        fx.update(0.05f, 6000L, 5f, cfg)
        fx.copyTo(state, cfg)
        assertTrue(state.power[0] > 0.5f)
        fx.onTouchBatch(
            listOf(TouchInputQueue.Event.Up(6050L)),
            cfg, 0f, 0f, 9f / 16f, 9f / 16f,
        )
        fx.copyTo(state, cfg)
        assertEquals(0f, state.power[0], 1e-5f)
        assertEquals(1f, state.power[1], 1e-5f)
    }

    @Test
    fun street_tapTogglesLanternAndSpawnsPuddleRing() {
        val cfg = WallpaperConfig(
            overcharge = 1f,
            lantern = 1f,
            lanternArea = WallpaperConfig.Area(0.17f, 0.12f, 0.405f, 0.405f),
            puddles = 1f,
            puddleArea = WallpaperConfig.Area(0f, 0.6f, 1f, 1f),
        )
        val fx = CybercityEffects()
        val state = CybercityEffects.FrameState()

        // Tap lantern (center of lanternArea: sx=0.28, sy=0.26)
        fx.onTouchBatch(
            listOf(
                TouchInputQueue.Event.Down(0.28f, 0.26f, 1000L),
                TouchInputQueue.Event.Up(1060L),
            ),
            cfg, 0f, 0f, 9f / 16f, 9f / 16f,
        )
        repeat(30) { fx.update(0.05f, 1060L + it * 50L, it * 0.05f, cfg) }
        fx.copyTo(state, cfg)
        assertEquals(1f, state.lantern[0], 1e-5f)
        assertTrue(state.lantern[1] > 0.9f)

        // Tap puddles (sy = 0.8)
        fx.onTouchBatch(
            listOf(
                TouchInputQueue.Event.Down(0.5f, 0.8f, 3000L),
                TouchInputQueue.Event.Up(3060L),
            ),
            cfg, 0f, 0f, 9f / 16f, 9f / 16f,
        )
        fx.copyTo(state, cfg)
        assertEquals(1f, state.rings[3], 1e-5f)

        // Ring expires after RING_LIFE
        repeat(60) { fx.update(0.05f, 3060L + it * 50L, it * 0.05f, cfg) }
        fx.copyTo(state, cfg)
        assertEquals(0f, state.rings[3], 1e-5f)
    }

    @Test
    fun hovercar_swipeChangesPaintAndHoldReleaseBoostsAndCancelClears() {
        val cfg = WallpaperConfig(
            hover = 1f,
            carArea = WallpaperConfig.Area(0.028f, 0.446f, 0.966f, 0.706f),
            engine = 1f,
            boost = 1f,
            paint = 1f,
        )
        val fx = CybercityEffects()
        val state = CybercityEffects.FrameState()

        // Swipe right washes to paint index 1
        fx.onTouchBatch(
            listOf(
                TouchInputQueue.Event.Down(0.3f, 0.58f, 1000L),
                TouchInputQueue.Event.Move(0.6f, 0.58f, 1100L),
                TouchInputQueue.Event.Up(1150L),
            ),
            cfg, 0f, 0f, 9f / 16f, 9f / 16f,
        )
        fx.copyTo(state, cfg)
        assertEquals(0f, state.paint[0], 1e-5f)
        assertEquals(1f, state.paint[1], 1e-5f)
        assertEquals(1f, state.paint[3], 1e-5f)

        // Hold on car charges boost, release triggers rush
        fx.onTouchBatch(
            listOf(TouchInputQueue.Event.Down(0.5f, 0.58f, 2000L)),
            cfg, 0f, 0f, 9f / 16f, 9f / 16f,
        )
        fx.update(0.05f, 3000L, 3f, cfg)
        fx.copyTo(state, cfg)
        assertTrue(state.drive[2] > 0.5f)
        fx.onTouchBatch(
            listOf(TouchInputQueue.Event.Up(3050L)),
            cfg, 0f, 0f, 9f / 16f, 9f / 16f,
        )
        fx.copyTo(state, cfg)
        assertEquals(0f, state.drive[2], 1e-5f)
        assertEquals(1f, state.drive[3], 1e-5f)

        // Cancel clears charge cleanly
        fx.onTouchBatch(
            listOf(TouchInputQueue.Event.Down(0.5f, 0.58f, 4000L)),
            cfg, 0f, 0f, 9f / 16f, 9f / 16f,
        )
        fx.update(0.05f, 4500L, 4.5f, cfg)
        fx.cancel()
        fx.copyTo(state, cfg)
        assertEquals(0f, state.drive[2], 1e-5f)

        // Tap on car cycles engine state (0 -> 1)
        fx.onTouchBatch(
            listOf(
                TouchInputQueue.Event.Down(0.5f, 0.58f, 5000L),
                TouchInputQueue.Event.Up(5060L),
            ),
            cfg, 0f, 0f, 9f / 16f, 9f / 16f,
        )
        repeat(20) { fx.update(0.05f, 5060L + it * 50L, 5f + it * 0.05f, cfg) }
        fx.copyTo(state, cfg)
        assertTrue(state.drive[0] > 0.9f)
    }

    @Test
    fun touchEffects_pointerPresenceEasesOutSmoothlyOnRelease() {
        val fx = TouchEffects()
        val touch = FloatArray(4)
        val vel = FloatArray(2)
        fx.pointerDown(TouchEffects.Point(0.5f, 0.5f), 1000L)
        fx.pointerUp()
        fx.update(0.1f, 1100L)
        fx.copyTouchTo(touch, vel)
        assertTrue("expected smooth ease instead of hard 0", touch[2] > 0.2f && touch[2] < 0.95f)
        assertTrue(fx.isAnimating)
    }
}
