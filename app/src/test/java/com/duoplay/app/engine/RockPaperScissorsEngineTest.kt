package com.duoplay.app.engine

import com.duoplay.app.domain.engine.RockPaperScissorsEngine
import com.duoplay.app.domain.engine.RpsChoice
import com.duoplay.app.domain.engine.RpsMove
import com.duoplay.app.domain.engine.RpsState
import com.duoplay.app.domain.model.BotDifficulty
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class RockPaperScissorsEngineTest {

    private val engine = RockPaperScissorsEngine()

    @Test
    fun rockBeatsScissors() {
        assertEquals(PlayerId.ONE, engine.roundWinner(RpsChoice.ROCK, RpsChoice.SCISSORS))
        assertEquals(PlayerId.TWO, engine.roundWinner(RpsChoice.SCISSORS, RpsChoice.ROCK))
    }

    @Test
    fun paperBeatsRock() {
        assertEquals(PlayerId.ONE, engine.roundWinner(RpsChoice.PAPER, RpsChoice.ROCK))
        assertEquals(PlayerId.TWO, engine.roundWinner(RpsChoice.ROCK, RpsChoice.PAPER))
    }

    @Test
    fun scissorsBeatsPaper() {
        assertEquals(PlayerId.ONE, engine.roundWinner(RpsChoice.SCISSORS, RpsChoice.PAPER))
        assertEquals(PlayerId.TWO, engine.roundWinner(RpsChoice.PAPER, RpsChoice.SCISSORS))
    }

    @Test
    fun sameChoiceIsTie() {
        for (choice in RpsChoice.entries) {
            assertNull(engine.roundWinner(choice, choice))
        }
    }

    @Test
    fun playRoundUpdatesScores() {
        var state = engine.newGame()
        state = engine.playRound(state, RpsChoice.ROCK, RpsChoice.SCISSORS)
        assertEquals(1, state.scoreOne)
        assertEquals(0, state.scoreTwo)
        assertEquals(listOf(PlayerId.ONE), state.rounds)
        state = engine.playRound(state, RpsChoice.ROCK, RpsChoice.ROCK)
        assertEquals(1, state.scoreOne)
        assertEquals(listOf(PlayerId.ONE, null), state.rounds)
    }

    @Test
    fun seriesWinnerAtMajority() {
        val rounds = listOf(PlayerId.ONE, PlayerId.TWO, PlayerId.ONE, PlayerId.ONE)
        assertEquals(PlayerId.ONE, engine.seriesWinner(rounds, bestOf = 5))
        val roundsTwo = listOf(PlayerId.TWO, PlayerId.TWO, PlayerId.TWO)
        assertEquals(PlayerId.TWO, engine.seriesWinner(roundsTwo, bestOf = 5))
    }

    @Test
    fun seriesUndecidedReturnsNull() {
        assertNull(engine.seriesWinner(listOf(PlayerId.ONE, PlayerId.TWO), bestOf = 5))
        assertNull(engine.seriesWinner(emptyList(), bestOf = 5))
    }

    @Test
    fun tiedSeriesAfterAllRoundsReturnsNull() {
        val rounds = listOf(PlayerId.ONE, PlayerId.TWO, null)
        assertNull(engine.seriesWinner(rounds, bestOf = 3))
    }

    @Test
    fun leaderAfterAllRoundsWinsSeries() {
        val rounds = listOf(PlayerId.ONE, PlayerId.TWO, PlayerId.ONE)
        assertEquals(PlayerId.ONE, engine.seriesWinner(rounds, bestOf = 3))
    }

    @Test
    fun playRoundAfterSeriesDecidedChangesNothing() {
        var state = engine.newGame(bestOf = 3)
        state = engine.playRound(state, RpsChoice.ROCK, RpsChoice.SCISSORS)
        state = engine.playRound(state, RpsChoice.ROCK, RpsChoice.SCISSORS)
        assertEquals(PlayerId.ONE, engine.winner(state))
        val frozen = engine.playRound(state, RpsChoice.PAPER, RpsChoice.ROCK)
        assertEquals(state, frozen)
    }

    @Test
    fun isDrawOnTiedBestOf() {
        var state = engine.newGame(bestOf = 3)
        state = engine.playRound(state, RpsChoice.ROCK, RpsChoice.SCISSORS)
        state = engine.playRound(state, RpsChoice.SCISSORS, RpsChoice.ROCK)
        state = engine.playRound(state, RpsChoice.ROCK, RpsChoice.ROCK)
        assertNull(engine.winner(state))
        assertTrue(engine.isDraw(state))
    }

    @Test
    fun botMoveReturnsValidChoice() {
        for (difficulty in BotDifficulty.entries) {
            val move = engine.botMove(RpsState(), difficulty, Random(11))
            assertTrue(move.choice in RpsChoice.entries)
        }
    }

    @Test
    fun hardBotBiasesTowardCounterOfLastChoice() {
        val state = RpsState(lastChoiceOne = RpsChoice.ROCK)
        val random = Random(42)
        var paperCount = 0
        repeat(200) {
            if (engine.botMove(state, BotDifficulty.HARD, random) == RpsMove(RpsChoice.PAPER)) paperCount++
        }
        // 60% of throws counter the previous ROCK; random play would average 33%.
        assertTrue("Expected a PAPER bias, got $paperCount/200", paperCount > 100)
    }

    @Test
    fun newGameRejectsEvenBestOf() {
        try {
            engine.newGame(bestOf = 4)
            org.junit.Assert.fail("Expected IllegalArgumentException for even bestOf")
        } catch (e: IllegalArgumentException) {
            // Expected.
        }
    }

    @Test
    fun newGameResetsState() {
        var state = engine.newGame()
        state = engine.playRound(state, RpsChoice.ROCK, RpsChoice.SCISSORS)
        assertEquals(1, state.scoreOne)
        val fresh = engine.newGame()
        assertEquals(0, fresh.scoreOne)
        assertEquals(0, fresh.scoreTwo)
        assertTrue(fresh.rounds.isEmpty())
        assertNull(fresh.lastChoiceOne)
    }
}
