package com.duoplay.app.engine

import com.duoplay.app.data.content.CoupleQuizBank
import com.duoplay.app.domain.engine.CoupleQuizEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoupleQuizEngineTest {

    private val engine = CoupleQuizEngine()
    private val questions = CoupleQuizBank.questions.take(5)

    @Test
    fun allCorrectAnswersScoreFullMarks() {
        val answers = questions.map { it.correctIndex }
        assertEquals(5, engine.score(answers, questions))
        assertTrue(engine.isPerfect(answers, questions))
        assertEquals(100, engine.percentage(answers, questions))
    }

    @Test
    fun allWrongAnswersScoreZero() {
        val answers = questions.map { (it.correctIndex + 1) % 4 }
        assertEquals(0, engine.score(answers, questions))
        assertFalse(engine.isPerfect(answers, questions))
        assertEquals(0, engine.percentage(answers, questions))
    }

    @Test
    fun partialScoreCountsOnlyMatches() {
        val answers = listOf(
            questions[0].correctIndex,
            (questions[1].correctIndex + 1) % 4,
            questions[2].correctIndex,
            (questions[3].correctIndex + 2) % 4,
            (questions[4].correctIndex + 3) % 4,
        )
        assertEquals(2, engine.score(answers, questions))
        assertEquals(40, engine.percentage(answers, questions))
    }

    @Test
    fun outOfRangeAnswersDoNotScore() {
        val answers = listOf(99, -1, 7, 100, -5)
        assertEquals(0, engine.score(answers, questions))
    }

    @Test
    fun shorterAnswerListScoresOnlyAnswered() {
        val answers = listOf(questions[0].correctIndex, questions[1].correctIndex)
        assertEquals(2, engine.score(answers, questions))
    }

    @Test
    fun emptyAnswersScoreZero() {
        assertEquals(0, engine.score(emptyList(), questions))
        assertEquals(0, engine.percentage(emptyList(), questions))
        assertFalse(engine.isPerfect(emptyList(), questions))
    }

    @Test
    fun emptyQuestionsScoreZero() {
        assertEquals(0, engine.score(listOf(0, 1), emptyList()))
        assertEquals(0, engine.percentage(listOf(0, 1), emptyList()))
        assertFalse(engine.isPerfect(listOf(0, 1), emptyList()))
    }

    @Test
    fun extraAnswersBeyondQuestionsAreIgnored() {
        val answers = questions.map { it.correctIndex } + listOf(0, 1, 2)
        assertEquals(5, engine.score(answers, questions))
    }

    @Test
    fun fullBankScoresCorrectly() {
        val all = CoupleQuizBank.questions
        val answers = all.map { it.correctIndex }
        assertEquals(all.size, engine.score(answers, all))
        assertEquals(100, engine.percentage(answers, all))
    }

    @Test
    fun oneWrongAnswerBreaksPerfectScore() {
        val answers = questions.map { it.correctIndex }.toMutableList()
        answers[0] = (answers[0] + 1) % 4
        assertFalse(engine.isPerfect(answers, questions))
        assertEquals(4, engine.score(answers, questions))
        assertEquals(80, engine.percentage(answers, questions))
    }
}
