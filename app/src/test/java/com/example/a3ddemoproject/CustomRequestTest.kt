package com.example.a3ddemoproject

import com.example.a3ddemoproject.community.CustomRequestHelper
import com.example.a3ddemoproject.community.CustomWallpaperRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomRequestTest {

    @Test
    fun validate_requiresIdeaAndValidStyle() {
        assertNotNull(CustomRequestHelper.validate(CustomWallpaperRequest("   ", "Cyberpunk")))
        assertNotNull(CustomRequestHelper.validate(CustomWallpaperRequest("Neon alley", "Invalid")))
        assertNotNull(CustomRequestHelper.validate(CustomWallpaperRequest("a".repeat(401), "Space")))
        assertNull(CustomRequestHelper.validate(CustomWallpaperRequest("Neon alley", "Cyberpunk")))
    }

    @Test
    fun buildMessage_includesOptionalFieldsOnlyWhenProvided() {
        val minimal = CustomRequestHelper.buildMessage(
            CustomWallpaperRequest(
                idea = "Rainy rooftop",
                style = "Anime",
            )
        )
        assertTrue(minimal.contains("Idea/Theme: Rainy rooftop"))
        assertTrue(minimal.contains("Style: Anime"))
        assertFalse(minimal.contains("Reference notes:"))
        assertFalse(minimal.contains("Name:"))
        assertFalse(minimal.contains("@"))

        val full = CustomRequestHelper.buildMessage(
            CustomWallpaperRequest(
                idea = "Rainy rooftop",
                style = "Cyberpunk",
                referenceNotes = "Blue & magenta neon",
                name = "Aarav",
            )
        )
        assertTrue(full.contains("Reference notes: Blue & magenta neon"))
        assertTrue(full.contains("Name: Aarav"))
    }

    @Test
    fun buildWhatsAppUrl_sanitizesNumberAndUrlEncodesText() {
        val url = CustomRequestHelper.buildWhatsAppUrl(
            rawPhoneNumber = "+91 98765-43210",
            message = "Hi!\nIdea: Blue & Gold?",
        )
        assertEquals(
            "https://wa.me/919876543210?text=Hi%21%0AIdea%3A%20Blue%20%26%20Gold%3F",
            url,
        )
        assertNull(CustomRequestHelper.buildWhatsAppUrl("", "Hi"))
        assertNull(CustomRequestHelper.buildWhatsAppUrl("123", "Hi"))
    }
}
