package com.example.a3ddemoproject

import com.example.a3ddemoproject.community.Reaction
import com.example.a3ddemoproject.community.ReactionCounts
import com.example.a3ddemoproject.community.ReactionLogic
import com.example.a3ddemoproject.community.ReactionSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReactionsTest {

    @Test
    fun nextReaction_transitionsNoneLikeDislikeNone() {
        assertEquals(Reaction.LIKE, ReactionLogic.nextReaction(Reaction.NONE, Reaction.LIKE))
        assertEquals(Reaction.DISLIKE, ReactionLogic.nextReaction(Reaction.LIKE, Reaction.DISLIKE))
        assertEquals(Reaction.NONE, ReactionLogic.nextReaction(Reaction.DISLIKE, Reaction.DISLIKE))
        assertEquals(Reaction.NONE, ReactionLogic.nextReaction(Reaction.LIKE, Reaction.LIKE))
    }

    @Test
    fun applyTransition_updatesCountsAndNeverGoesNegative() {
        val start = ReactionCounts(likes = 0L, dislikes = 0L)
        val (r1, c1) = ReactionLogic.applyTransition(Reaction.NONE, start, Reaction.LIKE)
        assertEquals(Reaction.LIKE, r1)
        assertEquals(ReactionCounts(likes = 1L, dislikes = 0L), c1)

        val (r2, c2) = ReactionLogic.applyTransition(r1, c1, Reaction.DISLIKE)
        assertEquals(Reaction.DISLIKE, r2)
        assertEquals(ReactionCounts(likes = 0L, dislikes = 1L), c2)

        val (r3, c3) = ReactionLogic.applyTransition(r2, c2, Reaction.DISLIKE)
        assertEquals(Reaction.NONE, r3)
        assertEquals(ReactionCounts(likes = 0L, dislikes = 0L), c3)

        // Defensive clamp when local count is stale at 0
        val (_, clamped) = ReactionLogic.applyTransition(
            current = Reaction.LIKE,
            counts = ReactionCounts(likes = 0L, dislikes = 0L),
            tapped = Reaction.LIKE,
        )
        assertEquals(ReactionCounts(likes = 0L, dislikes = 0L), clamped)
    }

    @Test
    fun debounceAndCacheFreshness_respectTimeWindows() {
        assertFalse(ReactionLogic.shouldDebounce(0L, 1_000L))
        assertTrue(ReactionLogic.shouldDebounce(1_000L, 1_200L))
        assertFalse(ReactionLogic.shouldDebounce(1_000L, 1_400L))

        val snapshot = ReactionSnapshot(fetchedAtMs = 10_000L)
        assertTrue(snapshot.isFresh(10_000L + 60_000L))
        assertFalse(snapshot.isFresh(10_000L + ReactionLogic.CACHE_TTL_MS))
    }

    @Test
    fun buildUpsertBodyJson_formatsUserWallpaperAndReactionValue() {
        assertEquals(
            "{\"user_id\":\"user-1\",\"wallpaper_id\":\"cybercity-street\",\"reaction\":1}",
            ReactionLogic.buildUpsertBodyJson("user-1", "cybercity-street", Reaction.LIKE),
        )
        assertEquals(
            "{\"user_id\":\"user-1\",\"wallpaper_id\":\"winter-window\",\"reaction\":-1}",
            ReactionLogic.buildUpsertBodyJson("user-1", "winter-window", Reaction.DISLIKE),
        )
    }
}
