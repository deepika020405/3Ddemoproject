package com.example.a3ddemoproject

import com.example.a3ddemoproject.update.ApkUpdateInstaller
import com.example.a3ddemoproject.update.AppUpdateChecker
import com.example.a3ddemoproject.update.SyncStateChecker
import com.example.a3ddemoproject.wallpaper.PackSyncManager
import java.io.File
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

    @Test
    fun syncStateChecker_parsesFieldsNotBeforeAndThrottle() {
        val validSha = "A".repeat(64)
        val parsed = SyncStateChecker.evaluateSyncState(
            packsVersion = " v42 ",
            appVersionCode = 6,
            notBefore = "2026-12-23T10:35:00Z",
        )
        assertNotNull(parsed)
        assertEquals("v42", parsed!!.packsVersion)
        assertEquals(6, parsed.appVersionCode)
        assertNotNull(parsed.notBeforeMs)

        // Offset ISO timestamp and epoch millis are also supported.
        assertNotNull(SyncStateChecker.parseNotBeforeMillis("2026-12-23T16:05:00+05:30"))
        assertEquals(1_700_000_000_000L, SyncStateChecker.parseNotBeforeMillis(1_700_000_000_000L))
        assertNull(SyncStateChecker.parseNotBeforeMillis("not-a-date"))

        // SHA-256 normalization requires exact 64 hex chars.
        assertEquals("a".repeat(64), SyncStateChecker.normalizeSha256(" $validSha "))
        assertNull(SyncStateChecker.normalizeSha256("1234"))

        // Empty payload is rejected.
        assertNull(SyncStateChecker.evaluateSyncState(null, null, null))
        assertNull(SyncStateChecker.evaluateSyncState(" ", 0, null))

        // notBefore gate and 30-min throttle.
        val now = 1_700_000_000_000L
        assertFalse(SyncStateChecker.isPastNotBefore(now + 60_000L, now))
        assertTrue(SyncStateChecker.isPastNotBefore(now - 1L, now))
        assertTrue(SyncStateChecker.isPastNotBefore(null, now))

        assertTrue(SyncStateChecker.isThrottleExpired(0L, now))
        assertFalse(SyncStateChecker.isThrottleExpired(now - 10 * 60_000L, now))
        assertTrue(SyncStateChecker.isThrottleExpired(now - 31 * 60_000L, now))

        // AppUpdateChecker keeps normalized sha256 and notBeforeMs.
        val update = AppUpdateChecker.evaluateUpdate(
            remoteVersionCode = 6,
            versionName = "1.1.4",
            apkUrl = "https://github.com/deepika020405/3Ddemoproject/releases/download/v1.1.4/app.apk",
            apkSize = "28 MB",
            releaseNotes = "Fixes",
            forceUpdate = false,
            currentVersionCode = 5,
            apkSha256 = validSha,
            notBeforeMs = now + 300_000L,
        )
        assertEquals("a".repeat(64), update?.apkSha256)
        assertEquals(now + 300_000L, update?.notBeforeMs)
        assertNull(AppUpdateChecker.parseUpdate("null", currentVersionCode = 5))
        assertNull(AppUpdateChecker.parseUpdate("   ", currentVersionCode = 5))
    }

    @Test
    fun apkUpdateInstaller_verifiesSha256AndDeletesOnMismatch() {
        val tempFile = File.createTempFile("auradepth_test_", ".apk")
        try {
            tempFile.writeText("auradepth-apk-bytes")
            val actualHash = ApkUpdateInstaller.computeSha256Hex(tempFile)
            assertEquals(64, actualHash.length)

            // Matching hash (case-insensitive) succeeds and keeps file.
            val ok = ApkUpdateInstaller.verifyFileSha256(tempFile, actualHash.uppercase())
            assertTrue(ok is ApkUpdateInstaller.Sha256Result.Verified)
            assertTrue((ok as ApkUpdateInstaller.Sha256Result.Verified).hashProvided)
            assertTrue(tempFile.exists())

            // Missing hash still succeeds with hashProvided = false.
            val noHash = ApkUpdateInstaller.verifyFileSha256(tempFile, null)
            assertTrue(noHash is ApkUpdateInstaller.Sha256Result.Verified)
            assertFalse((noHash as ApkUpdateInstaller.Sha256Result.Verified).hashProvided)

            // Mismatch deletes the file immediately so it cannot be installed.
            val bad = ApkUpdateInstaller.verifyFileSha256(tempFile, "0".repeat(64))
            assertTrue(bad is ApkUpdateInstaller.Sha256Result.Mismatch)
            assertFalse(tempFile.exists())

            // Missing file reports FileMissing.
            assertTrue(
                ApkUpdateInstaller.verifyFileSha256(tempFile, actualHash) is
                    ApkUpdateInstaller.Sha256Result.FileMissing,
            )
            assertEquals("Auradepth-v6.apk", ApkUpdateInstaller.apkFileNameFor(6))
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun apkUpdateInstaller_mapsPausedAndFailedReasonCodes() {
        assertEquals(
            "Waiting for network connection.",
            ApkUpdateInstaller.pausedReasonMessage(android.app.DownloadManager.PAUSED_WAITING_FOR_NETWORK),
        )
        assertEquals(
            "Waiting for Wi-Fi to continue download.",
            ApkUpdateInstaller.pausedReasonMessage(android.app.DownloadManager.PAUSED_QUEUED_FOR_WIFI),
        )
        assertEquals(
            "Download paused. Waiting to retry...",
            ApkUpdateInstaller.pausedReasonMessage(android.app.DownloadManager.PAUSED_WAITING_TO_RETRY),
        )
        assertTrue(
            ApkUpdateInstaller.pausedReasonMessage(999).contains("999"),
        )
        assertEquals(
            "Not enough storage space to download the update.",
            ApkUpdateInstaller.failedReasonMessage(android.app.DownloadManager.ERROR_INSUFFICIENT_SPACE),
        )
        assertTrue(
            ApkUpdateInstaller.failedReasonMessage(999).contains("999"),
        )
    }
}
