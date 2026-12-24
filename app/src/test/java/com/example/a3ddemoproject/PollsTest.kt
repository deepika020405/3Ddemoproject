package com.example.a3ddemoproject

import com.example.a3ddemoproject.community.Poll
import com.example.a3ddemoproject.community.PollLogic
import com.example.a3ddemoproject.community.PollOption
import com.example.a3ddemoproject.community.PollResultRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PollsTest {

    @Test
    fun percentageAndFraction_handleZeroVotesWithoutCrashing() {
        assertEquals(0, PollLogic.percentage(0L, 0L))
        assertEquals(0f, PollLogic.fraction(0L, 0L), 1e-4f)
        assertEquals(25, PollLogic.percentage(1L, 4L))
        assertEquals(0.25f, PollLogic.fraction(1L, 4L), 1e-4f)
        assertEquals(100, PollLogic.percentage(5L, 5L))
    }

    @Test
    fun isClosed_checksIsActiveAndClosesAtTimestamp() {
        val open = Poll("p1", "Title", null, isActive = true, closesAt = null, options = emptyList())
        val inactive = open.copy(isActive = false)
        val future = open.copy(closesAt = "2099-01-01T00:00:00Z")
        val past = open.copy(closesAt = "2020-01-01T00:00:00+00:00")

        val nowMs = 1_798_000_000_000L // ~2026
        assertFalse(PollLogic.isClosed(open, nowMs))
        assertTrue(PollLogic.isClosed(inactive, nowMs))
        assertFalse(PollLogic.isClosed(future, nowMs))
        assertTrue(PollLogic.isClosed(past, nowMs))
    }

    @Test
    fun applyOptimisticVote_incrementsFirstVoteAndKeepsTotalWhenChanging() {
        val poll = Poll(
            id = "p1",
            title = "Next pack?",
            description = null,
            isActive = true,
            closesAt = null,
            options = listOf(
                PollOption("o1", "p1", "Cyberpunk Rain", 1),
                PollOption("o2", "p1", "Space Odyssey", 2),
            ),
        )
        val initial = listOf(
            PollResultRow("o1", "Cyberpunk Rain", 3L),
            PollResultRow("o2", "Space Odyssey", 1L),
        )

        val afterFirst = PollLogic.applyOptimisticVote(poll, initial, previousOptionId = null, newOptionId = "o1")
        assertEquals(5L, afterFirst.sumOf { it.votes })
        assertEquals(4L, afterFirst.first { it.optionId == "o1" }.votes)

        val afterSwitch = PollLogic.applyOptimisticVote(poll, afterFirst, previousOptionId = "o1", newOptionId = "o2")
        assertEquals(5L, afterSwitch.sumOf { it.votes })
        assertEquals(3L, afterSwitch.first { it.optionId == "o1" }.votes)
        assertEquals(2L, afterSwitch.first { it.optionId == "o2" }.votes)
    }

    @Test
    fun parsers_readPollsVotesAndResultsAndSortOptions() {
        val pollsJson = """
            [
              {
                "id": "poll-1",
                "title": "Next wallpaper pack?",
                "description": "Vote for what we should build next",
                "is_active": true,
                "closes_at": null,
                "poll_options": [
                  {"id": "opt-2", "poll_id": "poll-1", "label": "Space Odyssey", "sort_order": 2},
                  {"id": "opt-1", "poll_id": "poll-1", "label": "Cyberpunk Rain", "sort_order": 1}
                ]
              }
            ]
        """.trimIndent()
        val polls = PollLogic.parsePolls(pollsJson)
        assertEquals(1, polls.size)
        assertEquals("Cyberpunk Rain", polls[0].options[0].label)
        assertEquals("Space Odyssey", polls[0].options[1].label)

        val votes = PollLogic.parseMyVotes("""[{"poll_id":"poll-1","option_id":"opt-1"}]""")
        assertEquals("opt-1", votes["poll-1"])

        val results = PollLogic.parsePollResults(
            """[{"option_id":"opt-1","label":"Cyberpunk Rain","votes":7},{"option_id":"opt-2","label":"Space Odyssey","votes":3}]"""
        )
        assertEquals(2, results.size)
        assertEquals(7L, results[0].votes)
        assertEquals(3L, results[1].votes)
    }
}
