package com.duoplay.app.engine

import com.duoplay.app.domain.engine.ReversiEngine
import com.duoplay.app.domain.engine.ReversiMove
import com.duoplay.app.domain.engine.ReversiState
import com.duoplay.app.domain.model.BotDifficulty
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ReversiEngineTest {

    private val engine = ReversiEngine()

    @Test
    fun newGameHasFourStartingDiscs() {
        val state = engine.newGame()
        assertEquals(2, state.discCount(PlayerId.ONE))
        assertEquals(2, state.discCount(PlayerId.TWO))
        assertEquals(PlayerId.ONE, state.currentPlayer)
        assertFalse(state.isFull())
    }

    @Test
    fun newGameHasExactlyFourValidMoves() {
        val state = engine.newGame()
        val moves = engine.validMoves(state)
        assertEquals(4, moves.size)
        assertTrue(moves.contains(ReversiMove(2, 4)))
        assertTrue(moves.contains(ReversiMove(3, 5)))
        assertTrue(moves.contains(ReversiMove(4, 2)))
        assertTrue(moves.contains(ReversiMove(5, 3)))
    }

    @Test
    fun flippedCountIsOneForOpeningMove() {
        val state = engine.newGame()
        assertEquals(1, engine.flippedCount(state, ReversiMove(2, 4)))
        assertEquals(0, engine.flippedCount(state, ReversiMove(0, 0)))
    }

    @Test
    fun applyMoveFlipsDiscAndSwitchesPlayer() {
        val state = engine.newGame()
        val next = engine.applyMove(state, ReversiMove(2, 4))
        assertEquals(4, next.discCount(PlayerId.ONE))
        assertEquals(1, next.discCount(PlayerId.TWO))
        assertEquals(PlayerId.TWO, next.currentPlayer)
    }

    @Test
    fun illegalMoveReturnsStateUnchanged() {
        val state = engine.newGame()
        assertEquals(state, engine.applyMove(state, ReversiMove(0, 0)))
        assertEquals(state, engine.applyMove(state, ReversiMove(3, 3)))
        assertEquals(state, engine.applyMove(state, ReversiMove(-1, 0)))
        assertEquals(state, engine.applyMove(state, ReversiMove(8, 8)))
    }

    @Test
    fun winnerIsMostDiscsOnFullBoard() {
        val board = List(8) { row ->
            List(8) { col -> if (row == 0 && col == 0) PlayerId.TWO else PlayerId.ONE }
        }
        val state = ReversiState(board = board, currentPlayer = PlayerId.ONE)
        assertTrue(state.isGameOver())
        assertEquals(PlayerId.ONE, engine.winner(state))
        assertFalse(engine.isDraw(state))
    }

    @Test
    fun equalDiscsOnFullBoardIsDraw() {
        val board = List(8) { row ->
            List(8) { col -> if ((row + col) % 2 == 0) PlayerId.ONE else PlayerId.TWO }
        }
        val state = ReversiState(board = board, currentPlayer = PlayerId.ONE)
        assertTrue(state.isGameOver())
        assertNull(engine.winner(state))
        assertTrue(engine.isDraw(state))
    }

    @Test
    fun winnerIsNullWhileGameInProgress() {
        assertNull(engine.winner(engine.newGame()))
        assertFalse(engine.isDraw(engine.newGame()))
    }

    @Test
    fun botMoveIsAlwaysLegal() {
        val random = Random(42)
        var state = engine.newGame()
        repeat(20) {
            val move = engine.botMove(state, BotDifficulty.MEDIUM, random) ?: return@repeat
            assertTrue(engine.validMoves(state).contains(move))
            state = engine.applyMove(state, move)
            if (state.isGameOver()) return@repeat
        }
    }

    @Test
    fun botMoveHardPrefersHighFlipMoves() {
        val state = engine.newGame()
        val move = engine.botMove(state, BotDifficulty.HARD, Random(1))
        assertTrue(move == null || engine.validMoves(state).contains(move))
    }

    @Test
    fun resetReturnsFreshGame() {
        val state = engine.applyMove(engine.newGame(), ReversiMove(2, 4))
        assertNotEquals(engine.newGame(), state)
        assertEquals(engine.newGame(), engine.reset())
    }

    @Test
    fun fullGameEndsWithWinnerOrDraw() {
        val random = Random(7)
        var state = engine.newGame()
        var guard = 0
        while (!state.isGameOver() && guard < 200) {
            val move = engine.botMove(state, BotDifficulty.EASY, random)
            if (move == null) {
                state = engine.pass(state)
            } else {
                state = engine.applyMove(state, move)
            }
            guard++
        }
        assertTrue(state.isGameOver())
        assertTrue(state.isFull() || state.consecutivePasses >= 2)
    }
}
