package com.duoplay.app.sync

import com.duoplay.app.domain.engine.OnlineSetup
import com.duoplay.app.domain.engine.ReactionEngine
import com.duoplay.app.domain.engine.ReactionEngine.ReactionOnlineMove
import com.duoplay.app.domain.engine.SimultaneousSync
import com.duoplay.app.domain.engine.SimultaneousSyncState
import com.duoplay.app.domain.engine.SubmitResult
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReactionOnlineTest {

    private val engine = ReactionEngine()
    private val seed = OnlineSetup.seedForMatch("match-reaction-1")

    @Test
    fun goJsonRoundTrip() {
        val move = ReactionOnlineMove.Go(0, 2300L)
        assertEquals("""{"type":"go","round":0,"delayMs":2300}""", engine.moveToJson(move))
        assertEquals(move, engine.moveFromJson(engine.moveToJson(move)))
    }

    @Test
    fun tapJsonRoundTrip() {
        val move = ReactionOnlineMove.Tap(2, 243L, PlayerId.TWO)
        assertEquals("""{"type":"tap","round":2,"ms":243,"player":2}""", engine.moveToJson(move))
        assertEquals(move, engine.moveFromJson(engine.moveToJson(move)))
        val early = ReactionOnlineMove.Tap(0, -1L, PlayerId.ONE)
        assertEquals(early, engine.moveFromJson(engine.moveToJson(early)))
    }

    @Test
    fun moveFromJsonRejectsMalformedPayloads() {
        assertNull(engine.moveFromJson("not json"))
        assertNull(engine.moveFromJson(""))
        assertNull(engine.moveFromJson("{}"))
        // The match setup envelope is not a round payload.
        assertNull(engine.moveFromJson("""{"type":"setup","seed":123}"""))
        assertNull(engine.moveFromJson("""{"type":"go","round":7,"delayMs":2000}"""))
        assertNull(engine.moveFromJson("""{"type":"go","round":0,"delayMs":100}"""))
        assertNull(engine.moveFromJson("""{"type":"go","round":0,"delayMs":20000}"""))
        assertNull(engine.moveFromJson("""{"type":"tap","round":0,"ms":-2,"player":1}"""))
        assertNull(engine.moveFromJson("""{"type":"tap","round":0,"ms":30001,"player":1}"""))
        assertNull(engine.moveFromJson("""{"type":"tap","round":0,"ms":100,"player":0}"""))
        assertNull(engine.moveFromJson("""{"type":"tap","round":0,"ms":100,"player":3}"""))
        assertNull(engine.moveFromJson("""{"type":"tap","round":0,"ms":100}"""))
        assertNull(engine.moveFromJson("""{"type":"unknown","round":0}"""))
    }

    @Test
    fun delayForRoundIsDeterministicAndInRange() {
        val delay = engine.delayForRound(seed, 0)
        assertEquals(delay, engine.delayForRound(seed, 0))
        assertTrue(delay in 1500L..3999L)
        assertTrue(engine.delayForRound(seed, 3) in 1500L..3999L)
    }

    @Test
    fun tapMsToReactionMapsTooEarlyToNull() {
        assertNull(engine.tapMsToReaction(-1L))
        assertEquals(243L, engine.tapMsToReaction(243L))
    }

    @Test
    fun simultaneousSyncResolvesOnlyWithBothTaps() {
        var state = SimultaneousSyncState<Long>(playerOneId = "ONE", playerTwoId = "TWO")
        val first = SimultaneousSync.submit(state, round = 0, playerId = "ONE", value = 243L)
        assertTrue(first is SubmitResult.Waiting)
        state = first.state
        assertTrue(SimultaneousSync.resolvedPair(state, 0) == null)
        val duplicate = SimultaneousSync.submit(state, round = 0, playerId = "ONE", value = 199L)
        assertTrue(duplicate is SubmitResult.Ignored)
        val resolved = SimultaneousSync.submit(state, round = 0, playerId = "TWO", value = 301L)
        assertTrue(resolved is SubmitResult.Resolved)
        val pair = (resolved as SubmitResult.Resolved)
        assertEquals(243L, pair.playerOneValue)
        assertEquals(301L, pair.playerTwoValue)
        assertEquals(PlayerId.ONE, engine.roundWinner(pair.playerOneValue, pair.playerTwoValue))
    }

    @Test
    fun simultaneousSyncTooEarlyTapAloneDoesNotResolve() {
        var state = SimultaneousSyncState<Long>(playerOneId = "ONE", playerTwoId = "TWO")
        state = (SimultaneousSync.submit(state, round = 1, playerId = "ONE", value = -1L)
            as SubmitResult.Waiting).state
        assertTrue(SimultaneousSync.resolvedPair(state, 1) == null)
        val resolved = SimultaneousSync.submit(state, round = 1, playerId = "TWO", value = 280L)
        assertTrue(resolved is SubmitResult.Resolved)
        val pair = resolved as SubmitResult.Resolved
        assertEquals(
            PlayerId.TWO,
            engine.roundWinner(engine.tapMsToReaction(pair.playerOneValue), engine.tapMsToReaction(pair.playerTwoValue)),
        )
    }

    @Test
    fun twoDevicesFoldingSameMovesReachIdenticalState() {
        val moves = listOf(
            engine.goJson(0, engine.delayForRound(seed, 0)),
            engine.tapJson(0, 243L, PlayerId.ONE),
            engine.tapJson(0, 301L, PlayerId.TWO),
            engine.goJson(1, engine.delayForRound(seed, 1)),
            engine.tapJson(1, -1L, PlayerId.ONE),
            engine.tapJson(1, 280L, PlayerId.TWO),
            engine.goJson(2, engine.delayForRound(seed, 2)),
            engine.tapJson(2, 200L, PlayerId.ONE),
            engine.tapJson(2, 200L, PlayerId.TWO),
        )
        val deviceA = engine.foldOnlineMoves(moves, seed)
        val deviceB = engine.foldOnlineMoves(moves, seed)
        assertEquals(deviceA, deviceB)
        assertEquals(seed, deviceA.seed)
        assertEquals(PlayerId.ONE, deviceA.roundWinners[0])
        assertEquals(PlayerId.TWO, deviceA.roundWinners[1])
        assertNull(deviceA.roundWinners[2])
        assertEquals(1, deviceA.scoreOne)
        assertEquals(1, deviceA.scoreTwo)
        assertEquals(3, deviceA.currentRound)
        assertNull(deviceA.seriesWinner)
        assertTrue(!deviceA.isOver)
    }

    @Test
    fun seriesEndsWhenAPlayerReachesFour() {
        val moves = mutableListOf<String>()
        for (round in 0..3) {
            moves += engine.goJson(round, engine.delayForRound(seed, round))
            moves += engine.tapJson(round, 200L, PlayerId.ONE)
            moves += engine.tapJson(round, 300L, PlayerId.TWO)
        }
        val state = engine.foldOnlineMoves(moves, seed)
        assertEquals(4, state.scoreOne)
        assertEquals(0, state.scoreTwo)
        assertEquals(PlayerId.ONE, state.seriesWinner)
        assertTrue(state.isOver)
        assertNull(state.currentRound)
    }

    @Test
    fun tapBeforeGoIsIgnoredAndUnresolvedRoundWaits() {
        val moves = listOf(
            engine.tapJson(0, 200L, PlayerId.ONE),
        )
        val state = engine.foldOnlineMoves(moves, seed)
        assertTrue(state.roundWinners.isEmpty())
        assertEquals(setOf(PlayerId.ONE), state.tappedPlayers[0])
        assertEquals(0, state.currentRound)
    }

    @Test
    fun replayFromFreshReproducesSameState() {
        // Regression (Group A): replaying the whole ordered move list
        // from a fresh state must reproduce the same state, scores and
        // winner — re-applying moves onto current state is not a no-op.
        val moves = listOf(
            engine.goJson(0, engine.delayForRound(seed, 0)),
            engine.tapJson(0, 243L, PlayerId.ONE),
            engine.tapJson(0, 301L, PlayerId.TWO),
            engine.goJson(1, engine.delayForRound(seed, 1)),
            engine.tapJson(1, -1L, PlayerId.ONE),
            engine.tapJson(1, 280L, PlayerId.TWO),
        )
        val firstReplay = engine.foldOnlineMoves(moves, seed)
        val secondReplay = engine.foldOnlineMoves(moves, seed)
        assertEquals(firstReplay, secondReplay)
        assertEquals(PlayerId.ONE, secondReplay.roundWinners[0])
        assertEquals(PlayerId.TWO, secondReplay.roundWinners[1])
        // Replaying the list with its own moves appended again changes
        // nothing: duplicate taps are ignored by the collector and the
        // second go for a round is ignored.
        val replayedWithDuplicates = engine.foldOnlineMoves(moves + moves, seed)
        assertEquals(firstReplay, replayedWithDuplicates)
        // A prefix fold followed by a full fresh fold agrees with the
        // full fold: no state leaks between replays.
        val prefix = engine.foldOnlineMoves(moves.take(3), seed)
        assertEquals(PlayerId.ONE, prefix.roundWinners[0])
        assertEquals(firstReplay, engine.foldOnlineMoves(moves, seed))
    }
}
