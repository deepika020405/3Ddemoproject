package com.example.a3ddemoproject.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.a3ddemoproject.BuildConfig
import com.example.a3ddemoproject.MainActivity
import com.example.a3ddemoproject.R
import com.example.a3ddemoproject.wallpaper.PackSyncManager
import com.example.a3ddemoproject.wallpaper.ShaderSyncManager
import com.example.a3ddemoproject.wallpaper.UnlockCodeManager
import java.util.concurrent.TimeUnit

/**
 * Periodically checks for published wallpaper packs, shader updates, custom unlocked packs,
 * and newer APK releases.
 *
 * - Runs every 2 hours (no flex window), connected network constraint, and exponential backoff.
 * - First checks lightweight `<SUPPORT_WEBSITE_URL>/api/sync-state` (ETag / 304) and only fetches
 *   `/api/packs`, `/api/shader`, or `/api/app-update` when something changed. Falls back cleanly
 *   if `/api/sync-state` is not yet deployed.
 * - Respects `notBefore` grace windows for update notifications and schedules a deferred OneTimeWork
 *   when `now < notBefore`.
 * - Uses separate notification channels (`wallpaper_updates` and `app_updates`) tapping into [MainActivity].
 * - Notifies once per release `versionCode` and once per new pack ID / packs version.
 */
class UpdateCheckWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val nowMs = System.currentTimeMillis()
        val savedEtag = prefs.getString(KEY_SYNC_STATE_ETAG, null)
        val savedPacksVersion = prefs.getString(KEY_LAST_PACKS_VERSION, null)
        val savedShaderVersion = prefs.getString(KEY_LAST_SHADER_VERSION, null)
        val savedAppVersionCode = prefs.getInt(KEY_LAST_APP_VERSION_CODE, -1)
        val appUpgraded = savedAppVersionCode in 1 until BuildConfig.VERSION_CODE
        val pendingNotBeforeMs = prefs.getLong(KEY_PENDING_UPDATE_NOT_BEFORE, -1L)
            .takeIf { it > 0L }

        // Always refresh saved unlock-code wallpapers on the periodic worker (CLAUDE.md section 12).
        UnlockCodeManager.refreshUnlockedPacks(applicationContext)

        val shouldCheckPacks: Boolean
        val shouldCheckShader: Boolean
        val shouldCheckUpdate: Boolean
        var serverSaysNoNewer = false
        var syncStateEtagToSave: String? = null
        var packsVersionToSave: String? = null
        var shaderVersionToSave: String? = null
        var fallbackNotBeforeMs: Long? = null

        when (val stateResult = SyncStateChecker.fetch(etag = if (appUpgraded) null else savedEtag)) {
            is SyncStateResult.NotConfigured -> return Result.success()
            is SyncStateResult.NotModified -> {
                val pendingDue = pendingNotBeforeMs != null &&
                    SyncStateChecker.isPastNotBefore(pendingNotBeforeMs, nowMs)
                if (!pendingDue && !appUpgraded) {
                    return Result.success()
                }
                shouldCheckPacks = appUpgraded
                shouldCheckShader = appUpgraded
                shouldCheckUpdate = pendingDue
                syncStateEtagToSave = stateResult.etag
            }
            is SyncStateResult.Updated -> {
                val state = stateResult.state
                syncStateEtagToSave = stateResult.etag
                packsVersionToSave = state.packsVersion
                shaderVersionToSave = state.shaderVersion
                fallbackNotBeforeMs = state.notBeforeMs
                shouldCheckPacks = appUpgraded || state.packsVersion == null || state.packsVersion != savedPacksVersion
                shouldCheckShader = appUpgraded || (state.shaderVersion != null && state.shaderVersion != savedShaderVersion)
                val remoteNewer = state.appVersionCode != null && state.appVersionCode > BuildConfig.VERSION_CODE
                serverSaysNoNewer = !remoteNewer
                val pendingDue = pendingNotBeforeMs != null &&
                    SyncStateChecker.isPastNotBefore(pendingNotBeforeMs, nowMs)
                shouldCheckUpdate = remoteNewer || pendingDue
            }
            is SyncStateResult.Unavailable -> {
                // Fallback when /api/sync-state isn't deployed yet or is temporarily unreachable.
                shouldCheckPacks = true
                shouldCheckShader = true
                shouldCheckUpdate = true
            }
        }

        var shaderSucceeded = true
        var shaderUpdated = false
        var syncedShaderVersion: String? = null
        if (shouldCheckShader) {
            val shaderResult = ShaderSyncManager.sync(applicationContext)
            shaderSucceeded = shaderResult.status != ShaderSyncManager.SyncStatus.ERROR &&
                shaderResult.status != ShaderSyncManager.SyncStatus.HASH_MISMATCH
            shaderUpdated = shaderResult.updated
            syncedShaderVersion = shaderResult.version ?: shaderVersionToSave
            if (shaderSucceeded && shaderVersionToSave != null) {
                prefs.edit().putString(KEY_LAST_SHADER_VERSION, shaderVersionToSave).apply()
            }
        }

        var packsSucceeded = true
        var newPackIdsFromSync: List<String> = emptyList()
        var updatedPackIdsFromSync: List<String> = emptyList()
        var syncedPacksVersion: String? = packsVersionToSave
        if (shouldCheckPacks) {
            val syncResult = PackSyncManager.sync(applicationContext)
            packsSucceeded = syncResult.status != PackSyncManager.SyncStatus.ERROR &&
                syncResult.status != PackSyncManager.SyncStatus.PARTIAL_FAILURE
            newPackIdsFromSync = syncResult.newPackIds
            updatedPackIdsFromSync = syncResult.updatedPackIds
            syncedPacksVersion = packsVersionToSave ?: syncResult.version
            if (newPackIdsFromSync.isNotEmpty()) {
                notifyNewPacks(
                    context = applicationContext,
                    newPackIds = newPackIdsFromSync,
                    packsVersion = syncedPacksVersion,
                )
            }
            if (packsSucceeded && packsVersionToSave != null) {
                prefs.edit().putString(KEY_LAST_PACKS_VERSION, packsVersionToSave).apply()
            }
        }

        if (shaderUpdated || updatedPackIdsFromSync.isNotEmpty()) {
            notifyEffectsUpdated(
                context = applicationContext,
                updatedPackIds = updatedPackIdsFromSync,
                packsVersion = syncedPacksVersion,
                shaderUpdated = shaderUpdated,
                shaderVersion = syncedShaderVersion,
                newPacksAlreadyNotified = newPackIdsFromSync.isNotEmpty(),
            )
        }

        var updateCheckSucceeded = true
        if (shouldCheckUpdate) {
            val updateInfo = AppUpdateChecker.check()
            if (updateInfo != null) {
                handleAppUpdateNotification(
                    context = applicationContext,
                    updateInfo = updateInfo,
                    fallbackNotBeforeMs = fallbackNotBeforeMs,
                    nowMs = nowMs,
                )
            } else if (fallbackNotBeforeMs != null && !SyncStateChecker.isPastNotBefore(fallbackNotBeforeMs, nowMs)) {
                // AppUpdateChecker returned null before notBefore (transient error or still unpublished).
                recordPendingUpdateNotBefore(applicationContext, fallbackNotBeforeMs)
                scheduleDeferredNotify(
                    context = applicationContext,
                    delayMs = (fallbackNotBeforeMs - nowMs).coerceAtLeast(1_000L),
                )
            } else if (serverSaysNoNewer) {
                clearPendingUpdateNotBefore(applicationContext)
            } else {
                // Transient failure or /api/sync-state unavailable: keep pendingNotBeforeMs intact and retry.
                if (pendingNotBeforeMs != null || fallbackNotBeforeMs != null) {
                    updateCheckSucceeded = false
                }
            }
        }

        if (packsSucceeded && shaderSucceeded && updateCheckSucceeded) {
            prefs.edit().apply {
                if (syncStateEtagToSave != null) putString(KEY_SYNC_STATE_ETAG, syncStateEtagToSave)
                putInt(KEY_LAST_APP_VERSION_CODE, BuildConfig.VERSION_CODE)
            }.apply()
        }

        return if ((!packsSucceeded || !shaderSucceeded || !updateCheckSucceeded) && runAttemptCount < MAX_RETRY_ATTEMPTS) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    companion object {
        private const val WORK_NAME = "auradepth_update_check"
        private const val DEFERRED_NOTIFY_WORK_NAME = "auradepth_deferred_notify"
        const val WALLPAPER_CHANNEL_ID = "wallpaper_updates"
        const val APP_UPDATE_CHANNEL_ID = "app_updates"
        const val EXTRA_OPEN_UPDATE_DIALOG = "open_update_dialog"
        private const val PREFS_NAME = "auradepth_updates"
        private const val KEY_LAST_NOTIFIED_VERSION_CODE = "last_notified_version_code"
        private const val KEY_LAST_NOTIFIED_PACKS_VERSION = "last_notified_packs_version"
        private const val KEY_LAST_NOTIFIED_EFFECTS_PACKS_VERSION = "last_notified_effects_packs_version"
        private const val KEY_LAST_NOTIFIED_SHADER_VERSION = "last_notified_shader_version"
        private const val KEY_LAST_PACKS_VERSION = "last_packs_version"
        private const val KEY_LAST_SHADER_VERSION = "last_shader_version"
        private const val KEY_LAST_APP_VERSION_CODE = "last_app_version_code"
        private const val KEY_SYNC_STATE_ETAG = "sync_state_etag"
        private const val KEY_PENDING_UPDATE_NOT_BEFORE = "pending_update_not_before"
        private const val KEY_LAST_FOREGROUND_CHECK_MS = "last_foreground_check_ms"
        private const val KEY_NOTIFIED_PACK_IDS = "notified_pack_ids"
        private const val KEY_ASKED_NOTIFICATIONS = "asked_notifications_permission"

        private const val NOTIFICATION_ID_PACKS = 1001
        private const val NOTIFICATION_ID_APP_UPDATE = 1002
        private const val NOTIFICATION_ID_APP_UPDATE_DOWNLOAD = 1003
        private const val NOTIFICATION_ID_EFFECTS = 1004
        private const val MAX_RETRY_ATTEMPTS = 3

        fun enqueue(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(
                2,
                TimeUnit.HOURS,
            )
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }

        fun scheduleDeferredNotify(context: Context, delayMs: Long) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<UpdateCheckWorker>()
                .setConstraints(constraints)
                .setInitialDelay(delayMs.coerceAtLeast(1_000L), TimeUnit.MILLISECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                DEFERRED_NOTIFY_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }

        fun shouldRunForegroundCheck(
            context: Context,
            nowMs: Long = System.currentTimeMillis(),
        ): Boolean {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val lastCheckMs = prefs.getLong(KEY_LAST_FOREGROUND_CHECK_MS, 0L)
            return SyncStateChecker.isThrottleExpired(lastCheckMs, nowMs)
        }

        fun markForegroundCheckCompleted(
            context: Context,
            nowMs: Long = System.currentTimeMillis(),
        ) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putLong(KEY_LAST_FOREGROUND_CHECK_MS, nowMs)
                .apply()
        }

        /** Posts the new-wallpaper notification once per unseen pack ID / packsVersion. */
        fun notifyNewPacks(
            context: Context,
            newPackIds: List<String>,
            packsVersion: String?,
        ) {
            if (newPackIds.isEmpty()) return
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val lastNotifiedPacksVersion = prefs.getString(KEY_LAST_NOTIFIED_PACKS_VERSION, null)
            val samePacksVersion = packsVersion != null && packsVersion == lastNotifiedPacksVersion
            if (samePacksVersion) return

            val notified = prefs.getStringSet(KEY_NOTIFIED_PACK_IDS, emptySet()).orEmpty()
            val unseen = newPackIds.filter { it !in notified }
            if (unseen.isEmpty()) return

            val count = unseen.size
            val message = if (count == 1) {
                "1 new 3D wallpaper is ready to preview."
            } else {
                "$count new 3D wallpapers are ready to preview."
            }
            val shown = showNotification(
                context = context,
                id = NOTIFICATION_ID_PACKS,
                channelId = WALLPAPER_CHANNEL_ID,
                title = "New Auradepth wallpapers",
                body = message,
            )
            if (!shown) return
            prefs.edit()
                .putStringSet(KEY_NOTIFIED_PACK_IDS, notified + unseen)
                .apply {
                    if (packsVersion != null) {
                        putString(KEY_LAST_NOTIFIED_PACKS_VERSION, packsVersion)
                    }
                }
                .apply()
        }

        /**
         * Posts one notification when existing wallpaper effects/configs or the OTA shader update.
         * Records the very first shader version silently so fresh installs don't spam.
         */
        fun notifyEffectsUpdated(
            context: Context,
            updatedPackIds: List<String>,
            packsVersion: String?,
            shaderUpdated: Boolean,
            shaderVersion: String?,
            newPacksAlreadyNotified: Boolean = false,
        ) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val lastNotifiedShader = prefs.getString(KEY_LAST_NOTIFIED_SHADER_VERSION, null)
            val lastNotifiedEffectsPacks = prefs.getString(KEY_LAST_NOTIFIED_EFFECTS_PACKS_VERSION, null)
            val lastNotifiedNewPacks = prefs.getString(KEY_LAST_NOTIFIED_PACKS_VERSION, null)

            var shouldNotifyShader = false
            var seedShaderBaseline = false
            if (shaderUpdated && !shaderVersion.isNullOrBlank()) {
                when {
                    lastNotifiedShader == null -> seedShaderBaseline = true
                    shaderVersion != lastNotifiedShader -> shouldNotifyShader = true
                }
            }

            val sameAsNotifiedPacks = packsVersion != null &&
                (packsVersion == lastNotifiedEffectsPacks || packsVersion == lastNotifiedNewPacks)
            val shouldNotifyPacks = updatedPackIds.isNotEmpty() &&
                !newPacksAlreadyNotified &&
                !sameAsNotifiedPacks

            if (!shouldNotifyShader && !shouldNotifyPacks) {
                if (seedShaderBaseline && shaderVersion != null) {
                    prefs.edit().putString(KEY_LAST_NOTIFIED_SHADER_VERSION, shaderVersion).apply()
                }
                return
            }

            val count = updatedPackIds.size
            val (title, body) = when {
                shouldNotifyShader && shouldNotifyPacks -> {
                    val packLabel = if (count == 1) "1 wallpaper" else "$count wallpapers"
                    "New effects updated" to "New 3D effects and $packLabel have been updated."
                }
                shouldNotifyShader -> {
                    "New effects updated" to "New 3D wallpaper effects are ready to preview."
                }
                else -> {
                    val packLabel = if (count == 1) "1 wallpaper's" else "$count wallpapers'"
                    "Wallpaper effects updated" to "$packLabel effects have been updated."
                }
            }

            val shown = showNotification(
                context = context,
                id = NOTIFICATION_ID_EFFECTS,
                channelId = WALLPAPER_CHANNEL_ID,
                title = title,
                body = body,
            )
            if (!shown) return

            prefs.edit().apply {
                if ((shouldNotifyShader || seedShaderBaseline) && !shaderVersion.isNullOrBlank()) {
                    putString(KEY_LAST_NOTIFIED_SHADER_VERSION, shaderVersion)
                }
                if (shouldNotifyPacks && packsVersion != null) {
                    putString(KEY_LAST_NOTIFIED_EFFECTS_PACKS_VERSION, packsVersion)
                }
            }.apply()
        }

        /** Shows or defers an app-update notification according to `notBefore`. */
        fun handleAppUpdateNotification(
            context: Context,
            updateInfo: AppUpdateInfo,
            fallbackNotBeforeMs: Long?,
            nowMs: Long = System.currentTimeMillis(),
        ) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val lastVersionCode = prefs.getInt(KEY_LAST_NOTIFIED_VERSION_CODE, -1)
            if (updateInfo.versionCode > lastVersionCode) {
                val effectiveNotBefore = updateInfo.notBeforeMs ?: fallbackNotBeforeMs
                if (SyncStateChecker.isPastNotBefore(effectiveNotBefore, nowMs)) {
                    val sizeSuffix = updateInfo.apkSize?.let { " ($it)" }.orEmpty()
                    val shown = showNotification(
                        context = context,
                        id = NOTIFICATION_ID_APP_UPDATE,
                        channelId = APP_UPDATE_CHANNEL_ID,
                        title = "Auradepth ${updateInfo.versionName} available$sizeSuffix",
                        body = updateInfo.releaseNotes?.lineSequence()?.firstOrNull()
                            ?: "Tap to open Auradepth and download the update.",
                        openUpdateDialog = true,
                        downloadUrl = updateInfo.apkUrl,
                    )
                    if (shown) {
                        prefs.edit()
                            .putInt(KEY_LAST_NOTIFIED_VERSION_CODE, updateInfo.versionCode)
                            .remove(KEY_PENDING_UPDATE_NOT_BEFORE)
                            .apply()
                    }
                } else if (effectiveNotBefore != null) {
                    recordPendingUpdateNotBefore(context, effectiveNotBefore)
                    scheduleDeferredNotify(
                        context = context,
                        delayMs = (effectiveNotBefore - nowMs).coerceAtLeast(1_000L),
                    )
                }
            } else {
                clearPendingUpdateNotBefore(context)
            }
        }

        fun markUpdateVersionNotified(context: Context, versionCode: Int) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_LAST_NOTIFIED_VERSION_CODE, versionCode)
                .remove(KEY_PENDING_UPDATE_NOT_BEFORE)
                .apply()
        }

        fun recordPendingUpdateNotBefore(context: Context, notBeforeMs: Long) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putLong(KEY_PENDING_UPDATE_NOT_BEFORE, notBeforeMs)
                .apply()
        }

        fun clearPendingUpdateNotBefore(context: Context) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_PENDING_UPDATE_NOT_BEFORE)
                .apply()
        }

        private fun showNotification(
            context: Context,
            id: Int,
            channelId: String,
            title: String,
            body: String,
            openUpdateDialog: Boolean = false,
            downloadUrl: String? = null,
        ): Boolean {
            if (!canPostNotifications(context)) return false
            ensureChannel(context)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager = context.getSystemService(NotificationManager::class.java)
                val channel = manager?.getNotificationChannel(channelId)
                if (channel != null && channel.importance == NotificationManager.IMPORTANCE_NONE) {
                    return false
                }
            }

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (openUpdateDialog) {
                    putExtra(EXTRA_OPEN_UPDATE_DIALOG, true)
                }
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                id,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val builder = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(R.drawable.ic_stat_auradepth)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)

            if (!downloadUrl.isNullOrBlank() && downloadUrl.startsWith("https://")) {
                val downloadIntent = Intent(Intent.ACTION_VIEW, Uri.parse(downloadUrl)).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                val downloadPendingIntent = PendingIntent.getActivity(
                    context,
                    NOTIFICATION_ID_APP_UPDATE_DOWNLOAD,
                    downloadIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                builder.addAction(0, "Download", downloadPendingIntent)
            }

            NotificationManagerCompat.from(context).notify(id, builder.build())
            return true
        }

        fun savedSyncStateEtag(context: Context): String? =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_SYNC_STATE_ETAG, null)

        fun savedPacksVersion(context: Context): String? =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_LAST_PACKS_VERSION, null)

        fun savedShaderVersion(context: Context): String? =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_LAST_SHADER_VERSION, null)

        fun savedAppVersionCode(context: Context): Int =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getInt(KEY_LAST_APP_VERSION_CODE, -1)

        fun saveSyncStateSnapshot(
            context: Context,
            etag: String?,
            packsVersion: String?,
            shaderVersion: String? = null,
            appVersionCode: Int = BuildConfig.VERSION_CODE,
        ) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .apply {
                    if (etag != null) putString(KEY_SYNC_STATE_ETAG, etag)
                    if (packsVersion != null) putString(KEY_LAST_PACKS_VERSION, packsVersion)
                    if (shaderVersion != null) putString(KEY_LAST_SHADER_VERSION, shaderVersion)
                    putInt(KEY_LAST_APP_VERSION_CODE, appVersionCode)
                }
                .apply()
        }

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(WALLPAPER_CHANNEL_ID) == null) {
                val wallpaperChannel = NotificationChannel(
                    WALLPAPER_CHANNEL_ID,
                    "Wallpaper Updates",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = "Notifications when new 3D wallpapers are published."
                }
                manager.createNotificationChannel(wallpaperChannel)
            }
            if (manager.getNotificationChannel(APP_UPDATE_CHANNEL_ID) == null) {
                val appUpdateChannel = NotificationChannel(
                    APP_UPDATE_CHANNEL_ID,
                    "App Updates",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = "Notifications when a new Auradepth APK version is available."
                }
                manager.createNotificationChannel(appUpdateChannel)
            }
        }

        fun canPostNotifications(context: Context): Boolean {
            if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        }

        fun hasRequestedNotificationPermission(context: Context): Boolean {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return prefs.getBoolean(KEY_ASKED_NOTIFICATIONS, false)
        }

        fun shouldRequestNotificationPermission(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
            if (canPostNotifications(context)) return false
            return !hasRequestedNotificationPermission(context)
        }

        fun markNotificationPermissionRequested(context: Context) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ASKED_NOTIFICATIONS, true)
                .apply()
        }
    }
}
