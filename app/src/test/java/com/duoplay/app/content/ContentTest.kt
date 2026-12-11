package com.duoplay.app.content

import com.duoplay.app.data.content.CardKind
import com.duoplay.app.data.content.CoupleQuizBank
import com.duoplay.app.data.content.DrawWordBank
import com.duoplay.app.data.content.QuizBank
import com.duoplay.app.data.content.QuizCategory
import com.duoplay.app.data.content.TruthDareDeck
import com.duoplay.app.data.content.WordList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentTest {

    @Test
    fun quizBankHasAtLeast200Questions() {
        assertTrue(QuizBank.questions.size >= 200)
    }

    @Test
    fun quizBankHasAtLeast40PerCategory() {
        for (category in QuizCategory.entries) {
            val count = QuizBank.questions.count { it.category == category }
            assertTrue("Category $category has only $count questions", count >= 40)
        }
    }

    @Test
    fun quizBankHasNoDuplicateQuestions() {
        val texts = QuizBank.questions.map { it.question }
        assertEquals(texts.size, texts.toSet().size)
    }

    @Test
    fun quizBankHasNoDuplicateIds() {
        val ids = QuizBank.questions.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun quizBankEveryQuestionHasFourOptionsAndValidCorrectIndex() {
        for (question in QuizBank.questions) {
            assertEquals("Question ${question.id} must have 4 options", 4, question.options.size)
            assertTrue("Question ${question.id} correctIndex out of range", question.correctIndex in 0..3)
            assertTrue(question.options.all { it.isNotBlank() })
        }
    }

    @Test
    fun wordListHasAtLeast300FiveLetterWords() {
        assertTrue(WordList.fiveLetterWords.size >= 300)
    }

    @Test
    fun wordListFiveLetterWordsAreLowercaseFiveLetters() {
        for (word in WordList.fiveLetterWords) {
            assertEquals("Word '$word' must be 5 letters", 5, word.length)
            assertEquals(word, word.lowercase())
            assertTrue(word.all { it.isLetter() })
        }
    }

    @Test
    fun wordListHasNoDuplicates() {
        assertEquals(
            WordList.fiveLetterWords.size,
            WordList.fiveLetterWords.toSet().size,
        )
        assertEquals(
            WordList.scrambleWords.size,
            WordList.scrambleWords.toSet().size,
        )
    }

    @Test
    fun wordListHasAtLeast100ScrambleWords() {
        assertTrue(WordList.scrambleWords.size >= 100)
        assertTrue(WordList.scrambleWords.all { it.length in 4..8 })
        assertTrue(WordList.scrambleWords.all { it == it.lowercase() })
    }

    @Test
    fun coupleQuizBankHasAtLeast60Questions() {
        assertTrue(CoupleQuizBank.questions.size >= 60)
    }

    @Test
    fun coupleQuizBankQuestionsAreWellFormed() {
        for (question in CoupleQuizBank.questions) {
            assertEquals(4, question.options.size)
            assertTrue(question.correctIndex in 0..3)
            assertTrue(question.category.isNotBlank())
            assertTrue(question.question.isNotBlank())
        }
        val ids = CoupleQuizBank.questions.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun truthDareDeckHasAtLeast60OfEachKind() {
        val truths = TruthDareDeck.cards.count { it.kind == CardKind.TRUTH }
        val dares = TruthDareDeck.cards.count { it.kind == CardKind.DARE }
        assertTrue("Only $truths truth cards", truths >= 60)
        assertTrue("Only $dares dare cards", dares >= 60)
    }

    @Test
    fun truthDareDeckCardsAreCoupleAppropriate() {
        assertTrue(TruthDareDeck.cards.all { it.forCouple })
        assertTrue(TruthDareDeck.cards.all { it.text.isNotBlank() })
        val ids = TruthDareDeck.cards.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun dailyCardsAreDeterministicForSameDate() {
        val first = TruthDareDeck.dailyCards("2026-12-09", 20261209L)
        val second = TruthDareDeck.dailyCards("2026-12-09", 20261209L)
        assertEquals(first, second)
        assertEquals(6, first.size)
        assertEquals(3, first.count { it.kind == CardKind.TRUTH })
        assertEquals(3, first.count { it.kind == CardKind.DARE })
    }

    @Test
    fun dailyCardsDifferAcrossDates() {
        val first = TruthDareDeck.dailyCards("2026-12-09", 20261209L)
        val second = TruthDareDeck.dailyCards("2026-12-10", 20261210L)
        assertNotEquals(first, second)
    }

    @Test
    fun drawWordBankHasAtLeast120Words() {
        assertTrue(DrawWordBank.words.size >= 120)
        assertEquals(DrawWordBank.words.size, DrawWordBank.words.toSet().size)
    }
}
