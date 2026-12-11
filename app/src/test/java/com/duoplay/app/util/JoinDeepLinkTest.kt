package com.duoplay.app.util

import com.duoplay.app.core.util.JoinDeepLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for JoinDeepLink. Pure JVM, no Android imports. */
class JoinDeepLinkTest {

    @Test
    fun validLink_returnsUppercasedCode() {
        assertEquals("ABC123", JoinDeepLink.parseJoinCode("duoplay://join/ABC123"))
    }

    @Test
    fun lowercaseLink_returnsUppercasedCode() {
        assertEquals("ABC123", JoinDeepLink.parseJoinCode("duoplay://join/abc123"))
        assertTrue(JoinDeepLink.isJoinLink("DUOPLAY://JOIN/abc123"))
    }

    @Test
    fun wrongScheme_returnsNull() {
        assertNull(JoinDeepLink.parseJoinCode("https://join/ABC123"))
        assertNull(JoinDeepLink.parseJoinCode("duoplay2://join/ABC123"))
    }

    @Test
    fun wrongHost_returnsNull() {
        assertNull(JoinDeepLink.parseJoinCode("duoplay://invite/ABC123"))
        assertNull(JoinDeepLink.parseJoinCode("duoplay://ABC123"))
    }

    @Test
    fun missingCode_returnsNull() {
        assertNull(JoinDeepLink.parseJoinCode("duoplay://join/"))
        assertNull(JoinDeepLink.parseJoinCode("duoplay://join"))
        assertNull(JoinDeepLink.parseJoinCode(""))
        assertNull(JoinDeepLink.parseJoinCode("not a uri :::"))
    }

    @Test
    fun shortCode_isReturnedForViewModelValidation() {
        // Shape is right but the code is too short: the parser still
        // returns it so the pairing screen can show the real
        // "Enter the 6 character invite code." error.
        assertEquals("AB", JoinDeepLink.parseJoinCode("duoplay://join/AB"))
    }

    @Test
    fun extraPathSegment_isIgnored() {
        assertEquals("ABC123", JoinDeepLink.parseJoinCode("duoplay://join/ABC123/extra"))
    }

    @Test
    fun trailingSlash_isIgnored() {
        assertEquals("ABC123", JoinDeepLink.parseJoinCode("duoplay://join/ABC123/"))
    }

    @Test
    fun isJoinLink_falseForNonLinks() {
        assertFalse(JoinDeepLink.isJoinLink("https://example.com"))
        assertFalse(JoinDeepLink.isJoinLink(""))
    }
}
