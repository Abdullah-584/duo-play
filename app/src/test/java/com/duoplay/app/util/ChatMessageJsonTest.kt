package com.duoplay.app.util

import com.duoplay.app.core.util.ChatMessageJson
import com.duoplay.app.core.util.readResult
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Realtime payload decode for chat (Phase 2 item 6/11) plus the
 * duplicate-key and Result-read helpers the chat/read paths rely on.
 */
class ChatMessageJsonTest {

    private fun record(json: String): JsonObject =
        Json.parseToJsonElement(json) as JsonObject

    @Test
    fun `decodes a full insert record`() {
        val message = ChatMessageJson.decodeRecord(
            record(
                """{"id":"m1","pair_id":"p1","sender_id":"u1","text":"hi",""" +
                    """"reaction":null,"sent_at_epoch_ms":1700000000000}""",
            ),
        )
        assertEquals("m1", message?.id)
        assertEquals("p1", message?.pairId)
        assertEquals("u1", message?.senderId)
        assertEquals("hi", message?.text)
        assertNull(message?.reaction)
        assertEquals(1700000000000L, message?.sentAtEpochMs)
    }

    @Test
    fun `null sender decodes to empty instead of failing`() {
        // sender_id is ON DELETE SET NULL: the sender deleted their
        // account, the message remains.
        val message = ChatMessageJson.decodeRecord(
            record(
                """{"id":"m1","pair_id":"p1","sender_id":null,"text":"hi",""" +
                    """"reaction":"Love it","sent_at_epoch_ms":5}""",
            ),
        )
        assertEquals("", message?.senderId)
        assertEquals("Love it", message?.reaction)
    }

    @Test
    fun `sent time as a json string still decodes`() {
        val message = ChatMessageJson.decodeRecord(
            record(
                """{"id":"m1","pair_id":"p1","sender_id":"u1","text":"hi",""" +
                    """"sent_at_epoch_ms":"1700000000000"}""",
            ),
        )
        assertEquals(1700000000000L, message?.sentAtEpochMs)
    }

    @Test
    fun `missing required fields decode to null for backfill`() {
        assertNull(
            ChatMessageJson.decodeRecord(
                record("""{"pair_id":"p1","text":"hi","sent_at_epoch_ms":5}"""),
            ),
        )
        assertNull(
            ChatMessageJson.decodeRecord(
                record("""{"id":"m1","pair_id":"p1","sent_at_epoch_ms":5}"""),
            ),
        )
        assertNull(
            ChatMessageJson.decodeRecord(
                record("""{"id":"m1","pair_id":"p1","text":"hi"}"""),
            ),
        )
        assertNull(
            ChatMessageJson.decodeRecord(
                record(
                    """{"id":" ","pair_id":"p1","text":"hi","sent_at_epoch_ms":5}""",
                ),
            ),
        )
    }

    @Test
    fun `duplicate key errors are recognised as already stored`() {
        assertTrue(
            ChatMessageJson.isDuplicateKeyError(
                Exception("duplicate key value violates unique constraint \"messages_pkey\""),
            ),
        )
        assertTrue(
            ChatMessageJson.isDuplicateKeyError(
                Exception("{\"code\":\"23505\",\"message\":\"already exists\"}"),
            ),
        )
        assertFalse(
            ChatMessageJson.isDuplicateKeyError(Exception("network unreachable")),
        )
        assertFalse(ChatMessageJson.isDuplicateKeyError(null))
    }

    @Test
    fun `readResult wraps success and failure`() {
        assertEquals(3, readResult { 3 }.getOrThrow())
        val failed = readResult<Int> { throw IllegalStateException("boom") }
        assertTrue(failed.isFailure)
        assertEquals("boom", failed.exceptionOrNull()?.message)
    }

    @Test
    fun `readResult rethrows cancellation instead of failing`() {
        try {
            readResult<Int> { throw CancellationException("cancelled") }
            fail("CancellationException must propagate")
        } catch (e: CancellationException) {
            assertEquals("cancelled", e.message)
        }
    }
}
