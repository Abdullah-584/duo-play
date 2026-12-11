package com.duoplay.app.auth

import com.duoplay.app.core.util.AuthValidation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for the auth-form validation shared by AuthViewModel,
 * ResetPasswordViewModel and LocalAuthRepository. Pure JVM, no Android
 * imports.
 */
class AuthValidationTest {

    @Test
    fun validEmails_pass() {
        assertTrue(AuthValidation.isValidEmail("you@example.com"))
        assertTrue(AuthValidation.isValidEmail("first.last+tag@sub.domain.co.uk"))
        assertTrue(AuthValidation.isValidEmail("  you@example.com  "))
        assertNull(AuthValidation.emailError("you@example.com"))
    }

    @Test
    fun invalidEmails_fail() {
        val invalid = listOf(
            "",
            "   ",
            "plainaddress",
            "missing-at-sign.com",
            "@no-local-part.com",
            "no-domain@",
            "no-dot@domain",
            "dot-at-end@domain.",
            "dot-first@.domain.com",
        )
        for (email in invalid) {
            assertFalse("Expected '$email' to be invalid", AuthValidation.isValidEmail(email))
            assertEquals(
                "Enter a valid email address.",
                AuthValidation.emailError(email),
            )
        }
    }

    @Test
    fun password_atLeastSixCharacters() {
        assertNull(AuthValidation.passwordError("123456"))
        assertNull(AuthValidation.passwordError("correct horse battery staple"))
        assertEquals(
            "Password must be at least 6 characters.",
            AuthValidation.passwordError("12345"),
        )
        assertEquals(
            "Password must be at least 6 characters.",
            AuthValidation.passwordError(""),
        )
        assertEquals(6, AuthValidation.MIN_PASSWORD_LENGTH)
    }

    @Test
    fun displayName_mustNotBeBlank() {
        assertNull(AuthValidation.displayNameError("Alex"))
        assertNull(AuthValidation.displayNameError("  Alex  "))
        assertEquals("Enter a display name.", AuthValidation.displayNameError(""))
        assertEquals("Enter a display name.", AuthValidation.displayNameError("   "))
    }
}
