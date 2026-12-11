package com.duoplay.app.util

import com.duoplay.app.core.util.GameBoardSnapshot
import com.duoplay.app.domain.engine.BingoEngine
import com.duoplay.app.domain.engine.CheckersEngine
import com.duoplay.app.domain.engine.CheckersMove
import com.duoplay.app.domain.engine.ConnectFourEngine
import com.duoplay.app.domain.engine.ConnectFourMove
import com.duoplay.app.domain.engine.DotsAndBoxesEngine
import com.duoplay.app.domain.engine.DotsMove
import com.duoplay.app.domain.engine.GomokuEngine
import com.duoplay.app.domain.engine.GomokuMove
import com.duoplay.app.domain.engine.HangmanEngine
import com.duoplay.app.domain.engine.MemoryMatchEngine
import com.duoplay.app.domain.engine.MemoryMove
import com.duoplay.app.domain.engine.ReversiEngine
import com.duoplay.app.domain.engine.ReversiMove
import com.duoplay.app.domain.engine.RockPaperScissorsEngine
import com.duoplay.app.domain.engine.RpsChoice
import com.duoplay.app.domain.engine.TicTacToeEngine
import com.duoplay.app.domain.engine.TicTacToeMove
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Unit tests for the rotation / process-death board snapshots (Phase 4 item 9). */
class GameBoardSnapshotTest {

    @Test
    fun ticTacToe_roundTripMidGame() {
        val engine = TicTacToeEngine()
        var state = engine.newGame()
        state = engine.applyMove(state, TicTacToeMove(0))
        state = engine.applyMove(state, TicTacToeMove(4))
        state = engine.applyMove(state, TicTacToeMove(1))
        val restored = GameBoardSnapshot.decodeTicTacToe(GameBoardSnapshot.encodeTicTacToe(state))
        assertEquals(state, restored)
    }

    @Test
    fun ticTacToe_roundTripEmptyBoard() {
        val state = TicTacToeEngine().newGame()
        assertEquals(state, GameBoardSnapshot.decodeTicTacToe(GameBoardSnapshot.encodeTicTacToe(state)))
    }

    @Test
    fun ticTacToe_malformedReturnsNull() {
        assertNull(GameBoardSnapshot.decodeTicTacToe("ttt:12"))
        assertNull(GameBoardSnapshot.decodeTicTacToe("ttt:.........:3"))
        assertNull(GameBoardSnapshot.decodeTicTacToe("ttt:.........X:1"))
        assertNull(GameBoardSnapshot.decodeTicTacToe("c4:..........................................:1"))
        assertNull(GameBoardSnapshot.decodeTicTacToe(""))
    }

    @Test
    fun connectFour_roundTripMidGame() {
        val engine = ConnectFourEngine()
        var state = engine.newGame()
        state = engine.applyMove(state, ConnectFourMove(3))
        state = engine.applyMove(state, ConnectFourMove(2))
        state = engine.applyMove(state, ConnectFourMove(3))
        assertEquals(state, GameBoardSnapshot.decodeConnectFour(GameBoardSnapshot.encodeConnectFour(state)))
        assertNull(GameBoardSnapshot.decodeConnectFour("c4:....:1"))
    }

    @Test
    fun gomoku_roundTripMidGame() {
        val engine = GomokuEngine()
        var state = engine.newGame()
        state = engine.applyMove(state, GomokuMove(7, 7))
        state = engine.applyMove(state, GomokuMove(7, 8))
        assertEquals(state, GameBoardSnapshot.decodeGomoku(GameBoardSnapshot.encodeGomoku(state)))
    }

    @Test
    fun reversi_roundTripMidGame() {
        val engine = ReversiEngine()
        var state = engine.newGame()
        state = engine.applyMove(state, ReversiMove(2, 4))
        assertEquals(state, GameBoardSnapshot.decodeReversi(GameBoardSnapshot.encodeReversi(state)))
        assertNull(GameBoardSnapshot.decodeReversi("rev:....:1:0"))
    }

    @Test
    fun dotsAndBoxes_roundTripMidGame() {
        val engine = DotsAndBoxesEngine()
        var state = engine.newGame()
        state = engine.applyMove(state, DotsMove(isHorizontal = true, row = 0, col = 0))
        state = engine.applyMove(state, DotsMove(isHorizontal = false, row = 0, col = 0))
        assertEquals(
            state,
            GameBoardSnapshot.decodeDotsAndBoxes(GameBoardSnapshot.encodeDotsAndBoxes(state)),
        )
        assertNull(GameBoardSnapshot.decodeDotsAndBoxes("dab:000:000:................:1:0,0"))
    }

    @Test
    fun checkers_roundTripMidGame() {
        val engine = CheckersEngine()
        var state = engine.newGame()
        val move = engine.validMoves(state).first()
        state = engine.applyMove(state, CheckersMove(move.fromRow, move.fromCol, move.toRow, move.toCol))
        assertEquals(state, GameBoardSnapshot.decodeCheckers(GameBoardSnapshot.encodeCheckers(state)))
        assertNull(GameBoardSnapshot.decodeCheckers("chk:....:1:-"))
    }

    @Test
    fun checkers_roundTripStartingBoard() {
        val state = CheckersEngine().newGame()
        assertEquals(state, GameBoardSnapshot.decodeCheckers(GameBoardSnapshot.encodeCheckers(state)))
    }

    @Test
    fun memoryMatch_roundTripMidGame() {
        val engine = MemoryMatchEngine()
        var state = engine.newGame(pairCount = 8, seed = 42L)
        state = engine.applyMove(state, MemoryMove(0))
        state = engine.applyMove(state, MemoryMove(1))
        val restored = GameBoardSnapshot.decodeMemoryMatch(GameBoardSnapshot.encodeMemoryMatch(state))
        assertEquals(state, restored)
        // Wrong part count (no scores section) and a face-up string
        // shorter than the card list are both malformed.
        assertNull(GameBoardSnapshot.decodeMemoryMatch("mem:0,1:01:00:00:1"))
        assertNull(GameBoardSnapshot.decodeMemoryMatch("mem:0,1:01:0:00:1:0,0"))
    }

    @Test
    fun rockPaperScissors_roundTripMidSeries() {
        val engine = RockPaperScissorsEngine()
        var state = engine.newGame(bestOf = 5)
        state = engine.playRound(state, RpsChoice.ROCK, RpsChoice.SCISSORS)
        state = engine.playRound(state, RpsChoice.PAPER, RpsChoice.PAPER)
        assertEquals(
            state,
            GameBoardSnapshot.decodeRockPaperScissors(
                GameBoardSnapshot.encodeRockPaperScissors(state),
            ),
        )
    }

    @Test
    fun rockPaperScissors_roundTripFreshSeries() {
        // Fresh series has no last choice ('-') and no rounds: the '-'
        // case must decode, not be rejected as malformed.
        val state = RockPaperScissorsEngine().newGame(bestOf = 3)
        assertEquals(
            state,
            GameBoardSnapshot.decodeRockPaperScissors(
                GameBoardSnapshot.encodeRockPaperScissors(state),
            ),
        )
        assertNull(GameBoardSnapshot.decodeRockPaperScissors("rps:0,0,5:1:X"))
    }

    @Test
    fun hangman_roundTripMidGame() {
        val engine = HangmanEngine()
        var state = engine.newGame(word = "apple")
        state = engine.guess(state, 'a')
        state = engine.guess(state, 'z')
        assertEquals(state, GameBoardSnapshot.decodeHangman(GameBoardSnapshot.encodeHangman(state)))
        assertNull(GameBoardSnapshot.decodeHangman("han::a:0,6"))
        assertNull(GameBoardSnapshot.decodeHangman("han:apple:az:0"))
    }

    @Test
    fun bingoCard_roundTripWithMarks() {
        val engine = BingoEngine()
        var card = engine.newCard(seed = 7L)
        card = engine.mark(card, card.numbers[0])
        card = engine.mark(card, card.numbers[5])
        assertEquals(card, GameBoardSnapshot.decodeBingoCard(GameBoardSnapshot.encodeBingoCard(card)))
        assertNull(GameBoardSnapshot.decodeBingoCard("bingo:1,2,3:0"))
        assertNull(GameBoardSnapshot.decodeBingoCard("bingo:"))
    }
}
