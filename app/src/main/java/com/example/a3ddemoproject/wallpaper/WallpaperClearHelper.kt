package com.example.a3ddemoproject.wallpaper

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.util.Log

/**
 * Removes Auradepth from the phone's Home and Lock screens when the user signs out
 * or when this phone is removed from the account.
 */
object WallpaperClearHelper {

    private const val TAG = "WallpaperClearHelper"

    enum class ClearResult {
        CLEARED,
        NOT_ACTIVE,
        FAILED,
    }

    /** Returns true when Auradepth is currently set as the active live wallpaper on Home or Lock. */
    fun isAuradepthActive(context: Context): Boolean {
        val appContext = context.applicationContext
        val manager = WallpaperManager.getInstance(appContext) ?: return false
        val expectedComponent = ComponentName(appContext, DepthWallpaperService::class.java)
        val homeComponent = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                manager.getWallpaperInfo(WallpaperManager.FLAG_SYSTEM)?.component
            } else {
                manager.wallpaperInfo?.component
            }
        }.onFailure { error ->
            Log.w(TAG, "Could not read home wallpaper info", error)
        }.getOrNull()

        val lockComponent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching {
                manager.getWallpaperInfo(WallpaperManager.FLAG_LOCK)?.component
            }.onFailure { error ->
                Log.w(TAG, "Could not read lock wallpaper info", error)
            }.getOrNull()
        } else {
            null
        }

        val liveEngineActive = DepthWallpaperService.isLiveEngineActive
        val active =
            homeComponent == expectedComponent ||
                lockComponent == expectedComponent ||
                liveEngineActive
        Log.i(
            TAG,
            "isAuradepthActive=$active home=$homeComponent lock=$lockComponent liveEngine=$liveEngineActive expected=$expectedComponent",
        )
        return active
    }

    /**
     * Clears both Home and Lock screens if Auradepth is currently active.
     */
    fun clearBothScreens(context: Context): ClearResult {
        val appContext = context.applicationContext
        val manager = WallpaperManager.getInstance(appContext) ?: return ClearResult.FAILED
        if (!isAuradepthActive(appContext)) return ClearResult.NOT_ACTIVE

        val cleared = runCatching {
            manager.clear(WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK)
            true
        }.onFailure { error ->
            Log.w(TAG, "Could not clear Home and Lock wallpaper flags together, trying default clear", error)
        }.getOrElse {
            runCatching {
                manager.clear()
                true
            }.onFailure { error ->
                Log.w(TAG, "Could not clear wallpaper", error)
            }.getOrDefault(false)
        }
        Log.i(TAG, "clearBothScreens cleared=$cleared")
        return if (cleared) ClearResult.CLEARED else ClearResult.FAILED
    }

    /**
     * Clears Home and Lock screens if Auradepth is currently active.
     * Returns true when Auradepth was active and clearing succeeded.
     */
    fun clearIfAuradepth(context: Context): Boolean =
        clearBothScreens(context) == ClearResult.CLEARED
}
