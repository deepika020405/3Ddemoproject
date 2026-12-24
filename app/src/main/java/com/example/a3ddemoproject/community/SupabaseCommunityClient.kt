package com.example.a3ddemoproject.community

import com.example.a3ddemoproject.BuildConfig
import com.example.a3ddemoproject.auth.AuthSession
import com.example.a3ddemoproject.auth.AuthValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Lightweight REST/RPC client for community features using standard Android networking.
 * Uses only the public Supabase URL, publishable anon key, and the signed-in user's token.
 */
class SupabaseCommunityClient(
    private val supabaseUrl: String = BuildConfig.SUPABASE_URL.trimEnd('/'),
    private val anonKey: String = BuildConfig.SUPABASE_ANON_KEY,
) {
    fun isConfigured(): Boolean =
        supabaseUrl.startsWith("https://") && anonKey.isNotBlank()

    suspend fun submitFeedback(
        session: AuthSession,
        submission: FeedbackSubmission,
        onSessionRefreshed: (AuthSession) -> Unit,
    ): CommunityResult<Unit> = withContext(Dispatchers.IO) {
        if (!isConfigured()) {
            return@withContext CommunityResult.Error("Supabase is not configured yet.")
        }
        val validationError = FeedbackValidator.validate(submission)
        if (validationError != null) {
            return@withContext CommunityResult.Error(validationError)
        }

        val body = FeedbackValidator.buildRequestBodyJson(submission)
        val resp = requestWithRefresh(
            session = session,
            onSessionRefreshed = onSessionRefreshed,
            method = "POST",
            path = "/rest/v1/wallpaper_feedback",
            body = body,
            extraHeaders = mapOf("Prefer" to "return=minimal"),
        ) ?: return@withContext CommunityResult.Error(
            "Unable to reach Supabase. Check your internet connection and try again."
        )

        when {
            resp.code in 200..299 -> CommunityResult.Success(Unit)
            resp.code == 401 -> CommunityResult.Unauthorized("Session expired. Please sign in again.")
            else -> CommunityResult.Error(
                AuthValidator.extractErrorMessage(
                    resp.body,
                    "Could not send feedback right now. Please try again.",
                )
            )
        }
    }

    /** Loads all of the signed-in user's own reactions in a single GET request. */
    suspend fun fetchMyReactions(
        session: AuthSession,
        onSessionRefreshed: (AuthSession) -> Unit,
    ): CommunityResult<Map<String, Reaction>> = withContext(Dispatchers.IO) {
        if (!isConfigured()) {
            return@withContext CommunityResult.Error("Supabase is not configured yet.")
        }
        val resp = requestWithRefresh(
            session = session,
            onSessionRefreshed = onSessionRefreshed,
            method = "GET",
            path = "/rest/v1/wallpaper_reactions?select=wallpaper_id,reaction",
            body = null,
        ) ?: return@withContext CommunityResult.Error("Offline — could not load reactions.")

        when {
            resp.code in 200..299 -> {
                val parsed = runCatching {
                    val array = JSONArray(resp.body.trim().ifEmpty { "[]" })
                    buildMap {
                        for (i in 0 until array.length()) {
                            val obj = array.getJSONObject(i)
                            val id = obj.optString("wallpaper_id")
                            if (id.isBlank()) continue
                            val reaction = Reaction.fromDbValue(obj.optInt("reaction", 0))
                            if (reaction != Reaction.NONE) put(id, reaction)
                        }
                    }
                }.getOrNull() ?: return@withContext CommunityResult.Error("Could not parse reactions.")
                CommunityResult.Success(parsed)
            }
            resp.code == 401 -> CommunityResult.Unauthorized("Session expired. Please sign in again.")
            else -> CommunityResult.Error(
                AuthValidator.extractErrorMessage(resp.body, "Could not load reactions.")
            )
        }
    }

    /** Loads aggregate like/dislike counts across all wallpapers in a single RPC call. */
    suspend fun fetchReactionCounts(
        session: AuthSession,
        onSessionRefreshed: (AuthSession) -> Unit,
    ): CommunityResult<Map<String, ReactionCounts>> = withContext(Dispatchers.IO) {
        if (!isConfigured()) {
            return@withContext CommunityResult.Error("Supabase is not configured yet.")
        }
        val resp = requestWithRefresh(
            session = session,
            onSessionRefreshed = onSessionRefreshed,
            method = "POST",
            path = "/rest/v1/rpc/get_reaction_counts",
            body = "{}",
        ) ?: return@withContext CommunityResult.Error("Offline — could not load like counts.")

        when {
            resp.code in 200..299 -> {
                val parsed = runCatching {
                    val array = JSONArray(resp.body.trim().ifEmpty { "[]" })
                    buildMap {
                        for (i in 0 until array.length()) {
                            val obj = array.getJSONObject(i)
                            val id = obj.optString("wallpaper_id")
                            if (id.isBlank()) continue
                            put(
                                id,
                                ReactionCounts(
                                    likes = obj.optLong("likes", 0L),
                                    dislikes = obj.optLong("dislikes", 0L),
                                ),
                            )
                        }
                    }
                }.getOrNull() ?: return@withContext CommunityResult.Error("Could not parse like counts.")
                CommunityResult.Success(parsed)
            }
            resp.code == 401 -> CommunityResult.Unauthorized("Session expired. Please sign in again.")
            else -> CommunityResult.Error(
                AuthValidator.extractErrorMessage(resp.body, "Could not load like counts.")
            )
        }
    }

    /** Saves (upsert) or deletes the user's reaction for one wallpaper. */
    suspend fun setReaction(
        session: AuthSession,
        wallpaperId: String,
        reaction: Reaction,
        onSessionRefreshed: (AuthSession) -> Unit,
    ): CommunityResult<Unit> = withContext(Dispatchers.IO) {
        if (!isConfigured()) {
            return@withContext CommunityResult.Error("Supabase is not configured yet.")
        }
        val resp = if (reaction == Reaction.NONE) {
            val encodedUserId = URLEncoder.encode(session.userId, Charsets.UTF_8.name())
            val encodedPackId = URLEncoder.encode(wallpaperId, Charsets.UTF_8.name())
            requestWithRefresh(
                session = session,
                onSessionRefreshed = onSessionRefreshed,
                method = "DELETE",
                path = "/rest/v1/wallpaper_reactions?user_id=eq.$encodedUserId&wallpaper_id=eq.$encodedPackId",
                body = null,
                extraHeaders = mapOf("Prefer" to "return=minimal"),
            )
        } else {
            val body = ReactionLogic.buildUpsertBodyJson(session.userId, wallpaperId, reaction)
            requestWithRefresh(
                session = session,
                onSessionRefreshed = onSessionRefreshed,
                method = "POST",
                path = "/rest/v1/wallpaper_reactions?on_conflict=user_id,wallpaper_id",
                body = body,
                extraHeaders = mapOf("Prefer" to "resolution=merge-duplicates,return=minimal"),
            )
        } ?: return@withContext CommunityResult.Error("No internet connection — couldn't save reaction.")

        when {
            resp.code in 200..299 -> CommunityResult.Success(Unit)
            resp.code == 401 -> CommunityResult.Unauthorized("Session expired. Please sign in again.")
            else -> CommunityResult.Error(
                AuthValidator.extractErrorMessage(resp.body, "Couldn't save your reaction.")
            )
        }
    }

    /** Loads all active polls with their nested options in a single GET request. */
    suspend fun fetchActivePolls(
        session: AuthSession,
        onSessionRefreshed: (AuthSession) -> Unit,
    ): CommunityResult<List<Poll>> = withContext(Dispatchers.IO) {
        if (!isConfigured()) {
            return@withContext CommunityResult.Error("Supabase is not configured yet.")
        }
        val resp = requestWithRefresh(
            session = session,
            onSessionRefreshed = onSessionRefreshed,
            method = "GET",
            path = "/rest/v1/polls?is_active=eq.true&select=*,poll_options(*)",
            body = null,
        ) ?: return@withContext CommunityResult.Error("Offline — could not load polls.")

        when {
            resp.code in 200..299 -> {
                val polls = runCatching { PollLogic.parsePolls(resp.body) }.getOrNull()
                    ?: return@withContext CommunityResult.Error("Could not read polls.")
                CommunityResult.Success(polls)
            }
            resp.code == 401 -> CommunityResult.Unauthorized("Session expired. Please sign in again.")
            else -> CommunityResult.Error(
                AuthValidator.extractErrorMessage(resp.body, "Could not load polls.")
            )
        }
    }

    /** Loads the signed-in user's own poll votes (`poll_id -> option_id`) in a single GET request. */
    suspend fun fetchMyPollVotes(
        session: AuthSession,
        onSessionRefreshed: (AuthSession) -> Unit,
    ): CommunityResult<Map<String, String>> = withContext(Dispatchers.IO) {
        if (!isConfigured()) {
            return@withContext CommunityResult.Error("Supabase is not configured yet.")
        }
        val resp = requestWithRefresh(
            session = session,
            onSessionRefreshed = onSessionRefreshed,
            method = "GET",
            path = "/rest/v1/poll_votes?select=poll_id,option_id",
            body = null,
        ) ?: return@withContext CommunityResult.Error("Offline — could not load your votes.")

        when {
            resp.code in 200..299 -> {
                val votes = runCatching { PollLogic.parseMyVotes(resp.body) }.getOrNull()
                    ?: return@withContext CommunityResult.Error("Could not read your votes.")
                CommunityResult.Success(votes)
            }
            resp.code == 401 -> CommunityResult.Unauthorized("Session expired. Please sign in again.")
            else -> CommunityResult.Error(
                AuthValidator.extractErrorMessage(resp.body, "Could not load your votes.")
            )
        }
    }

    /** Fetches aggregate vote counts for one poll via `get_poll_results(p_poll_id)`. */
    suspend fun fetchPollResults(
        session: AuthSession,
        pollId: String,
        onSessionRefreshed: (AuthSession) -> Unit,
    ): CommunityResult<List<PollResultRow>> = withContext(Dispatchers.IO) {
        if (!isConfigured()) {
            return@withContext CommunityResult.Error("Supabase is not configured yet.")
        }
        val resp = requestWithRefresh(
            session = session,
            onSessionRefreshed = onSessionRefreshed,
            method = "POST",
            path = "/rest/v1/rpc/get_poll_results",
            body = PollLogic.buildPollResultsBodyJson(pollId),
        ) ?: return@withContext CommunityResult.Error("Offline — could not load poll results.")

        when {
            resp.code in 200..299 -> {
                val rows = runCatching { PollLogic.parsePollResults(resp.body) }.getOrNull()
                    ?: return@withContext CommunityResult.Error("Could not read poll results.")
                CommunityResult.Success(rows)
            }
            resp.code == 401 -> CommunityResult.Unauthorized("Session expired. Please sign in again.")
            else -> CommunityResult.Error(
                AuthValidator.extractErrorMessage(resp.body, "Could not load poll results.")
            )
        }
    }

    /** Casts or changes the user's vote through the `cast_vote(p_poll_id, p_option_id)` RPC. */
    suspend fun castVote(
        session: AuthSession,
        pollId: String,
        optionId: String,
        onSessionRefreshed: (AuthSession) -> Unit,
    ): CommunityResult<Unit> = withContext(Dispatchers.IO) {
        if (!isConfigured()) {
            return@withContext CommunityResult.Error("Supabase is not configured yet.")
        }
        val resp = requestWithRefresh(
            session = session,
            onSessionRefreshed = onSessionRefreshed,
            method = "POST",
            path = "/rest/v1/rpc/cast_vote",
            body = PollLogic.buildCastVoteBodyJson(pollId, optionId),
        ) ?: return@withContext CommunityResult.Error("Offline — couldn't submit your vote.")

        when {
            resp.code in 200..299 -> CommunityResult.Success(Unit)
            resp.code == 401 -> CommunityResult.Unauthorized("Session expired. Please sign in again.")
            else -> CommunityResult.Error(
                AuthValidator.extractErrorMessage(resp.body, "Could not submit your vote.")
            )
        }
    }

    private fun requestWithRefresh(
        session: AuthSession,
        onSessionRefreshed: (AuthSession) -> Unit,
        method: String,
        path: String,
        body: String?,
        extraHeaders: Map<String, String> = emptyMap(),
    ): HttpResponse? {
        val first = requestJson(
            method = method,
            path = path,
            body = body,
            bearerToken = session.accessToken,
            extraHeaders = extraHeaders,
        ) ?: return null

        if (first.code != 401 || session.refreshToken.isBlank()) return first

        val refreshed = refreshSession(session) ?: return first
        onSessionRefreshed(refreshed)

        return requestJson(
            method = method,
            path = path,
            body = body,
            bearerToken = refreshed.accessToken,
            extraHeaders = extraHeaders,
        )
    }

    private fun refreshSession(session: AuthSession): AuthSession? {
        val payload = JSONObject().put("refresh_token", session.refreshToken).toString()
        val resp = requestJson(
            method = "POST",
            path = "/auth/v1/token?grant_type=refresh_token",
            body = payload,
            bearerToken = null,
        ) ?: return null

        if (resp.code !in 200..299) return null

        val json = runCatching { JSONObject(resp.body) }.getOrNull() ?: return null
        val accessToken = json.optString("access_token").takeIf { it.isNotBlank() && it != "null" }
            ?: return null
        val refreshToken = json.optString("refresh_token").takeIf { it.isNotBlank() && it != "null" }
            ?: session.refreshToken
        return session.copy(
            accessToken = accessToken,
            refreshToken = refreshToken,
        )
    }

    private fun requestJson(
        method: String,
        path: String,
        body: String?,
        bearerToken: String?,
        extraHeaders: Map<String, String> = emptyMap(),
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
                extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
                if (body != null) {
                    doOutput = true
                }
            }
            if (body != null) {
                connection.outputStream.use { out ->
                    out.write(body.toByteArray(Charsets.UTF_8))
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

    private data class HttpResponse(val code: Int, val body: String)

    companion object {
        private const val TIMEOUT_MS = 15_000
    }
}
