package com.duoplay.app.engine

import com.duoplay.app.domain.engine.BingoCard
import com.duoplay.app.domain.engine.BingoEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class BingoEngineTest {

    private val engine = BingoEngine()

    @Test
    fun newCardHas25NumbersWithFreeCentre() {
        val card = engine.newCard(1L)
        assertEquals(25, card.numbers.size)
        assertEquals(0, card.numbers[12])
        assertTrue(card.isMarkedAt(12))
    }

    @Test
    fun newCardColumnRangesAreCorrect() {
        val card = engine.newCard(2L)
        for (col in 0 until 5) {
            val start = col * 15 + 1
            for (row in 0 until 5) {
                if (row == 2 && col == 2) continue
                val number = card.numbers[row * 5 + col]
                assertTrue("col $col number $number out of range", number in start until start + 15)
            }
        }
    }

    @Test
    fun newCardColumnNumbersAreUnique() {
        val card = engine.newCard(3L)
        for (col in 0 until 5) {
            val column = (0 until 5).map { row -> card.numbers[row * 5 + col] }.filter { it != 0 }
            assertEquals(column.size, column.toSet().size)
        }
    }

    @Test
    fun sameSeedGivesSameCard() {
        assertEquals(engine.newCard(42L), engine.newCard(42L))
    }

    @Test
    fun differentSeedsUsuallyGiveDifferentCards() {
        assertNotEquals(engine.newCard(1L), engine.newCard(2L))
    }

    @Test
    fun markAddsNumberToMarked() {
        val card = engine.newCard(4L)
        val number = card.numbers[0]
        val marked = engine.mark(card, number)
        assertTrue(marked.marked.contains(number))
        assertEquals(2, engine.markedCount(marked))
    }

    @Test
    fun markUnknownNumberReturnsCardUnchanged() {
        val card = engine.newCard(5L)
        val absent = (1..75).first { it !in card.numbers }
        assertEquals(card, engine.mark(card, absent))
    }

    @Test
    fun completedRowIsALine() {
        val card = engine.newCard(6L)
        var marked = card
        for (col in 0 until 5) marked = engine.mark(marked, card.numbers[col])
        assertTrue(engine.hasLine(marked))
    }

    @Test
    fun completedColumnIsALine() {
        val card = engine.newCard(7L)
        var marked = card
        for (row in 0 until 5) marked = engine.mark(marked, card.numbers[row * 5 + 1])
        assertTrue(engine.hasLine(marked))
    }

    @Test
    fun completedDiagonalIsALine() {
        val card = engine.newCard(8L)
        var marked = card
        for (i in 0 until 5) marked = engine.mark(marked, card.numbers[i * 5 + i])
        assertTrue(engine.hasLine(marked))
    }

    @Test
    fun partialRowIsNotALine() {
        val card = engine.newCard(9L)
        var marked = card
        for (col in 0 until 4) marked = engine.mark(marked, card.numbers[col])
        assertFalse(engine.hasLine(marked))
    }

    @Test
    fun fullHouseRequiresAllNumbersMarked() {
        val card = engine.newCard(10L)
        var marked = card
        for (number in card.numbers) {
            if (number != 0) marked = engine.mark(marked, number)
        }
        assertTrue(engine.hasFullHouse(marked))
        assertTrue(engine.hasLine(marked))
        assertFalse(engine.hasFullHouse(card))
    }

    @Test
    fun drawNumberIsInRangeAndNotDrawn() {
        val drawn = setOf(1, 2, 3, 75, 42)
        val number = engine.drawNumber(drawn, Random(11))
        assertTrue(number in 1..75)
        assertFalse(number in drawn)
    }

    @Test(expected = IllegalArgumentException::class)
    fun drawNumberThrowsWhenAllDrawn() {
        engine.drawNumber((1..75).toSet(), Random(1))
    }

    @Test
    fun resetReturnsFreshCard() {
        val card = engine.newCard(12L)
        val marked = engine.mark(card, card.numbers[0])
        assertNotEquals(card, marked)
        assertEquals(card, engine.reset(12L))
    }
}
