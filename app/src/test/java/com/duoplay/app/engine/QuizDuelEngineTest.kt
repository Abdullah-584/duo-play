package com.duoplay.app.engine

import com.duoplay.app.data.content.QuizCategory
import com.duoplay.app.domain.engine.QuizDuelEngine
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuizDuelEngineTest {

    private val engine = QuizDuelEngine()

    @Test
    fun questionsForReturnsRequestedCountAndCategory() {
        val questions = engine.questionsFor(QuizCategory.GENERAL, 10, 1L)
        assertEquals(10, questions.size)
        assertTrue(questions.all { it.category == QuizCategory.GENERAL })
    }

    @Test
    fun questionsForIsDeterministicForSameSeed() {
        assertEquals(
            engine.questionsFor(QuizCategory.MOVIES, 10, 42L),
            engine.questionsFor(QuizCategory.MOVIES, 10, 42L),
        )
    }

    @Test
    fun questionsForDiffersAcrossSeeds() {
        assertNotEquals(
            engine.questionsFor(QuizCategory.FOOD, 10, 1L),
            engine.questionsFor(QuizCategory.FOOD, 10, 2L),
        )
    }

    @Test
    fun questionsForHasNoDuplicates() {
        val questions = engine.questionsFor(QuizCategory.TECH, 20, 3L)
        assertEquals(questions.size, questions.map { it.id }.toSet().size)
    }

    @Test
    fun questionsForCapsAtCategorySize() {
        val questions = engine.questionsFor(QuizCategory.LOVE, 100, 5L)
        assertEquals(40, questions.size)
    }

    @Test
    fun questionsForZeroReturnsEmpty() {
        assertTrue(engine.questionsFor(QuizCategory.GENERAL, 0, 1L).isEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun questionsForNegativeCountIsRejected() {
        engine.questionsFor(QuizCategory.GENERAL, -1, 1L)
    }

    @Test
    fun pointsForInstantCorrectAnswerIsMax() {
        assertEquals(1000, engine.pointsFor(true, 0L))
    }

    @Test
    fun pointsForFasterIsMoreThanSlower() {
        assertTrue(engine.pointsFor(true, 500L) > engine.pointsFor(true, 5000L))
        assertEquals(950, engine.pointsFor(true, 500L))
        assertEquals(500, engine.pointsFor(true, 5000L))
    }

    @Test
    fun pointsForSlowCorrectAnswerFloorsAt100() {
        assertEquals(100, engine.pointsFor(true, 9000L))
        assertEquals(100, engine.pointsFor(true, 60000L))
    }

    @Test
    fun pointsForWrongAnswerIsZero() {
        assertEquals(0, engine.pointsFor(false, 0L))
        assertEquals(0, engine.pointsFor(false, 100L))
    }

    @Test
    fun duelWinnerPicksHigherScore() {
        assertEquals(PlayerId.ONE, engine.duelWinner(5000, 3000))
        assertEquals(PlayerId.TWO, engine.duelWinner(1000, 4000))
    }

    @Test
    fun duelWinnerTiedScoresIsNull() {
        assertNull(engine.duelWinner(2500, 2500))
        assertNull(engine.duelWinner(0, 0))
    }
}
