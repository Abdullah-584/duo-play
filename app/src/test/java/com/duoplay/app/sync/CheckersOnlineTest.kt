package com.duoplay.app.sync

import com.duoplay.app.domain.engine.CheckerPiece
import com.duoplay.app.domain.engine.CheckersEngine
import com.duoplay.app.domain.engine.CheckersMove
import com.duoplay.app.domain.engine.CheckersState
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class CheckersOnlineTest {

    private val engine = CheckersEngine()

    @Test
    fun moveToJsonFormat() {
        assertEquals("""{"fr":5,"fc":2,"tr":4,"tc":3}""", engine.moveToJson(CheckersMove(5, 2, 4, 3)))
        assertEquals("""{"fr":0,"fc":1,"tr":1,"tc":0}""", engine.moveToJson(CheckersMove(0, 1, 1, 0)))
    }

    @Test
    fun moveFromJsonRoundTripForEverySquarePair() {
        for (fromRow in 0..7) {
            for (fromCol in 0..7) {
                for (toRow in 0..7) {
                    for (toCol in 0..7) {
                        val move = CheckersMove(fromRow, fromCol, toRow, toCol)
                        assertEquals(move, engine.moveFromJson(engine.moveToJson(move)))
                    }
                }
            }
        }
    }

    @Test
    fun moveFromJsonRejectsMalformedPayloads() {
        assertNull(engine.moveFromJson("not json"))
        assertNull(engine.moveFromJson(""))
        assertNull(engine.moveFromJson("{}"))
        assertNull(engine.moveFromJson("""{"fr":5,"fc":2,"tr":4}"""))
        assertNull(engine.moveFromJson("""{"fr":"5","fc":2,"tr":4,"tc":3}"""))
        assertNull(engine.moveFromJson("""{"fr":8,"fc":2,"tr":4,"tc":3}"""))
        assertNull(engine.moveFromJson("""{"fr":5,"fc":-1,"tr":4,"tc":3}"""))
        assertNull(engine.moveFromJson("""{"fr":5,"fc":2,"tr":4,"tc":8}"""))
        assertNull(engine.moveFromJson("""{"fr":5.5,"fc":2,"tr":4,"tc":3}"""))
    }

    /** A board with a two-jump chain for ONE: (5,2) over (4,3) to (3,4), then over (2,5) to (1,6). */
    private fun chainBoard(): CheckersState {
        val board = List(8) { MutableList<CheckerPiece?>(8) { null } }
        board[5][2] = CheckerPiece.ONE
        board[4][3] = CheckerPiece.TWO
        board[2][5] = CheckerPiece.TWO
        board[0][1] = CheckerPiece.TWO
        return CheckersState(board = board.map { it.toList() }, currentPlayer = PlayerId.ONE)
    }

    @Test
    fun multiJumpKeepsTheTurn() {
        var state = chainBoard()
        val firstJump = CheckersMove(5, 2, 3, 4)
        assertTrue(firstJump in engine.validMoves(state, PlayerId.ONE))
        state = engine.applyMove(state, firstJump)
        // The same piece can capture again, so ONE keeps the turn.
        assertEquals(PlayerId.ONE, state.currentPlayer)
        assertEquals(3 to 4, state.mustContinueFrom)
        assertNull(state.board[4][3])
        val secondJump = CheckersMove(3, 4, 1, 6)
        assertEquals(listOf(secondJump), engine.validMoves(state, PlayerId.ONE))
        state = engine.applyMove(state, secondJump)
        assertNull(state.mustContinueFrom)
        assertEquals(PlayerId.TWO, state.currentPlayer)
        assertNull(state.board[2][5])
    }

    @Test
    fun foldingPartnerMovesInOrderReachesTheSameStateOnBothSides() {
        val jsonMoves = listOf(
            CheckersMove(5, 2, 3, 4),
            CheckersMove(3, 4, 1, 6),
        ).map { engine.moveToJson(it) }
        fun fold(): CheckersState {
            var next = chainBoard()
            for (json in jsonMoves) {
                next = engine.applyMove(next, engine.moveFromJson(json)!!)
            }
            return next
        }
        val sideA = fold()
        val sideB = fold()
        assertEquals(sideA, sideB)
        assertEquals(PlayerId.TWO, sideA.currentPlayer)
        assertEquals(CheckerPiece.ONE, sideA.board[1][6])
    }

    @Test
    fun replayFromFreshReproducesTheIncrementalBoard() {
        // Eight deterministic plies from the opening, each landing sent
        // as its own move, as the screen sends a multi-jump chain.
        val jsonMoves = mutableListOf<String>()
        var probe = engine.newGame()
        val random = Random(7)
        repeat(8) {
            val move = engine.botMove(probe, com.duoplay.app.domain.model.BotDifficulty.EASY, random)
            jsonMoves.add(engine.moveToJson(move))
            probe = engine.applyMove(probe, move)
        }
        // Incremental play onto the live board.
        var incremental = engine.newGame()
        for (json in jsonMoves) {
            incremental = engine.applyMove(incremental, engine.moveFromJson(json)!!)
        }
        // Replay of the whole ordered list from a fresh game.
        var replayed = engine.newGame()
        for (json in jsonMoves) {
            replayed = engine.applyMove(replayed, engine.moveFromJson(json)!!)
        }
        assertEquals(incremental, replayed)
        // Replaying the same list a second time from fresh gives the
        // identical board again.
        var replayedAgain = engine.newGame()
        for (json in jsonMoves) {
            replayedAgain = engine.applyMove(replayedAgain, engine.moveFromJson(json)!!)
        }
        assertEquals(incremental, replayedAgain)
    }
}
