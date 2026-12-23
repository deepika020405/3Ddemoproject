package com.example.a3ddemoproject

import com.example.a3ddemoproject.update.AppUpdateChecker
import com.example.a3ddemoproject.wallpaper.PackSyncManager
import com.example.a3ddemoproject.wallpaper.PackSyncManager.ManifestPack
import com.example.a3ddemoproject.wallpaper.PackSyncManager.PackManifest
import com.example.a3ddemoproject.wallpaper.PackSyncManager.RemotePackFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PackSyncAndUpdateTest {

    private fun samplePack(
        id: String = "cybercity-overlook",
        updatedAt: String = "2026-12-18T06:41:51.972Z",
        bg: String? = "https://ik.imagekit.io/demo/bg_v1.webp?tr=orig-true",
        loop: String? = null,
    ) = ManifestPack(
        id = id,
        title = "Cybercity Overlook",
        category = "cybercity",
        width = 941,
        height = 1671,
        updatedAt = updatedAt,
        files = RemotePackFiles(
            image = "https://ik.imagekit.io/demo/image_v1.webp?tr=orig-true",
            depth = "https://ik.imagekit.io/demo/depth_v1.png?tr=orig-true",
            thumb = "https://ik.imagekit.io/demo/thumb_v1.webp?tr=orig-true",
            bg = bg,
            loop = loop,
        ),
    )

    @Test
    fun evaluateUpdate_requiresHigherVersionCodeAndHttpsApkUrl() {
        val parsed = AppUpdateChecker.evaluateUpdate(
            remoteVersionCode = 2,
            versionName = "1.1.0",
            apkUrl = "https://example.com/auradepth-1.1.0.apk",
            apkSize = "24 MB",
            releaseNotes = "Line 1\nLine 2",
            forceUpdate = true,
            currentVersionCode = 1,
        )
        assertNotNull(parsed)
        assertEquals(2, parsed!!.versionCode)
        assertEquals("1.1.0", parsed.versionName)
        assertEquals("https://example.com/auradepth-1.1.0.apk", parsed.apkUrl)
        assertEquals("24 MB", parsed.apkSize)
        assertEquals("Line 1\nLine 2", parsed.releaseNotes)
        assertTrue(parsed.forceUpdate)

        val parsedHash = AppUpdateChecker.parseUpdate(
            """{"versionCode":3,"apkUrl":"https://example.com/a.apk","apkSha256":"  ${"a".repeat(64)}  "}""",
            currentVersionCode = 1,
        )
        assertEquals("a".repeat(64), parsedHash?.apkSha256)

        // Same or lower integer versionCode yields no update.
        assertNull(
            AppUpdateChecker.evaluateUpdate(2, "1.1.0", "https://example.com/a.apk", null, null, false, 2),
        )
        assertNull(
            AppUpdateChecker.evaluateUpdate(1, "1.0.0", "https://example.com/a.apk", null, null, false, 2),
        )
        // Null versionCode or non-https URL yields no update.
        assertNull(
            AppUpdateChecker.evaluateUpdate(null, "1.2.0", "https://example.com/a.apk", null, null, false, 1),
        )
        assertNull(
            AppUpdateChecker.evaluateUpdate(5, "1.2.0", "http://example.com/a.apk", null, null, false, 1),
        )
        // Missing versionName falls back cleanly to v<code>.
        val fallback = AppUpdateChecker.evaluateUpdate(
            remoteVersionCode = 3,
            versionName = null,
            apkUrl = "https://example.com/a.apk",
            apkSize = " ",
            releaseNotes = "",
            forceUpdate = false,
            currentVersionCode = 1,
        )
        assertEquals("v3", fallback?.versionName)
        assertNull(fallback?.apkSize)
        assertNull(fallback?.releaseNotes)
    }

    @Test
    fun isSafePackId_blocksPathTraversal() {
        assertTrue(PackSyncManager.isSafePackId("cybercity-overlook"))
        assertTrue(PackSyncManager.isSafePackId("anime_new.v2"))
        assertFalse(PackSyncManager.isSafePackId(""))
        assertFalse(PackSyncManager.isSafePackId(".."))
        assertFalse(PackSyncManager.isSafePackId("../secret"))
        assertFalse(PackSyncManager.isSafePackId("a/b"))
    }

    @Test
    fun planPackUpdate_configOnlyEditDoesNotRedownloadImages() {
        val oldPack = samplePack(updatedAt = "2026-12-18T06:41:51.972Z")
        val configEdited = samplePack(updatedAt = "2026-12-22T08:00:00.000Z")
        val existing = setOf("image.webp", "depth.png", "thumb.webp", "bg.webp", "config.json")

        val plan = PackSyncManager.planPackUpdate(oldPack, configEdited, existing)
        assertTrue(plan.filesToDownload.isEmpty())
        assertTrue(plan.filesToDelete.isEmpty())
        assertTrue(plan.configChanged)
        assertTrue(plan.metadataChanged)
    }

    @Test
    fun planPackUpdate_changedFileUrlDownloadsOnlyThatFileAndMissingBgGetsRemoved() {
        val oldPack = samplePack(updatedAt = "2026-12-18T06:41:51.972Z")
        val existing = setOf("image.webp", "depth.png", "thumb.webp", "bg.webp", "config.json")

        val unchanged = PackSyncManager.planPackUpdate(oldPack, oldPack, existing)
        assertFalse(unchanged.hasChanges)

        val bgRemovedAndDepthUpdated = oldPack.copy(
            updatedAt = "2026-12-22T09:00:00.000Z",
            files = oldPack.files.copy(
                depth = "https://ik.imagekit.io/demo/depth_v2.png?tr=orig-true",
                bg = null,
            ),
        )
        val plan = PackSyncManager.planPackUpdate(oldPack, bgRemovedAndDepthUpdated, existing)
        assertEquals(
            listOf("depth.png" to "https://ik.imagekit.io/demo/depth_v2.png?tr=orig-true"),
            plan.filesToDownload,
        )
        assertEquals(listOf("bg.webp"), plan.filesToDelete)
        assertTrue(plan.configChanged)
    }

    @Test
    fun syncHelpers_firstSyncSilentAndActivePackPreservedOnDelete() {
        val p1 = samplePack(id = "pack-a")
        val p2 = samplePack(id = "pack-b")
        val oldManifest = PackManifest(
            etag = "\"v1\"",
            version = "v1",
            packs = listOf(p1, p2),
            knownPackIds = setOf("pack-a", "pack-b"),
        )

        assertTrue(PackSyncManager.computeNewPackIds(null, listOf("pack-a", "pack-b")).isEmpty())
        assertEquals(
            listOf("pack-c"),
            PackSyncManager.computeNewPackIds(oldManifest, listOf("pack-a", "pack-c")),
        )

        // pack-b was removed on server, but it is currently active so it must be kept on disk.
        assertTrue(
            PackSyncManager.computeDeletablePackIds(
                oldManifest = oldManifest,
                serverPackIds = setOf("pack-a"),
                activePackId = "pack-b",
            ).isEmpty(),
        )
        assertEquals(
            listOf("pack-b"),
            PackSyncManager.computeDeletablePackIds(
                oldManifest = oldManifest,
                serverPackIds = setOf("pack-a"),
                activePackId = "pack-a",
            ),
        )
    }
}
