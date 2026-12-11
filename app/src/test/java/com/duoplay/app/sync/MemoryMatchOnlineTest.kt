package com.duoplay.app.sync

import com.duoplay.app.domain.engine.MemoryMatchEngine
import com.duoplay.app.domain.engine.MemoryMove
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryMatchOnlineTest {

    private val engine = MemoryMatchEngine()

    @Test
    fun moveToJsonFormat() {
        assertEquals("""{"type":"flip","index":5}""", engine.moveToJson(MemoryMove(5)))
        assertEquals("""{"type":"flip","index":0}""", engine.moveToJson(MemoryMove(0)))
    }

    @Test
    fun moveFromJsonRoundTripForEveryCard() {
        for (index in 0..15) {
            val move = MemoryMove(index)
            assertEquals(move, engine.moveFromJson(engine.moveToJson(move)))
        }
    }

    @Test
    fun moveFromJsonRejectsMalformedPayloads() {
        assertNull(engine.moveFromJson("not json"))
        assertNull(engine.moveFromJson(""))
        assertNull(engine.moveFromJson("{}"))
        assertNull(engine.moveFromJson("""{"type":"flip"}"""))
        assertNull(engine.moveFromJson("""{"type":"flip","index":"3"}"""))
        assertNull(engine.moveFromJson("""{"type":"flip","index":16}"""))
        assertNull(engine.moveFromJson("""{"type":"flip","index":-1}"""))
        assertNull(engine.moveFromJson("""{"type":"flip","index":2.5}"""))
        assertNull(engine.moveFromJson("""{"index":3}"""))
        assertNull(engine.moveFromJson("""{"type":"setup","seed":1,"pairs":8}"""))
    }

    @Test
    fun setupRoundTrip() {
        val json = engine.setupToJson(123456789L, 8)
        assertEquals(123456789L to 8, engine.setupFromJson(json))
    }

    @Test
    fun sameSeedGivesTheSameBoard() {
        val first = engine.newGame(pairCount = 8, seed = 42L)
        val second = engine.newGame(pairCount = 8, seed = 42L)
        assertEquals(first.cards.map { it.pairId }, second.cards.map { it.pairId })
        val other = engine.newGame(pairCount = 8, seed = 43L)
        assertNotEquals(first.cards.map { it.pairId }, other.cards.map { it.pairId })
    }

    @Test
    fun setupFromJsonRejectsMalformedPayloads() {
        assertNull(engine.setupFromJson("not json"))
        assertNull(engine.setupFromJson(""))
        assertNull(engine.setupFromJson("""{"type":"setup"}"""))
        assertNull(engine.setupFromJson("""{"type":"setup","seed":"x","pairs":8}"""))
        assertNull(engine.setupFromJson("""{"type":"setup","seed":1}"""))
        assertNull(engine.setupFromJson("""{"type":"setup","seed":1,"pairs":0}"""))
        assertNull(engine.setupFromJson("""{"type":"setup","seed":1,"pairs":99}"""))
        assertNull(engine.setupFromJson("""{"type":"flip","index":3}"""))
    }

    @Test
    fun matchingAPairKeepsTheTurn() {
        val seed = 7L
        var state = engine.newGame(pairCount = 8, seed = seed)
        val pair = state.cards.mapIndexed { index, card -> index to card.pairId }
            .groupBy({ it.second }, { it.first })
            .values.first { it.size == 2 }
        state = engine.applyMove(state, MemoryMove(pair[0]))
        state = engine.applyMove(state, MemoryMove(pair[1]))
        assertEquals(1, state.scoreOne)
        assertEquals(PlayerId.ONE, state.currentPlayer)
        assertTrue(state.cards[pair[0]].isMatched)
        assertTrue(state.cards[pair[1]].isMatched)
    }

    @Test
    fun mismatchingPassesTheTurn() {
        val seed = 7L
        var state = engine.newGame(pairCount = 8, seed = seed)
        val first = state.cards.indices.first { state.cards[it].pairId == 0 }
        val other = state.cards.indices.first { state.cards[it].pairId != 0 }
        state = engine.applyMove(state, MemoryMove(first))
        state = engine.applyMove(state, MemoryMove(other))
        assertEquals(0, state.scoreOne)
        assertEquals(PlayerId.TWO, state.currentPlayer)
    }

    @Test
    fun foldingPartnerFlipsInOrderReachesTheSameStateOnBothSides() {
        val seed = 11L
        val jsonMoves = listOf(engine.setupToJson(seed, 8))
        val probe = engine.newGame(pairCount = 8, seed = seed)
        val pair = probe.cards.mapIndexed { index, card -> index to card.pairId }
            .groupBy({ it.second }, { it.first })
            .values.first { it.size == 2 }
        val flips = listOf(MemoryMove(pair[0]), MemoryMove(pair[1]))
        val allJson = jsonMoves + flips.map { engine.moveToJson(it) }
        fun replay(): com.duoplay.app.domain.engine.MemoryMatchState {
            var next: com.duoplay.app.domain.engine.MemoryMatchState? = null
            for (json in allJson) {
                val setup = engine.setupFromJson(json)
                if (setup != null) {
                    next = engine.newGame(pairCount = setup.second, seed = setup.first)
                    continue
                }
                val move = engine.moveFromJson(json) ?: continue
                next = engine.applyMove(next!!, move)
            }
            return next!!
        }
        val sideA = replay()
        val sideB = replay()
        assertEquals(sideA, sideB)
        assertEquals(1, sideA.scoreOne)
        assertEquals(PlayerId.ONE, sideA.currentPlayer)
    }

    @Test
    fun replayFromFreshReproducesTheIncrementalBoard() {
        val seed = 11L
        val setupJson = engine.setupToJson(seed, 8)
        val probe = engine.newGame(pairCount = 8, seed = seed)
        val pair = probe.cards.mapIndexed { index, card -> index to card.pairId }
            .groupBy({ it.second }, { it.first })
            .values.first { it.size == 2 }
        val remaining = probe.cards.indices.filter { it !in pair }
        val first = remaining[0]
        val other = remaining.first { probe.cards[it].pairId != probe.cards[first].pairId }
        val flipJsons = listOf(
            MemoryMove(pair[0]), MemoryMove(pair[1]),
            MemoryMove(first), MemoryMove(other),
        ).map { engine.moveToJson(it) }
        // Incremental play from the seeded board.
        var incremental = engine.newGame(pairCount = 8, seed = seed)
        for (json in flipJsons) {
            incremental = engine.applyMove(incremental, engine.moveFromJson(json)!!)
        }
        // Replay of setup plus flips from a fresh game.
        val setup = engine.setupFromJson(setupJson)!!
        var replayed = engine.newGame(pairCount = setup.second, seed = setup.first)
        for (json in flipJsons) {
            replayed = engine.applyMove(replayed, engine.moveFromJson(json)!!)
        }
        assertEquals(incremental, replayed)
        assertEquals(1, replayed.scoreOne)
        assertEquals(PlayerId.TWO, replayed.currentPlayer)
        // Replaying the same list a second time from fresh gives the
        // identical board again.
        var replayedAgain = engine.newGame(pairCount = setup.second, seed = setup.first)
        for (json in flipJsons) {
            replayedAgain = engine.applyMove(replayedAgain, engine.moveFromJson(json)!!)
        }
        assertEquals(incremental, replayedAgain)
    }
}
