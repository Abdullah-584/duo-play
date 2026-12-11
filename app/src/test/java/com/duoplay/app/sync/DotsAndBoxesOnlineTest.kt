package com.duoplay.app.sync

import com.duoplay.app.domain.engine.DotsAndBoxesEngine
import com.duoplay.app.domain.engine.DotsMove
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DotsAndBoxesOnlineTest {

    private val engine = DotsAndBoxesEngine()

    @Test
    fun moveToJsonFormat() {
        assertEquals("""{"h":true,"row":0,"col":1}""", engine.moveToJson(DotsMove(true, 0, 1)))
        assertEquals("""{"h":false,"row":3,"col":4}""", engine.moveToJson(DotsMove(false, 3, 4)))
    }

    @Test
    fun moveFromJsonRoundTripForEveryLine() {
        for (row in 0..4) {
            for (col in 0..3) {
                val move = DotsMove(true, row, col)
                assertEquals(move, engine.moveFromJson(engine.moveToJson(move)))
            }
        }
        for (row in 0..3) {
            for (col in 0..4) {
                val move = DotsMove(false, row, col)
                assertEquals(move, engine.moveFromJson(engine.moveToJson(move)))
            }
        }
    }

    @Test
    fun moveFromJsonRejectsMalformedPayloads() {
        assertNull(engine.moveFromJson("not json"))
        assertNull(engine.moveFromJson(""))
        assertNull(engine.moveFromJson("{}"))
        assertNull(engine.moveFromJson("""{"h":true,"row":0}"""))
        assertNull(engine.moveFromJson("""{"h":"yes","row":0,"col":0}"""))
        assertNull(engine.moveFromJson("""{"h":true,"row":"0","col":0}"""))
        assertNull(engine.moveFromJson("""{"h":true,"row":0,"col":0.5}"""))
        assertNull(engine.moveFromJson("""{"h":true,"row":5,"col":0}"""))
        assertNull(engine.moveFromJson("""{"h":true,"row":0,"col":4}"""))
        assertNull(engine.moveFromJson("""{"h":false,"row":4,"col":0}"""))
        assertNull(engine.moveFromJson("""{"h":false,"row":0,"col":5}"""))
        assertNull(engine.moveFromJson("""{"h":true,"row":-1,"col":0}"""))
    }

    @Test
    fun claimingABoxKeepsTheTurn() {
        // Box (0,0): top, left, bottom drawn, then the right side claims it.
        var state = engine.newGame()
        state = engine.applyMove(state, DotsMove(true, 0, 0))
        state = engine.applyMove(state, DotsMove(false, 0, 0))
        state = engine.applyMove(state, DotsMove(true, 1, 0))
        assertEquals(PlayerId.TWO, state.currentPlayer)
        state = engine.applyMove(state, DotsMove(false, 0, 1))
        assertEquals(1, state.scoreTwo)
        assertEquals(PlayerId.TWO, state.currentPlayer)
        assertEquals(PlayerId.TWO, state.boxes[0][0])
    }

    @Test
    fun foldingPartnerMovesInOrderReachesTheSameStateOnBothSides() {
        val jsonMoves = listOf(
            DotsMove(true, 0, 0),
            DotsMove(false, 0, 0),
            DotsMove(true, 1, 0),
            DotsMove(false, 0, 1),
            DotsMove(true, 0, 1),
            DotsMove(false, 1, 1),
        ).map { engine.moveToJson(it) }
        var sideA = engine.newGame()
        var sideB = engine.newGame()
        for (json in jsonMoves) {
            val move = engine.moveFromJson(json)!!
            sideA = engine.applyMove(sideA, move)
            sideB = engine.applyMove(sideB, move)
        }
        assertEquals(sideA, sideB)
        assertEquals(1, sideA.scoreTwo)
        // The extra turn after the claim means TWO moved twice in a row.
        assertEquals(PlayerId.TWO, sideA.currentPlayer)
    }

    @Test
    fun replayFromFreshReproducesTheIncrementalBoard() {
        val jsonMoves = listOf(
            DotsMove(true, 0, 0),
            DotsMove(false, 0, 0),
            DotsMove(true, 1, 0),
            DotsMove(false, 0, 1),
            DotsMove(true, 0, 1),
            DotsMove(false, 1, 1),
            DotsMove(true, 2, 1),
            DotsMove(false, 1, 2),
        ).map { engine.moveToJson(it) }
        // Incremental play, as if moves were applied onto the live board.
        var incremental = engine.newGame()
        for (json in jsonMoves) {
            incremental = engine.applyMove(incremental, engine.moveFromJson(json)!!)
        }
        // Replay of the whole ordered list from a fresh game, as the
        // screen does on each onlineMoves change.
        var replayed = engine.newGame()
        for (json in jsonMoves) {
            replayed = engine.applyMove(replayed, engine.moveFromJson(json)!!)
        }
        assertEquals(incremental, replayed)
        // Replaying the same list a second time from fresh gives the
        // identical board again: the replay never stacks a move twice.
        var replayedAgain = engine.newGame()
        for (json in jsonMoves) {
            replayedAgain = engine.applyMove(replayedAgain, engine.moveFromJson(json)!!)
        }
        assertEquals(incremental, replayedAgain)
    }
}
