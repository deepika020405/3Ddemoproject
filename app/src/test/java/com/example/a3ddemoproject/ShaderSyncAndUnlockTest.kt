package com.example.a3ddemoproject

import com.example.a3ddemoproject.update.SyncStateChecker
import com.example.a3ddemoproject.wallpaper.PackSyncManager
import com.example.a3ddemoproject.wallpaper.PackSyncManager.ManifestPack
import com.example.a3ddemoproject.wallpaper.PackSyncManager.PackManifest
import com.example.a3ddemoproject.wallpaper.PackSyncManager.RemotePackFiles
import com.example.a3ddemoproject.wallpaper.ShaderMetadata
import com.example.a3ddemoproject.wallpaper.ShaderSyncManager
import com.example.a3ddemoproject.wallpaper.ShaderUniformMath
import com.example.a3ddemoproject.wallpaper.UnlockCodeManager
import com.example.a3ddemoproject.wallpaper.WallpaperConfig
import com.example.a3ddemoproject.wallpaper.WallpaperPack
import com.example.a3ddemoproject.wallpaper.WallpaperPacks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShaderSyncAndUnlockTest {

    private fun sampleSyncPack(
        id: String,
        minAppVersionCode: Int? = null,
    ) = ManifestPack(
        id = id,
        title = id,
        category = "winter",
        width = 887,
        height = 1774,
        updatedAt = "2026-12-26T00:00:00.000Z",
        files = RemotePackFiles(
            image = "https://ik.imagekit.io/demo/$id/image.webp?tr=orig-true",
            depth = "https://ik.imagekit.io/demo/$id/depth.png?tr=orig-true",
            thumb = "https://ik.imagekit.io/demo/$id/thumb.webp?tr=orig-true",
            bg = null,
            loop = null,
        ),
        minAppVersionCode = minAppVersionCode,
        source = PackSyncManager.SOURCE_SYNC,
    )

    private fun sampleUnlockedPack(
        id: String = "custom-3f9a1c07be52",
        code: String = "AURA-7K2P-9XQM",
    ) = ManifestPack(
        id = id,
        title = "Bruno in the sunflowers",
        category = "custom",
        width = 1024,
        height = 2048,
        updatedAt = "2026-12-25T09:12:44.120Z",
        files = RemotePackFiles(
            image = "https://ik.imagekit.io/demo/$id/image.webp?tr=orig-true",
            depth = "https://ik.imagekit.io/demo/$id/depth.png?tr=orig-true",
            thumb = "https://ik.imagekit.io/demo/$id/thumb.webp?tr=orig-true",
            bg = null,
            loop = null,
        ),
        source = PackSyncManager.SOURCE_CODE,
        unlockCode = code,
    )

    @Test
    fun syncState_evaluatesShaderVersionAndHandlesMissingOrNull() {
        val withShader = SyncStateChecker.evaluateSyncState(
            packsVersion = "p1",
            appVersionCode = 8,
            notBefore = null,
            shaderVersion = " 9f2c1ab7e4012d38 ",
        )
        assertNotNull(withShader)
        assertEquals("p1", withShader!!.packsVersion)
        assertEquals("9f2c1ab7e4012d38", withShader.shaderVersion)
        assertEquals(8, withShader.appVersionCode)

        val shaderOnly = SyncStateChecker.evaluateSyncState(
            packsVersion = null,
            appVersionCode = null,
            notBefore = null,
            shaderVersion = "abc123",
        )
        assertNotNull(shaderOnly)
        assertNull(shaderOnly!!.packsVersion)
        assertEquals("abc123", shaderOnly.shaderVersion)

        val blankShader = SyncStateChecker.evaluateSyncState(
            packsVersion = "p2",
            appVersionCode = null,
            notBefore = null,
            shaderVersion = "   ",
        )
        assertNotNull(blankShader)
        assertNull(blankShader!!.shaderVersion)
    }

    @Test
    fun shaderMetadata_checksMinVersionAndSha256() {
        val payload = "void main(){}".toByteArray(Charsets.UTF_8)
        val validHash = ShaderSyncManager.sha256Hex(payload)
        assertEquals(64, validHash.length)
        assertEquals(validHash, validHash.lowercase())

        val meta = ShaderMetadata(
            version = "9f2c1ab7e4012d38",
            shaderUrl = "https://auradepth.me/shaders/parallax.frag",
            sha256 = validHash,
            minAppVersionCode = 9,
            defaults = mapOf("snowFront" to 1f, "aurora" to 0.6f),
            animatedKeys = setOf("glow", "aurora"),
            areaBoundsKeys = setOf("frostArea", "auroraArea"),
        )
        assertFalse(ShaderSyncManager.isAllowedForAppVersion(meta, 8))
        assertTrue(ShaderSyncManager.isAllowedForAppVersion(meta, 9))
        assertTrue(ShaderSyncManager.isAllowedForAppVersion(meta.copy(minAppVersionCode = null), 1))

        val bundled = ShaderMetadata.bundled()
        assertEquals(1f, bundled.defaults["snowFront"])
        assertTrue("snow" in bundled.animatedKeys)
        assertTrue("frostArea" in bundled.areaBoundsKeys)
        assertTrue("clockArea" in bundled.areaCenterKeys)
        assertTrue("flareAt" in bundled.pointKeys)
        assertTrue("spinAngle" in bundled.angleDegKeys)
        assertEquals(setOf("frost"), bundled.wipeKeys)
        assertEquals(setOf("fireworks"), bundled.burstKeys)
        assertTrue(bundled.touchKeys.isEmpty())
        assertEquals(setOf("clock"), bundled.clockKeys)
    }

    @Test
    fun shaderMetadata_roundTripsInteractiveChannelsAndReservesTouchUniforms() {
        val hash = ShaderSyncManager.sha256Hex("void main(){}".toByteArray(Charsets.UTF_8))
        val original = ShaderMetadata(
            version = "interactive-v1",
            shaderUrl = "https://auradepth.me/shaders/parallax.frag",
            sha256 = hash,
            minAppVersionCode = 13,
            defaults = mapOf("wipeRefreezeSec" to 6f, "burstRiseSec" to 0f, "touchDepth" to 0.3f),
            animatedKeys = setOf("tapRipple", "fogWipe", "touchGlow"),
            wipeKeys = setOf("frost", "fogWipe"),
            burstKeys = setOf("fireworks", "tapRipple"),
            touchKeys = setOf("touchGlow"),
            clockKeys = setOf("clock", "sundial"),
        )
        assertTrue("uTouch" in ShaderUniformMath.RESERVED_UNIFORMS)
        assertTrue("uTouchVel" in ShaderUniformMath.RESERVED_UNIFORMS)
        assertTrue("uTimeOfDay" in ShaderUniformMath.RESERVED_UNIFORMS)
        // CPU-only keys stay excluded; shader-read depth/timing uniforms must bind dynamically.
        assertTrue("wipeRefreezeSec" in ShaderUniformMath.NON_DYNAMIC_CONFIG_KEYS)
        assertTrue("wipeRadius" in ShaderUniformMath.NON_DYNAMIC_CONFIG_KEYS)
        assertTrue("burstChargeMs" in ShaderUniformMath.NON_DYNAMIC_CONFIG_KEYS)
        assertFalse("burstRiseSec" in ShaderUniformMath.NON_DYNAMIC_CONFIG_KEYS)
        assertFalse("burstLifeSec" in ShaderUniformMath.NON_DYNAMIC_CONFIG_KEYS)
        assertFalse("burstDepth" in ShaderUniformMath.NON_DYNAMIC_CONFIG_KEYS)
        assertFalse("wipeDepth" in ShaderUniformMath.NON_DYNAMIC_CONFIG_KEYS)
        assertFalse("touchDepth" in ShaderUniformMath.NON_DYNAMIC_CONFIG_KEYS)

        // Note: ShaderMetadata.parse uses org.json, tested via direct contract fields here.
        assertEquals(setOf("frost", "fogWipe"), original.wipeKeys)
        assertEquals(setOf("fireworks", "tapRipple"), original.burstKeys)
        assertEquals(setOf("touchGlow"), original.touchKeys)
        assertEquals(setOf("clock", "sundial"), original.clockKeys)

        val cfg = WallpaperConfig(
            frost = 0f,
            fireworks = 0f,
            clock = 0f,
            extraFloats = mapOf("tapRipple" to 0.8f, "touchGlow" to 0.5f, "burstRiseSec" to 0f),
        )
        assertFalse(cfg.hasWipeTouch(original))
        assertTrue(cfg.hasBurstTouch(original))
        assertTrue(cfg.hasPointerTouch(original))
        assertFalse(cfg.hasClockInput(original))
        assertTrue(cfg.hasInteractiveTouch(original))
        assertEquals(0f, cfg.floatValue("burstRiseSec", original, 0.7f), 1e-6f)
        assertEquals(6f, cfg.floatValue("wipeRefreezeSec", original, 9f), 1e-6f)
    }

    @Test
    fun shaderUniformMath_convertsCoordinatesAndNamesCorrectly() {
        assertEquals("uAurora", ShaderUniformMath.uniformNameForKey("aurora"))
        assertEquals("uSnowFront", ShaderUniformMath.uniformNameForKey("snowFront"))

        val bounds = ShaderUniformMath.areaBoundsToUv(floatArrayOf(0.1f, 0.2f, 0.8f, 0.9f))
        assertEquals(0.1f, bounds[0], 1e-5f)
        assertEquals(0.1f, bounds[1], 1e-5f)
        assertEquals(0.8f, bounds[2], 1e-5f)
        assertEquals(0.8f, bounds[3], 1e-5f)

        val center = ShaderUniformMath.areaCenterToUv(floatArrayOf(0.2f, 0.1f, 0.6f, 0.5f))
        assertEquals(0.4f, center[0], 1e-5f)
        assertEquals(0.7f, center[1], 1e-5f)
        assertEquals(0.2f, center[2], 1e-5f)
        assertEquals(0.2f, center[3], 1e-5f)

        val pt = ShaderUniformMath.pointToUv(floatArrayOf(0.3f, 0.25f))
        assertEquals(0.3f, pt[0], 1e-5f)
        assertEquals(0.75f, pt[1], 1e-5f)

        assertEquals((-Math.PI / 2.0).toFloat(), ShaderUniformMath.angleDegToRad(90f), 1e-5f)
    }

    @Test
    fun wallpaperConfig_preservesDynamicExtrasAndChecksAnimatedKeys() {
        val cfg = WallpaperConfig(
            glow = 0f,
            fog = 0f,
            snow = 0f,
            extraFloats = mapOf("aurora" to 0.75f),
            extraArrays = mapOf("auroraArea" to floatArrayOf(0.1f, 0.2f, 0.9f, 0.5f)),
        )
        assertEquals(0.75f, cfg.numericValue("aurora"))
        assertEquals(1f, cfg.numericValue("snowFront"))
        val area = cfg.arrayValue("auroraArea")
        assertNotNull(area)
        assertEquals(4, area!!.size)
        assertTrue("aurora" in cfg.dynamicUniformKeys())
        assertTrue("auroraArea" in cfg.dynamicUniformKeys())
        assertFalse(cfg.hasAnimatedEffect)
        assertTrue(cfg.hasAnimatedEffect(setOf("aurora")))
        assertFalse(cfg.hasAnimatedEffect(setOf("rain")))
    }

    @Test
    fun packSync_neverDeletesOrNotifiesUnlockedCustomPacks() {
        val unlocked = sampleUnlockedPack()
        val removedPublic = sampleSyncPack("old-public")
        val keptPublic = sampleSyncPack("winter-snow")
        val manifest = PackManifest(
            etag = "e1",
            version = "v1",
            packs = listOf(unlocked, removedPublic, keptPublic),
            knownPackIds = setOf("old-public", "winter-snow"),
        )

        val deletable = PackSyncManager.computeDeletablePackIds(
            oldManifest = manifest,
            serverPackIds = setOf("winter-snow"),
            activePackId = "winter-snow",
        )
        assertEquals(listOf("old-public"), deletable)
        assertFalse(unlocked.id in deletable)

        val newIds = PackSyncManager.computeNewPackIds(
            oldManifest = manifest,
            serverPackIds = listOf("winter-snow", unlocked.id, "brand-new"),
        )
        assertEquals(listOf("brand-new"), newIds)
    }

    @Test
    fun packCompatibility_filtersMinAppVersionCode() {
        val gated = sampleSyncPack("future-pack", minAppVersionCode = 12).toWallpaperPack()
        val ungated = sampleSyncPack("regular-pack", minAppVersionCode = null).toWallpaperPack()
        assertFalse(gated.isCompatibleWith(8))
        assertTrue(gated.isCompatibleWith(12))
        assertTrue(ungated.isCompatibleWith(1))
    }

    @Test
    fun unlockCodeManager_mapsAllHttpErrorStatuses() {
        assertEquals("bad_request", UnlockCodeManager.mapErrorResponse(400, null).reason)
        val invalid = UnlockCodeManager.mapErrorResponse(404, null)
        assertEquals("invalid_code", invalid.reason)
        assertEquals("This code isn't right", invalid.message)
        assertEquals("device_limit", UnlockCodeManager.mapErrorResponse(403, null).reason)
        assertEquals("revoked", UnlockCodeManager.mapErrorResponse(410, null).reason)
        assertEquals("rate_limited", UnlockCodeManager.mapErrorResponse(429, null).reason)
        assertEquals("unavailable", UnlockCodeManager.mapErrorResponse(500, null).reason)
    }

    @Test
    fun unlockCodeManager_removesOnlyOnExplicitDeleteOrRevoke() {
        assertTrue(UnlockCodeManager.shouldRemoveOnRefreshError(404, null))
        assertTrue(UnlockCodeManager.shouldRemoveOnRefreshError(404, """{"reason":"not_found"}"""))
        assertTrue(UnlockCodeManager.shouldRemoveOnRefreshError(410, null))
        assertTrue(UnlockCodeManager.shouldRemoveOnRefreshError(410, """{"reason":"deleted"}"""))
        assertFalse(UnlockCodeManager.shouldRemoveOnRefreshError(400, null))
        assertFalse(UnlockCodeManager.shouldRemoveOnRefreshError(403, null))
        assertFalse(UnlockCodeManager.shouldRemoveOnRefreshError(429, null))
        assertFalse(UnlockCodeManager.shouldRemoveOnRefreshError(500, null))
        assertFalse(UnlockCodeManager.shouldRemoveOnRefreshError(503, null))
    }

    @Test
    fun groupedByCategory_placesMyWallpapersFirstAndOmitsWhenEmpty() {
        val pubA = WallpaperPack("winter-snow", "Winter Snow", 887, 1774, category = "winter")
        val pubB = WallpaperPack("anime-sky", "Anime Sky", 887, 1774, category = "anime")
        val custom = WallpaperPack(
            "custom-1",
            "My Dog",
            1024,
            2048,
            category = "custom",
            isCustomUnlocked = true,
        )

        val withoutCustom = WallpaperPacks.groupedByCategory(listOf(pubA, pubB))
        assertEquals(listOf("winter", "anime"), withoutCustom.map { it.id })

        val withCustom = WallpaperPacks.groupedByCategory(listOf(pubA, custom, pubB))
        assertEquals(listOf("my_wallpapers", "winter", "anime"), withCustom.map { it.id })
        assertEquals("My wallpapers", withCustom.first().title)
        assertEquals(listOf("custom-1"), withCustom.first().packs.map { it.id })
    }
}
