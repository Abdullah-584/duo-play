package com.duoplay.app.offline

import com.duoplay.app.domain.model.Pair
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for the Pair model's new playerTwoDisplayName field
 * (Phase 2, offline mode). The field must round-trip through JSON
 * and, critically, must default to null when an older stored row or
 * a Supabase pair payload does not carry it — so the model change
 * cannot break decoding of existing data.
 */
class PairSerializationTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun pair(twoName: String? = "Ayesha") = Pair(
        id = "pair-1",
        playerOneId = "profile-1",
        playerTwoId = "partner-uuid",
        playerTwoDisplayName = twoName,
        inviteCode = "",
        createdAtEpochMs = 1000L,
        streakDays = 3,
        lastPlayedDate = "2026-12-11",
    )

    @Test
    fun partnerName_roundTripsThroughJson() {
        val encoded = Json.encodeToString(pair())
        val decoded = Json.decodeFromString<Pair>(encoded)
        assertEquals(pair(), decoded)
        assertEquals("Ayesha", decoded.playerTwoDisplayName)
    }

    @Test
    fun partnerName_isWrittenWithSnakeCaseKey() {
        val encoded = Json.encodeToString(pair())
        assertTrue(encoded.contains("\"player_two_display_name\":\"Ayesha\""))
    }

    @Test
    fun missingPartnerName_decodesAsNull() {
        // A row written before the field existed (or a Supabase pair
        // payload, which has no such column) must still decode.
        val legacy = """{"id":"pair-1","player_one_id":"profile-1","player_two_id":"","invite_code":"","created_at_epoch_ms":0,"streak_days":0,"last_played_date":null}"""
        val decoded = json.decodeFromString<Pair>(legacy)
        assertNull(decoded.playerTwoDisplayName)
        assertEquals("pair-1", decoded.id)
    }
}
