package com.duoplay.app.util

import com.duoplay.app.domain.model.GameType
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Title renames (Phase 6, Workstream C): Connect Four is "Four in a
 * Row" and Battleship is "Sea Battle" everywhere the user sees them
 * (game list, titles, stats, history all read [GameType.title]).
 * The code ids stay connect_four / battleship: drawables, engines and
 * saved matches use them. Reversi, Word Duel and Draw and Guess stay
 * as-is per the approved design note.
 */
class GameTitleRenameTest {

    @Test
    fun connectFourIsRenamedFourInARow() {
        assertEquals("Four in a Row", GameType.CONNECT_FOUR.title)
        assertEquals("connect_four", GameType.CONNECT_FOUR.id)
    }

    @Test
    fun battleshipIsRenamedSeaBattle() {
        assertEquals("Sea Battle", GameType.BATTLESHIP.title)
        assertEquals("battleship", GameType.BATTLESHIP.id)
    }

    @Test
    fun idsStillResolveToTheRenamedGames() {
        assertEquals(GameType.CONNECT_FOUR, GameType.fromId("connect_four"))
        assertEquals(GameType.BATTLESHIP, GameType.fromId("battleship"))
    }

    @Test
    fun keptTitlesAreUnchanged() {
        assertEquals("Reversi", GameType.REVERSI.title)
        assertEquals("Word Duel", GameType.WORD_DUEL.title)
        assertEquals("Draw and Guess", GameType.DRAW_AND_GUESS.title)
        assertEquals("Tic Tac Toe", GameType.TIC_TAC_TOE.title)
    }

    @Test
    fun catalogueStillHasSixteenGames() {
        assertEquals(16, GameType.all().size)
        assertEquals(16, GameType.all().map { it.id }.toSet().size)
        assertEquals(16, GameType.all().map { it.title }.toSet().size)
    }
}
