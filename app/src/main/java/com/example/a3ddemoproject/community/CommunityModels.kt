package com.example.a3ddemoproject.community

import java.net.URLEncoder

/** One feedback submission sent to `public.wallpaper_feedback`. */
data class FeedbackSubmission(
    val wallpaperId: String?,
    val rating: Int?,
    val message: String?,
)

/** Result of a community API request. */
sealed interface CommunityResult<out T> {
    data class Success<T>(val value: T) : CommunityResult<T>
    data class Unauthorized(val message: String) : CommunityResult<Nothing>
    data class Error(val message: String) : CommunityResult<Nothing>
}

/** Pure-JVM validation, cooldown, and JSON body helpers for feedback (easy to unit test). */
object FeedbackValidator {

    const val MAX_WALLPAPER_ID_LENGTH = 100
    const val MAX_MESSAGE_LENGTH = 1000
    const val COOLDOWN_MS = 30_000L

    fun canSubmit(rating: Int?, message: String): Boolean {
        val hasValidRating = rating != null && rating in 1..5
        val hasMessage = message.trim().isNotEmpty()
        return hasValidRating || hasMessage
    }

    fun validate(submission: FeedbackSubmission): String? {
        val wallpaperId = submission.wallpaperId?.trim()
        if (wallpaperId != null && wallpaperId.length > MAX_WALLPAPER_ID_LENGTH) {
            return "Wallpaper ID is too long."
        }
        val rating = submission.rating
        if (rating != null && rating !in 1..5) {
            return "Rating must be between 1 and 5 stars."
        }
        val cleanMessage = submission.message?.trim().orEmpty()
        if (cleanMessage.length > MAX_MESSAGE_LENGTH) {
            return "Message must be $MAX_MESSAGE_LENGTH characters or less."
        }
        if (rating == null && cleanMessage.isEmpty()) {
            return "Add a star rating or write a message first."
        }
        return null
    }

    /** Returns remaining cooldown seconds (0 if allowed to submit now). */
    fun cooldownSecondsLeft(lastSentAtMs: Long, nowMs: Long): Int {
        if (lastSentAtMs <= 0L) return 0
        val elapsed = nowMs - lastSentAtMs
        if (elapsed >= COOLDOWN_MS) return 0
        val remainingMs = COOLDOWN_MS - elapsed
        return ((remainingMs + 999L) / 1000L).toInt()
    }

    /**
     * Builds the JSON body for `POST /rest/v1/wallpaper_feedback`.
     * `user_id` is omitted so Supabase fills it automatically via `default auth.uid()`.
     */
    fun buildRequestBodyJson(submission: FeedbackSubmission): String {
        val cleanWallpaperId = submission.wallpaperId?.trim()?.takeIf { it.isNotEmpty() }
        val cleanMessage = submission.message?.trim()?.takeIf { it.isNotEmpty() }

        val fields = buildList {
            if (cleanWallpaperId != null) {
                add("\"wallpaper_id\":${jsonString(cleanWallpaperId)}")
            } else {
                add("\"wallpaper_id\":null")
            }
            if (submission.rating != null) {
                add("\"rating\":${submission.rating}")
            } else {
                add("\"rating\":null")
            }
            if (cleanMessage != null) {
                add("\"message\":${jsonString(cleanMessage)}")
            } else {
                add("\"message\":null")
            }
        }
        return fields.joinToString(separator = ",", prefix = "{", postfix = "}")
    }

    private fun jsonString(value: String): String {
        val sb = StringBuilder(value.length + 2)
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append("\\u%04x".format(ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }
}

/** One custom wallpaper request formatted for WhatsApp (never auto-includes email or phone). */
data class CustomWallpaperRequest(
    val idea: String,
    val style: String,
    val referenceNotes: String = "",
    val name: String = "",
)

/** Pure-JVM validation, message builder, and `wa.me` URL builder for custom requests. */
object CustomRequestHelper {

    val STYLES = listOf("Anime", "Cyberpunk", "Nature", "Space", "Minimal", "Other")
    const val MAX_IDEA_LENGTH = 400
    const val MAX_NOTES_LENGTH = 500
    const val MAX_NAME_LENGTH = 80

    fun sanitizePhoneDigits(raw: String): String =
        raw.filter { it.isDigit() }

    fun validate(request: CustomWallpaperRequest): String? {
        val idea = request.idea.trim()
        if (idea.isEmpty()) return "Please describe your wallpaper idea or theme."
        if (idea.length > MAX_IDEA_LENGTH) return "Idea must be $MAX_IDEA_LENGTH characters or less."
        if (request.style !in STYLES) return "Please select a style."
        if (request.referenceNotes.trim().length > MAX_NOTES_LENGTH) {
            return "Reference notes must be $MAX_NOTES_LENGTH characters or less."
        }
        if (request.name.trim().length > MAX_NAME_LENGTH) {
            return "Name must be $MAX_NAME_LENGTH characters or less."
        }
        return null
    }

    /**
     * Builds the prefilled WhatsApp message. Intentionally includes only the fields
     * typed by the user (never appends account email or phone number).
     */
    fun buildMessage(request: CustomWallpaperRequest): String = buildString {
        appendLine("Hi! I'd like to request a custom 3D wallpaper on Auradepth.")
        appendLine()
        appendLine("Idea/Theme: ${request.idea.trim()}")
        appendLine("Style: ${request.style}")
        val notes = request.referenceNotes.trim()
        if (notes.isNotEmpty()) {
            appendLine("Reference notes: $notes")
        }
        val name = request.name.trim()
        if (name.isNotEmpty()) {
            appendLine("Name: $name")
        }
    }.trimEnd()

    /** URL-encodes text using `%20` for spaces so `wa.me` links behave consistently everywhere. */
    fun urlEncode(text: String): String =
        URLEncoder.encode(text, Charsets.UTF_8.name()).replace("+", "%20")

    /** Returns the `https://wa.me/<digits>?text=<encoded>` URL, or null if the number is missing. */
    fun buildWhatsAppUrl(rawPhoneNumber: String, message: String): String? {
        val digits = sanitizePhoneDigits(rawPhoneNumber)
        if (digits.length < 7) return null
        return "https://wa.me/$digits?text=${urlEncode(message)}"
    }
}

/** User reaction stored in `public.wallpaper_reactions` (`1` = like, `-1` = dislike). */
enum class Reaction(val dbValue: Int?) {
    NONE(null),
    LIKE(1),
    DISLIKE(-1),
    ;

    companion object {
        fun fromDbValue(value: Int?): Reaction = when (value) {
            1 -> LIKE
            -1 -> DISLIKE
            else -> NONE
        }
    }
}

/** Aggregate counts returned by `public.get_reaction_counts()`. Only `likes` is shown in UI. */
data class ReactionCounts(
    val likes: Long = 0L,
    val dislikes: Long = 0L,
)

/** Cached reaction snapshot for the signed-in user and aggregate counts. */
data class ReactionSnapshot(
    val userReactions: Map<String, Reaction> = emptyMap(),
    val counts: Map<String, ReactionCounts> = emptyMap(),
    val fetchedAtMs: Long = 0L,
) {
    fun isFresh(nowMs: Long, ttlMs: Long = ReactionLogic.CACHE_TTL_MS): Boolean =
        fetchedAtMs > 0L && (nowMs - fetchedAtMs) in 0 until ttlMs
}

/** Pure-JVM state transition, debounce, and upsert JSON helpers for wallpaper reactions. */
object ReactionLogic {

    const val CACHE_TTL_MS = 5 * 60_000L
    const val TAP_DEBOUNCE_MS = 350L

    /** Tapping the same reaction removes it; tapping the other switches it. */
    fun nextReaction(current: Reaction, tapped: Reaction): Reaction {
        if (tapped == Reaction.NONE) return Reaction.NONE
        return if (current == tapped) Reaction.NONE else tapped
    }

    /** Computes the optimistic next reaction and updated counts (never drops below 0). */
    fun applyTransition(
        current: Reaction,
        counts: ReactionCounts,
        tapped: Reaction,
    ): Pair<Reaction, ReactionCounts> {
        val next = nextReaction(current, tapped)
        if (next == current) return current to counts

        var likes = counts.likes
        var dislikes = counts.dislikes
        when (current) {
            Reaction.LIKE -> likes = (likes - 1L).coerceAtLeast(0L)
            Reaction.DISLIKE -> dislikes = (dislikes - 1L).coerceAtLeast(0L)
            Reaction.NONE -> Unit
        }
        when (next) {
            Reaction.LIKE -> likes += 1L
            Reaction.DISLIKE -> dislikes += 1L
            Reaction.NONE -> Unit
        }
        return next to ReactionCounts(likes = likes, dislikes = dislikes)
    }

    fun shouldDebounce(lastTapMs: Long, nowMs: Long, windowMs: Long = TAP_DEBOUNCE_MS): Boolean =
        lastTapMs > 0L && (nowMs - lastTapMs) in 0 until windowMs

    fun buildUpsertBodyJson(userId: String, wallpaperId: String, reaction: Reaction): String {
        val dbVal = requireNotNull(reaction.dbValue) { "Cannot upsert Reaction.NONE; use DELETE." }
        return "{\"user_id\":${escapeJson(userId)},\"wallpaper_id\":${escapeJson(wallpaperId)},\"reaction\":$dbVal}"
    }

    private fun escapeJson(value: String): String {
        val sb = StringBuilder(value.length + 2)
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) sb.append("\\u%04x".format(ch.code)) else sb.append(ch)
            }
        }
        sb.append('"')
        return sb.toString()
    }
}

/** One option row from `public.poll_options`. */
data class PollOption(
    val id: String,
    val pollId: String,
    val label: String,
    val sortOrder: Int,
)

/** One poll row from `public.polls` with its sorted nested options. */
data class Poll(
    val id: String,
    val title: String,
    val description: String?,
    val isActive: Boolean,
    val closesAt: String?,
    val options: List<PollOption>,
)

/** One result row returned by `public.get_poll_results(p_poll_id)`. */
data class PollResultRow(
    val optionId: String,
    val label: String,
    val votes: Long,
)

/** Pure-JVM helpers for poll parsing, closing checks, percentages, and optimistic updates. */
object PollLogic {

    fun isClosed(poll: Poll, nowMs: Long): Boolean {
        if (!poll.isActive) return true
        val closesAt = poll.closesAt?.trim().orEmpty()
        if (closesAt.isEmpty()) return false
        val closesAtMs = parseIsoUtcMillis(closesAt) ?: return false
        return nowMs >= closesAtMs
    }

    /** Returns percentage in 0..100 (0 when total votes is 0). */
    fun percentage(votes: Long, totalVotes: Long): Int {
        if (totalVotes <= 0L || votes <= 0L) return 0
        return ((votes * 100.0) / totalVotes.toDouble()).toInt().coerceIn(0, 100)
    }

    fun fraction(votes: Long, totalVotes: Long): Float {
        if (totalVotes <= 0L || votes <= 0L) return 0f
        return (votes.toFloat() / totalVotes.toFloat()).coerceIn(0f, 1f)
    }

    /** Optimistically updates result rows when a user casts or changes their vote. */
    fun applyOptimisticVote(
        poll: Poll,
        currentResults: List<PollResultRow>?,
        previousOptionId: String?,
        newOptionId: String,
    ): List<PollResultRow> {
        val base = if (!currentResults.isNullOrEmpty()) {
            currentResults
        } else {
            poll.options.map { PollResultRow(optionId = it.id, label = it.label, votes = 0L) }
        }
        if (previousOptionId == newOptionId) return base
        return base.map { row ->
            val adjusted = when (row.optionId) {
                previousOptionId -> (row.votes - 1L).coerceAtLeast(0L)
                newOptionId -> row.votes + 1L
                else -> row.votes
            }
            row.copy(votes = adjusted)
        }
    }

    fun parsePolls(rawJson: String): List<Poll> {
        val root = MiniJson.parse(rawJson) as? List<*> ?: return emptyList()
        return root.mapNotNull { item ->
            val obj = item as? Map<*, *> ?: return@mapNotNull null
            val id = obj["id"] as? String ?: return@mapNotNull null
            val title = obj["title"] as? String ?: return@mapNotNull null
            val rawOptions = obj["poll_options"] as? List<*> ?: emptyList<Any>()
            val options = rawOptions.mapNotNull { optItem ->
                val opt = optItem as? Map<*, *> ?: return@mapNotNull null
                val optId = opt["id"] as? String ?: return@mapNotNull null
                val label = opt["label"] as? String ?: return@mapNotNull null
                PollOption(
                    id = optId,
                    pollId = (opt["poll_id"] as? String) ?: id,
                    label = label,
                    sortOrder = (opt["sort_order"] as? Number)?.toInt() ?: 0,
                )
            }.sortedBy { it.sortOrder }

            Poll(
                id = id,
                title = title,
                description = obj["description"] as? String,
                isActive = (obj["is_active"] as? Boolean) ?: true,
                closesAt = obj["closes_at"] as? String,
                options = options,
            )
        }
    }

    fun parseMyVotes(rawJson: String): Map<String, String> {
        val root = MiniJson.parse(rawJson) as? List<*> ?: return emptyMap()
        return buildMap {
            for (item in root) {
                val obj = item as? Map<*, *> ?: continue
                val pollId = obj["poll_id"] as? String ?: continue
                val optionId = obj["option_id"] as? String ?: continue
                put(pollId, optionId)
            }
        }
    }

    fun parsePollResults(rawJson: String): List<PollResultRow> {
        val root = MiniJson.parse(rawJson) as? List<*> ?: return emptyList()
        return root.mapNotNull { item ->
            val obj = item as? Map<*, *> ?: return@mapNotNull null
            val optionId = obj["option_id"] as? String ?: return@mapNotNull null
            val label = obj["label"] as? String ?: return@mapNotNull null
            val votes = (obj["votes"] as? Number)?.toLong() ?: 0L
            PollResultRow(optionId = optionId, label = label, votes = votes)
        }
    }

    fun buildCastVoteBodyJson(pollId: String, optionId: String): String =
        "{\"p_poll_id\":\"$pollId\",\"p_option_id\":\"$optionId\"}"

    fun buildPollResultsBodyJson(pollId: String): String =
        "{\"p_poll_id\":\"$pollId\"}"

    private fun parseIsoUtcMillis(raw: String): Long? {
        val withoutFraction = raw.replace(Regex("\\.\\d+"), "")
        val normalized = if (withoutFraction.endsWith("Z")) {
            withoutFraction.dropLast(1) + "+0000"
        } else {
            withoutFraction.replace(Regex("([+-]\\d{2}):(\\d{2})$"), "$1$2")
        }
        val patterns = listOf("yyyy-MM-dd'T'HH:mm:ssZ", "yyyy-MM-dd'T'HH:mm:ss")
        for (pattern in patterns) {
            val fmt = java.text.SimpleDateFormat(pattern, java.util.Locale.US).apply {
                timeZone = java.util.TimeZone.getTimeZone("UTC")
                isLenient = false
            }
            val date = runCatching { fmt.parse(normalized) }.getOrNull()
            if (date != null) return date.time
        }
        return null
    }
}

/** Tiny pure-JVM JSON parser so poll parsing works identically on Android and JVM unit tests. */
internal object MiniJson {
    fun parse(input: String): Any? = Parser(input).parseRoot()

    private class Parser(private val s: String) {
        private var pos = 0

        fun parseRoot(): Any? {
            skipWs()
            if (pos >= s.length) return null
            return parseValue()
        }

        private fun parseValue(): Any? {
            skipWs()
            if (pos >= s.length) return null
            return when (s[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> { expect("true"); true }
                'f' -> { expect("false"); false }
                'n' -> { expect("null"); null }
                else -> parseNumber()
            }
        }

        private fun parseObject(): Map<String, Any?> {
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (pos < s.length && s[pos] == '}') { pos++; return map }
            while (pos < s.length) {
                skipWs()
                val key = parseString()
                skipWs()
                if (pos < s.length && s[pos] == ':') pos++
                val value = parseValue()
                map[key] = value
                skipWs()
                if (pos >= s.length) break
                when (s[pos]) {
                    ',' -> pos++
                    '}' -> { pos++; return map }
                    else -> break
                }
            }
            return map
        }

        private fun parseArray(): List<Any?> {
            pos++ // '['
            val list = ArrayList<Any?>()
            skipWs()
            if (pos < s.length && s[pos] == ']') { pos++; return list }
            while (pos < s.length) {
                list.add(parseValue())
                skipWs()
                if (pos >= s.length) break
                when (s[pos]) {
                    ',' -> pos++
                    ']' -> { pos++; return list }
                    else -> break
                }
            }
            return list
        }

        private fun parseString(): String {
            pos++ // '"'
            val sb = StringBuilder()
            while (pos < s.length) {
                val ch = s[pos++]
                if (ch == '"') return sb.toString()
                if (ch == '\\' && pos < s.length) {
                    when (val esc = s[pos++]) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> if (pos + 4 <= s.length) {
                            val code = s.substring(pos, pos + 4).toIntOrNull(16)
                            if (code != null) sb.append(code.toChar())
                            pos += 4
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(ch)
                }
            }
            return sb.toString()
        }

        private fun parseNumber(): Number {
            val start = pos
            while (pos < s.length && (s[pos].isDigit() || s[pos] in "-+.eE")) pos++
            val token = s.substring(start, pos)
            return if ('.' in token || 'e' in token || 'E' in token) {
                token.toDoubleOrNull() ?: 0.0
            } else {
                token.toLongOrNull() ?: 0L
            }
        }

        private fun expect(word: String) {
            if (s.startsWith(word, pos)) pos += word.length else pos = s.length
        }

        private fun skipWs() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }
    }
}
