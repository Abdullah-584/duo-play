package com.duoplay.app.sync

import com.duoplay.app.domain.engine.ApplyMoveResult
import com.duoplay.app.domain.engine.MoveRejectReason
import com.duoplay.app.domain.engine.OnlineMatchSync
import com.duoplay.app.domain.engine.OnlineMatchSyncState
import com.duoplay.app.domain.model.LiveMove
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineMatchSyncTest {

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

    @Test
    fun firstMoveAcceptedInOrder() {
        val result = OnlineMatchSync.applyIncoming(
            OnlineMatchSyncState(), move("m0", 0, playerOne), playerOne,
        )
        assertTrue(result is ApplyMoveResult.Accepted)
        val accepted = result as ApplyMoveResult.Accepted
        assertEquals(listOf(move("m0", 0, playerOne)), accepted.applied)
        assertEquals(1, accepted.state.expectedSequence)
        assertEquals(playerOne, accepted.state.lastMoveByPlayerId)
        assertTrue(accepted.state.seenMoveIds.contains("m0"))
    }

    @Test
    fun duplicateMoveRejected() {
        val first = OnlineMatchSync.applyIncoming(
            OnlineMatchSyncState(), move("m0", 0, playerOne), playerOne,
        ) as ApplyMoveResult.Accepted
        val second = OnlineMatchSync.applyIncoming(first.state, move("m0", 0, playerOne), playerOne)
        assertTrue(second is ApplyMoveResult.Rejected)
        assertEquals(MoveRejectReason.DUPLICATE, (second as ApplyMoveResult.Rejected).reason)
        assertEquals(first.state, second.state)
    }

    @Test
    fun outOfOrderBufferedThenAppliedInOrder() {
        val buffered = OnlineMatchSync.applyIncoming(
            OnlineMatchSyncState(), move("m1", 1, playerTwo), playerOne,
        )
        assertTrue(buffered is ApplyMoveResult.Buffered)
        val bufferedState = (buffered as ApplyMoveResult.Buffered).state
        assertEquals(0, bufferedState.expectedSequence)
        assertEquals(1, bufferedState.bufferedMoves.size)

        val result = OnlineMatchSync.applyIncoming(
            bufferedState, move("m0", 0, playerOne), playerOne,
        )
        assertTrue(result is ApplyMoveResult.Accepted)
        val accepted = result as ApplyMoveResult.Accepted
        assertEquals(
            listOf(move("m0", 0, playerOne), move("m1", 1, playerTwo)),
            accepted.applied,
        )
        assertEquals(2, accepted.state.expectedSequence)
        assertTrue(accepted.state.bufferedMoves.isEmpty())
    }

    @Test
    fun multipleBufferedMovesDrainInOrder() {
        var state = OnlineMatchSyncState()
        state = (OnlineMatchSync.applyIncoming(state, move("m2", 2, playerOne), playerOne)
            as ApplyMoveResult.Buffered).state
        state = (OnlineMatchSync.applyIncoming(state, move("m1", 1, playerTwo), playerOne)
            as ApplyMoveResult.Buffered).state
        val result = OnlineMatchSync.applyIncoming(state, move("m0", 0, playerOne), playerOne)
        val accepted = result as ApplyMoveResult.Accepted
        assertEquals(
            listOf(move("m0", 0, playerOne), move("m1", 1, playerTwo), move("m2", 2, playerOne)),
            accepted.applied,
        )
        assertEquals(3, accepted.state.expectedSequence)
        assertTrue(accepted.state.bufferedMoves.isEmpty())
    }

    @Test
    fun wrongPlayerRejected() {
        val result = OnlineMatchSync.applyIncoming(
            OnlineMatchSyncState(), move("m0", 0, playerTwo), playerOne,
        )
        assertTrue(result is ApplyMoveResult.Rejected)
        assertEquals(MoveRejectReason.WRONG_PLAYER, (result as ApplyMoveResult.Rejected).reason)
        assertEquals(OnlineMatchSyncState(), result.state)
    }

    @Test
    fun staleSequenceRejected() {
        val state = (OnlineMatchSync.applyIncoming(
            OnlineMatchSyncState(), move("m0", 0, playerOne), playerOne,
        ) as ApplyMoveResult.Accepted).state
        val stale = OnlineMatchSync.applyIncoming(
            state, move("other", 0, playerTwo), playerTwo,
        )
        assertTrue(stale is ApplyMoveResult.Rejected)
        assertEquals(MoveRejectReason.STALE, (stale as ApplyMoveResult.Rejected).reason)
        assertEquals(state, stale.state)
    }

    @Test
    fun duplicateSequenceWhileBufferedRejected() {
        val state = (OnlineMatchSync.applyIncoming(
            OnlineMatchSyncState(), move("m1", 1, playerTwo), playerOne,
        ) as ApplyMoveResult.Buffered).state
        val conflict = OnlineMatchSync.applyIncoming(
            state, move("m1b", 1, playerTwo), playerOne,
        )
        assertTrue(conflict is ApplyMoveResult.Rejected)
        assertEquals(MoveRejectReason.DUPLICATE, (conflict as ApplyMoveResult.Rejected).reason)
    }

    @Test
    fun bufferedWrongPlayerMoveDroppedOnDrain() {
        // Sequence 0 by player one, then sequence 2 by player two arrives
        // early (sequence 2 belongs to player one by alternation).
        var state = (OnlineMatchSync.applyIncoming(
            OnlineMatchSyncState(), move("m0", 0, playerOne), playerOne,
        ) as ApplyMoveResult.Accepted).state
        state = (OnlineMatchSync.applyIncoming(
            state, move("m2", 2, playerTwo), playerTwo,
        ) as ApplyMoveResult.Buffered).state
        // Sequence 1 by player two fills the gap; the drain drops the
        // buffered sequence 2 because it is also by player two.
        val result = OnlineMatchSync.applyIncoming(state, move("m1", 1, playerTwo), playerTwo)
        val accepted = result as ApplyMoveResult.Accepted
        assertEquals(listOf(move("m1", 1, playerTwo)), accepted.applied)
        assertEquals(2, accepted.state.expectedSequence)
        assertTrue(accepted.state.bufferedMoves.isEmpty())
        assertTrue(accepted.state.seenMoveIds.contains("m2"))
        // A redelivery of the dropped move is a duplicate.
        val redelivery = OnlineMatchSync.applyIncoming(
            accepted.state, move("m2", 2, playerTwo), playerTwo,
        )
        assertEquals(MoveRejectReason.DUPLICATE, (redelivery as ApplyMoveResult.Rejected).reason)
        // The correct move for sequence 2 (by player one) still applies.
        val correct = OnlineMatchSync.applyIncoming(
            accepted.state, move("m2-fixed", 2, playerOne), playerOne,
        )
        assertTrue(correct is ApplyMoveResult.Accepted)
        assertEquals(3, (correct as ApplyMoveResult.Accepted).state.expectedSequence)
    }

    @Test
    fun bufferedMoveNeverAppliedTwice() {
        var state = (OnlineMatchSync.applyIncoming(
            OnlineMatchSyncState(), move("m1", 1, playerTwo), playerOne,
        ) as ApplyMoveResult.Buffered).state
        state = (OnlineMatchSync.applyIncoming(
            state, move("m0", 0, playerOne), playerOne,
        ) as ApplyMoveResult.Accepted).state
        val redelivery = OnlineMatchSync.applyIncoming(state, move("m1", 1, playerTwo), playerTwo)
        assertTrue(redelivery is ApplyMoveResult.Rejected)
        assertEquals(MoveRejectReason.DUPLICATE, (redelivery as ApplyMoveResult.Rejected).reason)
        assertEquals(state, redelivery.state)
    }

    @Test
    fun turnAlternation() {
        var state = OnlineMatchSyncState()
        assertTrue(OnlineMatchSync.isMyTurn(state, playerOne, playerOne))
        assertFalse(OnlineMatchSync.isMyTurn(state, playerTwo, playerOne))
        state = (OnlineMatchSync.applyIncoming(state, move("m0", 0, playerOne), playerOne)
            as ApplyMoveResult.Accepted).state
        assertFalse(OnlineMatchSync.isMyTurn(state, playerOne, playerOne))
        assertTrue(OnlineMatchSync.isMyTurn(state, playerTwo, playerOne))
        state = (OnlineMatchSync.applyIncoming(state, move("m1", 1, playerTwo), playerTwo)
            as ApplyMoveResult.Accepted).state
        assertTrue(OnlineMatchSync.isMyTurn(state, playerOne, playerOne))
        assertFalse(OnlineMatchSync.isMyTurn(state, playerTwo, playerOne))
    }

    @Test
    fun nextSequenceTracksExpectedSequence() {
        var state = OnlineMatchSyncState()
        assertEquals(0, OnlineMatchSync.nextSequence(state))
        state = (OnlineMatchSync.applyIncoming(
            state, move("m1", 1, playerTwo), playerOne,
        ) as ApplyMoveResult.Buffered).state
        assertEquals(0, OnlineMatchSync.nextSequence(state))
        state = (OnlineMatchSync.applyIncoming(
            state, move("m0", 0, playerOne), playerOne,
        ) as ApplyMoveResult.Accepted).state
        assertEquals(2, OnlineMatchSync.nextSequence(state))
    }

    @Test
    fun ownMoveEchoIsDuplicate() {
        // Own moves go through applyIncoming too; the copy that comes
        // back through the subscription must be recognised by id.
        val state = (OnlineMatchSync.applyIncoming(
            OnlineMatchSyncState(), move("mine", 0, playerOne), playerOne,
        ) as ApplyMoveResult.Accepted).state
        val echo = OnlineMatchSync.applyIncoming(state, move("mine", 0, playerOne), playerOne)
        assertTrue(echo is ApplyMoveResult.Rejected)
        assertEquals(MoveRejectReason.DUPLICATE, (echo as ApplyMoveResult.Rejected).reason)
    }

    @Test
    fun freshStateDefaults() {
        val state = OnlineMatchSyncState()
        assertEquals(0, state.expectedSequence)
        assertTrue(state.seenMoveIds.isEmpty())
        assertTrue(state.bufferedMoves.isEmpty())
        assertEquals(null, state.lastMoveByPlayerId)
    }

    @Test
    fun staleAfterFullDrainRejected() {
        var state = OnlineMatchSyncState()
        for (i in 0..2) {
            val player = if (i % 2 == 0) playerOne else playerTwo
            state = (OnlineMatchSync.applyIncoming(state, move("m$i", i, player), player)
                as ApplyMoveResult.Accepted).state
        }
        val late = OnlineMatchSync.applyIncoming(state, move("late", 1, playerTwo), playerTwo)
        assertEquals(MoveRejectReason.STALE, (late as ApplyMoveResult.Rejected).reason)
    }
}
