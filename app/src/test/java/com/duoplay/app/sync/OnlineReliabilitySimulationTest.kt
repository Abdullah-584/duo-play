package com.duoplay.app.sync

import com.duoplay.app.domain.engine.ApplyMoveResult
import com.duoplay.app.domain.engine.MoveOutbox
import com.duoplay.app.domain.engine.OnlineMatchSync
import com.duoplay.app.domain.engine.OnlineMatchSyncState
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.LiveMove
import com.duoplay.app.domain.model.MatchRecord
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 2 failure simulations at the pure-logic level (design item
 * 13): the outbox + sync state machine driven against
 * [FakeLiveMatchRepository] the way GameViewModel drives them —
 * head-only sends with backoff on a fake clock, dedupe by id,
 * out-of-order buffering, range backfill after a gap. The view model
 * itself has Android dependencies and is verified by reading.
 */
class OnlineReliabilitySimulationTest {

    private fun record() = MatchRecord(
        id = "template",
        pairId = "pair-1",
        gameType = GameType.TIC_TAC_TOE,
        playedAtEpochMs = 1_000L,
        mode = GameMode.ONLINE,
    )

    private fun move(id: String, matchId: String, sequence: Int, playerId: String) =
        LiveMove(id, matchId, "pair-1", playerId, """{"cell":$sequence}""", sequence, 1_000L + sequence)

    /**
     * The view model's outbox loop, minus Android: send the head when
     * due, recordFailure + jump the fake clock to the next retry time
     * on failure, markSent on success. Returns the fake-clock time
     * when the queue drained.
     */
    private suspend fun drainOutbox(
        fake: FakeLiveMatchRepository,
        outbox: MoveOutbox,
        startMs: Long,
    ): Long {
        var nowMs = startMs
        var guard = 0
        while (!outbox.isEmpty) {
            check(++guard < 100) { "outbox never drained" }
            val due = outbox.dueMoves(nowMs)
            if (due.isEmpty()) {
                nowMs = outbox.nextRetryAtMs() ?: nowMs
                continue
            }
            val head = due.single()
            if (fake.sendMove(head).isSuccess) {
                outbox.markSent(head.id)
            } else {
                nowMs = outbox.recordFailure(head.id, nowMs)
            }
        }
        return nowMs
    }

    /** Applies moves through the sync state like the view model does,
     * returning the applied moves in application order. */
    private fun applyAll(moves: List<LiveMove>): List<LiveMove> {
        var state = OnlineMatchSyncState()
        val applied = mutableListOf<LiveMove>()
        for (move in moves) {
            val expected = if (move.sequence % 2 == 0) "player-one" else "player-two"
            when (val result = OnlineMatchSync.applyIncoming(state, move, expected)) {
                is ApplyMoveResult.Accepted -> {
                    state = result.state
                    applied.addAll(result.applied)
                }
                is ApplyMoveResult.Buffered -> state = result.state
                is ApplyMoveResult.Rejected -> state = result.state
            }
        }
        return applied
    }

    @Test
    fun droppedConnectionRetriesWithBackoffAndEventuallySends() = runBlocking {
        val fake = FakeLiveMatchRepository()
        val info = fake.createOnlineMatch(record()).getOrThrow()
        fake.failNextSends = 2
        val outbox = MoveOutbox()
        outbox.enqueue(move("a", info.matchId, 0, "player-one"))
        outbox.enqueue(move("b", info.matchId, 1, "player-one"))
        val drainedAt = drainOutbox(fake, outbox, startMs = 0L)
        // a fails at 0 (retry 1000), fails at 1000 (retry 3000),
        // lands at 3000; b then lands immediately. Head-only: b was
        // never attempted before a landed.
        assertEquals(3_000L, drainedAt)
        assertEquals(listOf("a", "a", "a", "b"), fake.sendAttempts)
        assertEquals(listOf("a", "b"), fake.movesFor(info.matchId).map { it.id })
    }

    @Test
    fun slowSendStillLandsAndDuplicateResendIsSuccess() = runBlocking {
        val fake = FakeLiveMatchRepository()
        val info = fake.createOnlineMatch(record()).getOrThrow()
        fake.sendDelayMs = 20L
        val outbox = MoveOutbox()
        outbox.enqueue(move("a", info.matchId, 0, "player-one"))
        drainOutbox(fake, outbox, startMs = 0L)
        // The response was "lost": the same move is queued again and
        // the duplicate answer counts as sent, stored once.
        outbox.enqueue(move("a", info.matchId, 0, "player-one"))
        drainOutbox(fake, outbox, startMs = 0L)
        assertEquals(1, fake.movesFor(info.matchId).size)
    }

    @Test
    fun duplicateDeliveriesApplyOnce() = runBlocking {
        withTimeout(5_000) {
            val fake = FakeLiveMatchRepository()
            val info = fake.createOnlineMatch(record()).getOrThrow()
            fake.sendMove(move("a", info.matchId, 0, "player-one"))
            fake.sendMove(move("b", info.matchId, 1, "player-two"))
            fake.duplicateDeliveries = true
            val delivered = fake.observeMoves(info.matchId).take(4).toList()
            assertEquals(listOf("a", "a", "b", "b"), delivered.map { it.id })
            assertEquals(listOf("a", "b"), applyAll(delivered).map { it.id })
        }
    }

    @Test
    fun reorderedDeliveriesBufferAndApplyInSequenceOrder() = runBlocking {
        withTimeout(5_000) {
            val fake = FakeLiveMatchRepository()
            val info = fake.createOnlineMatch(record()).getOrThrow()
            fake.sendMove(move("a", info.matchId, 0, "player-one"))
            fake.sendMove(move("b", info.matchId, 1, "player-two"))
            fake.sendMove(move("c", info.matchId, 2, "player-one"))
            fake.reorderDeliveries = true
            val delivered = fake.observeMoves(info.matchId).take(3).toList()
            assertEquals(listOf("c", "b", "a"), delivered.map { it.id })
            // c and b buffer behind the gap; a fills it and all three
            // apply in sequence order.
            assertEquals(listOf("a", "b", "c"), applyAll(delivered).map { it.id })
        }
    }

    @Test
    fun gapBackfillRepairsMissedMove() = runBlocking {
        val fake = FakeLiveMatchRepository()
        val info = fake.createOnlineMatch(record()).getOrThrow()
        fake.sendMove(move("a", info.matchId, 0, "player-one"))
        fake.sendMove(move("b", info.matchId, 1, "player-two"))
        fake.sendMove(move("c", info.matchId, 2, "player-one"))
        // This phone only saw a, then c arrives: gap at sequence 1.
        var state = OnlineMatchSyncState()
        val applied = mutableListOf<LiveMove>()
        fun feed(move: LiveMove) {
            val expected = if (move.sequence % 2 == 0) "player-one" else "player-two"
            when (val result = OnlineMatchSync.applyIncoming(state, move, expected)) {
                is ApplyMoveResult.Accepted -> {
                    state = result.state
                    applied.addAll(result.applied)
                }
                is ApplyMoveResult.Buffered -> state = result.state
                is ApplyMoveResult.Rejected -> state = result.state
            }
        }
        feed(move("a", info.matchId, 0, "player-one"))
        feed(move("c", info.matchId, 2, "player-one"))
        assertEquals(listOf("a"), applied.map { it.id })
        assertTrue(state.bufferedMoves.isNotEmpty())
        // Poll/backfill: range read after the last applied sequence.
        val backfilled = fake.movesSince(info.matchId, state.expectedSequence - 1).getOrThrow()
        backfilled.forEach { feed(it) }
        assertEquals(listOf("a", "b", "c"), applied.map { it.id })
    }

    @Test
    fun failedBackfillIsReportedNotSwallowed() = runBlocking {
        val fake = FakeLiveMatchRepository()
        val info = fake.createOnlineMatch(record()).getOrThrow()
        fake.failNextMovesSince = 2
        assertTrue(fake.movesSince(info.matchId, -1).isFailure)
        assertTrue(fake.movesSince(info.matchId, -1).isFailure)
        assertTrue(fake.movesSince(info.matchId, -1).isSuccess)
    }

    @Test
    fun liveMovesArriveAfterSubscribe() = runBlocking {
        withTimeout(5_000) {
            val fake = FakeLiveMatchRepository()
            val info = fake.createOnlineMatch(record()).getOrThrow()
            var subscribed = false
            val deferred = async {
                fake.observeMoves(info.matchId, onSubscribed = { subscribed = true })
                    .take(1).toList()
            }
            delay(100)
            assertTrue(subscribed)
            fake.sendMove(move("a", info.matchId, 0, "player-one"))
            assertEquals(listOf("a"), deferred.await().map { it.id })
        }
    }
}
