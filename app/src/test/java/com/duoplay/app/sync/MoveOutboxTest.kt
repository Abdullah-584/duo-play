package com.duoplay.app.sync

import com.duoplay.app.domain.engine.MoveOutbox
import com.duoplay.app.domain.model.LiveMove
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoveOutboxTest {

    private fun move(id: String, sequence: Int, matchId: String = "match-1") = LiveMove(
        id = id,
        matchId = matchId,
        pairId = "pair-1",
        playerId = "player-one",
        moveJson = """{"cell":$sequence}""",
        sequence = sequence,
        createdAtEpochMs = 1_000L + sequence,
    )

    @Test
    fun fifoOrderHeadOnlyDue() {
        val outbox = MoveOutbox()
        outbox.enqueue(move("a", 0))
        outbox.enqueue(move("b", 1))
        outbox.enqueue(move("c", 2))
        assertEquals(3, outbox.pendingCount)
        assertEquals("a", outbox.peek()?.id)
        // Only the head is ever due, however much time passes.
        assertEquals(listOf("a"), outbox.dueMoves(Long.MAX_VALUE).map { it.id })
        outbox.markSent("a")
        assertEquals(listOf("b"), outbox.dueMoves(Long.MAX_VALUE).map { it.id })
        outbox.markSent("b")
        outbox.markSent("c")
        assertTrue(outbox.isEmpty)
        assertNull(outbox.peek())
        assertTrue(outbox.dueMoves(Long.MAX_VALUE).isEmpty())
    }

    @Test
    fun backoffIsOneTwoFiveThenCapped() {
        val outbox = MoveOutbox()
        outbox.enqueue(move("a", 0))
        assertEquals(1_000L, MoveOutbox.backoffMs(1))
        assertEquals(2_000L, MoveOutbox.backoffMs(2))
        assertEquals(5_000L, MoveOutbox.backoffMs(3))
        assertEquals(5_000L, MoveOutbox.backoffMs(9))
        assertEquals(11_000L, outbox.recordFailure("a", nowMs = 10_000L))
        assertEquals(13_000L, outbox.recordFailure("a", nowMs = 11_000L))
        assertEquals(18_000L, outbox.recordFailure("a", nowMs = 13_000L))
        assertEquals(23_000L, outbox.recordFailure("a", nowMs = 18_000L))
    }

    @Test
    fun stuckHeadBlocksLaterMovesUntilBackoffExpires() {
        val outbox = MoveOutbox()
        outbox.enqueue(move("a", 0))
        outbox.enqueue(move("b", 1))
        outbox.recordFailure("a", nowMs = 0L)
        // b was never attempted, but it is not due while a is stuck.
        assertTrue(outbox.dueMoves(999L).isEmpty())
        assertEquals(1_000L, outbox.nextRetryAtMs())
        assertEquals(listOf("a"), outbox.dueMoves(1_000L).map { it.id })
        outbox.markSent("a")
        assertEquals(listOf("b"), outbox.dueMoves(1_000L).map { it.id })
    }

    @Test
    fun duplicateEnqueueIsIgnored() {
        val outbox = MoveOutbox()
        outbox.enqueue(move("a", 0))
        outbox.enqueue(move("a", 0))
        assertEquals(1, outbox.pendingCount)
    }

    @Test
    fun markSentAndRecordFailureIgnoreUnknownIds() {
        val outbox = MoveOutbox()
        outbox.enqueue(move("a", 0))
        outbox.markSent("nope")
        assertEquals(1, outbox.pendingCount)
        assertEquals(5_000L, outbox.recordFailure("nope", nowMs = 5_000L))
        assertEquals(listOf("a"), outbox.dueMoves(5_000L).map { it.id })
    }

    @Test
    fun makeHeadDueNowSkipsBackoff() {
        val outbox = MoveOutbox()
        outbox.enqueue(move("a", 0))
        outbox.recordFailure("a", nowMs = 0L)
        assertTrue(outbox.dueMoves(0L).isEmpty())
        outbox.makeHeadDueNow()
        assertEquals(listOf("a"), outbox.dueMoves(0L).map { it.id })
    }

    @Test
    fun retainOnlyMatchDropsOtherMatchesMoves() {
        val outbox = MoveOutbox()
        outbox.enqueue(move("old", 0, matchId = "match-old"))
        outbox.enqueue(move("new", 0, matchId = "match-new"))
        outbox.retainOnlyMatch("match-new")
        assertEquals(1, outbox.pendingCount)
        assertEquals("new", outbox.peek()?.id)
    }

    @Test
    fun clearDropsEverything() {
        val outbox = MoveOutbox()
        outbox.enqueue(move("a", 0))
        outbox.enqueue(move("b", 1))
        outbox.clear()
        assertTrue(outbox.isEmpty)
        assertNull(outbox.nextRetryAtMs())
    }
}
