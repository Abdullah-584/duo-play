package com.duoplay.app.sync

import com.duoplay.app.domain.engine.ApplyMoveResult
import com.duoplay.app.domain.engine.MoveRejectReason
import com.duoplay.app.domain.engine.OnlineMatchSync
import com.duoplay.app.domain.engine.OnlineMatchSyncState
import com.duoplay.app.domain.model.LiveMove
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unordered variant of OnlineMatchSync (enforceTurn = false): the same
 * player may move twice in a row, while sequence ordering, buffering,
 * dedupe and stale rejection keep working exactly as in strict mode.
 */
class OnlineMatchSyncUnorderedTest {

    private val playerOne = "player-one-id"
    private val playerTwo = "player-two-id"

    private fun move(id: String, sequence: Int, playerId: String): LiveMove =
        LiveMove(
            id = id,
            matchId = "match-1",
            pairId = "pair-1",
            playerId = playerId,
            moveJson = """{"cell":$sequence}""",
            sequence = sequence,
            createdAtEpochMs = 1000L + sequence,
        )

    private fun applyUnordered(state: OnlineMatchSyncState, move: LiveMove): ApplyMoveResult =
        OnlineMatchSync.applyIncoming(state, move, playerOne, enforceTurn = false)

    @Test
    fun samePlayerTwiceInARowAccepted() {
        var state = OnlineMatchSyncState()
        val first = applyUnordered(state, move("m0", 0, playerOne))
        assertTrue(first is ApplyMoveResult.Accepted)
        state = (first as ApplyMoveResult.Accepted).state
        val second = applyUnordered(state, move("m1", 1, playerOne))
        assertTrue(second is ApplyMoveResult.Accepted)
        val accepted = second as ApplyMoveResult.Accepted
        // applied holds only the move from this call, not earlier ones.
        assertEquals(listOf(move("m1", 1, playerOne)), accepted.applied)
        assertEquals(2, accepted.state.expectedSequence)
        assertEquals(playerOne, accepted.state.lastMoveByPlayerId)
    }

    @Test
    fun wrongPlayerNeverRejectedInUnorderedMode() {
        // Sequence 0 by player two when player one was "expected" still applies.
        val result = applyUnordered(OnlineMatchSyncState(), move("m0", 0, playerTwo))
        assertTrue(result is ApplyMoveResult.Accepted)
        assertEquals(1, (result as ApplyMoveResult.Accepted).state.expectedSequence)
    }

    @Test
    fun outOfOrderStillBufferedInUnorderedMode() {
        val buffered = applyUnordered(OnlineMatchSyncState(), move("m1", 1, playerOne))
        assertTrue(buffered is ApplyMoveResult.Buffered)
        val bufferedState = (buffered as ApplyMoveResult.Buffered).state
        assertEquals(0, bufferedState.expectedSequence)
        assertEquals(1, bufferedState.bufferedMoves.size)

        val result = applyUnordered(bufferedState, move("m0", 0, playerOne))
        assertTrue(result is ApplyMoveResult.Accepted)
        val accepted = result as ApplyMoveResult.Accepted
        assertEquals(
            listOf(move("m0", 0, playerOne), move("m1", 1, playerOne)),
            accepted.applied,
        )
        assertEquals(2, accepted.state.expectedSequence)
        assertTrue(accepted.state.bufferedMoves.isEmpty())
    }

    @Test
    fun drainInUnorderedModeAppliesSamePlayerBufferedMove() {
        // Strict mode would drop the buffered sequence 2 (same player as
        // the previous applied move). Unordered mode must apply it.
        var state = OnlineMatchSyncState()
        state = (applyUnordered(state, move("m0", 0, playerOne))
            as ApplyMoveResult.Accepted).state
        state = (applyUnordered(state, move("m2", 2, playerOne))
            as ApplyMoveResult.Buffered).state
        val result = applyUnordered(state, move("m1", 1, playerOne))
        assertTrue(result is ApplyMoveResult.Accepted)
        val accepted = result as ApplyMoveResult.Accepted
        assertEquals(
            listOf(move("m1", 1, playerOne), move("m2", 2, playerOne)),
            accepted.applied,
        )
        assertEquals(3, accepted.state.expectedSequence)
        assertTrue(accepted.state.bufferedMoves.isEmpty())
    }

    @Test
    fun duplicatesStillRejectedInUnorderedMode() {
        val first = applyUnordered(OnlineMatchSyncState(), move("m0", 0, playerOne))
        val state = (first as ApplyMoveResult.Accepted).state
        val second = applyUnordered(state, move("m0", 0, playerOne))
        assertTrue(second is ApplyMoveResult.Rejected)
        assertEquals(MoveRejectReason.DUPLICATE, (second as ApplyMoveResult.Rejected).reason)
        assertEquals(state, second.state)
    }

    @Test
    fun duplicateBufferedSequenceStillRejectedInUnorderedMode() {
        val state = (applyUnordered(OnlineMatchSyncState(), move("m1", 1, playerTwo))
            as ApplyMoveResult.Buffered).state
        val conflict = applyUnordered(state, move("m1b", 1, playerTwo))
        assertTrue(conflict is ApplyMoveResult.Rejected)
        assertEquals(MoveRejectReason.DUPLICATE, (conflict as ApplyMoveResult.Rejected).reason)
    }

    @Test
    fun staleStillRejectedInUnorderedMode() {
        val state = (applyUnordered(OnlineMatchSyncState(), move("m0", 0, playerOne))
            as ApplyMoveResult.Accepted).state
        val stale = applyUnordered(state, move("other", 0, playerTwo))
        assertTrue(stale is ApplyMoveResult.Rejected)
        assertEquals(MoveRejectReason.STALE, (stale as ApplyMoveResult.Rejected).reason)
        assertEquals(state, stale.state)
    }

    @Test
    fun mixedPlayersAndExtraTurnsApplyInOrder() {
        // Dots and Boxes style: player one claims a box (extra turn),
        // player two moves, player two claims a box (extra turn).
        var state = OnlineMatchSyncState()
        val players = listOf(playerOne, playerOne, playerTwo, playerTwo, playerOne)
        for (i in players.indices) {
            val result = applyUnordered(state, move("m$i", i, players[i]))
            assertTrue(result is ApplyMoveResult.Accepted)
            state = (result as ApplyMoveResult.Accepted).state
        }
        assertEquals(5, state.expectedSequence)
        assertEquals(playerOne, state.lastMoveByPlayerId)
        assertEquals(5, OnlineMatchSync.nextSequence(state))
    }

    @Test
    fun ownMoveEchoStillDuplicateInUnorderedMode() {
        val state = (applyUnordered(OnlineMatchSyncState(), move("mine", 0, playerOne))
            as ApplyMoveResult.Accepted).state
        val echo = applyUnordered(state, move("mine", 0, playerOne))
        assertTrue(echo is ApplyMoveResult.Rejected)
        assertEquals(MoveRejectReason.DUPLICATE, (echo as ApplyMoveResult.Rejected).reason)
    }
}
