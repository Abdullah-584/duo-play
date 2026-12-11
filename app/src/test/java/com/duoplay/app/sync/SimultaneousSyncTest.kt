package com.duoplay.app.sync

import com.duoplay.app.domain.engine.SimultaneousSync
import com.duoplay.app.domain.engine.SimultaneousSyncState
import com.duoplay.app.domain.engine.SubmitIgnoreReason
import com.duoplay.app.domain.engine.SubmitResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SimultaneousSyncTest {

    private val playerOne = "player-one-id"
    private val playerTwo = "player-two-id"

    private fun freshState(): SimultaneousSyncState<String> =
        SimultaneousSyncState(playerOneId = playerOne, playerTwoId = playerTwo)

    @Test
    fun bothSubmitResolvesRound() {
        var state = freshState()
        val first = SimultaneousSync.submit(state, round = 0, playerId = playerOne, value = "ROCK")
        assertTrue(first is SubmitResult.Waiting)
        state = first.state
        assertFalse(SimultaneousSync.isResolved(state, 0))
        assertNull(SimultaneousSync.resolvedPair(state, 0))

        val second = SimultaneousSync.submit(state, round = 0, playerId = playerTwo, value = "SCISSORS")
        assertTrue(second is SubmitResult.Resolved)
        val resolved = second as SubmitResult.Resolved
        assertEquals(0, resolved.round)
        assertEquals("ROCK", resolved.playerOneValue)
        assertEquals("SCISSORS", resolved.playerTwoValue)
        assertEquals("ROCK" to "SCISSORS", SimultaneousSync.resolvedPair(resolved.state, 0))
        assertTrue(SimultaneousSync.isResolved(resolved.state, 0))
        assertTrue(resolved.state.pending.isEmpty())
    }

    @Test
    fun resolvedPairIsInPlayerOrderRegardlessOfArrivalOrder() {
        var state = freshState()
        state = (SimultaneousSync.submit(state, round = 0, playerId = playerTwo, value = "PAPER")
            as SubmitResult.Waiting).state
        val result = SimultaneousSync.submit(state, round = 0, playerId = playerOne, value = "ROCK")
        val resolved = result as SubmitResult.Resolved
        assertEquals("ROCK", resolved.playerOneValue)
        assertEquals("PAPER", resolved.playerTwoValue)
    }

    @Test
    fun duplicateSubmitIgnored() {
        var state = freshState()
        state = (SimultaneousSync.submit(state, round = 0, playerId = playerOne, value = "ROCK")
            as SubmitResult.Waiting).state
        val duplicate = SimultaneousSync.submit(state, round = 0, playerId = playerOne, value = "PAPER")
        assertTrue(duplicate is SubmitResult.Ignored)
        assertEquals(SubmitIgnoreReason.DUPLICATE, (duplicate as SubmitResult.Ignored).reason)
        assertEquals(state, duplicate.state)
        assertEquals("ROCK", state.pending[0]?.get(playerOne))
    }

    @Test
    fun onePlayerOnlyDoesNotResolve() {
        val result = SimultaneousSync.submit(freshState(), round = 0, playerId = playerOne, value = "ROCK")
        assertTrue(result is SubmitResult.Waiting)
        assertFalse(SimultaneousSync.isResolved(result.state, 0))
        assertEquals(setOf(0), SimultaneousSync.pendingRounds(result.state))
    }

    @Test
    fun outOfOrderRoundsResolveIndependently() {
        var state = freshState()
        // Round 1 completes before round 0 is even started.
        state = (SimultaneousSync.submit(state, round = 1, playerId = playerOne, value = "ROCK")
            as SubmitResult.Waiting).state
        val roundOne = SimultaneousSync.submit(state, round = 1, playerId = playerTwo, value = "PAPER")
        assertTrue(roundOne is SubmitResult.Resolved)
        state = roundOne.state
        assertTrue(SimultaneousSync.isResolved(state, 1))
        assertFalse(SimultaneousSync.isResolved(state, 0))

        state = (SimultaneousSync.submit(state, round = 0, playerId = playerTwo, value = "SCISSORS")
            as SubmitResult.Waiting).state
        val roundZero = SimultaneousSync.submit(state, round = 0, playerId = playerOne, value = "ROCK")
        assertTrue(roundZero is SubmitResult.Resolved)
        assertEquals("ROCK" to "SCISSORS", SimultaneousSync.resolvedPair(roundZero.state, 0))
        assertEquals("ROCK" to "PAPER", SimultaneousSync.resolvedPair(roundZero.state, 1))
        assertTrue(roundZero.state.pending.isEmpty())
    }

    @Test
    fun lateSubmissionAfterResolutionIgnored() {
        var state = freshState()
        state = (SimultaneousSync.submit(state, round = 0, playerId = playerOne, value = "ROCK")
            as SubmitResult.Waiting).state
        state = (SimultaneousSync.submit(state, round = 0, playerId = playerTwo, value = "SCISSORS")
            as SubmitResult.Resolved).state
        val late = SimultaneousSync.submit(state, round = 0, playerId = playerOne, value = "PAPER")
        assertTrue(late is SubmitResult.Ignored)
        assertEquals(SubmitIgnoreReason.ALREADY_RESOLVED, (late as SubmitResult.Ignored).reason)
        assertEquals(state, late.state)
        assertEquals("ROCK" to "SCISSORS", SimultaneousSync.resolvedPair(late.state, 0))
    }

    @Test
    fun unknownPlayerIgnored() {
        val result = SimultaneousSync.submit(freshState(), round = 0, playerId = "stranger", value = "ROCK")
        assertTrue(result is SubmitResult.Ignored)
        assertEquals(SubmitIgnoreReason.UNKNOWN_PLAYER, (result as SubmitResult.Ignored).reason)
        assertTrue(result.state.pending.isEmpty())
        assertTrue(result.state.resolved.isEmpty())
    }

    @Test
    fun reactionTimesResolveAsNumbers() {
        // Reaction Race submits a tap time in milliseconds per round.
        var state = SimultaneousSyncState<Long>(playerOneId = playerOne, playerTwoId = playerTwo)
        state = (SimultaneousSync.submit(state, round = 2, playerId = playerTwo, value = 412L)
            as SubmitResult.Waiting).state
        val result = SimultaneousSync.submit(state, round = 2, playerId = playerOne, value = 389L)
        val resolved = result as SubmitResult.Resolved
        assertEquals(389L, resolved.playerOneValue)
        assertEquals(412L, resolved.playerTwoValue)
    }

    @Test
    fun multipleRoundsPendingAtOnce() {
        var state = freshState()
        state = (SimultaneousSync.submit(state, round = 0, playerId = playerOne, value = "ROCK")
            as SubmitResult.Waiting).state
        state = (SimultaneousSync.submit(state, round = 1, playerId = playerOne, value = "PAPER")
            as SubmitResult.Waiting).state
        assertEquals(setOf(0, 1), SimultaneousSync.pendingRounds(state))
        assertFalse(SimultaneousSync.isResolved(state, 0))
        assertFalse(SimultaneousSync.isResolved(state, 1))
    }
}
