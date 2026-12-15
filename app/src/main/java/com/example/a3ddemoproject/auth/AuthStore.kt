package com.example.a3ddemoproject.auth

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.provider.Settings
import java.util.UUID

/**
 * Persists the active Supabase session and a stable per-device identifier on this phone.
 */
class AuthStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadSession(): AuthSession? {
        val accessToken = prefs.getString(KEY_ACCESS_TOKEN, null).orEmpty()
        val refreshToken = prefs.getString(KEY_REFRESH_TOKEN, null).orEmpty()
        val userId = prefs.getString(KEY_USER_ID, null).orEmpty()
        val email = prefs.getString(KEY_EMAIL, null).orEmpty()
        val fullName = prefs.getString(KEY_FULL_NAME, null).orEmpty()
        if (accessToken.isBlank() || userId.isBlank() || email.isBlank()) return null
        return AuthSession(
            accessToken = accessToken,
            refreshToken = refreshToken,
            userId = userId,
            email = email,
            fullName = fullName,
        )
    }

    fun saveSession(session: AuthSession) {
        prefs.edit()
            .putString(KEY_ACCESS_TOKEN, session.accessToken)
            .putString(KEY_REFRESH_TOKEN, session.refreshToken)
            .putString(KEY_USER_ID, session.userId)
            .putString(KEY_EMAIL, session.email)
            .putString(KEY_FULL_NAME, session.fullName)
            .apply()
    }

    fun clearSession() {
        prefs.edit()
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_REFRESH_TOKEN)
            .remove(KEY_USER_ID)
            .remove(KEY_EMAIL)
            .remove(KEY_FULL_NAME)
            .apply()
    }

    fun savePendingPkceVerifier(verifier: String) {
        prefs.edit().putString(KEY_PKCE_VERIFIER, verifier).apply()
    }

    fun consumePendingPkceVerifier(): String? {
        val verifier = prefs.getString(KEY_PKCE_VERIFIER, null)
        if (verifier != null) {
            prefs.edit().remove(KEY_PKCE_VERIFIER).apply()
        }
        return verifier
    }

    /**
     * Stable identifier for this phone + app install.
     * Uses Android's app-scoped ANDROID_ID, falling back to a generated UUID if unavailable.
     */
    @SuppressLint("HardwareIds")
    fun deviceId(): String {
        val androidId = runCatching {
            Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull()?.takeIf { it.isNotBlank() }

        if (androidId != null) return androidId

        val existing = prefs.getString(KEY_FALLBACK_DEVICE_ID, null)
        if (!existing.isNullOrBlank()) return existing

        val generated = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_FALLBACK_DEVICE_ID, generated).apply()
        return generated
    }

    fun deviceName(): String {
        val manufacturer = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        return listOf(manufacturer, model)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(" ")
            .ifBlank { "Android Device" }
    }

    companion object {
        private const val PREFS_NAME = "auth_session"
        private const val KEY_ACCESS_TOKEN = "access_token"
        private const val KEY_REFRESH_TOKEN = "refresh_token"
        private const val KEY_USER_ID = "user_id"
        private const val KEY_EMAIL = "email"
        private const val KEY_FULL_NAME = "full_name"
        private const val KEY_FALLBACK_DEVICE_ID = "fallback_device_id"
        private const val KEY_PKCE_VERIFIER = "pkce_verifier"
    }
}
