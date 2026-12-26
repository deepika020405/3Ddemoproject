package com.example.a3ddemoproject.wallpaper

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.util.Log

/**
 * Removes Auradepth from the phone's Home and Lock screens when the user signs out
 * or when this phone is removed from the account.
 */
object WallpaperClearHelper {

    private const val TAG = "WallpaperClearHelper"

    /**
     * Clears Home and Lock screens if Auradepth is currently active.
     * Returns true when Auradepth was active and at least one screen was cleared.
     */
    fun clearIfAuradepth(context: Context): Boolean {
        val appContext = context.applicationContext
        val manager = WallpaperManager.getInstance(appContext) ?: return false
        val expectedComponent = ComponentName(appContext, DepthWallpaperService::class.java)
        val activeComponent = runCatching { manager.wallpaperInfo?.component }.getOrNull()

        // Only clear if Auradepth itself is currently the active live wallpaper.
        if (activeComponent != expectedComponent) return false

        var cleared = false
        runCatching {
            manager.clear(WallpaperManager.FLAG_SYSTEM)
            cleared = true
        }.onFailure { error ->
            Log.w(TAG, "Could not clear home screen wallpaper", error)
        }
        runCatching {
            manager.clear(WallpaperManager.FLAG_LOCK)
            cleared = true
        }.onFailure { error ->
            Log.w(TAG, "Could not clear lock screen wallpaper", error)
        }
        return cleared
    }
}
