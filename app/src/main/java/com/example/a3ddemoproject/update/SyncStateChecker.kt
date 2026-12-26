package com.example.a3ddemoproject.update

import android.util.Log
import com.example.a3ddemoproject.BuildConfig
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Lightweight poll target at `<SUPPORT_WEBSITE_URL>/api/sync-state`.
 *
 * Returns `packsVersion`, `shaderVersion`, `appVersionCode`, and optional `notBefore` so periodic
 * checks can short-circuit on HTTP 304 (ETag) without fetching `/api/packs`, `/api/shader`,
 * or `/api/app-update`.
 */
data class SyncState(
    val packsVersion: String?,
    val shaderVersion: String?,
    val appVersionCode: Int?,
    val notBeforeMs: Long?,
)

sealed class SyncStateResult {
    data object NotConfigured : SyncStateResult()
    data class NotModified(val etag: String?) : SyncStateResult()
    data class Updated(val state: SyncState, val etag: String?) : SyncStateResult()
    data object Unavailable : SyncStateResult()
}

object SyncStateChecker {

    private const val TAG = "SyncStateChecker"
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 10_000
    const val FOREGROUND_THROTTLE_MS: Long = 30L * 60L * 1000L

    private val SHA256_HEX_REGEX = Regex("^[0-9a-f]{64}$")

    fun normalizeSha256(raw: String?): String? {
        val cleaned = raw?.trim()?.lowercase(Locale.US) ?: return null
        return cleaned.takeIf { SHA256_HEX_REGEX.matches(it) }
    }

    /**
     * Parses `notBefore` from either epoch milliseconds (`Long`/`Number`) or an ISO-8601 string
     * (compatible with `minSdk = 24`, no `java.time` required).
     */
    fun parseNotBeforeMillis(raw: Any?): Long? {
        return when (raw) {
            null, JSONObject.NULL -> null
            is Number -> raw.toLong().takeIf { it > 0L }
            is String -> {
                val trimmed = raw.trim()
                if (trimmed.isEmpty()) return null
                trimmed.toLongOrNull()?.takeIf { it > 0L } ?: parseIsoMillis(trimmed)
            }
            else -> null
        }
    }

    fun isPastNotBefore(notBeforeMs: Long?, nowMs: Long): Boolean =
        notBeforeMs == null || nowMs >= notBeforeMs

    fun isThrottleExpired(
        lastCheckMs: Long,
        nowMs: Long,
        throttleMs: Long = FOREGROUND_THROTTLE_MS,
    ): Boolean = lastCheckMs <= 0L || nowMs < lastCheckMs || (nowMs - lastCheckMs) >= throttleMs

    fun evaluateSyncState(
        packsVersion: String?,
        appVersionCode: Int?,
        notBefore: Any?,
        shaderVersion: String? = null,
    ): SyncState? {
        val cleanPacksVersion = packsVersion?.trim()?.takeIf { it.isNotEmpty() }
        val cleanShaderVersion = shaderVersion?.trim()?.takeIf { it.isNotEmpty() }
        val cleanVersionCode = appVersionCode?.takeIf { it > 0 }
        if (cleanPacksVersion == null && cleanShaderVersion == null && cleanVersionCode == null) return null
        return SyncState(
            packsVersion = cleanPacksVersion,
            shaderVersion = cleanShaderVersion,
            appVersionCode = cleanVersionCode,
            notBeforeMs = parseNotBeforeMillis(notBefore),
        )
    }

    fun parseSyncState(text: String): SyncState? {
        return try {
            val json = JSONObject(text)
            val packsVersion = if (json.has("packsVersion") && !json.isNull("packsVersion")) {
                json.optString("packsVersion", "")
            } else {
                null
            }
            val shaderVersion = if (json.has("shaderVersion") && !json.isNull("shaderVersion")) {
                json.optString("shaderVersion", "")
            } else {
                null
            }
            val appVersionCode = if (json.has("appVersionCode") && !json.isNull("appVersionCode")) {
                json.optInt("appVersionCode", -1)
            } else {
                null
            }
            val notBefore = if (json.has("notBefore") && !json.isNull("notBefore")) {
                json.opt("notBefore")
            } else {
                null
            }
            evaluateSyncState(
                packsVersion = packsVersion,
                shaderVersion = shaderVersion,
                appVersionCode = appVersionCode,
                notBefore = notBefore,
            )
        } catch (e: Exception) {
            runCatching { Log.w(TAG, "could not parse /api/sync-state response", e) }
            null
        }
    }

    suspend fun fetch(
        baseUrl: String = BuildConfig.SUPPORT_WEBSITE_URL,
        etag: String? = null,
    ): SyncStateResult = withContext(Dispatchers.IO) {
        val normalizedBase = baseUrl.trim().trimEnd('/')
        if (!normalizedBase.startsWith("https://")) return@withContext SyncStateResult.NotConfigured

        var connection: HttpURLConnection? = null
        try {
            val url = URL("$normalizedBase/api/sync-state")
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
                if (!etag.isNullOrBlank()) {
                    setRequestProperty("If-None-Match", etag)
                }
            }
            when (val code = connection.responseCode) {
                HttpURLConnection.HTTP_NOT_MODIFIED -> SyncStateResult.NotModified(
                    etag = connection.getHeaderField("ETag") ?: etag,
                )
                HttpURLConnection.HTTP_OK -> {
                    val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val state = parseSyncState(body) ?: return@withContext SyncStateResult.Unavailable
                    SyncStateResult.Updated(
                        state = state,
                        etag = connection.getHeaderField("ETag"),
                    )
                }
                else -> {
                    runCatching { Log.w(TAG, "/api/sync-state returned HTTP $code") }
                    SyncStateResult.Unavailable
                }
            }
        } catch (e: Exception) {
            runCatching { Log.w(TAG, "/api/sync-state check failed", e) }
            SyncStateResult.Unavailable
        } finally {
            connection?.disconnect()
        }
    }

    private fun parseIsoMillis(iso: String): Long? {
        // Normalize trailing 'Z' to '+0000' and strip colon in offset like '+05:30' -> '+0530' for SimpleDateFormat.
        val normalized = when {
            iso.endsWith("Z") || iso.endsWith("z") -> iso.dropLast(1) + "+0000"
            iso.length >= 6 && (iso[iso.length - 6] == '+' || iso[iso.length - 6] == '-') &&
                iso[iso.length - 3] == ':' ->
                iso.dropLast(3) + iso.takeLast(2)
            else -> iso
        }
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSZ",
            "yyyy-MM-dd'T'HH:mm:ssZ",
            "yyyy-MM-dd'T'HH:mm:ss.SSS",
            "yyyy-MM-dd'T'HH:mm:ss",
        )
        for (pattern in patterns) {
            val parser = SimpleDateFormat(pattern, Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
                isLenient = false
            }
            val parsed = runCatching { parser.parse(normalized)?.time }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }
}
