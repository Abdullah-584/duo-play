package com.duoplay.app.engine

import com.duoplay.app.domain.engine.MemoryCard
import com.duoplay.app.domain.engine.MemoryMatchEngine
import com.duoplay.app.domain.engine.MemoryMatchState
import com.duoplay.app.domain.engine.MemoryMove
import com.duoplay.app.domain.model.BotDifficulty
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MemoryMatchEngineTest {

    private val engine = MemoryMatchEngine()

    @Test
    fun newGameHasTwoCardsPerPair() {
        val state = engine.newGame(pairCount = 8, seed = 42L)
        assertEquals(16, state.cards.size)
        for (pairId in 0 until 8) {
            assertEquals(2, state.cards.count { it.pairId == pairId })
        }
        assertTrue(state.cards.all { !it.isFaceUp && !it.isMatched })
        assertEquals(0, state.scoreOne)
        assertEquals(0, state.scoreTwo)
    }

    @Test
    fun seededShuffleIsDeterministic() {
        val first = engine.newGame(pairCount = 6, seed = 123L)
        val second = engine.newGame(pairCount = 6, seed = 123L)
        assertEquals(first.cards.map { it.pairId }, second.cards.map { it.pairId })
    }

    @Test
    fun differentSeedsShuffleDifferently() {
        val first = engine.newGame(pairCount = 8, seed = 1L)
        val second = engine.newGame(pairCount = 8, seed = 2L)
        assertFalse(first.cards.map { it.pairId } == second.cards.map { it.pairId })
    }

    @Test
    fun matchingPairScoresAndKeepsTurn() {
        val state = engine.newGame(pairCount = 2, seed = 5L)
        val pairIndices = state.cards.mapIndexedNotNull { index, card ->
            if (card.pairId == 0) index else null
        }
        var next = engine.applyMove(state, MemoryMove(pairIndices[0]))
        next = engine.applyMove(next, MemoryMove(pairIndices[1]))
        assertEquals(1, next.scoreOne)
        assertEquals(PlayerId.ONE, next.currentPlayer)
        assertTrue(next.cards[pairIndices[0]].isMatched)
        assertTrue(next.cards[pairIndices[1]].isMatched)
    }

    @Test
    fun mismatchSwitchesPlayerAndFlipsBackOnNextMove() {
        val state = engine.newGame(pairCount = 2, seed = 5L)
        val pair0 = state.cards.mapIndexedNotNull { index, card -> if (card.pairId == 0) index else null }
        val pair1 = state.cards.mapIndexedNotNull { index, card -> if (card.pairId == 1) index else null }
        var next = engine.applyMove(state, MemoryMove(pair0[0]))
        next = engine.applyMove(next, MemoryMove(pair1[0]))
        assertEquals(PlayerId.TWO, next.currentPlayer)
        assertTrue(next.cards[pair0[0]].isFaceUp)
        assertTrue(next.cards[pair1[0]].isFaceUp)
        // The next move flips the mismatched pair back down first.
        next = engine.applyMove(next, MemoryMove(pair0[1]))
        assertFalse(next.cards[pair0[0]].isFaceUp)
        assertFalse(next.cards[pair1[0]].isFaceUp)
        assertTrue(next.cards[pair0[1]].isFaceUp)
    }

    @Test
    fun matchedCardMoveRejected() {
        val state = engine.newGame(pairCount = 2, seed = 5L)
        val pairIndices = state.cards.mapIndexedNotNull { index, card ->
            if (card.pairId == 0) index else null
        }
        var next = engine.applyMove(state, MemoryMove(pairIndices[0]))
        next = engine.applyMove(next, MemoryMove(pairIndices[1]))
        assertEquals(next, engine.applyMove(next, MemoryMove(pairIndices[0])))
    }

    @Test
    fun alreadyFaceUpCardMoveRejected() {
        val state = engine.newGame(pairCount = 2, seed = 5L)
        val next = engine.applyMove(state, MemoryMove(0))
        assertEquals(next, engine.applyMove(next, MemoryMove(0)))
    }

    @Test
    fun outOfRangeMoveRejected() {
        val state = engine.newGame(pairCount = 2, seed = 5L)
        assertEquals(state, engine.applyMove(state, MemoryMove(4)))
        assertEquals(state, engine.applyMove(state, MemoryMove(-1)))
    }

    @Test
    fun winnerIsMostPairs() {
        val cards = listOf(
            MemoryCard(0, 0, isFaceUp = true, isMatched = true),
            MemoryCard(1, 0, isFaceUp = true, isMatched = true),
            MemoryCard(2, 1, isFaceUp = true, isMatched = true),
            MemoryCard(3, 1, isFaceUp = true, isMatched = true),
        )
        val state = MemoryMatchState(cards = cards, scoreOne = 2, scoreTwo = 0)
        assertEquals(PlayerId.ONE, engine.winner(state))
        assertFalse(engine.isDraw(state))
    }

    @Test
    fun drawOnTiedPairs() {
        val cards = listOf(
            MemoryCard(0, 0, isFaceUp = true, isMatched = true),
            MemoryCard(1, 0, isFaceUp = true, isMatched = true),
            MemoryCard(2, 1, isFaceUp = true, isMatched = true),
            MemoryCard(3, 1, isFaceUp = true, isMatched = true),
        )
        val state = MemoryMatchState(cards = cards, scoreOne = 1, scoreTwo = 1)
        assertNull(engine.winner(state))
        assertTrue(engine.isDraw(state))
    }

    @Test
    fun noWinnerWhileCardsRemain() {
        val state = engine.newGame(pairCount = 2, seed = 5L)
        assertNull(engine.winner(state))
        assertFalse(engine.isDraw(state))
    }

    @Test
    fun botMoveIsLegal() {
        for (difficulty in BotDifficulty.entries) {
            val state = engine.newGame(pairCount = 4, seed = 9L)
            val move = engine.botMove(state, difficulty, Random(4))
            assertTrue(engine.validMoves(state).contains(move))
        }
    }

    @Test
    fun botPicksKnownPartnerOfFaceUpCard() {
        val fresh = MemoryMatchEngine()
        var state = fresh.newGame(pairCount = 2, seed = 5L)
        val pair0 = state.cards.mapIndexedNotNull { index, card -> if (card.pairId == 0) index else null }
        val pair1 = state.cards.mapIndexedNotNull { index, card -> if (card.pairId == 1) index else null }
        // Reveal one card of each pair (a mismatch), so the bot sees both pairs.
        state = fresh.applyMove(state, MemoryMove(pair0[0]))
        state = fresh.applyMove(state, MemoryMove(pair1[0]))
        val firstBotMove = fresh.botMove(state, BotDifficulty.HARD, Random(4))
        state = fresh.applyMove(state, firstBotMove)
        // Exactly one card is face up now; the bot has seen its partner before.
        val faceUpIndex = state.cards.indexOfFirst { it.isFaceUp && !it.isMatched }
        val botMove = fresh.botMove(state, BotDifficulty.HARD, Random(4))
        assertEquals(state.cards[faceUpIndex].pairId, state.cards[botMove.cardIndex].pairId)
        assertTrue(engine.validMoves(state).contains(botMove))
    }

    @Test
    fun newGameResetsState() {
        var state = engine.newGame(pairCount = 2, seed = 5L)
        val pairIndices = state.cards.mapIndexedNotNull { index, card ->
            if (card.pairId == 0) index else null
        }
        state = engine.applyMove(state, MemoryMove(pairIndices[0]))
        state = engine.applyMove(state, MemoryMove(pairIndices[1]))
        assertEquals(1, state.scoreOne)
        val fresh = engine.newGame(pairCount = 2, seed = 5L)
        assertEquals(0, fresh.scoreOne)
        assertEquals(0, fresh.scoreTwo)
        assertTrue(fresh.cards.all { !it.isFaceUp && !it.isMatched })
        assertEquals(PlayerId.ONE, fresh.currentPlayer)
    }
}
