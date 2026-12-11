package com.duoplay.app.sync

import com.duoplay.app.domain.engine.TicTacToeEngine
import com.duoplay.app.domain.engine.TicTacToeMove
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TicTacToeOnlineJsonTest {

    private val engine = TicTacToeEngine()

    @Test
    fun moveToJsonFormat() {
        assertEquals("""{"cell":4}""", engine.moveToJson(TicTacToeMove(4)))
        assertEquals("""{"cell":0}""", engine.moveToJson(TicTacToeMove(0)))
        assertEquals("""{"cell":8}""", engine.moveToJson(TicTacToeMove(8)))
    }

    @Test
    fun moveFromJsonRoundTripForEveryCell() {
        for (cell in 0..8) {
            val move = TicTacToeMove(cell)
            assertEquals(move, engine.moveFromJson(engine.moveToJson(move)))
        }
    }

    @Test
    fun moveFromJsonAcceptsExtraFields() {
        assertEquals(TicTacToeMove(4), engine.moveFromJson("""{"cell":4,"extra":1}"""))
    }

    @Test
    fun moveFromJsonRejectsMalformedPayloads() {
        assertNull(engine.moveFromJson("not json"))
        assertNull(engine.moveFromJson(""))
        assertNull(engine.moveFromJson("{}"))
        assertNull(engine.moveFromJson("""{"cell":"x"}"""))
        assertNull(engine.moveFromJson("""{"cell":9}"""))
        assertNull(engine.moveFromJson("""{"cell":-1}"""))
        assertNull(engine.moveFromJson("""{"cell":4.5}"""))
    }
}
