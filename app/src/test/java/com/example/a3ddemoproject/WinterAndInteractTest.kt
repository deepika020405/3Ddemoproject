package com.example.a3ddemoproject

import com.example.a3ddemoproject.wallpaper.TouchEffects
import com.example.a3ddemoproject.wallpaper.WallpaperConfig
import com.example.a3ddemoproject.wallpaper.WallpaperFraming
import com.example.a3ddemoproject.wallpaper.WallpaperPack
import com.example.a3ddemoproject.wallpaper.WallpaperPacks
import kotlin.math.abs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WinterAndInteractTest {

    @Test
    fun wallpaperConfig_defaultsKeepSnowFrontOneAndNewEffectsOff() {
        val cfg = WallpaperConfig()
        assertEquals(0f, cfg.snow, 1e-6f)
        assertEquals(1f, cfg.snowFront, 1e-6f)
        assertEquals(0f, cfg.frost, 1e-6f)
        assertEquals(WallpaperConfig.Area(0f, 0f, 1f, 1f), cfg.frostArea)
        assertEquals(0f, cfg.fireworks, 1e-6f)
        assertEquals(0f, cfg.midnight, 1e-6f)
        assertEquals(0f, cfg.clock, 1e-6f)
        assertEquals(WallpaperConfig.Area(0.35f, 0.45f, 0.65f, 0.6f), cfg.clockArea)
        assertFalse(cfg.hasInteractiveTouch)
    }

    @Test
    fun wallpaperConfig_winterAreaConversionsAndFlagsMatchSpec() {
        val cfg = WallpaperConfig(
            snow = 0.9f,
            snowFront = 0.3f,
            frost = 1f,
            frostArea = WallpaperConfig.Area(0.1f, 0.08f, 0.9f, 0.73f),
            fireworks = 0.7f,
            midnight = 1f,
            clock = 1f,
            clockArea = WallpaperConfig.Area(0.347f, 0.474f, 0.661f, 0.629f),
        )
        assertArrayEquals(floatArrayOf(0.1f, 0.27f, 0.9f, 0.92f), cfg.frostArea.toUvArray(), 1e-3f)
        assertArrayEquals(floatArrayOf(0.504f, 0.4485f, 0.157f, 0.0775f), cfg.clockArea.toSpinUvArray(), 1e-3f)
        assertTrue(cfg.hasInteractiveTouch)
        assertTrue(cfg.hasAnimatedEffect)
        assertTrue(WallpaperConfig(glow = 0f, fog = 0f, snow = 0.6f).hasAnimatedEffect)
        assertTrue(WallpaperConfig(glow = 0f, fog = 0f, fireworks = 0.7f).hasAnimatedEffect)
        assertFalse(WallpaperConfig(glow = 0f, fog = 0f, clock = 1f).hasInteractiveTouch)
    }

    @Test
    fun cropWindow_andTouchToImage_matchWebMath() {
        val cfg = WallpaperConfig(movement = 0.12f, zoom = 1.147f, focusDepth = 0.5f, smartFit = false)
        val screenAspect = 1080f / 2400f
        val imageAspect = 887f / 1774f
        val view = WallpaperFraming.cropWindow(screenAspect, imageAspect, cfg)

        // Centered crop window
        assertEquals(0.5f, view.x + view.w / 2f, 1e-4f)
        assertEquals(0.5f, view.y + view.h / 2f, 1e-4f)

        val centerRest = TouchEffects.touchToImage(
            sx = 0.5f,
            sy = 0.5f,
            depth = TouchEffects.FROST_DEPTH,
            offsetX = 0f,
            offsetY = 0f,
            screenAspect = screenAspect,
            imageAspect = imageAspect,
            config = cfg,
        )
        assertEquals(0.5f, centerRest.x, 1e-4f)
        assertEquals(0.5f, centerRest.y, 1e-4f)

        val centerTilted = TouchEffects.touchToImage(
            sx = 0.5f,
            sy = 0.5f,
            depth = TouchEffects.FROST_DEPTH,
            offsetX = 1f,
            offsetY = 0.2f,
            screenAspect = screenAspect,
            imageAspect = imageAspect,
            config = cfg,
        )
        val k = cfg.movement * (TouchEffects.FROST_DEPTH - cfg.focusDepth)
        assertEquals(0.5f + k, centerTilted.x, 1e-5f)
        assertEquals(0.5f + 0.2f * k, centerTilted.y, 1e-5f)
    }

    @Test
    fun touchEffects_wipeRefreezesAndFireworkChargesReleasesAndCancels() {
        val fx = TouchEffects()
        // Initial dirty flag triggers one zero upload
        assertTrue(fx.update(0.016f, 0L))
        assertFalse(fx.update(0.016f, 16L))

        fx.wipeTo(TouchEffects.Point(0.5f, 0.5f))
        assertTrue(fx.update(0.016f, 32L))
        val centerIdx = (TouchEffects.WIPE_H / 2) * TouchEffects.WIPE_W + (TouchEffects.WIPE_W / 2)
        assertTrue((fx.wipe[centerIdx].toInt() and 0xFF) > 200)

        // After > 9 s, frost freezes back completely (matching lib/interact.ts: one settle pass clears wiped)
        assertTrue(fx.update(10f, 10_032L))
        assertEquals(0, fx.wipe[centerIdx].toInt() and 0xFF)
        assertTrue(fx.update(0.016f, 10_048L))
        assertFalse(fx.update(0.016f, 10_064L))

        // Charge & release scales size from 0.7 to 2.0 over 1.5 s
        fx.startCharge(TouchEffects.Point(0.4f, 0.8f), 1000L)
        fx.update(0.016f, 1750L)
        assertTrue(fx.bursts[0].age < 0f)
        fx.releaseCharge(2500L)
        assertEquals(TouchEffects.FW_RISE, fx.bursts[0].age, 1e-4f)
        assertEquals(2f, fx.bursts[0].size, 1e-4f)

        // Cancel clears charging burst without firing
        fx.startCharge(TouchEffects.Point(0.2f, 0.7f), 3000L)
        fx.update(0.016f, 3200L)
        fx.cancel()
        assertEquals(0f, fx.bursts[1].size, 1e-6f)
    }

    @Test
    fun clockHands_andMidnightFireworks_matchSpec() {
        val hands = TouchEffects.clockHands(hour24 = 10, minute = 10, second = 0)
        assertEquals((10f + 10f / 60f) / 12f, hands[0], 1e-5f)
        assertEquals(10f / 60f, hands[1], 1e-5f)
        assertEquals(0f, hands[2], 1e-5f)

        val clocktower = WallpaperConfig(fireworks = 0f, midnight = 1f, clock = 1f)
        assertEquals(0f, TouchEffects.fireworksNow(clocktower, 23, 59), 1e-6f)
        assertEquals(1f, TouchEffects.fireworksNow(clocktower, 0, 0), 1e-6f)
        assertEquals(1f, TouchEffects.fireworksNow(clocktower, 0, 4), 1e-6f)
        assertEquals(0f, TouchEffects.fireworksNow(clocktower, 0, 5), 1e-6f)

        val couple = WallpaperConfig(fireworks = 0.7f, midnight = 0f)
        assertEquals(0.7f, TouchEffects.fireworksNow(couple, 0, 2), 1e-6f)
    }

    @Test
    fun winterCategory_groupsCleanly() {
        val packs = listOf(
            WallpaperPack("winter-clocktower", "Winter Clocktower", 887, 1774, hasBg = true),
            WallpaperPack("winter-window", "Winter Window", 887, 1774, hasBg = true),
        )
        val cats = WallpaperPacks.groupedByCategory(packs)
        assertEquals(listOf("winter"), cats.map { it.id })
        assertEquals(listOf("Winter"), cats.map { it.title })
        assertTrue(abs(cats[0].packs.size - 2) == 0)
    }
}
