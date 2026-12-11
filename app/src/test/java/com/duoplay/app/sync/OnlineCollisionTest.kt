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

/**
 * Simultaneous-collision handling: when both devices pick the same next
 * sequence at the same moment, each applies its own move first and the
 * partner's twin arrives stale. [OnlineMatchSync.isUnseenStaleMove]
 * recognises that twin so the caller can append it to the move list
 * (the GameViewModel does this in flexible mode, with an extra check
 * that the id is not already in the list, so a redelivery cannot
 * append it twice). A genuinely duplicate move is never re-admitted.
 */
class OnlineCollisionTest {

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
        OnlineMatchSync.applyIncoming(state, move, move.playerId, enforceTurn = false)

    private fun stateAfterFirstMove(): OnlineMatchSyncState {
        val first = applyUnordered(OnlineMatchSyncState(), move("m0", 0, playerOne))
        assertTrue(first is ApplyMoveResult.Accepted)
        return (first as ApplyMoveResult.Accepted).state
    }

    @Test
    fun unseenStaleTwinIsRecognised() {
        val state = stateAfterFirstMove()
        assertTrue(OnlineMatchSync.isUnseenStaleMove(state, move("twin", 0, playerTwo)))
    }

    @Test
    fun alreadyAppliedMoveIsNotAnUnseenStaleTwin() {
        val state = stateAfterFirstMove()
        assertFalse(OnlineMatchSync.isUnseenStaleMove(state, move("m0", 0, playerOne)))
    }

    @Test
    fun bufferedMoveIsNotAnUnseenStaleTwin() {
        var state = stateAfterFirstMove()
        val buffered = applyUnordered(state, move("m2", 2, playerTwo))
        assertTrue(buffered is ApplyMoveResult.Buffered)
        state = (buffered as ApplyMoveResult.Buffered).state
        // Same id as the buffered move, with an already-passed sequence.
        assertFalse(OnlineMatchSync.isUnseenStaleMove(state, move("m2", 0, playerTwo)))
    }

    @Test
    fun inOrderMoveIsNotAnUnseenStaleTwin() {
        val state = stateAfterFirstMove()
        assertFalse(OnlineMatchSync.isUnseenStaleMove(state, move("m1", 1, playerTwo)))
    }

    @Test
    fun futureMoveIsNotAnUnseenStaleTwin() {
        val state = stateAfterFirstMove()
        assertFalse(OnlineMatchSync.isUnseenStaleMove(state, move("m9", 9, playerTwo)))
    }

    @Test
    fun twoDeviceCollisionBothSidesEndWithBothMoves() {
        // Device A applies its own move (sequence 0); device B applies
        // its own move (also sequence 0) at the same moment.
        val moveA = move("a0", 0, playerOne)
        val moveB = move("b0", 0, playerTwo)
        val resultA = applyUnordered(OnlineMatchSyncState(), moveA)
        assertTrue(resultA is ApplyMoveResult.Accepted)
        val stateA = (resultA as ApplyMoveResult.Accepted).state
        val resultB = applyUnordered(OnlineMatchSyncState(), moveB)
        assertTrue(resultB is ApplyMoveResult.Accepted)
        val stateB = (resultB as ApplyMoveResult.Accepted).state

        // Each device now receives the partner's twin: it is stale, and
        // it is recognised as an unseen stale twin on both sides.
        val twinOnA = applyUnordered(stateA, moveB)
        assertTrue(twinOnA is ApplyMoveResult.Rejected)
        assertEquals(MoveRejectReason.STALE, (twinOnA as ApplyMoveResult.Rejected).reason)
        assertTrue(OnlineMatchSync.isUnseenStaleMove(stateA, moveB))
        val twinOnB = applyUnordered(stateB, moveA)
        assertTrue(twinOnB is ApplyMoveResult.Rejected)
        assertEquals(MoveRejectReason.STALE, (twinOnB as ApplyMoveResult.Rejected).reason)
        assertTrue(OnlineMatchSync.isUnseenStaleMove(stateB, moveA))

        // Simulating the GameViewModel's flexible-mode handling (append
        // the twin to the move list, sync state untouched), both devices
        // end up holding both moves.
        val listA = listOf(moveA) + moveB
        val listB = listOf(moveB) + moveA
        assertEquals(setOf("a0", "b0"), listA.map { it.id }.toSet())
        assertEquals(setOf("a0", "b0"), listB.map { it.id }.toSet())
    }

    @Test
    fun staleTwinAfterGapFillsIsStillRecognised() {
        // Sequence 0 applied, sequence 2 buffered, then the gap (1)
        // arrives and drains nothing else; a twin for sequence 0 from
        // the other player is still unseen and stale.
        var state = stateAfterFirstMove()
        val buffered = applyUnordered(state, move("m2", 2, playerTwo))
        assertTrue(buffered is ApplyMoveResult.Buffered)
        state = (buffered as ApplyMoveResult.Buffered).state
        val gap = applyUnordered(state, move("m1", 1, playerOne))
        assertTrue(gap is ApplyMoveResult.Accepted)
        state = (gap as ApplyMoveResult.Accepted).state
        assertEquals(3, state.expectedSequence)
        assertTrue(OnlineMatchSync.isUnseenStaleMove(state, move("twin", 0, playerTwo)))
        assertFalse(OnlineMatchSync.isUnseenStaleMove(state, move("m1", 1, playerOne)))
    }
}
