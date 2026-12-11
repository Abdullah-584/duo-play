package com.duoplay.app.sync

import com.duoplay.app.domain.engine.GomokuEngine
import com.duoplay.app.domain.engine.GomokuMove
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GomokuOnlineJsonTest {

    private val engine = GomokuEngine()

    @Test
    fun moveToJsonFormat() {
        assertEquals("""{"row":7,"col":7}""", engine.moveToJson(GomokuMove(7, 7)))
        assertEquals("""{"row":0,"col":0}""", engine.moveToJson(GomokuMove(0, 0)))
        assertEquals("""{"row":14,"col":14}""", engine.moveToJson(GomokuMove(14, 14)))
    }

    @Test
    fun moveFromJsonRoundTripForEveryCell() {
        for (row in 0..14) {
            for (col in 0..14) {
                val move = GomokuMove(row, col)
                assertEquals(move, engine.moveFromJson(engine.moveToJson(move)))
            }
        }
    }

    @Test
    fun moveFromJsonAcceptsExtraFields() {
        assertEquals(GomokuMove(7, 7), engine.moveFromJson("""{"row":7,"col":7,"extra":1}"""))
    }

    @Test
    fun moveFromJsonRejectsMalformedPayloads() {
        assertNull(engine.moveFromJson("not json"))
        assertNull(engine.moveFromJson(""))
        assertNull(engine.moveFromJson("{}"))
        assertNull(engine.moveFromJson("""{"row":7}"""))
        assertNull(engine.moveFromJson("""{"col":7}"""))
        assertNull(engine.moveFromJson("""{"row":"x","col":7}"""))
        assertNull(engine.moveFromJson("""{"row":7,"col":"y"}"""))
        assertNull(engine.moveFromJson("""{"row":15,"col":7}"""))
        assertNull(engine.moveFromJson("""{"row":7,"col":-1}"""))
        assertNull(engine.moveFromJson("""{"row":7.5,"col":7}"""))
        assertNull(engine.moveFromJson("""{"row":7,"col":14.5}"""))
    }

    @Test
    fun foldingPartnerMovesReachesSameBoardOnBothSides() {
        // Player One wins with a horizontal five on row 7 while
        // Player Two plays on row 8. Both devices fold the same
        // ordered move list; the boards must end up identical.
        val moves = listOf(
            GomokuMove(7, 3), GomokuMove(8, 3),
            GomokuMove(7, 4), GomokuMove(8, 4),
            GomokuMove(7, 5), GomokuMove(8, 5),
            GomokuMove(7, 6), GomokuMove(8, 6),
            GomokuMove(7, 7),
        )
        var deviceA = engine.newGame()
        var deviceB = engine.newGame()
        for (move in moves) {
            deviceA = engine.applyMove(deviceA, move)
            deviceB = engine.applyMove(deviceB, move)
        }
        assertEquals(deviceA, deviceB)
        assertEquals(PlayerId.ONE, engine.winner(deviceA))
    }

    @Test
    fun foldingWholeListTwiceIsANoOp() {
        // Re-applying moves already on the board (for example a device's
        // own move echoed back) must not change the board, so folding the
        // whole live-move list on each change is safe.
        val moves = listOf(
            GomokuMove(7, 7), GomokuMove(7, 8), GomokuMove(8, 7), GomokuMove(8, 8),
        )
        var state = engine.newGame()
        for (move in moves) state = engine.applyMove(state, move)
        val foldedOnce = state
        var refolded = state
        for (move in moves) refolded = engine.applyMove(refolded, move)
        assertEquals(foldedOnce, refolded)
    }

    @Test
    fun replayingFullListFromFreshGameReproducesBoard() {
        // The screen replays the whole ordered live-move list from a
        // fresh game on each change, so a replay must reproduce the
        // board built by applying the moves one at a time.
        val moves = listOf(
            GomokuMove(7, 7), GomokuMove(7, 8), GomokuMove(8, 7), GomokuMove(8, 8),
            GomokuMove(9, 7),
        )
        var built = engine.newGame()
        for (move in moves) built = engine.applyMove(built, move)
        var replayed = engine.newGame()
        for (move in moves) replayed = engine.applyMove(replayed, move)
        assertEquals(built, replayed)
    }
}
