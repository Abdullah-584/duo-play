package com.duoplay.app.engine

import com.duoplay.app.domain.engine.LetterResult
import com.duoplay.app.domain.engine.WordDuelEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class WordDuelEngineTest {

    private val engine = WordDuelEngine()

    @Test
    fun isValidWordAcceptsKnownFiveLetterWords() {
        assertTrue(engine.isValidWord("apple"))
        assertTrue(engine.isValidWord("crane"))
        assertTrue(engine.isValidWord("doubt"))
    }

    @Test
    fun isValidWordIsCaseInsensitive() {
        assertTrue(engine.isValidWord("APPLE"))
        assertTrue(engine.isValidWord("Crane"))
    }

    @Test
    fun isValidWordRejectsUnknownWords() {
        assertFalse(engine.isValidWord("zzzzz"))
        assertFalse(engine.isValidWord("qqqqq"))
    }

    @Test
    fun isValidWordRejectsWrongLengths() {
        assertFalse(engine.isValidWord("app"))
        assertFalse(engine.isValidWord("apples"))
        assertFalse(engine.isValidWord(""))
    }

    @Test
    fun feedbackAllCorrectForExactGuess() {
        val result = engine.feedback("apple", "apple")
        assertEquals(List(5) { LetterResult.CORRECT }, result)
        assertTrue(engine.isCorrectGuess("apple", "apple"))
    }

    @Test
    fun feedbackAllAbsentForUnrelatedGuess() {
        val result = engine.feedback("zzzzz", "apple")
        assertEquals(List(5) { LetterResult.ABSENT }, result)
    }

    @Test
    fun feedbackMarksPresentLetters() {
        // Guess "plead" vs answer "apple": p present, l present, e present, a present, d absent.
        val result = engine.feedback("plead", "apple")
        assertEquals(
            listOf(
                LetterResult.PRESENT,
                LetterResult.PRESENT,
                LetterResult.PRESENT,
                LetterResult.PRESENT,
                LetterResult.ABSENT,
            ),
            result,
        )
    }

    @Test
    fun feedbackHandlesDuplicateLettersInGuess() {
        // Guess "paper" vs answer "apple": P present, A present, P correct, E present, R absent.
        val result = engine.feedback("paper", "apple")
        assertEquals(
            listOf(
                LetterResult.PRESENT,
                LetterResult.PRESENT,
                LetterResult.CORRECT,
                LetterResult.PRESENT,
                LetterResult.ABSENT,
            ),
            result,
        )
    }

    @Test
    fun feedbackHandlesDuplicateLettersInAnswer() {
        // Guess "eagle" vs answer "eerie": E correct, others absent, final E correct.
        val result = engine.feedback("eagle", "eerie")
        assertEquals(
            listOf(
                LetterResult.CORRECT,
                LetterResult.ABSENT,
                LetterResult.ABSENT,
                LetterResult.ABSENT,
                LetterResult.CORRECT,
            ),
            result,
        )
    }

    @Test
    fun feedbackDoesNotOvercountRepeatedGuessLetters() {
        // Answer has two 'p's; guess "poppy" has three. Only two may be present/correct.
        val result = engine.feedback("poppy", "apple")
        val presentOrCorrect = result.count { it != LetterResult.ABSENT }
        assertEquals(2, presentOrCorrect)
    }

    @Test(expected = IllegalArgumentException::class)
    fun feedbackRejectsMismatchedLengths() {
        engine.feedback("app", "apple")
    }

    @Test
    fun scrambleKeepsSameLetters() {
        val scrambled = engine.scramble("planet", Random(2))
        assertEquals("planet".toList().sorted(), scrambled.toList().sorted())
        assertEquals(6, scrambled.length)
    }

    @Test
    fun scrambleDiffersFromOriginalWhenPossible() {
        val scrambled = engine.scramble("planet", Random(2))
        assertTrue(scrambled != "planet")
    }

    @Test
    fun scrambleSingleRepeatedLetterWordIsUnchanged() {
        assertEquals("aaaa", engine.scramble("aaaa", Random(1)))
    }

    @Test
    fun scoreForFewerAttemptsIsMore() {
        assertEquals(1000, engine.scoreFor(1))
        assertEquals(800, engine.scoreFor(2))
        assertEquals(600, engine.scoreFor(3))
        assertEquals(400, engine.scoreFor(4))
        assertEquals(200, engine.scoreFor(5))
        assertEquals(100, engine.scoreFor(6))
    }

    @Test
    fun scoreForTooManyAttemptsIsZero() {
        assertEquals(0, engine.scoreFor(7))
        assertEquals(0, engine.scoreFor(0))
        assertEquals(0, engine.scoreFor(-1))
    }

    @Test
    fun randomWordComesFromList() {
        val word = engine.randomWord(Random(8))
        assertTrue(word in engine.fiveLetterWords)
        assertEquals(5, word.length)
    }

    @Test
    fun randomScrambleWordComesFromList() {
        val word = engine.randomScrambleWord(Random(8))
        assertTrue(word in engine.scrambleWords)
    }
}
