package com.example.a3ddemoproject

import com.example.a3ddemoproject.community.FeedbackSubmission
import com.example.a3ddemoproject.community.FeedbackValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedbackTest {

    @Test
    fun canSubmit_requiresRatingOrNonBlankMessage() {
        assertFalse(FeedbackValidator.canSubmit(null, ""))
        assertFalse(FeedbackValidator.canSubmit(null, "   "))
        assertTrue(FeedbackValidator.canSubmit(4, ""))
        assertTrue(FeedbackValidator.canSubmit(null, "Love this pack"))
        assertTrue(FeedbackValidator.canSubmit(5, "Great depth"))
    }

    @Test
    fun validate_rejectsEmptyOrOutOfRangeInput() {
        assertNotNull(FeedbackValidator.validate(FeedbackSubmission(null, null, "  ")))
        assertNotNull(FeedbackValidator.validate(FeedbackSubmission(null, 6, null)))
        assertNotNull(FeedbackValidator.validate(FeedbackSubmission(null, 0, "ok")))
        assertNotNull(FeedbackValidator.validate(FeedbackSubmission(null, 5, "a".repeat(1001))))
        assertNotNull(FeedbackValidator.validate(FeedbackSubmission("x".repeat(101), 5, null)))

        assertNull(FeedbackValidator.validate(FeedbackSubmission("cybercity-street", 5, null)))
        assertNull(FeedbackValidator.validate(FeedbackSubmission(null, null, "Nice!")))
    }

    @Test
    fun buildRequestBodyJson_serializesNullsAndEscapesStrings() {
        val json = FeedbackValidator.buildRequestBodyJson(
            FeedbackSubmission(
                wallpaperId = "cybercity-street",
                rating = 5,
                message = "Line 1\n\"Quoted\" \\ ok",
            )
        )
        assertEquals(
            "{\"wallpaper_id\":\"cybercity-street\",\"rating\":5,\"message\":\"Line 1\\n\\\"Quoted\\\" \\\\ ok\"}",
            json,
        )

        val ratingOnly = FeedbackValidator.buildRequestBodyJson(
            FeedbackSubmission(wallpaperId = null, rating = 3, message = "   ")
        )
        assertEquals("{\"wallpaper_id\":null,\"rating\":3,\"message\":null}", ratingOnly)
    }

    @Test
    fun cooldownSecondsLeft_enforcesThirtySeconds() {
        assertEquals(0, FeedbackValidator.cooldownSecondsLeft(0L, 10_000L))
        assertEquals(30, FeedbackValidator.cooldownSecondsLeft(10_000L, 10_000L))
        assertEquals(15, FeedbackValidator.cooldownSecondsLeft(10_000L, 25_001L))
        assertEquals(1, FeedbackValidator.cooldownSecondsLeft(10_000L, 39_500L))
        assertEquals(0, FeedbackValidator.cooldownSecondsLeft(10_000L, 40_000L))
    }
}
