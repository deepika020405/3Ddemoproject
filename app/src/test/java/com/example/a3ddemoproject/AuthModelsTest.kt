package com.example.a3ddemoproject

import com.example.a3ddemoproject.auth.AuthValidator
import com.example.a3ddemoproject.auth.PkceHelper
import com.example.a3ddemoproject.auth.ProfileParser
import com.example.a3ddemoproject.auth.RegisteredDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class AuthModelsTest {

    @Test
    fun isValidEmail_acceptsStandardEmailsAndRejectsMalformedOnes() {
        assertTrue(AuthValidator.isValidEmail("user@example.com"))
        assertTrue(AuthValidator.isValidEmail("  first.last+1@domain.co.in "))
        assertFalse(AuthValidator.isValidEmail(""))
        assertFalse(AuthValidator.isValidEmail("user@"))
        assertFalse(AuthValidator.isValidEmail("user.example.com"))
    }

    @Test
    fun validateLogin_checksEmailAndNonEmptyPassword() {
        assertNull(AuthValidator.validateLogin("user@example.com", "secret123"))
        assertNotNull(AuthValidator.validateLogin("bad-email", "secret123"))
        assertNotNull(AuthValidator.validateLogin("user@example.com", ""))
    }

    @Test
    fun validateSignUp_enforcesNameEmailPasswordLengthAndMatch() {
        assertNull(
            AuthValidator.validateSignUp(
                fullName = "Deepika",
                email = "user@example.com",
                password = "password1",
                confirmPassword = "password1",
            )
        )
        assertNotNull(
            AuthValidator.validateSignUp(
                fullName = "A",
                email = "user@example.com",
                password = "password1",
                confirmPassword = "password1",
            )
        )
        assertNotNull(
            AuthValidator.validateSignUp(
                fullName = "Deepika",
                email = "user@example.com",
                password = "123",
                confirmPassword = "123",
            )
        )
        assertNotNull(
            AuthValidator.validateSignUp(
                fullName = "Deepika",
                email = "user@example.com",
                password = "password1",
                confirmPassword = "password2",
            )
        )
    }

    @Test
    fun validateOtp_requiresSixOrMoreDigits() {
        assertNull(AuthValidator.validateOtp("123456"))
        assertNull(AuthValidator.validateOtp(" 12345678 "))
        assertNotNull(AuthValidator.validateOtp("12345"))
        assertNotNull(AuthValidator.validateOtp("12ab56"))
        assertEquals(3, AuthValidator.DEFAULT_MAX_DEVICES)
    }

    @Test
    fun pkceHelper_producesValidBase64UrlVerifierChallengeAndParsesParams() {
        val v1 = PkceHelper.generateCodeVerifier()
        val v2 = PkceHelper.generateCodeVerifier()
        assertNotEquals(v1, v2)
        assertFalse(v1.contains("="))
        assertFalse(v1.contains("+"))
        assertFalse(v1.contains("/"))

        // RFC 7636 known test vector for S256
        val rfcVerifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        assertEquals(
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            PkceHelper.codeChallengeS256(rfcVerifier),
        )

        val parsed = PkceHelper.parseUrlParams("code=abc123&error_description=hello%20world")
        assertEquals("abc123", parsed["code"])
        assertEquals("hello world", parsed["error_description"])
    }

    @Test
    fun profileParser_formatsInitialsEventsAndDates() {
        assertEquals("AS", ProfileParser.initialsFor("Alex Sharma", "alex@example.com"))
        assertEquals("DE", ProfileParser.initialsFor("", "deepika@example.com"))
        assertEquals("4th phone blocked", ProfileParser.eventTitle("blocked_device_limit"))
        assertEquals("Account created", ProfileParser.eventTitle("signup"))
        assertEquals("Signed in", ProfileParser.eventTitle("login"))
        val ist = TimeZone.getTimeZone("Asia/Kolkata")
        assertEquals(
            "15 Dec · 06:40 PM",
            ProfileParser.shortDate("2026-12-15T13:10:00.123456+00:00", ist),
        )
        assertEquals(
            "15 Dec · 02:54 PM",
            ProfileParser.shortDate("2026-12-15T09:24:00Z", ist),
        )
    }

    @Test
    fun profileParser_onlyPrimaryPhoneCanRemoveOtherPhones() {
        val primary = RegisteredDevice("1", "d1", "Pixel 8", "", isPrimary = true)
        val second = RegisteredDevice("2", "d2", "Galaxy S24", "", isPrimary = false)
        val third = RegisteredDevice("3", "d3", "OnePlus 12", "", isPrimary = false)
        val devices = listOf(primary, second, third)

        assertEquals(primary, ProfileParser.primaryDevice(devices))
        // Primary phone can remove 2nd and 3rd phones, but not itself.
        assertFalse(ProfileParser.canRemoveDevice(devices, "d1", primary))
        assertTrue(ProfileParser.canRemoveDevice(devices, "d1", second))
        assertTrue(ProfileParser.canRemoveDevice(devices, "d1", third))

        // Secondary phones cannot remove anyone (neither primary nor another secondary).
        assertFalse(ProfileParser.canRemoveDevice(devices, "d2", primary))
        assertFalse(ProfileParser.canRemoveDevice(devices, "d2", second))
        assertFalse(ProfileParser.canRemoveDevice(devices, "d2", third))
    }
}
