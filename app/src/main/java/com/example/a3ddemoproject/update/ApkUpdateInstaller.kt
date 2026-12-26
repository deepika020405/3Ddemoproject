package com.example.a3ddemoproject.update

import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Handles in-app APK updates via [DownloadManager], SHA-256 verification, and [FileProvider] install.
 *
 * Files are saved to app-private external Downloads (`Download/updates/`), so no legacy storage
 * permission is needed and downloads survive process death.
 */
object ApkUpdateInstaller {

    private const val TAG = "ApkUpdateInstaller"
    private const val PREFS_NAME = "auradepth_apk_installer"
    private const val KEY_DOWNLOAD_ID = "download_id"
    private const val KEY_VERSION_CODE = "version_code"
    private const val KEY_EXPECTED_SHA256 = "expected_sha256"
    private const val KEY_APK_FILE_NAME = "apk_file_name"
    private const val UPDATES_SUBDIR = "updates"
    private const val BUFFER_SIZE = 16 * 1024

    sealed class DownloadStatus {
        data object Idle : DownloadStatus()
        data class Downloading(
            val downloadId: Long,
            val progressPercent: Int?,
            val isPending: Boolean = false,
        ) : DownloadStatus()
        data class Paused(
            val downloadId: Long,
            val progressPercent: Int?,
            val reason: String,
        ) : DownloadStatus()
        data class Complete(val downloadId: Long, val file: File, val expectedSha256: String?) : DownloadStatus()
        data class Failed(val message: String) : DownloadStatus()
    }

    sealed class Sha256Result {
        data class Verified(val actualSha256: String, val hashProvided: Boolean) : Sha256Result()
        data class Mismatch(val actualSha256: String, val expectedSha256: String) : Sha256Result()
        data object FileMissing : Sha256Result()
        data class ReadError(val message: String) : Sha256Result()
    }

    fun apkFileNameFor(versionCode: Int): String = "Auradepth-v$versionCode.apk"

    fun updatesDir(context: Context): File? {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return null
        return File(base, UPDATES_SUBDIR)
    }

    fun computeSha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Verifies [file] against [expectedSha256]. If a valid hash is provided and does not match,
     * the downloaded file is deleted immediately so it can never be installed.
     */
    fun verifyFileSha256(file: File, expectedSha256: String?): Sha256Result {
        if (!file.isFile || file.length() <= 0L) return Sha256Result.FileMissing
        val normalizedExpected = SyncStateChecker.normalizeSha256(expectedSha256)
        return try {
            val actual = computeSha256Hex(file)
            if (normalizedExpected != null && actual != normalizedExpected) {
                runCatching { file.delete() }
                Sha256Result.Mismatch(actualSha256 = actual, expectedSha256 = normalizedExpected)
            } else {
                Sha256Result.Verified(actualSha256 = actual, hashProvided = normalizedExpected != null)
            }
        } catch (e: Exception) {
            runCatching { Log.w(TAG, "SHA-256 verification error", e) }
            Sha256Result.ReadError(e.message ?: "Could not verify downloaded APK.")
        }
    }

    suspend fun verifyFileSha256Async(file: File, expectedSha256: String?): Sha256Result =
        withContext(Dispatchers.IO) { verifyFileSha256(file, expectedSha256) }

    fun startDownload(context: Context, info: AppUpdateInfo): Long? {
        if (!info.apkUrl.startsWith("https://")) return null
        val manager = context.getSystemService(DownloadManager::class.java) ?: return null
        val dir = updatesDir(context) ?: return null
        if (!dir.exists() && !dir.mkdirs()) return null

        // Clear older update downloads so stale APKs never pile up or get reused.
        clearDownload(context)

        val fileName = apkFileNameFor(info.versionCode)
        val targetFile = File(dir, fileName)
        if (targetFile.exists()) {
            targetFile.delete()
        }

        val request = DownloadManager.Request(Uri.parse(info.apkUrl))
            .setTitle("Auradepth ${info.versionName}")
            .setDescription("Downloading app update...")
            .setMimeType("application/vnd.android.package-archive")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(true)
            .setDestinationInExternalFilesDir(
                context,
                Environment.DIRECTORY_DOWNLOADS,
                "$UPDATES_SUBDIR/$fileName",
            )

        return try {
            val downloadId = manager.enqueue(request)
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putLong(KEY_DOWNLOAD_ID, downloadId)
                .putInt(KEY_VERSION_CODE, info.versionCode)
                .putString(KEY_EXPECTED_SHA256, SyncStateChecker.normalizeSha256(info.apkSha256))
                .putString(KEY_APK_FILE_NAME, fileName)
                .apply()
            downloadId
        } catch (e: Exception) {
            runCatching { Log.w(TAG, "DownloadManager enqueue failed", e) }
            null
        }
    }

    /** Maps `DownloadManager.COLUMN_REASON` for `STATUS_PAUSED` to clear user-facing text. */
    fun pausedReasonMessage(reasonCode: Int): String = when (reasonCode) {
        DownloadManager.PAUSED_WAITING_FOR_NETWORK -> "Waiting for network connection."
        DownloadManager.PAUSED_QUEUED_FOR_WIFI -> "Waiting for Wi-Fi to continue download."
        DownloadManager.PAUSED_WAITING_TO_RETRY -> "Download paused. Waiting to retry..."
        else -> "Download paused (code $reasonCode)."
    }

    /** Maps `DownloadManager.COLUMN_REASON` for `STATUS_FAILED` to clear user-facing text. */
    fun failedReasonMessage(reasonCode: Int): String = when (reasonCode) {
        DownloadManager.ERROR_INSUFFICIENT_SPACE -> "Not enough storage space to download the update."
        DownloadManager.ERROR_FILE_ERROR -> "Could not save the update file on device storage."
        DownloadManager.ERROR_HTTP_DATA_ERROR,
        DownloadManager.ERROR_UNHANDLED_HTTP_CODE,
        -> "Server error while downloading update (code $reasonCode)."
        DownloadManager.ERROR_TOO_MANY_REDIRECTS -> "Download link redirected too many times."
        DownloadManager.ERROR_CANNOT_RESUME -> "Download interrupted and could not resume."
        DownloadManager.ERROR_DEVICE_NOT_FOUND -> "Download storage is unavailable."
        else -> "Download failed (code $reasonCode). Check your connection and try again."
    }

    suspend fun queryStatusAsync(context: Context, targetVersionCode: Int): DownloadStatus =
        withContext(Dispatchers.IO) { queryStatus(context, targetVersionCode) }

    fun queryStatus(context: Context, targetVersionCode: Int): DownloadStatus {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedVersion = prefs.getInt(KEY_VERSION_CODE, -1)
        val downloadId = prefs.getLong(KEY_DOWNLOAD_ID, -1L)
        val fileName = prefs.getString(KEY_APK_FILE_NAME, null)
        val expectedSha256 = prefs.getString(KEY_EXPECTED_SHA256, null)

        if (downloadId <= 0L || fileName.isNullOrBlank() || savedVersion != targetVersionCode) {
            return DownloadStatus.Idle
        }

        val manager = context.getSystemService(DownloadManager::class.java)
            ?: return DownloadStatus.Failed("Download manager is unavailable on this device.")

        val query = DownloadManager.Query().setFilterById(downloadId)
        val cursor = runCatching { manager.query(query) }.getOrNull()
            ?: return DownloadStatus.Idle

        cursor.use { c ->
            if (!c.moveToFirst()) {
                return DownloadStatus.Idle
            }
            val statusIdx = c.getColumnIndex(DownloadManager.COLUMN_STATUS)
            val status = if (statusIdx >= 0) c.getInt(statusIdx) else return DownloadStatus.Idle
            val reasonIdx = c.getColumnIndex(DownloadManager.COLUMN_REASON)
            val reasonCode = if (reasonIdx >= 0) c.getInt(reasonIdx) else 0
            val downloadedIdx = c.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            val totalIdx = c.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
            val downloaded = if (downloadedIdx >= 0) c.getLong(downloadedIdx) else 0L
            val total = if (totalIdx >= 0) c.getLong(totalIdx) else -1L
            val percent = if (total > 0L && downloaded >= 0L) {
                ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
            } else {
                null
            }
            return when (status) {
                DownloadManager.STATUS_PENDING -> {
                    DownloadStatus.Downloading(downloadId, percent, isPending = true)
                }
                DownloadManager.STATUS_RUNNING -> {
                    DownloadStatus.Downloading(downloadId, percent, isPending = false)
                }
                DownloadManager.STATUS_PAUSED -> {
                    val reason = pausedReasonMessage(reasonCode)
                    runCatching { Log.i(TAG, "APK download $downloadId paused: reason=$reasonCode ($reason)") }
                    DownloadStatus.Paused(downloadId, percent, reason)
                }
                DownloadManager.STATUS_SUCCESSFUL -> {
                    val dir = updatesDir(context)
                        ?: return DownloadStatus.Failed("Update storage folder is unavailable.")
                    val file = File(dir, fileName)
                    if (!file.isFile || file.length() <= 0L) {
                        clearDownload(context)
                        DownloadStatus.Failed("Downloaded APK file is missing. Please try again.")
                    } else {
                        DownloadStatus.Complete(
                            downloadId = downloadId,
                            file = file,
                            expectedSha256 = expectedSha256,
                        )
                    }
                }
                DownloadManager.STATUS_FAILED -> {
                    val message = failedReasonMessage(reasonCode)
                    runCatching { Log.w(TAG, "APK download $downloadId failed: reason=$reasonCode ($message)") }
                    clearDownload(context)
                    DownloadStatus.Failed(message)
                }
                else -> DownloadStatus.Idle
            }
        }
    }

    fun clearDownload(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val oldId = prefs.getLong(KEY_DOWNLOAD_ID, -1L)
        if (oldId > 0L) {
            val manager = context.getSystemService(DownloadManager::class.java)
            runCatching { manager?.remove(oldId) }
        }
        updatesDir(context)?.listFiles()?.forEach { file ->
            runCatching { file.delete() }
        }
        prefs.edit().clear().apply()
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        return context.packageManager.canRequestPackageInstalls()
    }

    fun openUnknownAppsSettings(context: Context): Boolean {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }

    fun launchInstall(context: Context, apkFile: File): Boolean {
        return try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile,
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            runCatching { Log.w(TAG, "Could not launch APK installer", e) }
            false
        }
    }
}
