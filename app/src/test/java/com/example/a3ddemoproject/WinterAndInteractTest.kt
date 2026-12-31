package com.example.a3ddemoproject

import com.example.a3ddemoproject.wallpaper.ShaderMetadata
import com.example.a3ddemoproject.wallpaper.TouchEffects
import com.example.a3ddemoproject.wallpaper.TouchInputQueue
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

    @Test
    fun touchEffects_genericChannelsAndLivePointerWorkAndCancelCleanly() {
        val fx = TouchEffects()
        // Initial zero upload
        assertTrue(fx.update(0.016f, 0L))

        val meta = ShaderMetadata(
            version = "v2",
            shaderUrl = "https://auradepth.me/shaders/parallax.frag",
            sha256 = "0".repeat(64),
            wipeKeys = setOf("fogWipe"),
            burstKeys = setOf("tapRipple"),
            touchKeys = setOf("touchGlow"),
        )
        val cfg = WallpaperConfig(
            frost = 0f,
            fireworks = 0f,
            extraFloats = mapOf(
                "fogWipe" to 1f,
                "tapRipple" to 0.9f,
                "touchGlow" to 0.8f,
                "wipeRefreezeSec" to 2f,
                "burstRiseSec" to 0f,
                "burstLifeSec" to 1f,
                "touchDepth" to 0.5f,
            ),
        )
        val params = TouchEffects.paramsFrom(cfg, meta)
        assertEquals(2f, params.wipeRefreezeSec, 1e-5f)
        assertEquals(0f, params.burstRiseSec, 1e-5f)
        assertEquals(1f, params.burstLifeSec, 1e-5f)

        val queue = TouchInputQueue()
        queue.enqueue(TouchInputQueue.Event.Down(0.5f, 0.5f, 1000L))
        queue.enqueue(TouchInputQueue.Event.Move(0.6f, 0.5f, 1100L))
        queue.drainTo(
            effects = fx,
            config = cfg,
            offsetX = 0f,
            offsetY = 0f,
            screenAspect = 9f / 16f,
            imageAspect = 9f / 16f,
            wipeEnabled = cfg.hasWipeTouch(meta),
            burstEnabled = cfg.hasBurstTouch(meta),
            pointerEnabled = cfg.hasPointerTouch(meta),
            wipeDepth = 0.5f,
            burstDepth = 0.5f,
            pointerDepth = 0.5f,
            params = params,
        )

        val touch = FloatArray(4)
        val vel = FloatArray(2)
        fx.copyTouchTo(touch, vel)
        assertEquals(1f, touch[2], 1e-5f) // down
        assertTrue(vel[0] > 0f) // moved right
        assertTrue(fx.isAnimating)

        // Release emits instant ripple burst (age == burstRiseSec == 0f)
        queue.enqueue(TouchInputQueue.Event.Up(1200L))
        queue.drainTo(
            effects = fx,
            config = cfg,
            offsetX = 0f,
            offsetY = 0f,
            screenAspect = 9f / 16f,
            imageAspect = 9f / 16f,
            wipeEnabled = true,
            burstEnabled = true,
            pointerEnabled = true,
            wipeDepth = 0.5f,
            burstDepth = 0.5f,
            pointerDepth = 0.5f,
            params = params,
        )
        assertEquals(0f, fx.bursts[0].age, 1e-5f)
        assertTrue(fx.bursts[0].size >= TouchEffects.MIN_SIZE)
        fx.copyTouchTo(touch, vel)
        // Presence stays up immediately after release and eases back to 0 over update()
        assertTrue(touch[2] > 0f && touch[2] <= 1f)

        // After wipeRefreezeSec (2s), burstLifeSec (1s), and POINTER_FADE_SECONDS (0.6s), settles cleanly
        fx.update(3.5f, 4700L, params)
        fx.update(0.016f, 4716L, params)
        assertEquals(0f, fx.bursts[0].size, 1e-6f)
        assertFalse(fx.isAnimating)

        // Age keeps counting after finger lifts and presence fades out over 0.6 s
        fx.pointerDown(TouchEffects.Point(0.2f, 0.3f), 5000L)
        fx.update(0.2f, 5200L, params)
        fx.copyTouchTo(touch, vel)
        assertEquals(1f, touch[2], 1e-5f)
        assertEquals(0.2f, touch[3], 1e-4f)

        fx.pointerUp()
        fx.update(0.3f, 5500L, params)
        fx.copyTouchTo(touch, vel)
        assertEquals(0.5f, touch[2], 1e-3f) // halfway through 0.6 s fade
        assertEquals(0.5f, touch[3], 1e-4f) // age kept counting past lift
        assertTrue(fx.isAnimating)

        fx.update(0.35f, 5850L, params)
        fx.copyTouchTo(touch, vel)
        assertEquals(0f, touch[2], 1e-6f)
        assertFalse(fx.isAnimating)

        // Cancel fades uTouch.z over 0.6 s instead of snapping to 0 immediately
        fx.pointerDown(TouchEffects.Point(0.2f, 0.3f), 6000L)
        assertTrue(fx.isAnimating)
        fx.cancel()
        fx.copyTouchTo(touch, vel)
        assertEquals(1f, touch[2], 1e-6f)
        assertTrue(fx.isAnimating)
        fx.update(0.3f, 6300L, params)
        fx.copyTouchTo(touch, vel)
        assertEquals(0.5f, touch[2], 1e-3f)
        fx.update(0.35f, 6650L, params)
        fx.copyTouchTo(touch, vel)
        assertEquals(0f, touch[2], 1e-6f)
        assertFalse(fx.isAnimating)
    }

    @Test
    fun touchEffects_dayNightSwipeDropsBurstPreservesOnCancelAndResetsOnSwitch() {
        val fx = TouchEffects()
        // Consume initial wipeDirty upload
        assertTrue(fx.update(0.016f, 0L))

        val cfg = WallpaperConfig(
            frost = 0f,
            fireworks = 0f,
            extraFloats = mapOf("dayNight" to 1f, "petalBurst" to 1f),
        )
        val meta = ShaderMetadata(
            version = "day-night",
            shaderUrl = "https://auradepth.me/shaders/parallax.frag",
            sha256 = "0".repeat(64),
            burstKeys = setOf("petalBurst"),
        )
        assertTrue(cfg.hasDayNight)
        assertTrue(cfg.hasInteractiveTouch)
        assertTrue(cfg.hasInteractiveTouch(meta))

        val queue = TouchInputQueue()
        val params = TouchEffects.paramsFrom(cfg, meta)

        // Swipe left -> night (-1), drops pending petal burst, cancel preserves time
        queue.enqueue(TouchInputQueue.Event.Down(0.5f, 0.5f, 1000L))
        queue.enqueue(TouchInputQueue.Event.Move(0.35f, 0.5f, 1100L))
        queue.enqueue(TouchInputQueue.Event.Cancel)
        queue.drainTo(
            effects = fx,
            config = cfg,
            offsetX = 0f,
            offsetY = 0f,
            screenAspect = 9f / 16f,
            imageAspect = 9f / 16f,
            wipeEnabled = false,
            burstEnabled = true,
            pointerEnabled = false,
            wipeDepth = 0.65f,
            burstDepth = 0.02f,
            pointerDepth = 0.5f,
            params = params,
            dayNightEnabled = true,
        )
        assertEquals(-1f, fx.timeTarget, 1e-5f)
        assertEquals(0f, fx.bursts[0].size, 1e-6f)
        assertTrue(fx.isAnimating)

        // Eases toward target and settles
        repeat(40) { fx.update(0.1f, 1200L + it * 100L, params) }
        assertEquals(-1f, fx.timeOfDay, 1e-5f)
        assertFalse(fx.isAnimating)

        // Swipe up -> sunset (0), then right -> day (+1)
        queue.enqueue(TouchInputQueue.Event.Down(0.5f, 0.6f, 6000L))
        queue.enqueue(TouchInputQueue.Event.Move(0.5f, 0.45f, 6100L))
        queue.enqueue(TouchInputQueue.Event.Up(6150L))
        queue.drainTo(
            effects = fx,
            config = cfg,
            offsetX = 0f,
            offsetY = 0f,
            screenAspect = 9f / 16f,
            imageAspect = 9f / 16f,
            wipeEnabled = false,
            burstEnabled = true,
            pointerEnabled = false,
            wipeDepth = 0.65f,
            burstDepth = 0.02f,
            pointerDepth = 0.5f,
            params = params,
            dayNightEnabled = true,
        )
        assertEquals(0f, fx.timeTarget, 1e-5f)
        assertEquals(0f, fx.bursts[0].size, 1e-6f)

        // Swipe right -> day (+1)
        queue.enqueue(TouchInputQueue.Event.Down(0.4f, 0.5f, 6200L))
        queue.enqueue(TouchInputQueue.Event.Move(0.55f, 0.5f, 6300L))
        queue.enqueue(TouchInputQueue.Event.Up(6350L))
        queue.drainTo(
            effects = fx,
            config = cfg,
            offsetX = 0f,
            offsetY = 0f,
            screenAspect = 9f / 16f,
            imageAspect = 9f / 16f,
            wipeEnabled = false,
            burstEnabled = true,
            pointerEnabled = false,
            wipeDepth = 0.65f,
            burstDepth = 0.02f,
            pointerDepth = 0.5f,
            params = params,
            dayNightEnabled = true,
        )
        assertEquals(1f, fx.timeTarget, 1e-5f)

        // Swipe down -> sunset (0)
        queue.enqueue(TouchInputQueue.Event.Down(0.5f, 0.4f, 6400L))
        queue.enqueue(TouchInputQueue.Event.Move(0.5f, 0.55f, 6500L))
        queue.enqueue(TouchInputQueue.Event.Up(6550L))
        queue.drainTo(
            effects = fx,
            config = cfg,
            offsetX = 0f,
            offsetY = 0f,
            screenAspect = 9f / 16f,
            imageAspect = 9f / 16f,
            wipeEnabled = false,
            burstEnabled = true,
            pointerEnabled = false,
            wipeDepth = 0.65f,
            burstDepth = 0.02f,
            pointerDepth = 0.5f,
            params = params,
            dayNightEnabled = true,
        )
        assertEquals(0f, fx.timeTarget, 1e-5f)

        // Switching wallpaper resets both to 0
        fx.swipeDay(1f)
        fx.update(0.5f, 7000L, params)
        assertTrue(fx.timeOfDay > 0f)
        fx.reset()
        assertEquals(0f, fx.timeOfDay, 1e-6f)
        assertEquals(0f, fx.timeTarget, 1e-6f)
    }

    @Test
    fun touchEffects_weakestSlotProtectsLargeFreshBurst() {
        val fx = TouchEffects()
        // Slot 0: big charged burst (size 2.0, fresh)
        fx.startCharge(TouchEffects.Point(0.5f, 0.8f), 0L)
        fx.releaseCharge(1500L)
        // Slot 1..3: quick taps (size 0.7), advance age on slot 2 so it is weakest
        fx.startCharge(TouchEffects.Point(0.2f, 0.5f), 1600L)
        fx.releaseCharge(1650L)
        fx.startCharge(TouchEffects.Point(0.3f, 0.5f), 1700L)
        fx.releaseCharge(1750L)
        fx.bursts[2].age = 2.8f
        fx.startCharge(TouchEffects.Point(0.4f, 0.5f), 1800L)
        fx.releaseCharge(1850L)

        // New tap should replace slot 2 (weakest), NOT slot 0 (big fresh burst)
        fx.startCharge(TouchEffects.Point(0.8f, 0.4f), 2000L)
        fx.releaseCharge(2050L)
        assertEquals(2f, fx.bursts[0].size, 1e-4f)
        assertEquals(0.8f, fx.bursts[2].x, 1e-4f)
    }
}
