package com.duoplay.app.sync

import com.duoplay.app.domain.engine.BingoEngine
import com.duoplay.app.domain.engine.BingoEngine.BingoClaimKind
import com.duoplay.app.domain.engine.BingoEngine.BingoOnlineMove
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class BingoOnlineTest {

    private val engine = BingoEngine()
    private val seed = 12345L

    @Test
    fun setupJsonRoundTrip() {
        val move = BingoOnlineMove.Setup(seed)
        assertEquals("""{"type":"setup","seed":12345}""", engine.moveToJson(move))
        assertEquals(move, engine.moveFromJson(engine.moveToJson(move)))
    }

    @Test
    fun drawJsonRoundTrip() {
        val move = BingoOnlineMove.Draw(42)
        assertEquals("""{"type":"draw","number":42}""", engine.moveToJson(move))
        assertEquals(move, engine.moveFromJson(engine.moveToJson(move)))
    }

    @Test
    fun claimJsonRoundTripForBothKindsAndPlayers() {
        for (kind in BingoClaimKind.entries) {
            for (player in PlayerId.entries) {
                val move = BingoOnlineMove.Claim(kind, player)
                assertEquals(move, engine.moveFromJson(engine.moveToJson(move)))
            }
        }
        assertEquals(
            """{"type":"claim","kind":"line","player":1}""",
            engine.moveToJson(BingoOnlineMove.Claim(BingoClaimKind.LINE, PlayerId.ONE)),
        )
        assertEquals(
            """{"type":"claim","kind":"fullhouse","player":2}""",
            engine.moveToJson(BingoOnlineMove.Claim(BingoClaimKind.FULL_HOUSE, PlayerId.TWO)),
        )
    }

    @Test
    fun moveFromJsonRejectsMalformedPayloads() {
        assertNull(engine.moveFromJson("not json"))
        assertNull(engine.moveFromJson(""))
        assertNull(engine.moveFromJson("{}"))
        assertNull(engine.moveFromJson("""{"type":"setup"}"""))
        assertNull(engine.moveFromJson("""{"type":"setup","seed":"x"}"""))
        assertNull(engine.moveFromJson("""{"type":"draw"}"""))
        assertNull(engine.moveFromJson("""{"type":"draw","number":0}"""))
        assertNull(engine.moveFromJson("""{"type":"draw","number":76}"""))
        assertNull(engine.moveFromJson("""{"type":"draw","number":"x"}"""))
        assertNull(engine.moveFromJson("""{"type":"claim","kind":"line"}"""))
        assertNull(engine.moveFromJson("""{"type":"claim","kind":"row","player":1}"""))
        assertNull(engine.moveFromJson("""{"type":"claim","kind":"line","player":3}"""))
        assertNull(engine.moveFromJson("""{"type":"claim","kind":"line","player":0}"""))
        assertNull(engine.moveFromJson("""{"type":"unknown","number":1}"""))
    }

    @Test
    fun cardsForSeedAreDeterministicAndDifferent() {
        val (oneA, twoA) = engine.cardsForSeed(seed)
        val (oneB, twoB) = engine.cardsForSeed(seed)
        assertEquals(oneA, oneB)
        assertEquals(twoA, twoB)
        assertNotEquals(oneA.numbers, twoA.numbers)
        val (oneC, _) = engine.cardsForSeed(seed + 1)
        assertNotEquals(oneA.numbers, oneC.numbers)
    }

    @Test
    fun drawOrderIsDeterministicAndMatchesSequentialDraws() {
        val order = engine.drawOrder(seed)
        assertEquals(75, order.size)
        assertEquals((1..75).toSet(), order.toSet())
        assertEquals(order, engine.drawOrder(seed))
        assertNotEquals(order, engine.drawOrder(seed + 1))
        // The same order sequential drawNumber calls with one Random(seed) produce.
        val random = Random(seed)
        val drawn = mutableSetOf<Int>()
        val sequential = mutableListOf<Int>()
        while (drawn.size < 75) {
            val number = engine.drawNumber(drawn, random)
            drawn += number
            sequential += number
        }
        assertEquals(sequential, order)
    }

    @Test
    fun nextDrawFollowsDrawOrder() {
        val order = engine.drawOrder(seed)
        assertEquals(order[0], engine.nextDraw(seed, emptySet()))
        assertEquals(order[3], engine.nextDraw(seed, order.take(3).toSet()))
        assertNull(engine.nextDraw(seed, order.toSet()))
    }

    @Test
    fun pointsForClaim() {
        assertEquals(1, engine.pointsForClaim(BingoClaimKind.LINE))
        assertEquals(2, engine.pointsForClaim(BingoClaimKind.FULL_HOUSE))
    }

    /** Builds a full online game: setup, draws until a card completes, then its claim. */
    private fun buildGameMoves(): Triple<List<String>, PlayerId, BingoClaimKind> {
        val (cardOne, cardTwo) = engine.cardsForSeed(seed)
        var c1 = cardOne
        var c2 = cardTwo
        val moves = mutableListOf(engine.setupJson(seed))
        for (number in engine.drawOrder(seed)) {
            moves += engine.drawJson(number)
            c1 = engine.mark(c1, number)
            c2 = engine.mark(c2, number)
            val kindOne = when {
                engine.hasFullHouse(c1) -> BingoClaimKind.FULL_HOUSE
                engine.hasLine(c1) -> BingoClaimKind.LINE
                else -> null
            }
            val kindTwo = when {
                engine.hasFullHouse(c2) -> BingoClaimKind.FULL_HOUSE
                engine.hasLine(c2) -> BingoClaimKind.LINE
                else -> null
            }
            if (kindOne != null) {
                moves += engine.claimJson(kindOne, PlayerId.ONE)
                return Triple(moves, PlayerId.ONE, kindOne)
            }
            if (kindTwo != null) {
                moves += engine.claimJson(kindTwo, PlayerId.TWO)
                return Triple(moves, PlayerId.TWO, kindTwo)
            }
        }
        throw AssertionError("No card ever completed in 75 draws")
    }

    @Test
    fun twoDevicesFoldingSameMovesReachIdenticalState() {
        val (moves, winner, kind) = buildGameMoves()
        val deviceA = engine.foldOnlineMoves(moves)
        val deviceB = engine.foldOnlineMoves(moves)
        assertEquals(deviceA, deviceB)
        assertEquals(seed, deviceA.seed)
        assertEquals(winner, deviceA.claimWinner)
        assertEquals(kind, deviceA.claimKind)
        assertTrue(deviceA.isOver)
        val expectedPoints = engine.pointsForClaim(kind)
        if (winner == PlayerId.ONE) {
            assertEquals(expectedPoints, deviceA.scoreOne)
            assertEquals(0, deviceA.scoreTwo)
        } else {
            assertEquals(0, deviceA.scoreOne)
            assertEquals(expectedPoints, deviceA.scoreTwo)
        }
        assertEquals(moves.size - 2, deviceA.drawn.size)
        assertTrue(deviceA.drawn.isNotEmpty())
        assertTrue(deviceA.cardOne?.let { engine.markedCount(it) } ?: 0 > 0)
        assertTrue(deviceA.cardTwo?.let { engine.markedCount(it) } ?: 0 > 0)
    }

    @Test
    fun claimBeforeAnyLineIsIgnored() {
        val moves = listOf(
            engine.setupJson(seed),
            engine.claimJson(BingoClaimKind.LINE, PlayerId.ONE),
            engine.drawJson(engine.drawOrder(seed)[0]),
        )
        val state = engine.foldOnlineMoves(moves)
        assertNull(state.claimWinner)
        assertEquals(false, state.isOver)
    }

    @Test
    fun replayFromFreshReproducesSameState() {
        // Regression (Group A): replaying the whole ordered move list
        // from a fresh state must reproduce the same state, scores and
        // winner — re-applying moves onto current state is not a no-op.
        val (moves, winner, kind) = buildGameMoves()
        val firstReplay = engine.foldOnlineMoves(moves)
        val secondReplay = engine.foldOnlineMoves(moves)
        assertEquals(firstReplay, secondReplay)
        assertEquals(winner, secondReplay.claimWinner)
        assertEquals(kind, secondReplay.claimKind)
        // Replaying the list with its own moves appended again (as a
        // rejoin or a redelivery would) changes nothing: duplicate
        // draws and the late second claim are ignored.
        val replayedWithDuplicates = engine.foldOnlineMoves(moves + moves.drop(1))
        assertEquals(firstReplay, replayedWithDuplicates)
        // A fold of a prefix, then a fold of the full list from fresh,
        // agrees with the full fold: no state leaks between replays.
        val prefix = engine.foldOnlineMoves(moves.dropLast(1))
        assertNull(prefix.claimWinner)
        assertEquals(firstReplay, engine.foldOnlineMoves(moves))
    }

    @Test
    fun setupAfterFirstIsIgnoredAndMalformedMovesSkipped() {
        val moves = listOf(
            engine.setupJson(seed),
            "not json",
            engine.setupJson(999L),
            engine.drawJson(engine.drawOrder(seed)[0]),
            """{"type":"draw","number":999}""",
        )
        val state = engine.foldOnlineMoves(moves)
        assertEquals(seed, state.seed)
        assertEquals(1, state.drawn.size)
        assertEquals(engine.drawOrder(seed)[0], state.lastDrawn)
    }
}
