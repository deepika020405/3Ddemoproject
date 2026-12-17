package com.example.a3ddemoproject.auth

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** Authenticated Supabase user session persisted on this device. */
data class AuthSession(
    val accessToken: String,
    val refreshToken: String,
    val userId: String,
    val email: String,
    val fullName: String,
)

/** Outcome of the server-side 3-device security check RPC in Supabase. */
data class DeviceCheckResult(
    val allowed: Boolean,
    val deviceCount: Int,
    val maxDevices: Int,
    val reason: String,
)

/** One registered phone row from `public.user_devices`. */
data class RegisteredDevice(
    val id: String,
    val deviceId: String,
    val deviceName: String,
    val lastSeenAt: String,
    val isPrimary: Boolean = false,
)

/** One security activity row from `public.login_events`. */
data class LoginEvent(
    val id: String,
    val deviceName: String,
    val eventType: String,
    val createdAt: String,
)

/** Security snapshot displayed on the user's Profile page. */
data class ProfileSecurityData(
    val devices: List<RegisteredDevice>,
    val events: List<LoginEvent>,
    val errorMessage: String? = null,
)

/** Purpose passed to Supabase `/auth/v1/verify` when verifying an email code. */
enum class OtpPurpose(val supabaseType: String) {
    SIGNUP("signup"),
    LOGIN("email"),
}

/** Result returned by [SupabaseAuthClient] operations. */
sealed interface AuthResult {
    data class Success(
        val session: AuthSession,
        val deviceCheck: DeviceCheckResult,
    ) : AuthResult

    data class EmailConfirmationRequired(
        val email: String,
        val purpose: OtpPurpose,
        val message: String,
    ) : AuthResult

    data class DeviceLimitBlocked(
        val email: String,
        val deviceCount: Int,
        val maxDevices: Int,
        val message: String,
    ) : AuthResult

    data class Message(val text: String) : AuthResult

    data class Error(val message: String) : AuthResult
}

/** Input validation and Supabase payload parsers shared by the UI and unit tests. */
object AuthValidator {

    private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    private const val MIN_PASSWORD_LENGTH = 6
    private const val MIN_OTP_LENGTH = 6
    const val DEFAULT_MAX_DEVICES = 3

    fun isValidEmail(email: String): Boolean =
        EMAIL_REGEX.matches(email.trim())

    fun validateLogin(email: String, password: String): String? {
        if (!isValidEmail(email)) return "Enter a valid email address."
        if (password.isEmpty()) return "Enter your password."
        return null
    }

    fun validateSignUp(
        fullName: String,
        email: String,
        password: String,
        confirmPassword: String,
    ): String? {
        if (fullName.trim().length < 2) return "Enter your full name."
        if (!isValidEmail(email)) return "Enter a valid email address."
        if (password.length < MIN_PASSWORD_LENGTH) {
            return "Password must be at least $MIN_PASSWORD_LENGTH characters."
        }
        if (password != confirmPassword) return "Passwords do not match."
        return null
    }

    fun validateOtp(code: String): String? {
        val digits = code.trim()
        if (digits.length < MIN_OTP_LENGTH || !digits.all { it.isDigit() }) {
            return "Enter the 6-digit code sent to your email."
        }
        return null
    }

    fun parseDeviceCheckJson(rawJson: String): DeviceCheckResult {
        val trimmed = rawJson.trim()
        val obj = when {
            trimmed.startsWith("[") -> JSONArray(trimmed).getJSONObject(0)
            else -> JSONObject(trimmed)
        }
        return DeviceCheckResult(
            allowed = obj.optBoolean("allowed", false),
            deviceCount = obj.optInt("device_count", DEFAULT_MAX_DEVICES),
            maxDevices = obj.optInt("max_devices", DEFAULT_MAX_DEVICES),
            reason = obj.optString("reason", ""),
        )
    }

    fun extractErrorMessage(rawBody: String, fallback: String): String {
        val trimmed = rawBody.trim()
        if (!trimmed.startsWith("{")) return fallback
        return runCatching {
            val json = JSONObject(trimmed)
            listOf("msg", "error_description", "message", "error")
                .firstNotNullOfOrNull { key ->
                    json.optString(key).takeIf { it.isNotBlank() && it != "null" }
                }
                ?: fallback
        }.getOrDefault(fallback)
    }
}

/** Pure-JVM PKCE and OAuth URL helpers used by [SupabaseAuthClient]. */
object PkceHelper {

    private const val BASE64_URL_ALPHABET =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    fun generateCodeVerifier(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return base64UrlNoPadding(bytes)
    }

    fun codeChallengeS256(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(verifier.toByteArray(Charsets.US_ASCII))
        return base64UrlNoPadding(digest)
    }

    /** Encodes bytes as unpadded Base64URL (works on minSdk 24 and JVM tests). */
    fun base64UrlNoPadding(input: ByteArray): String {
        val out = StringBuilder((input.size * 4 + 2) / 3)
        var index = 0
        while (index < input.size) {
            val b0 = input[index].toInt() and 0xFF
            val hasB1 = index + 1 < input.size
            val hasB2 = index + 2 < input.size
            val b1 = if (hasB1) input[index + 1].toInt() and 0xFF else 0
            val b2 = if (hasB2) input[index + 2].toInt() and 0xFF else 0

            out.append(BASE64_URL_ALPHABET[b0 ushr 2])
            out.append(BASE64_URL_ALPHABET[((b0 and 0x03) shl 4) or (b1 ushr 4)])
            if (hasB1) {
                out.append(BASE64_URL_ALPHABET[((b1 and 0x0F) shl 2) or (b2 ushr 6)])
            }
            if (hasB2) {
                out.append(BASE64_URL_ALPHABET[b2 and 0x3F])
            }
            index += 3
        }
        return out.toString()
    }

    fun parseUrlParams(rawParams: String?): Map<String, String> {
        if (rawParams.isNullOrBlank()) return emptyMap()
        return rawParams.split("&")
            .mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) return@mapNotNull null
                val rawKey = part.substring(0, idx)
                val rawValue = part.substring(idx + 1)
                val key = runCatching { URLDecoder.decode(rawKey, Charsets.UTF_8.name()) }
                    .getOrDefault(rawKey)
                val value = runCatching { URLDecoder.decode(rawValue, Charsets.UTF_8.name()) }
                    .getOrDefault(rawValue)
                key to value
            }
            .toMap()
    }
}

/** Pure-JVM helpers for Profile screen formatting and Supabase REST JSON parsing. */
object ProfileParser {

    fun initialsFor(fullName: String, email: String): String {
        val parts = fullName.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (parts.size >= 2) {
            return "${parts[0].first().uppercaseChar()}${parts[1].first().uppercaseChar()}"
        }
        if (parts.size == 1 && parts[0].length >= 2) {
            return parts[0].take(2).uppercase()
        }
        val emailPrefix = email.substringBefore('@').trim()
        return emailPrefix.take(2).uppercase().ifBlank { "AD" }
    }

    fun parseDevices(rawJson: String): List<RegisteredDevice> {
        val trimmed = rawJson.trim()
        if (!trimmed.startsWith("[")) return emptyList()
        val array = JSONArray(trimmed)
        return buildList(array.length()) {
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val id = obj.optString("id")
                val deviceId = obj.optString("device_id")
                if (id.isBlank() || deviceId.isBlank()) continue
                add(
                    RegisteredDevice(
                        id = id,
                        deviceId = deviceId,
                        deviceName = obj.optString("device_name", "Android Device"),
                        lastSeenAt = obj.optString("last_seen_at", ""),
                        isPrimary = obj.optBoolean("is_primary", false),
                    )
                )
            }
        }
    }

    fun parseEvents(rawJson: String): List<LoginEvent> {
        val trimmed = rawJson.trim()
        if (!trimmed.startsWith("[")) return emptyList()
        val array = JSONArray(trimmed)
        return buildList(array.length()) {
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val id = obj.optString("id")
                if (id.isBlank()) continue
                add(
                    LoginEvent(
                        id = id,
                        deviceName = obj.optString("device_name", "Android Device"),
                        eventType = obj.optString("event_type", "login"),
                        createdAt = obj.optString("created_at", ""),
                    )
                )
            }
        }
    }

    fun primaryDevice(devices: List<RegisteredDevice>): RegisteredDevice? =
        devices.firstOrNull { it.isPrimary }

    fun canRemoveDevice(
        devices: List<RegisteredDevice>,
        currentDeviceId: String,
        target: RegisteredDevice,
    ): Boolean {
        val primary = primaryDevice(devices) ?: return false
        return primary.deviceId == currentDeviceId &&
            target.deviceId != currentDeviceId &&
            !target.isPrimary
    }

    fun eventTitle(eventType: String): String = when (eventType) {
        "signup" -> "Account created"
        "blocked_device_limit" -> "4th phone blocked"
        else -> "Signed in"
    }

    fun shortDate(
        isoTimestamp: String,
        targetTimeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        val trimmed = isoTimestamp.trim()
        if (trimmed.isBlank()) return "Recently"
        val parsedDate = parseIsoTimestamp(trimmed)
        if (parsedDate != null) {
            val out = SimpleDateFormat("dd MMM · hh:mm a", Locale.US).apply {
                timeZone = targetTimeZone
            }
            return out.format(parsedDate)
        }
        return if (trimmed.length >= 16) {
            "${trimmed.substring(0, 10)} · ${trimmed.substring(11, 16)}"
        } else {
            trimmed
        }
    }

    private fun parseIsoTimestamp(raw: String): java.util.Date? {
        // Normalize e.g. "2026-12-15T09:24:11.456789+00:00" or "...Z" -> "2026-12-15T09:24:11+0000"
        val withoutFraction = raw.replace(Regex("\\.\\d+"), "")
        val withOffset = if (withoutFraction.endsWith("Z")) {
            withoutFraction.dropLast(1) + "+0000"
        } else {
            withoutFraction.replace(Regex("([+-]\\d{2}):(\\d{2})$"), "$1$2")
        }
        val patterns = listOf("yyyy-MM-dd'T'HH:mm:ssZ", "yyyy-MM-dd'T'HH:mm:ss")
        for (pattern in patterns) {
            val parser = SimpleDateFormat(pattern, Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
                isLenient = false
            }
            val date = runCatching { parser.parse(withOffset) }.getOrNull()
            if (date != null) return date
        }
        return null
    }
}
