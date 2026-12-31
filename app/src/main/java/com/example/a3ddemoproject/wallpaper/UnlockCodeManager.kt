package com.example.a3ddemoproject.wallpaper

import android.content.Context
import android.util.Log
import com.example.a3ddemoproject.BuildConfig
import com.example.a3ddemoproject.auth.AuthStore
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Redeems and refreshes private custom wallpapers via `POST <SUPPORT_WEBSITE_URL>/api/unlock`.
 *
 * Follows CLAUDE.md section 12:
 * - Sends the user's code as typed (no client-side format rejection) plus `ANDROID_ID`.
 * - Never writes the code or `deviceId` to logs.
 * - Marks downloaded packs with `source = "code"` and saves the tidy returned `code` in `manifest.json`.
 * - Failed refreshes never delete an unlocked pack.
 */
object UnlockCodeManager {

    private const val TAG = "UnlockCodeManager"
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000

    sealed class UnlockResult {
        data class Success(val pack: WallpaperPack, val tidyCode: String) : UnlockResult()
        data class Error(val reason: String, val message: String) : UnlockResult()
    }

    data class ParsedUnlockSuccess(
        val tidyCode: String,
        val remotePack: PackSyncManager.RemotePack,
    )

    /** Parses a `200 OK` JSON response from `POST /api/unlock`. */
    fun parseSuccessResponse(text: String): ParsedUnlockSuccess? = try {
        val json = JSONObject(text)
        val tidyCode = json.optString("code", "").trim().takeIf { it.isNotEmpty() } ?: return null
        val packObj = json.optJSONObject("pack") ?: return null
        val baseEntry = PackSyncManager.ManifestPack.fromJson(packObj) ?: return null
        val unlockedEntry = baseEntry.copy(
            source = PackSyncManager.SOURCE_CODE,
            unlockCode = tidyCode,
        )
        val configObj = packObj.optJSONObject("config") ?: JSONObject()
        ParsedUnlockSuccess(
            tidyCode = tidyCode,
            remotePack = PackSyncManager.RemotePack(entry = unlockedEntry, configJson = configObj),
        )
    } catch (e: Exception) {
        runCatching { Log.w(TAG, "could not parse /api/unlock success response") }
        null
    }

    /** Maps a non-200 HTTP response from `/api/unlock` to a user-facing error message. */
    fun mapErrorResponse(httpCode: Int, body: String?): UnlockResult.Error {
        val json = body?.let {
            try {
                JSONObject(it)
            } catch (_: Exception) {
                null
            }
        }
        val reason = json?.optString("reason", "")?.trim()?.takeIf { it.isNotEmpty() }
            ?: when (httpCode) {
                400 -> "bad_request"
                403 -> "device_limit"
                404 -> "invalid_code"
                410 -> "revoked"
                429 -> "rate_limited"
                else -> "unavailable"
            }
        val serverMessage = json?.optString("error", "")?.trim()?.takeIf { it.isNotEmpty() }
        val message = when (reason) {
            "invalid_code" -> "This code isn't right"
            "device_limit" -> serverMessage ?: "This code has reached its device limit."
            "revoked" -> serverMessage ?: "This code is no longer active."
            "rate_limited" -> serverMessage ?: "Too many wrong codes from this network. Try again in an hour."
            "bad_request" -> serverMessage ?: "Please enter a valid unlock code."
            else -> serverMessage ?: "Please try again later."
        }
        return UnlockResult.Error(reason = reason, message = message)
    }

    /** Builds the JSON request body for `POST /api/unlock`. */
    fun buildRequestJson(code: String, deviceId: String): String =
        JSONObject().apply {
            put("code", code)
            put("deviceId", deviceId)
        }.toString()

    suspend fun redeem(
        context: Context,
        rawCode: String,
        baseUrl: String = BuildConfig.SUPPORT_WEBSITE_URL,
    ): UnlockResult = withContext(Dispatchers.IO) {
        val normalizedBase = baseUrl.trim().trimEnd('/')
        if (!normalizedBase.startsWith("https://")) {
            return@withContext UnlockResult.Error(
                reason = "unavailable",
                message = "Unlock service is not configured.",
            )
        }
        val trimmedCode = rawCode.trim()
        if (trimmedCode.isEmpty()) {
            return@withContext UnlockResult.Error(
                reason = "bad_request",
                message = "Enter your unlock code first.",
            )
        }

        val appContext = context.applicationContext
        val deviceId = AuthStore(appContext).deviceId()
        when (val response = postUnlock(normalizedBase, trimmedCode, deviceId)) {
            is HttpOutcome.Success -> {
                val parsed = parseSuccessResponse(response.body)
                    ?: return@withContext UnlockResult.Error(
                        reason = "unavailable",
                        message = "Received an unexpected response. Please try again later.",
                    )
                val (ok, _) = PackSyncManager.installOrUpdateUnlockedPack(appContext, parsed.remotePack)
                if (!ok) {
                    return@withContext UnlockResult.Error(
                        reason = "download_failed",
                        message = "Unlocked, but downloading the wallpaper failed. Check your connection and try again.",
                    )
                }
                UnlockResult.Success(
                    pack = parsed.remotePack.entry.toWallpaperPack(),
                    tidyCode = parsed.tidyCode,
                )
            }
            is HttpOutcome.HttpError -> mapErrorResponse(response.code, response.body)
            is HttpOutcome.Offline -> UnlockResult.Error(
                reason = "offline",
                message = "No internet connection. Check your connection and try again.",
            )
        }
    }

    /**
     * True only when the server explicitly says this unlock code no longer exists (`404`)
     * or was revoked (`410`). Never removes a pack on offline, 5xx, 429, 403, or 400 errors.
     */
    fun shouldRemoveOnRefreshError(httpCode: Int, body: String?): Boolean =
        httpCode == 404 || httpCode == 410

    /**
     * Re-checks every saved `source = "code"` wallpaper with the website so tuning updates
     * and admin deletions/revocations reach the customer automatically.
     * Transient errors (offline, 5xx, 429, 403) always leave the downloaded wallpaper untouched.
     */
    suspend fun refreshUnlockedPacks(
        context: Context,
        baseUrl: String = BuildConfig.SUPPORT_WEBSITE_URL,
    ): Boolean = withContext(Dispatchers.IO) {
        val normalizedBase = baseUrl.trim().trimEnd('/')
        if (!normalizedBase.startsWith("https://")) return@withContext false

        val appContext = context.applicationContext
        val manifest = PackSyncManager.readManifest(appContext) ?: return@withContext false
        val unlocked = manifest.packs.filter { it.isCustomUnlocked && !it.unlockCode.isNullOrBlank() }
        if (unlocked.isEmpty()) return@withContext false

        val deviceId = AuthStore(appContext).deviceId()
        var anyChanged = false
        for (entry in unlocked) {
            val code = entry.unlockCode ?: continue
            when (val outcome = postUnlock(normalizedBase, code, deviceId)) {
                is HttpOutcome.Success -> {
                    val parsed = parseSuccessResponse(outcome.body) ?: continue
                    val (ok, changed) = PackSyncManager.installOrUpdateUnlockedPack(appContext, parsed.remotePack)
                    if (ok && changed) {
                        anyChanged = true
                    }
                }
                is HttpOutcome.HttpError -> {
                    val mapped = mapErrorResponse(outcome.code, outcome.body)
                    runCatching {
                        Log.i(TAG, "refresh ${entry.id}: HTTP ${outcome.code} reason=${mapped.reason}")
                    }
                    if (shouldRemoveOnRefreshError(outcome.code, outcome.body)) {
                        if (PackSyncManager.removeUnlockedPack(appContext, entry.id)) {
                            anyChanged = true
                        }
                    }
                }
                is HttpOutcome.Offline -> continue
            }
        }
        anyChanged
    }

    private sealed class HttpOutcome {
        data class Success(val body: String) : HttpOutcome()
        data class HttpError(val code: Int, val body: String?) : HttpOutcome()
        data object Offline : HttpOutcome()
    }

    private fun postUnlock(baseUrl: String, code: String, deviceId: String): HttpOutcome {
        var connection: HttpURLConnection? = null
        return try {
            val payload = buildRequestJson(code, deviceId).toByteArray(Charsets.UTF_8)
            connection = (URL("$baseUrl/api/unlock").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
                setFixedLengthStreamingMode(payload.size)
            }
            connection.outputStream.use { it.write(payload) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status == HttpURLConnection.HTTP_OK) {
                HttpOutcome.Success(body)
            } else {
                Log.w(TAG, "/api/unlock returned HTTP $status")
                HttpOutcome.HttpError(status, body)
            }
        } catch (_: IOException) {
            HttpOutcome.Offline
        } catch (_: Exception) {
            HttpOutcome.HttpError(500, null)
        } finally {
            connection?.disconnect()
        }
    }
}
