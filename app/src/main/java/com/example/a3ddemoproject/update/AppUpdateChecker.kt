package com.example.a3ddemoproject.update

import android.util.Log
import com.example.a3ddemoproject.BuildConfig
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Checks `<SUPPORT_WEBSITE_URL>/api/app-update` for a newer signed APK.
 *
 * Follows CLAUDE.md section 11:
 * - An update exists only when `versionCode` and `apkUrl` are both set and
 *   `versionCode > BuildConfig.VERSION_CODE`.
 * - Always compares integer `versionCode`, never `versionName`.
 * - Any network or parsing failure returns null and never blocks the app.
 */
data class AppUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val apkSize: String?,
    val releaseNotes: String?,
    val forceUpdate: Boolean,
    val apkSha256: String? = null,
    val notBeforeMs: Long? = null,
)

object AppUpdateChecker {

    private const val TAG = "AppUpdateChecker"
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000

    /** Pure update comparison rule exposed for JVM unit tests. */
    fun evaluateUpdate(
        remoteVersionCode: Int?,
        versionName: String?,
        apkUrl: String?,
        apkSize: String?,
        releaseNotes: String?,
        forceUpdate: Boolean,
        currentVersionCode: Int = BuildConfig.VERSION_CODE,
        apkSha256: String? = null,
        notBeforeMs: Long? = null,
    ): AppUpdateInfo? {
        if (remoteVersionCode == null || remoteVersionCode <= currentVersionCode) return null
        val cleanUrl = apkUrl?.trim()?.takeIf { it.startsWith("https://") } ?: return null
        val cleanName = versionName?.trim()?.takeIf { it.isNotEmpty() } ?: "v$remoteVersionCode"
        return AppUpdateInfo(
            versionCode = remoteVersionCode,
            versionName = cleanName,
            apkUrl = cleanUrl,
            apkSize = apkSize?.trim()?.takeIf { it.isNotEmpty() },
            releaseNotes = releaseNotes?.trim()?.takeIf { it.isNotEmpty() },
            forceUpdate = forceUpdate,
            apkSha256 = SyncStateChecker.normalizeSha256(apkSha256),
            notBeforeMs = notBeforeMs?.takeIf { it > 0L },
        )
    }

    /** Parses the JSON body of `GET /api/app-update`. */
    fun parseUpdate(
        text: String,
        currentVersionCode: Int = BuildConfig.VERSION_CODE,
    ): AppUpdateInfo? {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) return null
        return try {
            val json = JSONObject(trimmed)
            val remoteCode = if (json.has("versionCode") && !json.isNull("versionCode")) {
                json.optInt("versionCode", -1).takeIf { it > 0 }
            } else {
                null
            }
            evaluateUpdate(
                remoteVersionCode = remoteCode,
                versionName = json.nonBlankString("versionName"),
                apkUrl = json.nonBlankString("apkUrl"),
                apkSize = json.nonBlankString("apkSize"),
                releaseNotes = json.nonBlankString("releaseNotes"),
                forceUpdate = json.optBoolean("forceUpdate", false),
                currentVersionCode = currentVersionCode,
                apkSha256 = json.nonBlankString("apkSha256"),
                notBeforeMs = if (json.has("notBefore") && !json.isNull("notBefore")) {
                    SyncStateChecker.parseNotBeforeMillis(json.opt("notBefore"))
                } else {
                    null
                },
            )
        } catch (e: Exception) {
            Log.w(TAG, "could not parse /api/app-update response", e)
            null
        }
    }

    suspend fun check(
        baseUrl: String = BuildConfig.SUPPORT_WEBSITE_URL,
        currentVersionCode: Int = BuildConfig.VERSION_CODE,
    ): AppUpdateInfo? = withContext(Dispatchers.IO) {
        val normalizedBase = baseUrl.trim().trimEnd('/')
        if (!normalizedBase.startsWith("https://")) return@withContext null

        var connection: HttpURLConnection? = null
        try {
            val url = URL("$normalizedBase/api/app-update")
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                Log.w(TAG, "/api/app-update returned HTTP ${connection.responseCode}")
                return@withContext null
            }
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            parseUpdate(body, currentVersionCode)
        } catch (e: Exception) {
            Log.w(TAG, "/api/app-update check failed", e)
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun JSONObject.nonBlankString(name: String): String? {
        if (!has(name) || isNull(name)) return null
        return optString(name, "").trim().takeIf { it.isNotEmpty() }
    }
}
