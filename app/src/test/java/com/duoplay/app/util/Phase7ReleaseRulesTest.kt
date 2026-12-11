package com.duoplay.app.util

import com.duoplay.app.core.util.AppLinks
import com.duoplay.app.core.util.DeleteConfirmation
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 7 release-readiness rules that remain after AdMob was removed
 * (2026-12-11): the type-to-confirm deletion rule and the placeholder
 * hosted-page links. The AdMob test-ID detection, release validation
 * and UMP consent-gate tests went away with the ads themselves.
 */
class Phase7ReleaseRulesTest {

    // Delete confirmation ------------------------------------------------

    @Test
    fun `typing DELETE confirms`() {
        assertTrue(DeleteConfirmation.isConfirmed("DELETE"))
    }

    @Test
    fun `surrounding whitespace is tolerated`() {
        assertTrue(DeleteConfirmation.isConfirmed("  DELETE  "))
    }

    @Test
    fun `anything else does not confirm`() {
        assertFalse(DeleteConfirmation.isConfirmed("delete"))
        assertFalse(DeleteConfirmation.isConfirmed("Delete"))
        assertFalse(DeleteConfirmation.isConfirmed("DELETE!"))
        assertFalse(DeleteConfirmation.isConfirmed(""))
        assertFalse(DeleteConfirmation.isConfirmed("DELET"))
    }

    // App links ----------------------------------------------------------

    @Test
    fun `privacy and deletion links are clearly marked placeholders`() {
        assertTrue(AppLinks.PRIVACY_POLICY_URL.startsWith("https://example.com/duoplay/"))
        assertTrue(AppLinks.ACCOUNT_DELETION_URL.startsWith("https://example.com/duoplay/"))
    }
}
