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

    fun clearIfAuradepth(context: Context) {
        val appContext = context.applicationContext
        val manager = WallpaperManager.getInstance(appContext) ?: return
        val expectedComponent = ComponentName(appContext, DepthWallpaperService::class.java)
        val activeComponent = runCatching { manager.wallpaperInfo?.component }.getOrNull()

        // Only clear if Auradepth itself is currently the active live wallpaper.
        if (activeComponent != expectedComponent) return

        runCatching {
            manager.clear(WallpaperManager.FLAG_SYSTEM)
        }.onFailure { error ->
            Log.w(TAG, "Could not clear home screen wallpaper", error)
        }
        runCatching {
            manager.clear(WallpaperManager.FLAG_LOCK)
        }.onFailure { error ->
            Log.w(TAG, "Could not clear lock screen wallpaper", error)
        }
    }
}
