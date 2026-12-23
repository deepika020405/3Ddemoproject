package com.example.a3ddemoproject.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.a3ddemoproject.MainActivity
import com.example.a3ddemoproject.R
import com.example.a3ddemoproject.wallpaper.PackSyncManager
import java.util.concurrent.TimeUnit

/**
 * Periodically checks for published wallpaper packs and newer APK releases.
 *
 * Follows CLAUDE.md section 11:
 * - Unique periodic WorkManager job every 12 hours when connected.
 * - Uses notification channel `app_updates` tapping into [MainActivity].
 * - Notifies once per release `versionCode` and once per new pack ID.
 */
class UpdateCheckWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        val syncResult = PackSyncManager.sync(applicationContext)
        if (syncResult.newPackIds.isNotEmpty()) {
            val notified = prefs.getStringSet(KEY_NOTIFIED_PACK_IDS, emptySet()).orEmpty()
            val unseen = syncResult.newPackIds.filter { it !in notified }
            if (unseen.isNotEmpty()) {
                val count = unseen.size
                val message = if (count == 1) {
                    "1 new 3D wallpaper is ready to preview."
                } else {
                    "$count new 3D wallpapers are ready to preview."
                }
                showNotification(
                    id = NOTIFICATION_ID_PACKS,
                    title = "New Auradepth wallpapers",
                    body = message,
                )
                prefs.edit()
                    .putStringSet(KEY_NOTIFIED_PACK_IDS, notified + unseen)
                    .apply()
            }
        }

        val updateInfo = AppUpdateChecker.check()
        if (updateInfo != null) {
            val lastVersionCode = prefs.getInt(KEY_LAST_NOTIFIED_VERSION_CODE, -1)
            if (updateInfo.versionCode > lastVersionCode) {
                val sizeSuffix = updateInfo.apkSize?.let { " ($it)" }.orEmpty()
                showNotification(
                    id = NOTIFICATION_ID_APP_UPDATE,
                    title = "Auradepth ${updateInfo.versionName} available$sizeSuffix",
                    body = updateInfo.releaseNotes?.lineSequence()?.firstOrNull()
                        ?: "Tap to open Auradepth and download the update.",
                )
                prefs.edit()
                    .putInt(KEY_LAST_NOTIFIED_VERSION_CODE, updateInfo.versionCode)
                    .apply()
            }
        }

        return Result.success()
    }

    private fun showNotification(id: Int, title: String, body: String) {
        if (!canPostNotifications(applicationContext)) return
        ensureChannel(applicationContext)

        val openIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            id,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(applicationContext).notify(id, notification)
    }

    companion object {
        private const val WORK_NAME = "auradepth_update_check"
        private const val CHANNEL_ID = "app_updates"
        private const val PREFS_NAME = "auradepth_updates"
        private const val KEY_LAST_NOTIFIED_VERSION_CODE = "last_notified_version_code"
        private const val KEY_NOTIFIED_PACK_IDS = "notified_pack_ids"
        private const val KEY_ASKED_NOTIFICATIONS = "asked_notifications_permission"

        private const val NOTIFICATION_ID_PACKS = 1001
        private const val NOTIFICATION_ID_APP_UPDATE = 1002

        fun enqueue(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(12, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "App & Wallpaper Updates",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Notifications for new 3D wallpapers and Auradepth app updates."
            }
            manager.createNotificationChannel(channel)
        }

        fun canPostNotifications(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        }

        fun shouldRequestNotificationPermission(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
            if (canPostNotifications(context)) return false
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return !prefs.getBoolean(KEY_ASKED_NOTIFICATIONS, false)
        }

        fun markNotificationPermissionRequested(context: Context) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ASKED_NOTIFICATIONS, true)
                .apply()
        }
    }
}
