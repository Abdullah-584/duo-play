package com.duoplay.app.offline

import com.duoplay.app.core.util.SupabaseIdGuard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for the Supabase id guards (Phase 2, offline mode).
 * Pure JVM, no Android imports: the guard object is the single rule
 * every Supabase repository applies before touching the network, so
 * testing it here tests the rule all of them enforce. The repositories
 * themselves cannot compile with standalone kotlinc (Supabase client
 * imports); their wiring of the guard is verified by code review.
 */
class SupabaseIdGuardTest {

    @Test
    fun blank_ids_arePlaceholders() {
        assertTrue(SupabaseIdGuard.isPlaceholder(null))
        assertTrue(SupabaseIdGuard.isPlaceholder(""))
        assertTrue(SupabaseIdGuard.isPlaceholder("   "))
    }

    @Test
    fun local_bucket_isPlaceholder() {
        assertTrue(SupabaseIdGuard.isPlaceholder("local"))
        assertTrue(SupabaseIdGuard.isPlaceholder(" local "))
    }

    @Test
    fun old_player_standins_arePlaceholders() {
        assertTrue(SupabaseIdGuard.isPlaceholder("player_one"))
        assertTrue(SupabaseIdGuard.isPlaceholder("player_two"))
        assertTrue(SupabaseIdGuard.isPlaceholder("player-one"))
        assertTrue(SupabaseIdGuard.isPlaceholder("player-two"))
    }

    @Test
    fun real_uuids_areNotPlaceholders() {
        assertFalse(SupabaseIdGuard.isPlaceholder("123e4567-e89b-12d3-a456-426614174000"))
        assertFalse(SupabaseIdGuard.isPlaceholder("550e8400-e29b-41d4-a716-446655440000"))
    }

    @Test
    fun requireReal_failsForPlaceholders() {
        for (bad in listOf(null, "", "local", "player_one", "player_two", "player-one", "player-two")) {
            val result = SupabaseIdGuard.requireReal(bad, "pairId")
            assertTrue("Expected failure for id <$bad>", result.isFailure)
        }
    }

    @Test
    fun requireReal_succeedsForRealIds() {
        val result = SupabaseIdGuard.requireReal("123e4567-e89b-12d3-a456-426614174000", "pairId")
        assertTrue(result.isSuccess)
    }

    @Test
    fun requireReal_failureMessage_namesTheField() {
        val error = SupabaseIdGuard.requireReal("local", "pairId").exceptionOrNull()
        assertTrue(error?.message?.contains("pairId") == true)
    }

    @Test
    fun winner_null_isAllowed_draw() {
        assertTrue(SupabaseIdGuard.requireRealWinnerId(null).isSuccess)
    }

    @Test
    fun winner_slotLabels_areRejected() {
        assertTrue(SupabaseIdGuard.requireRealWinnerId("ONE").isFailure)
        assertTrue(SupabaseIdGuard.requireRealWinnerId("TWO").isFailure)
    }

    @Test
    fun winner_realProfileId_isAllowed() {
        val result = SupabaseIdGuard.requireRealWinnerId("123e4567-e89b-12d3-a456-426614174000")
        assertTrue(result.isSuccess)
    }

    @Test
    fun winner_placeholder_isRejected() {
        assertTrue(SupabaseIdGuard.requireRealWinnerId("player_one").isFailure)
        assertTrue(SupabaseIdGuard.requireRealWinnerId("local").isFailure)
    }
}
