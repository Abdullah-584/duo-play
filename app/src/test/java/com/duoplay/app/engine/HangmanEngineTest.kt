package com.duoplay.app.engine

import com.duoplay.app.domain.engine.HangmanEngine
import com.duoplay.app.domain.engine.HangmanState
import com.duoplay.app.domain.model.BotDifficulty
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class HangmanEngineTest {

    private val engine = HangmanEngine()

    @Test
    fun newGameStartsClean() {
        val state = engine.newGame("apple")
        assertEquals("apple", state.word)
        assertTrue(state.guessed.isEmpty())
        assertEquals(0, state.wrongGuesses)
        assertEquals(6, state.maxWrong)
        assertEquals("_ _ _ _ _", engine.maskedWord(state))
    }

    @Test
    fun correctGuessRevealsLetter() {
        val state = engine.guess(engine.newGame("apple"), 'a')
        assertEquals("A _ _ _ _", engine.maskedWord(state))
        assertEquals(0, state.wrongGuesses)
        assertFalse(engine.isWon(state))
    }

    @Test
    fun wrongGuessIncrementsWrongCount() {
        val state = engine.guess(engine.newGame("apple"), 'z')
        assertEquals(1, state.wrongGuesses)
        assertEquals("_ _ _ _ _", engine.maskedWord(state))
    }

    @Test
    fun duplicateGuessReturnsStateUnchanged() {
        val state = engine.guess(engine.newGame("apple"), 'a')
        assertEquals(state, engine.guess(state, 'a'))
        assertEquals(state, engine.guess(state, 'A'))
    }

    @Test
    fun nonLetterGuessIsRejected() {
        val state = engine.newGame("apple")
        assertEquals(state, engine.guess(state, '1'))
        assertEquals(state, engine.guess(state, ' '))
    }

    @Test
    fun guessingAllLettersWins() {
        var state = engine.newGame("cat")
        state = engine.guess(state, 'c')
        state = engine.guess(state, 'a')
        state = engine.guess(state, 't')
        assertTrue(engine.isWon(state))
        assertFalse(engine.isLost(state))
        assertEquals("C A T", engine.maskedWord(state))
    }

    @Test
    fun sixWrongGuessesLoses() {
        var state = engine.newGame("cat")
        for (letter in listOf('x', 'y', 'z', 'q', 'j', 'w')) {
            state = engine.guess(state, letter)
        }
        assertTrue(engine.isLost(state))
        assertFalse(engine.isWon(state))
        assertEquals(0, engine.remainingGuesses(state))
    }

    @Test
    fun noGuessesAfterGameEnds() {
        var state = engine.newGame("cat")
        for (letter in listOf('x', 'y', 'z', 'q', 'j', 'w')) {
            state = engine.guess(state, letter)
        }
        assertEquals(state, engine.guess(state, 'c'))
    }

    @Test
    fun guessIsCaseInsensitive() {
        val state = engine.guess(engine.newGame("apple"), 'A')
        assertEquals("A _ _ _ _", engine.maskedWord(state))
        assertEquals(0, state.wrongGuesses)
    }

    @Test
    fun botMoveIsLegalUnguessedLetter() {
        val state = engine.newGame("banana")
        val move = engine.botMove(state, BotDifficulty.MEDIUM, Random(3))
        assertTrue(move != null)
        assertTrue(move!!.isLetter())
        assertFalse(move in state.guessed)
    }

    @Test
    fun botMoveReturnsNullWhenGameOver() {
        val state = HangmanState(word = "cat", guessed = setOf('c', 'a', 't'))
        assertTrue(engine.isWon(state))
        assertNull(engine.botMove(state, BotDifficulty.HARD, Random(1)))
    }

    @Test
    fun botMovePicksCommonLettersFirst() {
        // With an empty guess set the frequency bot should pick a vowel or common letter.
        val state = engine.newGame("elephant")
        val move = engine.botMove(state, BotDifficulty.HARD, Random(0))
        assertTrue(move != null && move in "etaoinshrdlcumwfgypbvkjxqz")
    }

    @Test
    fun resetReturnsFreshState() {
        val state = engine.guess(engine.newGame("apple"), 'a')
        assertEquals(engine.newGame("apple"), engine.reset("apple"))
        assertEquals(0, engine.reset("apple").wrongGuesses)
    }

    @Test
    fun randomNewGameUsesWordBank() {
        val state = engine.newGame(Random(5))
        assertTrue(state.word in engine.wordBank)
        assertTrue(state.word.isNotEmpty())
    }
}
