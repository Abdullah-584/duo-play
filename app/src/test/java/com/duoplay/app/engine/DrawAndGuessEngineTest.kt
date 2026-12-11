package com.duoplay.app.engine

import com.duoplay.app.domain.engine.DrawAndGuessEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class DrawAndGuessEngineTest {

    private val engine = DrawAndGuessEngine()

    @Test
    fun newGameHasWordAndSixtySeconds() {
        val state = engine.newGame("cat")
        assertEquals("cat", state.word)
        assertEquals(60, state.timeLeftSeconds)
        assertTrue(state.guesses.isEmpty())
    }

    @Test
    fun isCorrectGuessIsCaseInsensitive() {
        assertTrue(engine.isCorrectGuess("Cat", "cat"))
        assertTrue(engine.isCorrectGuess("CAT", "cat"))
        assertTrue(engine.isCorrectGuess("cAt", "cat"))
    }

    @Test
    fun isCorrectGuessIgnoresWhitespace() {
        assertTrue(engine.isCorrectGuess("  cat  ", "cat"))
        assertTrue(engine.isCorrectGuess("cat", "  cat "))
    }

    @Test
    fun wrongGuessIsRejected() {
        assertFalse(engine.isCorrectGuess("dog", "cat"))
        assertFalse(engine.isCorrectGuess("cats", "cat"))
        assertFalse(engine.isCorrectGuess("", "cat"))
    }

    @Test
    fun addGuessRecordsGuesses() {
        var state = engine.newGame("cat")
        state = engine.addGuess(state, "dog")
        assertEquals(listOf("dog"), state.guesses)
        assertFalse(engine.isSolved(state))
        state = engine.addGuess(state, "cat")
        assertTrue(engine.isSolved(state))
    }

    @Test
    fun scoreForRewardsFasterGuesses() {
        assertEquals(700, engine.scoreFor(60))
        assertEquals(400, engine.scoreFor(30))
        assertEquals(110, engine.scoreFor(1))
        assertTrue(engine.scoreFor(60) > engine.scoreFor(30))
    }

    @Test
    fun scoreForZeroOrNegativeIsZero() {
        assertEquals(0, engine.scoreFor(0))
        assertEquals(0, engine.scoreFor(-5))
    }

    @Test
    fun tickDecreasesTimeLeft() {
        val state = engine.tick(engine.newGame("cat"))
        assertEquals(59, state.timeLeftSeconds)
    }

    @Test
    fun tickStopsAtZero() {
        val state = engine.newGame("cat", timeLeftSeconds = 0)
        assertEquals(0, engine.tick(state).timeLeftSeconds)
    }

    @Test
    fun wordBankHasAtLeast120Words() {
        assertTrue(engine.wordBank.size >= 120)
        assertEquals(engine.wordBank.size, engine.wordBank.toSet().size)
        assertTrue(engine.wordBank.all { it.isNotBlank() })
    }

    @Test
    fun randomWordComesFromBank() {
        val word = engine.randomWord(Random(4))
        assertTrue(word in engine.wordBank)
    }

    @Test
    fun randomNewGameUsesBankWord() {
        val state = engine.newGame(Random(9))
        assertTrue(state.word in engine.wordBank)
        assertEquals(60, state.timeLeftSeconds)
    }

    @Test
    fun resetReturnsFreshState() {
        val state = engine.addGuess(engine.newGame("cat"), "dog")
        assertEquals(engine.newGame("cat"), engine.reset("cat"))
        assertTrue(engine.reset("cat").guesses.isEmpty())
    }
}
