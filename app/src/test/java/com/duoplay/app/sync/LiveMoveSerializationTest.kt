package com.duoplay.app.sync

import com.duoplay.app.domain.model.LiveMove
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveMoveSerializationTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun sampleMove() = LiveMove(
        id = "move-1",
        matchId = "match-1",
        pairId = "pair-1",
        playerId = "player-one-id",
        moveJson = """{"cell":4}""",
        sequence = 3,
        createdAtEpochMs = 1796836000000L,
    )

    @Test
    fun roundTripPreservesEveryField() {
        val encoded = Json.encodeToString(sampleMove())
        val decoded = Json.decodeFromString<LiveMove>(encoded)
        assertEquals(sampleMove(), decoded)
    }

    @Test
    fun fieldNamesAreSnakeCase() {
        val encoded = Json.encodeToString(sampleMove())
        assertTrue(encoded.contains("\"match_id\""))
        assertTrue(encoded.contains("\"pair_id\""))
        assertTrue(encoded.contains("\"player_id\""))
        assertTrue(encoded.contains("\"move_json\""))
        assertTrue(encoded.contains("\"created_at_epoch_ms\""))
        assertFalse(encoded.contains("matchId"))
        assertFalse(encoded.contains("pairId"))
        assertFalse(encoded.contains("playerId"))
        assertFalse(encoded.contains("moveJson"))
    }

    @Test
    fun moveJsonPreservedVerbatim() {
        val decoded = Json.decodeFromString<LiveMove>(Json.encodeToString(sampleMove()))
        assertEquals("""{"cell":4}""", decoded.moveJson)
    }

    @Test
    fun decodesRawSupabaseRowJson() {
        val raw = """{"id":"move-2","match_id":"match-1","pair_id":"pair-1","player_id":"player-two-id","move_json":"{\"cell\":0}","sequence":0,"created_at_epoch_ms":1796836000000}"""
        val decoded = json.decodeFromString<LiveMove>(raw)
        assertEquals("move-2", decoded.id)
        assertEquals("match-1", decoded.matchId)
        assertEquals("player-two-id", decoded.playerId)
        assertEquals("""{"cell":0}""", decoded.moveJson)
        assertEquals(0, decoded.sequence)
    }

    @Test
    fun createdAtDefaultsToZeroWhenMissing() {
        val raw = """{"id":"move-3","match_id":"match-1","pair_id":"pair-1","player_id":"player-one-id","move_json":"{}","sequence":1}"""
        val decoded = json.decodeFromString<LiveMove>(raw)
        assertEquals(0L, decoded.createdAtEpochMs)
    }
}
