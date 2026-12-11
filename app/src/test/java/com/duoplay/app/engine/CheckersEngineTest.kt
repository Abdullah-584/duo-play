package com.duoplay.app.engine

import com.duoplay.app.domain.engine.CheckerPiece
import com.duoplay.app.domain.engine.CheckersEngine
import com.duoplay.app.domain.engine.CheckersMove
import com.duoplay.app.domain.engine.CheckersState
import com.duoplay.app.domain.model.BotDifficulty
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class CheckersEngineTest {

    private val engine = CheckersEngine()

    /** Board from explicit placements, ignoring turn order. */
    private fun boardState(
        vararg placements: Triple<Int, Int, CheckerPiece>,
        currentPlayer: PlayerId = PlayerId.ONE,
    ): CheckersState {
        val board = List(8) { MutableList<CheckerPiece?>(8) { null } }
        for ((row, col, piece) in placements) board[row][col] = piece
        return CheckersState(board = board.map { it.toList() }, currentPlayer = currentPlayer)
    }

    @Test
    fun initialBoardHasTwelvePiecesEach() {
        val state = engine.newGame()
        val ones = state.board.sumOf { row -> row.count { it?.owner == PlayerId.ONE } }
        val twos = state.board.sumOf { row -> row.count { it?.owner == PlayerId.TWO } }
        assertEquals(12, ones)
        assertEquals(12, twos)
        assertTrue(state.board[0][1] == CheckerPiece.TWO)
        assertTrue(state.board[5][0] == CheckerPiece.ONE)
    }

    @Test
    fun initialValidMovesAreSeven() {
        assertEquals(7, engine.validMoves(engine.newGame(), PlayerId.ONE).size)
        assertEquals(7, engine.validMoves(engine.newGame(), PlayerId.TWO).size)
    }

    @Test
    fun simpleStepMovesPieceAndPassesTurn() {
        val state = engine.newGame()
        val after = engine.applyMove(state, CheckersMove(5, 0, 4, 1))
        assertNull(after.board[5][0])
        assertEquals(CheckerPiece.ONE, after.board[4][1])
        assertEquals(PlayerId.TWO, after.currentPlayer)
    }

    @Test
    fun captureRemovesJumpedPiece() {
        val state = boardState(
            Triple(5, 2, CheckerPiece.ONE),
            Triple(4, 3, CheckerPiece.TWO),
            Triple(0, 1, CheckerPiece.TWO),
        )
        val after = engine.applyMove(state, CheckersMove(5, 2, 3, 4))
        assertNull(after.board[5][2])
        assertNull(after.board[4][3])
        assertEquals(CheckerPiece.ONE, after.board[3][4])
        assertEquals(PlayerId.TWO, after.currentPlayer)
    }

    @Test
    fun capturesAreForced() {
        val state = boardState(
            Triple(5, 2, CheckerPiece.ONE),
            Triple(4, 3, CheckerPiece.TWO),
            Triple(5, 0, CheckerPiece.ONE),
            Triple(0, 1, CheckerPiece.TWO),
        )
        val moves = engine.validMoves(state, PlayerId.ONE)
        assertEquals(listOf(CheckersMove(5, 2, 3, 4)), moves)
    }

    @Test
    fun multiJumpKeepsTurnUntilChainEnds() {
        val state = boardState(
            Triple(5, 2, CheckerPiece.ONE),
            Triple(4, 3, CheckerPiece.TWO),
            Triple(2, 5, CheckerPiece.TWO),
            Triple(0, 1, CheckerPiece.TWO),
        )
        val afterFirst = engine.applyMove(state, CheckersMove(5, 2, 3, 4))
        assertEquals(PlayerId.ONE, afterFirst.currentPlayer)
        assertEquals(3 to 4, afterFirst.mustContinueFrom)
        assertEquals(listOf(CheckersMove(3, 4, 1, 6)), engine.validMoves(afterFirst, PlayerId.ONE))
        val afterSecond = engine.applyMove(afterFirst, CheckersMove(3, 4, 1, 6))
        assertEquals(PlayerId.TWO, afterSecond.currentPlayer)
        assertNull(afterSecond.mustContinueFrom)
        assertNull(afterSecond.board[2][5])
        assertEquals(CheckerPiece.ONE, afterSecond.board[1][6])
    }

    @Test
    fun manIsCrownedKingOnFarRow() {
        val state = boardState(
            Triple(1, 0, CheckerPiece.ONE),
            Triple(6, 1, CheckerPiece.TWO),
        )
        val after = engine.applyMove(state, CheckersMove(1, 0, 0, 1))
        assertEquals(CheckerPiece.ONE_KING, after.board[0][1])
    }

    @Test
    fun kingMovesBackwards() {
        val state = boardState(
            Triple(0, 1, CheckerPiece.ONE_KING),
            Triple(6, 1, CheckerPiece.TWO),
        )
        val moves = engine.validMoves(state, PlayerId.ONE)
        assertTrue(moves.contains(CheckersMove(0, 1, 1, 0)))
        assertTrue(moves.contains(CheckersMove(0, 1, 1, 2)))
    }

    @Test
    fun manCannotMoveBackwards() {
        val state = boardState(
            Triple(5, 2, CheckerPiece.ONE),
            Triple(0, 1, CheckerPiece.TWO),
        )
        val moves = engine.validMoves(state, PlayerId.ONE)
        assertFalse(moves.any { it.toRow == 6 })
    }

    @Test
    fun winnerWhenOpponentHasNoPieces() {
        val state = boardState(Triple(5, 2, CheckerPiece.ONE))
        assertEquals(PlayerId.ONE, engine.winner(state))
    }

    @Test
    fun winnerWhenOpponentHasNoMoves() {
        // A lone TWO man on the last row cannot move forward and is not a king.
        val state = boardState(
            Triple(5, 0, CheckerPiece.ONE),
            Triple(7, 0, CheckerPiece.TWO),
        )
        assertEquals(PlayerId.ONE, engine.winner(state))
    }

    @Test
    fun noWinnerAtStart() {
        assertNull(engine.winner(engine.newGame()))
        assertFalse(engine.isDraw(engine.newGame()))
    }

    @Test
    fun illegalMoveRejected() {
        val state = engine.newGame()
        assertEquals(state, engine.applyMove(state, CheckersMove(5, 0, 3, 2)))
        assertEquals(state, engine.applyMove(state, CheckersMove(6, 1, 5, 0)))
        assertEquals(state, engine.applyMove(state, CheckersMove(0, 1, 1, 0)))
    }

    @Test
    fun botMoveIsLegal() {
        for (difficulty in BotDifficulty.entries) {
            val state = engine.newGame()
            val move = engine.botMove(state, difficulty, Random(2))
            assertTrue(engine.validMoves(state, PlayerId.ONE).contains(move))
        }
    }

    @Test
    fun botTakesAvailableCapture() {
        val state = boardState(
            Triple(5, 2, CheckerPiece.ONE),
            Triple(4, 3, CheckerPiece.TWO),
            Triple(0, 1, CheckerPiece.TWO),
        )
        val move = engine.botMove(state, BotDifficulty.EASY, Random(2))
        assertEquals(CheckersMove(5, 2, 3, 4), move)
    }

    @Test
    fun newGameResetsState() {
        val played = engine.applyMove(engine.newGame(), CheckersMove(5, 0, 4, 1))
        assertEquals(PlayerId.TWO, played.currentPlayer)
        val fresh = engine.newGame()
        assertEquals(PlayerId.ONE, fresh.currentPlayer)
        assertNull(fresh.mustContinueFrom)
        val ones = fresh.board.sumOf { row -> row.count { it?.owner == PlayerId.ONE } }
        assertEquals(12, ones)
        assertEquals(7, engine.validMoves(fresh, PlayerId.ONE).size)
    }
}
