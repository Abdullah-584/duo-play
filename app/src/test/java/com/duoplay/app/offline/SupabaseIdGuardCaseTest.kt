package com.duoplay.app.offline

import com.duoplay.app.core.util.SupabaseIdGuard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Case-insensitivity and slot-label coverage for the Supabase id
 * guards (Phase 4, item 2). A placeholder in different casing
 * ("LOCAL", "Player_One") is still not a real id, and the "ONE" /
 * "TWO" slot labels are rejected as pair / profile / sender ids too,
 * not only as winner ids — so a slot label can never leak into any
 * Supabase call. Real uuids still pass, including uppercase hex.
 */
class SupabaseIdGuardCaseTest {

    @Test
    fun placeholders_matchAnyCasing() {
        for (bad in listOf("LOCAL", "Local", "lOcAl", "PLAYER_ONE", "Player_Two", "player-ONE", "PLAYER-TWO")) {
            assertTrue("Expected <$bad> to be a placeholder", SupabaseIdGuard.isPlaceholder(bad))
        }
    }

    @Test
    fun slotLabels_arePlaceholdersForAnyId() {
        for (bad in listOf("ONE", "TWO", "one", "two", "One", " Two ")) {
            assertTrue("Expected <$bad> to be a placeholder", SupabaseIdGuard.isPlaceholder(bad))
            assertTrue(SupabaseIdGuard.requireReal(bad, "profileId").isFailure)
        }
    }

    @Test
    fun requireReal_failsForCasedPlaceholders() {
        for (bad in listOf("LOCAL", "Player_One", "ONE", "TWO")) {
            assertTrue("Expected failure for id <$bad>", SupabaseIdGuard.requireReal(bad, "pairId").isFailure)
        }
    }

    @Test
    fun winner_slotLabels_rejectedAnyCasing() {
        for (bad in listOf("one", "two", "One", "Two")) {
            assertTrue(SupabaseIdGuard.requireRealWinnerId(bad).isFailure)
        }
    }

    @Test
    fun uppercaseHexUuid_isNotPlaceholder() {
        assertFalse(SupabaseIdGuard.isPlaceholder("123E4567-E89B-12D3-A456-426614174000"))
        assertTrue(SupabaseIdGuard.requireReal("123E4567-E89B-12D3-A456-426614174000", "pairId").isSuccess)
    }
}
