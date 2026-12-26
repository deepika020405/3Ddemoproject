package com.example.a3ddemoproject.wallpaper

import android.content.Context
import android.content.SharedPreferences

/**
 * Which pack is live, plus any values tuned on the device.
 *
 * The app writes here and the wallpaper service listens, so changing the pack or a
 * slider takes effect on the home screen without re-applying the wallpaper.
 */
class WallpaperStore(context: Context) {

    private val appContext: Context = context.applicationContext

    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    var selectedPackId: String
        get() = prefs.getString(KEY_SELECTED, null)
            ?: WallpaperPacks.firstId(appContext)
        set(value) = prefs.edit().putString(KEY_SELECTED, value).apply()

    /** The pack's shipped/synced config with the device's tuned values merged over it. */
    fun configFor(packId: String): WallpaperConfig {
        val shipped = shippedConfigFor(packId)
        val override = prefs.getString(overrideKey(packId), null) ?: return shipped
        return WallpaperConfig.parse(override, shipped)
    }

    /** The pack's shipped/synced config, ignoring anything tuned on the device. */
    fun shippedConfigFor(packId: String): WallpaperConfig =
        WallpaperConfig.forPack(appContext, packId)

    /** Notifies the running wallpaper service when sync updates the active pack's files/config. */
    fun recordActivePackRevision(revision: String) {
        prefs.edit().putString(KEY_ACTIVE_PACK_REVISION, revision).apply()
    }

    /** Notifies the running wallpaper service when `/api/shader` delivers a new shader. */
    fun recordShaderRevision(revision: String) {
        prefs.edit().putString(KEY_SHADER_REVISION, revision).apply()
    }

    fun hasOverride(packId: String): Boolean = prefs.contains(overrideKey(packId))

    fun saveOverride(packId: String, config: WallpaperConfig) {
        prefs.edit().putString(overrideKey(packId), config.toJson().toString()).apply()
    }

    fun clearOverride(packId: String) {
        prefs.edit().remove(overrideKey(packId)).apply()
    }

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    private fun overrideKey(packId: String) = "$KEY_OVERRIDE_PREFIX$packId"

    companion object {
        private const val NAME = "depth_wallpaper"
        const val KEY_SELECTED = "selected_pack"
        const val KEY_ACTIVE_PACK_REVISION = "active_pack_revision"
        const val KEY_SHADER_REVISION = "shader_revision"
        private const val KEY_OVERRIDE_PREFIX = "config_"

        /** True for any key the wallpaper service should reload on. */
        fun affectsWallpaper(key: String?): Boolean =
            key == KEY_SELECTED ||
                key == KEY_ACTIVE_PACK_REVISION ||
                key == KEY_SHADER_REVISION ||
                (key?.startsWith(KEY_OVERRIDE_PREFIX) == true)
    }
}
