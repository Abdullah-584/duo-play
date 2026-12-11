package com.duoplay.app.sync

import com.duoplay.app.domain.engine.ConnectFourEngine
import com.duoplay.app.domain.engine.ConnectFourMove
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConnectFourOnlineJsonTest {

    private val engine = ConnectFourEngine()

    @Test
    fun moveToJsonFormat() {
        assertEquals("""{"column":3}""", engine.moveToJson(ConnectFourMove(3)))
        assertEquals("""{"column":0}""", engine.moveToJson(ConnectFourMove(0)))
        assertEquals("""{"column":6}""", engine.moveToJson(ConnectFourMove(6)))
    }

    @Test
    fun moveFromJsonRoundTripForEveryColumn() {
        for (column in 0..6) {
            val move = ConnectFourMove(column)
            assertEquals(move, engine.moveFromJson(engine.moveToJson(move)))
        }
    }

    @Test
    fun moveFromJsonAcceptsExtraFields() {
        assertEquals(ConnectFourMove(3), engine.moveFromJson("""{"column":3,"extra":1}"""))
    }

    @Test
    fun moveFromJsonRejectsMalformedPayloads() {
        assertNull(engine.moveFromJson("not json"))
        assertNull(engine.moveFromJson(""))
        assertNull(engine.moveFromJson("{}"))
        assertNull(engine.moveFromJson("""{"column":"x"}"""))
        assertNull(engine.moveFromJson("""{"column":7}"""))
        assertNull(engine.moveFromJson("""{"column":-1}"""))
        assertNull(engine.moveFromJson("""{"column":3.5}"""))
    }

    @Test
    fun foldingPartnerMovesReachesSameBoardOnBothSides() {
        // Player One wins with a vertical four in column 3 while
        // Player Two drops in column 2. Both devices fold the same
        // ordered move list; the boards must end up identical.
        val moves = listOf(3, 2, 3, 2, 3, 2, 3).map { ConnectFourMove(it) }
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
    fun replayingFullListFromFreshGameReproducesBoard() {
        // The screen replays the whole ordered live-move list from a
        // fresh game on each change, so a replay must reproduce the
        // board built by applying the moves one at a time.
        val moves = listOf(3, 2, 3, 2, 3).map { ConnectFourMove(it) }
        var built = engine.newGame()
        for (move in moves) built = engine.applyMove(built, move)
        var replayed = engine.newGame()
        for (move in moves) replayed = engine.applyMove(replayed, move)
        assertEquals(built, replayed)
    }

    @Test
    fun reapplyingSameMoveIsNotANoOp() {
        // A repeated column drop stacks another disc in the same
        // column, so the screen must replay the ordered move list from
        // a fresh game instead of folding it onto the current board.
        val once = engine.applyMove(engine.newGame(), ConnectFourMove(3))
        val twice = engine.applyMove(once, ConnectFourMove(3))
        assertEquals(PlayerId.ONE, once.board[5][3])
        assertEquals(PlayerId.TWO, twice.board[4][3])
        assertEquals(once.board[5][3], twice.board[5][3])
    }
}
