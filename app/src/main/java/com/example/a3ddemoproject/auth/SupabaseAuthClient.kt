package com.example.a3ddemoproject.auth

import android.net.Uri
import android.util.Log
import com.example.a3ddemoproject.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Lightweight Supabase Auth + Postgres RPC client using standard Android networking.
 *
 * Enforces the server-side 3-phone limit via `register_device_for_user`, which also logs
 * every login and blocked 4th-device attempt to `login_events` so Supabase + Brevo can
 * send security notification emails.
 */
class SupabaseAuthClient(
    private val supabaseUrl: String = BuildConfig.SUPABASE_URL.trimEnd('/'),
    private val anonKey: String = BuildConfig.SUPABASE_ANON_KEY,
) {

    fun isConfigured(): Boolean =
        supabaseUrl.startsWith("https://") && anonKey.isNotBlank()

    fun buildGoogleSignInUri(codeVerifier: String): Uri? {
        if (!isConfigured()) return null
        val challenge = PkceHelper.codeChallengeS256(codeVerifier)
        val encodedRedirect = URLEncoder.encode(REDIRECT_URI, Charsets.UTF_8.name())
        val encodedChallenge = URLEncoder.encode(challenge, Charsets.UTF_8.name())
        return Uri.parse(
            "$supabaseUrl/auth/v1/authorize" +
                "?provider=google" +
                "&redirect_to=$encodedRedirect" +
                "&code_challenge=$encodedChallenge" +
                "&code_challenge_method=S256"
        )
    }

    suspend fun completeGoogleCallback(
        callbackUri: Uri,
        codeVerifier: String?,
        deviceId: String,
        deviceName: String,
    ): AuthResult = withContext(Dispatchers.IO) {
        if (!isConfigured()) return@withContext notConfiguredError()

        val queryParams = PkceHelper.parseUrlParams(callbackUri.encodedQuery)
        val fragmentParams = PkceHelper.parseUrlParams(callbackUri.encodedFragment)
        logDebug(
            "OAuth callback received: queryKeys=${queryParams.keys}, " +
                "fragmentKeys=${fragmentParams.keys}, hasVerifier=${!codeVerifier.isNullOrBlank()}"
        )
        val oauthError = queryParams["error_description"]
            ?: queryParams["error"]
            ?: fragmentParams["error_description"]
            ?: fragmentParams["error"]
        if (!oauthError.isNullOrBlank()) {
            logError("OAuth provider error: $oauthError")
            return@withContext AuthResult.Error(oauthError)
        }

        val authCode = queryParams["code"] ?: fragmentParams["code"]
        if (!authCode.isNullOrBlank()) {
            if (codeVerifier.isNullOrBlank()) {
                logError("OAuth callback has code= but codeVerifier is missing.")
                return@withContext AuthResult.Error(
                    "Google sign-in session expired (missing PKCE verifier). Please try again."
                )
            }
            logDebug("Exchanging PKCE auth_code with Supabase...")
            val resp = postJson(
                path = "/auth/v1/token?grant_type=pkce",
                body = JSONObject()
                    .put("auth_code", authCode)
                    .put("code_verifier", codeVerifier),
                bearerToken = null,
            ) ?: run {
                logError("PKCE token exchange failed: network error")
                return@withContext networkError()
            }

            if (resp.code !in 200..299) {
                val msg = AuthValidator.extractErrorMessage(resp.body, "Google sign-in failed.")
                logError("PKCE token exchange HTTP ${resp.code}: $msg")
                return@withContext AuthResult.Error(msg)
            }

            val session = parseSession(resp.body, fallbackEmail = "")
                ?: run {
                    logError("PKCE token exchange succeeded (HTTP ${resp.code}) but session parse failed.")
                    return@withContext AuthResult.Error("Could not read Google sign-in session.")
                }
            logDebug("PKCE token exchange succeeded; registering device for user=${session.userId}")
            return@withContext completeDeviceRegistration(
                session = session,
                deviceId = deviceId,
                deviceName = deviceName,
                eventType = "login",
            )
        }

        val accessToken = fragmentParams["access_token"] ?: queryParams["access_token"]
        if (!accessToken.isNullOrBlank()) {
            logDebug("Implicit access_token callback received; fetching /auth/v1/user")
            val refreshToken = (fragmentParams["refresh_token"] ?: queryParams["refresh_token"]).orEmpty()
            val userResp = getJson(path = "/auth/v1/user", bearerToken = accessToken)
                ?: run {
                    logError("Fetching /auth/v1/user failed: network error")
                    return@withContext networkError()
                }
            if (userResp.code !in 200..299) {
                logError("Fetching /auth/v1/user failed: HTTP ${userResp.code}")
                return@withContext AuthResult.Error("Could not verify Google account.")
            }
            val userJson = runCatching { JSONObject(userResp.body) }.getOrNull()
                ?: return@withContext AuthResult.Error("Unexpected Google user profile.")
            val userId = userJson.optNonNull("id")
                ?: return@withContext AuthResult.Error("Missing Google user ID.")
            val metadata = userJson.optJSONObject("user_metadata")
            val email = userJson.optNonNull("email")
                ?: metadata?.optNonNull("email")
                ?: return@withContext AuthResult.Error("Google account did not provide an email.")
            val fullName = metadata?.optNonNull("full_name")
                ?: metadata?.optNonNull("name")
                ?: ""

            val session = AuthSession(
                accessToken = accessToken,
                refreshToken = refreshToken,
                userId = userId,
                email = email,
                fullName = fullName,
            )
            logDebug("Implicit Google session verified; registering device for user=$userId")
            return@withContext completeDeviceRegistration(
                session = session,
                deviceId = deviceId,
                deviceName = deviceName,
                eventType = "login",
            )
        }

        logError("OAuth callback contained neither code= nor access_token=")
        AuthResult.Error(
            if (queryParams.isEmpty() && fragmentParams.isEmpty()) {
                "Google sign-in was cancelled."
            } else {
                "Google sign-in did not return a login code or token. Check Supabase Redirect URLs."
            }
        )
    }

    suspend fun signInWithPassword(
        email: String,
        password: String,
        deviceId: String,
        deviceName: String,
    ): AuthResult = withContext(Dispatchers.IO) {
        if (!isConfigured()) return@withContext notConfiguredError()
        val cleanEmail = email.trim()

        val payload = JSONObject().apply {
            put("email", cleanEmail)
            put("password", password)
        }
        val response = postJson(
            path = "/auth/v1/token?grant_type=password",
            body = payload,
            bearerToken = null,
        ) ?: return@withContext networkError()

        if (response.code !in 200..299) {
            return@withContext AuthResult.Error(
                AuthValidator.extractErrorMessage(response.body, "Invalid email or password.")
            )
        }

        val session = parseSession(response.body, fallbackEmail = cleanEmail)
            ?: return@withContext AuthResult.Error("Unexpected login response from Supabase.")

        completeDeviceRegistration(session, deviceId, deviceName, eventType = "login")
    }

    suspend fun signUp(
        fullName: String,
        email: String,
        password: String,
        deviceId: String,
        deviceName: String,
    ): AuthResult = withContext(Dispatchers.IO) {
        if (!isConfigured()) return@withContext notConfiguredError()
        val cleanEmail = email.trim()
        val cleanName = fullName.trim()

        val payload = JSONObject().apply {
            put("email", cleanEmail)
            put("password", password)
            put("data", JSONObject().put("full_name", cleanName))
        }
        val response = postJson(
            path = "/auth/v1/signup",
            body = payload,
            bearerToken = null,
        ) ?: return@withContext networkError()

        if (response.code !in 200..299) {
            return@withContext AuthResult.Error(
                AuthValidator.extractErrorMessage(response.body, "Could not create account.")
            )
        }

        val session = parseSession(response.body, fallbackEmail = cleanEmail, fallbackName = cleanName)
        if (session == null) {
            // Email confirmation is enabled in Supabase: user received an OTP/confirmation email.
            return@withContext AuthResult.EmailConfirmationRequired(
                email = cleanEmail,
                purpose = OtpPurpose.SIGNUP,
                message = "Verification code sent to $cleanEmail.",
            )
        }

        completeDeviceRegistration(session, deviceId, deviceName, eventType = "signup")
    }

    suspend fun sendEmailOtp(email: String): AuthResult = withContext(Dispatchers.IO) {
        if (!isConfigured()) return@withContext notConfiguredError()
        val cleanEmail = email.trim()
        val payload = JSONObject().apply {
            put("email", cleanEmail)
            put("create_user", true)
        }
        val response = postJson(
            path = "/auth/v1/otp",
            body = payload,
            bearerToken = null,
        ) ?: return@withContext networkError()

        if (response.code !in 200..299) {
            return@withContext AuthResult.Error(
                AuthValidator.extractErrorMessage(response.body, "Could not send email code.")
            )
        }

        AuthResult.EmailConfirmationRequired(
            email = cleanEmail,
            purpose = OtpPurpose.LOGIN,
            message = "A 6-digit login code was sent to $cleanEmail.",
        )
    }

    suspend fun resendEmailOtp(email: String, purpose: OtpPurpose): AuthResult {
        if (purpose == OtpPurpose.LOGIN) {
            return sendEmailOtp(email)
        }
        return withContext(Dispatchers.IO) {
            if (!isConfigured()) return@withContext notConfiguredError()
            val cleanEmail = email.trim()
            val payload = JSONObject().apply {
                put("type", "signup")
                put("email", cleanEmail)
            }
            val response = postJson(
                path = "/auth/v1/resend",
                body = payload,
                bearerToken = null,
            ) ?: return@withContext networkError()

            if (response.code !in 200..299) {
                return@withContext AuthResult.Error(
                    AuthValidator.extractErrorMessage(
                        response.body,
                        "Could not resend verification code.",
                    )
                )
            }

            AuthResult.EmailConfirmationRequired(
                email = cleanEmail,
                purpose = OtpPurpose.SIGNUP,
                message = "A new verification code was sent to $cleanEmail.",
            )
        }
    }

    suspend fun verifyEmailOtp(
        email: String,
        code: String,
        purpose: OtpPurpose,
        deviceId: String,
        deviceName: String,
    ): AuthResult = withContext(Dispatchers.IO) {
        if (!isConfigured()) return@withContext notConfiguredError()
        val cleanEmail = email.trim()
        val payload = JSONObject().apply {
            put("email", cleanEmail)
            put("token", code.trim())
            put("type", purpose.supabaseType)
        }
        val response = postJson(
            path = "/auth/v1/verify",
            body = payload,
            bearerToken = null,
        ) ?: return@withContext networkError()

        if (response.code !in 200..299) {
            return@withContext AuthResult.Error(
                AuthValidator.extractErrorMessage(response.body, "Invalid or expired verification code.")
            )
        }

        val session = parseSession(response.body, fallbackEmail = cleanEmail)
            ?: return@withContext AuthResult.Error("Verification succeeded, but no session returned.")

        val eventType = if (purpose == OtpPurpose.SIGNUP) "signup" else "login"
        completeDeviceRegistration(session, deviceId, deviceName, eventType = eventType)
    }

    suspend fun sendPasswordReset(email: String): AuthResult = withContext(Dispatchers.IO) {
        if (!isConfigured()) return@withContext notConfiguredError()
        val cleanEmail = email.trim()
        val encodedRedirect = URLEncoder.encode(REDIRECT_URI, Charsets.UTF_8.name())
        val payload = JSONObject().apply {
            put("email", cleanEmail)
        }
        val response = postJson(
            path = "/auth/v1/recover?redirect_to=$encodedRedirect",
            body = payload,
            bearerToken = null,
        ) ?: return@withContext networkError()

        if (response.code !in 200..299) {
            return@withContext AuthResult.Error(
                AuthValidator.extractErrorMessage(response.body, "Could not send password reset email.")
            )
        }

        AuthResult.Message(
            "Reset email sent to $cleanEmail. Enter the 6-digit code from your email below."
        )
    }

    suspend fun completePasswordResetWithOtp(
        email: String,
        code: String,
        newPassword: String,
        deviceId: String,
        deviceName: String,
    ): AuthResult = withContext(Dispatchers.IO) {
        if (!isConfigured()) return@withContext notConfiguredError()
        val cleanEmail = email.trim()
        val verifyResp = postJson(
            path = "/auth/v1/verify",
            body = JSONObject()
                .put("email", cleanEmail)
                .put("token", code.trim())
                .put("type", "recovery"),
            bearerToken = null,
        ) ?: return@withContext networkError()

        if (verifyResp.code !in 200..299) {
            return@withContext AuthResult.Error(
                AuthValidator.extractErrorMessage(
                    verifyResp.body,
                    "Invalid or expired reset code.",
                )
            )
        }

        val session = parseSession(verifyResp.body, fallbackEmail = cleanEmail)
            ?: return@withContext AuthResult.Error("Could not verify reset session.")

        val updateResp = putJson(
            path = "/auth/v1/user",
            body = JSONObject().put("password", newPassword),
            bearerToken = session.accessToken,
        ) ?: return@withContext networkError()

        if (updateResp.code !in 200..299) {
            return@withContext AuthResult.Error(
                AuthValidator.extractErrorMessage(
                    updateResp.body,
                    "Could not update password.",
                )
            )
        }

        completeDeviceRegistration(session, deviceId, deviceName, eventType = "login")
    }

    /**
     * Re-validates a stored session on startup (refreshing the token if expired) and confirms
     * this phone is still within the 3-device limit.
     */
    suspend fun verifyStoredSession(
        session: AuthSession,
        deviceId: String,
        deviceName: String,
    ): AuthResult = withContext(Dispatchers.IO) {
        if (!isConfigured()) return@withContext AuthResult.Success(
            session = session,
            deviceCheck = DeviceCheckResult(true, 1, AuthValidator.DEFAULT_MAX_DEVICES, "local"),
        )

        val rpcResp = postDeviceRpc(session.accessToken, deviceId, deviceName, "session_resume")
            ?: return@withContext AuthResult.Success(
                // Offline fallback: keep the user signed in if network is unreachable.
                session = session,
                deviceCheck = DeviceCheckResult(true, 1, AuthValidator.DEFAULT_MAX_DEVICES, "offline"),
            )

        if (rpcResp.code in 200..299) {
            val check = runCatching { AuthValidator.parseDeviceCheckJson(rpcResp.body) }.getOrNull()
            if (check != null) {
                return@withContext mapDeviceCheck(session, check)
            }
        }

        if (session.refreshToken.isBlank()) {
            return@withContext AuthResult.Error("Session expired. Please sign in again.")
        }

        val refreshResp = postJson(
            path = "/auth/v1/token?grant_type=refresh_token",
            body = JSONObject().put("refresh_token", session.refreshToken),
            bearerToken = null,
        ) ?: return@withContext AuthResult.Success(
            // Offline fallback: allow already-signed-in user if network is temporarily unreachable.
            session = session,
            deviceCheck = DeviceCheckResult(true, 1, AuthValidator.DEFAULT_MAX_DEVICES, "offline"),
        )

        if (refreshResp.code !in 200..299) {
            return@withContext AuthResult.Error("Session expired. Please sign in again.")
        }

        val refreshed = parseSession(
            refreshResp.body,
            fallbackEmail = session.email,
            fallbackName = session.fullName,
        ) ?: return@withContext AuthResult.Error("Session expired. Please sign in again.")

        completeDeviceRegistration(refreshed, deviceId, deviceName, eventType = "session_resume")
    }

    suspend fun signOut(
        session: AuthSession,
        deviceId: String? = null,
    ) = withContext(Dispatchers.IO) {
        if (!isConfigured() || session.accessToken.isBlank()) return@withContext
        // Free this phone's slot in user_devices before revoking the JWT (best-effort).
        val cleanDeviceId = deviceId?.trim().orEmpty()
        if (cleanDeviceId.isNotEmpty()) {
            runCatching {
                postJson(
                    path = "/rest/v1/rpc/sign_out_device_for_user",
                    body = JSONObject().apply { put("p_device_id", cleanDeviceId) },
                    bearerToken = session.accessToken,
                )
            }
        }
        postJson(
            path = "/auth/v1/logout",
            body = JSONObject(),
            bearerToken = session.accessToken,
        )
    }

    suspend fun fetchProfileSecurityData(session: AuthSession): ProfileSecurityData =
        withContext(Dispatchers.IO) {
            if (!isConfigured()) {
                return@withContext ProfileSecurityData(
                    devices = emptyList(),
                    events = emptyList(),
                    errorMessage = "Connect Supabase in local.properties to sync registered phones.",
                )
            }

            val devicesResp = getJson(
                path = "/rest/v1/user_devices" +
                    "?select=*&order=created_at.asc",
                bearerToken = session.accessToken,
            ) ?: return@withContext ProfileSecurityData(
                devices = emptyList(),
                events = emptyList(),
                errorMessage = "Offline — could not refresh registered phones.",
            )

            if (devicesResp.code !in 200..299) {
                return@withContext ProfileSecurityData(
                    devices = emptyList(),
                    events = emptyList(),
                    errorMessage = AuthValidator.extractErrorMessage(
                        devicesResp.body,
                        "Could not load registered phones.",
                    ),
                )
            }

            val eventsResp = getJson(
                path = "/rest/v1/login_events" +
                    "?select=id,device_name,event_type,created_at&order=created_at.desc&limit=5",
                bearerToken = session.accessToken,
            )

            val devices = runCatching { ProfileParser.parseDevices(devicesResp.body) }
                .getOrDefault(emptyList())
            val events = if (eventsResp != null && eventsResp.code in 200..299) {
                runCatching { ProfileParser.parseEvents(eventsResp.body) }.getOrDefault(emptyList())
            } else {
                emptyList()
            }

            ProfileSecurityData(devices = devices, events = events)
        }

    suspend fun removeRegisteredDevice(
        session: AuthSession,
        callerDeviceId: String,
        rowId: String,
    ): String? =
        withContext(Dispatchers.IO) {
            if (!isConfigured()) return@withContext "Supabase is not configured yet."
            val rpcPayload = JSONObject().apply {
                put("p_caller_device_id", callerDeviceId)
                put("p_target_row_id", rowId)
            }
            val resp = postJson(
                path = "/rest/v1/rpc/remove_device_for_user",
                body = rpcPayload,
                bearerToken = session.accessToken,
            ) ?: return@withContext "Network error while removing phone."
            if (resp.code !in 200..299) {
                return@withContext AuthValidator.extractErrorMessage(
                    resp.body,
                    "Could not remove phone.",
                )
            }
            null
        }

    private fun completeDeviceRegistration(
        session: AuthSession,
        deviceId: String,
        deviceName: String,
        eventType: String,
    ): AuthResult {
        val response = postDeviceRpc(session.accessToken, deviceId, deviceName, eventType)
            ?: run {
                logError("register_device_for_user failed: network error")
                return AuthResult.Error("Network error while verifying device limit.")
            }

        if (response.code !in 200..299) {
            val msg = AuthValidator.extractErrorMessage(
                response.body,
                "Device security check failed. Ensure supabase/schema.sql has been applied.",
            )
            logError("register_device_for_user HTTP ${response.code}: $msg")
            return AuthResult.Error(msg)
        }

        val check = runCatching { AuthValidator.parseDeviceCheckJson(response.body) }
            .getOrElse { err ->
                logError("Failed to parse register_device_for_user response", err)
                return AuthResult.Error("Could not read device security response from Supabase.")
            }

        logDebug(
            "register_device_for_user result: allowed=${check.allowed}, " +
                "count=${check.deviceCount}/${check.maxDevices}, reason=${check.reason}"
        )
        return mapDeviceCheck(session, check)
    }

    private fun postDeviceRpc(
        accessToken: String,
        deviceId: String,
        deviceName: String,
        eventType: String,
    ): HttpResponse? {
        val rpcPayload = JSONObject().apply {
            put("p_device_id", deviceId)
            put("p_device_name", deviceName)
            put("p_event_type", eventType)
        }
        return postJson(
            path = "/rest/v1/rpc/register_device_for_user",
            body = rpcPayload,
            bearerToken = accessToken,
        )
    }

    private fun mapDeviceCheck(session: AuthSession, check: DeviceCheckResult): AuthResult {
        if (check.allowed) {
            return AuthResult.Success(session = session, deviceCheck = check)
        }
        // Immediately revoke this session on Supabase.
        postJson(
            path = "/auth/v1/logout",
            body = JSONObject(),
            bearerToken = session.accessToken,
        )
        if (check.reason == "device_removed") {
            return AuthResult.Error("This phone was removed from your account. Please sign in again.")
        }
        return AuthResult.DeviceLimitBlocked(
            email = session.email,
            deviceCount = check.deviceCount,
            maxDevices = check.maxDevices,
            message = "This email is already active on ${check.maxDevices} phones. " +
                "Access on a 4th phone is blocked.",
        )
    }

    private fun parseSession(
        rawBody: String,
        fallbackEmail: String,
        fallbackName: String = "",
    ): AuthSession? {
        val json = runCatching { JSONObject(rawBody) }.getOrNull() ?: return null
        val accessToken = json.optNonNull("access_token") ?: return null
        val refreshToken = json.optNonNull("refresh_token").orEmpty()
        val user = json.optJSONObject("user") ?: JSONObject()
        val userId = user.optNonNull("id") ?: return null
        val metadata = user.optJSONObject("user_metadata")
        val email = user.optNonNull("email")
            ?: metadata?.optNonNull("email")
            ?: fallbackEmail
        val fullName = metadata?.optNonNull("full_name")
            ?: metadata?.optNonNull("name")
            ?: fallbackName
        return AuthSession(
            accessToken = accessToken,
            refreshToken = refreshToken,
            userId = userId,
            email = email,
            fullName = fullName,
        )
    }

    private fun JSONObject.optNonNull(key: String): String? =
        optString(key).takeIf { it.isNotBlank() && it != "null" }

    private fun logDebug(message: String) {
        runCatching { Log.d(TAG, message) }
    }

    private fun logError(message: String, tr: Throwable? = null) {
        runCatching {
            if (tr != null) Log.e(TAG, message, tr) else Log.e(TAG, message)
        }
    }

    private fun postJson(
        path: String,
        body: JSONObject,
        bearerToken: String?,
    ): HttpResponse? = requestJson(
        method = "POST",
        path = path,
        body = body,
        bearerToken = bearerToken,
    )

    private fun putJson(
        path: String,
        body: JSONObject,
        bearerToken: String?,
    ): HttpResponse? = requestJson(
        method = "PUT",
        path = path,
        body = body,
        bearerToken = bearerToken,
    )

    private fun getJson(
        path: String,
        bearerToken: String?,
    ): HttpResponse? = requestJson(
        method = "GET",
        path = path,
        body = null,
        bearerToken = bearerToken,
    )

    private fun requestJson(
        method: String,
        path: String,
        body: JSONObject?,
        bearerToken: String?,
    ): HttpResponse? {
        var connection: HttpURLConnection? = null
        return try {
            val url = URL("$supabaseUrl$path")
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("apikey", anonKey)
                setRequestProperty("Content-Type", "application/json")
                if (!bearerToken.isNullOrBlank()) {
                    setRequestProperty("Authorization", "Bearer $bearerToken")
                }
                if (body != null) {
                    doOutput = true
                }
            }
            if (body != null) {
                connection.outputStream.use { out ->
                    out.write(body.toString().toByteArray(Charsets.UTF_8))
                }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            HttpResponse(code, text)
        } catch (_: IOException) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun notConfiguredError() = AuthResult.Error(
        "Supabase is not configured yet. Add SUPABASE_URL and SUPABASE_ANON_KEY to local.properties."
    )

    private fun networkError() = AuthResult.Error(
        "Unable to reach Supabase. Check your internet connection and try again."
    )

    private data class HttpResponse(val code: Int, val body: String)

    companion object {
        private const val TAG = "AuraDepthAuth"
        private const val TIMEOUT_MS = 15_000
        const val REDIRECT_SCHEME = "com.example.a3ddemoproject"
        const val REDIRECT_HOST = "login-callback"
        const val REDIRECT_URI = "$REDIRECT_SCHEME://$REDIRECT_HOST"
    }
}
