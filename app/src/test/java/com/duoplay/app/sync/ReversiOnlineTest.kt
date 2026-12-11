package com.duoplay.app.sync

import com.duoplay.app.domain.engine.ReversiEngine
import com.duoplay.app.domain.engine.ReversiMove
import com.duoplay.app.domain.engine.ReversiState
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReversiOnlineTest {

    private val engine = ReversiEngine()

    @Test
    fun moveToJsonFormat() {
        assertEquals("""{"row":2,"col":3}""", engine.moveToJson(ReversiMove(2, 3)))
        assertEquals("""{"row":0,"col":0}""", engine.moveToJson(ReversiMove(0, 0)))
    }

    @Test
    fun moveFromJsonRoundTripForEveryCell() {
        for (row in 0..7) {
            for (col in 0..7) {
                val move = ReversiMove(row, col)
                assertEquals(move, engine.moveFromJson(engine.moveToJson(move)))
            }
        }
    }

    @Test
    fun moveFromJsonRejectsMalformedPayloads() {
        assertNull(engine.moveFromJson("not json"))
        assertNull(engine.moveFromJson(""))
        assertNull(engine.moveFromJson("{}"))
        assertNull(engine.moveFromJson("""{"row":2}"""))
        assertNull(engine.moveFromJson("""{"row":"2","col":3}"""))
        assertNull(engine.moveFromJson("""{"row":8,"col":3}"""))
        assertNull(engine.moveFromJson("""{"row":2,"col":-1}"""))
        assertNull(engine.moveFromJson("""{"row":2.5,"col":3}"""))
        assertNull(engine.moveFromJson(engine.passToJson()))
    }

    @Test
    fun passPayloadRoundTrip() {
        assertEquals("""{"type":"pass"}""", engine.passToJson())
        assertTrue(engine.isPassJson(engine.passToJson()))
        assertFalse(engine.isPassJson(engine.moveToJson(ReversiMove(2, 3))))
        assertFalse(engine.isPassJson("not json"))
        assertFalse(engine.isPassJson("""{"type":"move"}"""))
    }

    @Test
    fun passIsIllegalWhenALegalMoveExists() {
        val state = engine.newGame()
        assertTrue(engine.validMoves(state).isNotEmpty())
        assertEquals(state, engine.pass(state))
    }

    @Test
    fun passFlipsTheTurnWhenTheCurrentPlayerHasNoMove() {
        // A board with no opponent discs anywhere and one empty cell:
        // nobody can flip, and the board is not full so the game is
        // not already over.
        val board = List(8) { row ->
            List<PlayerId?>(8) { col ->
                if (row == 0 && col == 0) null else PlayerId.ONE
            }
        }
        val state = ReversiState(board = board, currentPlayer = PlayerId.ONE)
        assertTrue(engine.validMoves(state).isEmpty())
        val passed = engine.pass(state)
        assertEquals(PlayerId.TWO, passed.currentPlayer)
        // TWO has no move either, so this one pass ends the game.
        assertEquals(2, passed.consecutivePasses)
        assertTrue(passed.isGameOver())
        // A further pass after the game is over changes nothing.
        assertEquals(passed, engine.pass(passed))
    }

    @Test
    fun aMoveThatLeavesTheOpponentWithNoMoveKeepsTheTurn() {
        // All discs are ONE except two TWO discs and two empty cells:
        // (0,0) empty with TWO at (0,1) and ONE at (0,2), and (5,5)
        // empty with TWO at (6,6) and ONE at (7,7). ONE plays (0,0),
        // flipping the only other TWO disc's neighbour line, and TWO is
        // left with no legal move while ONE can still play (5,5).
        val board = List(8) { row ->
            List<PlayerId?>(8) { col ->
                when {
                    row == 0 && col == 0 -> null
                    row == 0 && col == 1 -> PlayerId.TWO
                    row == 5 && col == 5 -> null
                    row == 6 && col == 6 -> PlayerId.TWO
                    else -> PlayerId.ONE
                }
            }
        }
        var state = ReversiState(board = board, currentPlayer = PlayerId.ONE)
        assertTrue(engine.validMoves(state).contains(ReversiMove(0, 0)))
        state = engine.applyMove(state, ReversiMove(0, 0))
        assertEquals(PlayerId.ONE, state.currentPlayer)
        assertEquals(1, state.consecutivePasses)
        assertTrue(engine.validMoves(state).contains(ReversiMove(5, 5)))
        assertFalse(state.isGameOver())
    }

    /** Six deterministic plies from the opening, plus a trailing pass move. */
    private fun openingJsonMoves(): List<String> {
        val jsonMoves = mutableListOf<String>()
        var probe = engine.newGame()
        repeat(6) {
            val move = engine.validMoves(probe).first()
            jsonMoves.add(engine.moveToJson(move))
            probe = engine.applyMove(probe, move)
        }
        jsonMoves.add(engine.passToJson())
        return jsonMoves
    }

    private fun fold(jsonMoves: List<String>): ReversiState {
        var next = engine.newGame()
        for (json in jsonMoves) {
            if (engine.isPassJson(json)) {
                next = engine.pass(next)
                continue
            }
            next = engine.applyMove(next, engine.moveFromJson(json)!!)
        }
        return next
    }

    @Test
    fun foldingPartnerMovesInOrderReachesTheSameStateOnBothSides() {
        val jsonMoves = openingJsonMoves()
        val sideA = fold(jsonMoves)
        val sideB = fold(jsonMoves)
        assertEquals(sideA, sideB)
        // Six discs placed plus the four starting discs, and the
        // trailing pass is a no-op here (the player to move has legal
        // moves), so it can never corrupt or diverge the board.
        assertEquals(10, sideA.discCount(PlayerId.ONE) + sideA.discCount(PlayerId.TWO))
    }

    @Test
    fun replayFromFreshReproducesTheIncrementalBoard() {
        val jsonMoves = openingJsonMoves()
        // Incremental play onto the live board.
        var incremental = engine.newGame()
        for (json in jsonMoves) {
            if (engine.isPassJson(json)) {
                incremental = engine.pass(incremental)
                continue
            }
            incremental = engine.applyMove(incremental, engine.moveFromJson(json)!!)
        }
        // Replay of the whole ordered list from a fresh game.
        val replayed = fold(jsonMoves)
        assertEquals(incremental, replayed)
        // Replaying the same list a second time from fresh gives the
        // identical board again.
        assertEquals(incremental, fold(jsonMoves))
    }
}
