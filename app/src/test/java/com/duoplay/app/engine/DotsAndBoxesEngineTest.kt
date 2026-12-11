package com.duoplay.app.engine

import com.duoplay.app.domain.engine.DotsAndBoxesEngine
import com.duoplay.app.domain.engine.DotsAndBoxesState
import com.duoplay.app.domain.engine.DotsMove
import com.duoplay.app.domain.model.BotDifficulty
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class DotsAndBoxesEngineTest {

    private val engine = DotsAndBoxesEngine()

    private fun stateWithLines(vararg moves: DotsMove): DotsAndBoxesState {
        var state = engine.newGame()
        for (move in moves) state = engine.applyMove(state, move)
        return state
    }

    @Test
    fun freshBoardHasFortyValidMoves() {
        assertEquals(40, engine.validMoves(engine.newGame()).size)
    }

    @Test
    fun drawingLineReducesValidMoves() {
        val state = engine.applyMove(engine.newGame(), DotsMove(true, 0, 0))
        assertEquals(39, engine.validMoves(state).size)
        assertTrue(state.hLines[0][0])
    }

    @Test
    fun turnPassesWhenNoBoxClaimed() {
        val state = engine.applyMove(engine.newGame(), DotsMove(true, 0, 0))
        assertEquals(PlayerId.TWO, state.currentPlayer)
        assertEquals(0, state.scoreOne)
        assertEquals(0, state.scoreTwo)
    }

    @Test
    fun claimingBoxScoresAndGrantsExtraTurn() {
        val state = stateWithLines(
            DotsMove(true, 0, 0),
            DotsMove(false, 0, 0),
            DotsMove(false, 0, 1),
        )
        // TWO's turn: drawing the bottom side completes box (0, 0).
        assertEquals(PlayerId.TWO, state.currentPlayer)
        val after = engine.applyMove(state, DotsMove(true, 1, 0))
        assertEquals(PlayerId.TWO, after.boxes[0][0])
        assertEquals(1, after.scoreTwo)
        assertEquals(PlayerId.TWO, after.currentPlayer)
    }

    @Test
    fun oneLineCanClaimTwoBoxes() {
        val state = stateWithLines(
            DotsMove(true, 0, 0),
            DotsMove(false, 0, 0),
            DotsMove(true, 1, 0),
            DotsMove(true, 0, 1),
            DotsMove(false, 0, 2),
            DotsMove(true, 1, 1),
        )
        // The shared vertical line between boxes (0,0) and (0,1) completes both.
        val after = engine.applyMove(state, DotsMove(false, 0, 1))
        assertEquals(PlayerId.ONE, after.boxes[0][0])
        assertEquals(PlayerId.ONE, after.boxes[0][1])
        assertEquals(2, after.scoreOne)
        assertEquals(PlayerId.ONE, after.currentPlayer)
    }

    @Test
    fun alreadyDrawnLineRejected() {
        val state = stateWithLines(DotsMove(true, 0, 0))
        assertEquals(state, engine.applyMove(state, DotsMove(true, 0, 0)))
    }

    @Test
    fun outOfBoundsLineRejected() {
        val state = engine.newGame()
        assertEquals(state, engine.applyMove(state, DotsMove(true, 5, 0)))
        assertEquals(state, engine.applyMove(state, DotsMove(true, 0, 4)))
        assertEquals(state, engine.applyMove(state, DotsMove(false, 4, 0)))
        assertEquals(state, engine.applyMove(state, DotsMove(false, 0, 5)))
        assertEquals(state, engine.applyMove(state, DotsMove(true, -1, 0)))
    }

    @Test
    fun winnerIsMostBoxes() {
        val boxes = List(4) { row -> List(4) { col -> if (row < 3) PlayerId.ONE else PlayerId.TWO } }
        val state = DotsAndBoxesState(boxes = boxes, scoreOne = 12, scoreTwo = 4)
        assertEquals(PlayerId.ONE, engine.winner(state))
        assertFalse(engine.isDraw(state))
    }

    @Test
    fun drawOnTiedBoxes() {
        val boxes = List(4) { row -> List(4) { col -> if ((row + col) % 2 == 0) PlayerId.ONE else PlayerId.TWO } }
        val state = DotsAndBoxesState(boxes = boxes, scoreOne = 8, scoreTwo = 8)
        assertNull(engine.winner(state))
        assertTrue(engine.isDraw(state))
    }

    @Test
    fun noWinnerWhileBoxesRemain() {
        assertNull(engine.winner(engine.newGame()))
        assertFalse(engine.isDraw(engine.newGame()))
    }

    @Test
    fun botMoveIsLegal() {
        for (difficulty in BotDifficulty.entries) {
            val state = stateWithLines(DotsMove(true, 0, 0), DotsMove(false, 0, 0))
            val move = engine.botMove(state, difficulty, Random(6))
            assertTrue(engine.validMoves(state).contains(move))
        }
    }

    @Test
    fun botTakesBoxCompletingMove() {
        val state = stateWithLines(
            DotsMove(true, 0, 0),
            DotsMove(false, 0, 0),
            DotsMove(false, 0, 1),
        )
        val move = engine.botMove(state, BotDifficulty.HARD, Random(6))
        assertEquals(DotsMove(true, 1, 0), move)
    }

    @Test
    fun newGameResetsState() {
        val played = stateWithLines(DotsMove(true, 0, 0), DotsMove(false, 0, 0))
        assertTrue(played.hLines[0][0])
        val fresh = engine.newGame()
        assertTrue(fresh.hLines.all { row -> row.all { !it } })
        assertTrue(fresh.vLines.all { row -> row.all { !it } })
        assertTrue(fresh.boxes.all { row -> row.all { it == null } })
        assertEquals(0, fresh.scoreOne)
        assertEquals(0, fresh.scoreTwo)
        assertEquals(PlayerId.ONE, fresh.currentPlayer)
        assertEquals(40, engine.validMoves(fresh).size)
    }
}
