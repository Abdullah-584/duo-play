package com.duoplay.app.engine

import com.duoplay.app.domain.engine.ReactionEngine
import com.duoplay.app.domain.engine.ReactionPhase
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReactionEngineTest {

    private val engine = ReactionEngine()

    @Test
    fun startRoundIsWaiting() {
        assertEquals(ReactionPhase.WAITING, engine.startRound().phase)
        assertEquals(ReactionPhase.WAITING, engine.reset().phase)
    }

    @Test
    fun onGreenMovesToGo() {
        val state = engine.onGreen(engine.startRound())
        assertEquals(ReactionPhase.GO, state.phase)
    }

    @Test
    fun onGreenFromReadyMovesToGo() {
        val state = engine.onGreen(engine.ready(engine.startRound()))
        assertEquals(ReactionPhase.GO, state.phase)
    }

    @Test
    fun tapOnGreenRecordsReactionTime() {
        val state = engine.tap(engine.onGreen(engine.startRound()), 250L)
        assertEquals(ReactionPhase.DONE, state.phase)
        assertEquals(250L, state.reactionMs)
    }

    @Test
    fun tapBeforeGreenIsTooEarly() {
        val state = engine.tap(engine.startRound(), 100L)
        assertEquals(ReactionPhase.TOO_EARLY, state.phase)
        assertNull(state.reactionMs)
    }

    @Test
    fun tapWhileReadyIsTooEarly() {
        val state = engine.tap(engine.ready(engine.startRound()), 100L)
        assertEquals(ReactionPhase.TOO_EARLY, state.phase)
    }

    @Test
    fun tapAfterDoneIsIgnored() {
        val done = engine.tap(engine.onGreen(engine.startRound()), 250L)
        assertEquals(done, engine.tap(done, 300L))
    }

    @Test
    fun tapAfterTooEarlyIsIgnored() {
        val early = engine.tap(engine.startRound(), 100L)
        assertEquals(early, engine.tap(early, 200L))
    }

    @Test(expected = IllegalArgumentException::class)
    fun negativeReactionTimeIsRejected() {
        engine.tap(engine.onGreen(engine.startRound()), -1L)
    }

    @Test
    fun fastestTapWinsRound() {
        assertEquals(PlayerId.ONE, engine.roundWinner(200L, 300L))
        assertEquals(PlayerId.TWO, engine.roundWinner(400L, 250L))
        assertNull(engine.roundWinner(250L, 250L))
        assertEquals(PlayerId.ONE, engine.roundWinner(200L, null))
        assertEquals(PlayerId.TWO, engine.roundWinner(null, 200L))
        assertNull(engine.roundWinner(null, null))
    }

    @Test
    fun seriesWinnerNeedsFourRoundWins() {
        assertNull(engine.seriesWinner(listOf(PlayerId.ONE, PlayerId.ONE, PlayerId.ONE)))
        assertEquals(PlayerId.ONE, engine.seriesWinner(listOf(PlayerId.ONE, PlayerId.ONE, PlayerId.ONE, PlayerId.ONE)))
        assertEquals(PlayerId.TWO, engine.seriesWinner(listOf(PlayerId.TWO, PlayerId.TWO, PlayerId.TWO, PlayerId.TWO, PlayerId.ONE)))
        assertNull(engine.seriesWinner(listOf(PlayerId.ONE, PlayerId.TWO, PlayerId.ONE, PlayerId.TWO)))
    }

    @Test
    fun seriesWinnerFromScoresNeedsFour() {
        assertNull(engine.seriesWinner(3, 3))
        assertEquals(PlayerId.ONE, engine.seriesWinner(4, 2))
        assertEquals(PlayerId.TWO, engine.seriesWinner(1, 4))
        assertNull(engine.seriesWinner(0, 0))
    }

    @Test
    fun applyRoundResultUpdatesScoresAndResetsPhase() {
        val state = engine.tap(engine.onGreen(engine.startRound()), 200L)
        val next = engine.applyRoundResult(state, PlayerId.ONE)
        assertEquals(ReactionPhase.WAITING, next.phase)
        assertEquals(1, next.scoreOne)
        assertEquals(0, next.scoreTwo)
        assertEquals(1, next.roundsPlayed)
        assertEquals(PlayerId.ONE, engine.seriesWinner(next.copy(scoreOne = 4)))
    }

    @Test
    fun applyRoundResultWithNoWinnerKeepsScores() {
        val next = engine.applyRoundResult(engine.startRound(), null)
        assertEquals(0, next.scoreOne)
        assertEquals(0, next.scoreTwo)
        assertEquals(1, next.roundsPlayed)
    }
}
