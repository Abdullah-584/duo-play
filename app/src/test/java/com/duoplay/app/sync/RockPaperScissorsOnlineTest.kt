package com.duoplay.app.sync

import com.duoplay.app.domain.engine.RockPaperScissorsEngine
import com.duoplay.app.domain.engine.RpsChoice
import com.duoplay.app.domain.engine.RpsThrow
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RockPaperScissorsOnlineTest {

    private val engine = RockPaperScissorsEngine()

    @Test
    fun throwJsonRoundTripForEveryChoiceRoundAndPlayer() {
        for (choice in RpsChoice.entries) {
            for (round in 0..4) {
                for (player in PlayerId.entries) {
                    val throwMove = RpsThrow(player, round, choice)
                    assertEquals(throwMove, engine.moveFromJson(engine.moveToJson(throwMove)))
                }
            }
        }
        assertEquals(
            """{"type":"throw","player":"ONE","round":0,"choice":"ROCK"}""",
            engine.throwToJson(RpsThrow(PlayerId.ONE, 0, RpsChoice.ROCK)),
        )
    }

    @Test
    fun throwFromJsonRejectsMalformedPayloads() {
        assertNull(engine.moveFromJson("not json"))
        assertNull(engine.moveFromJson(""))
        assertNull(engine.moveFromJson("{}"))
        assertNull(engine.moveFromJson("""{"type":"move","player":"ONE","round":0,"choice":"ROCK"}"""))
        assertNull(engine.moveFromJson("""{"type":"throw","player":"THREE","round":0,"choice":"ROCK"}"""))
        assertNull(engine.moveFromJson("""{"type":"throw","round":0,"choice":"ROCK"}"""))
        assertNull(engine.moveFromJson("""{"type":"throw","player":"ONE","round":7,"choice":"ROCK"}"""))
        assertNull(engine.moveFromJson("""{"type":"throw","player":"ONE","round":-1,"choice":"ROCK"}"""))
        assertNull(engine.moveFromJson("""{"type":"throw","player":"ONE","round":0,"choice":"LIZARD"}"""))
        assertNull(engine.moveFromJson("""{"type":"throw","player":"ONE","round":0,"choice":"rock"}"""))
        assertNull(engine.moveFromJson("""{"type":"throw","player":"ONE","round":0}"""))
    }

    @Test
    fun roundResolvesInPlayerOrderNeverArrivalOrder() {
        // Player TWO throws first; the round still resolves with
        // Player One's throw first, so PAPER (Two) beats ROCK (One).
        val throws = listOf(
            RpsThrow(PlayerId.TWO, 0, RpsChoice.PAPER),
            RpsThrow(PlayerId.ONE, 0, RpsChoice.ROCK),
        )
        val state = engine.replayThrows(throws, bestOf = 5)
        assertEquals(listOf(PlayerId.TWO), state.rounds)
        assertEquals(0, state.scoreOne)
        assertEquals(1, state.scoreTwo)
    }

    @Test
    fun oneThrowOnlyDoesNotResolveRound() {
        val state = engine.replayThrows(
            listOf(RpsThrow(PlayerId.ONE, 0, RpsChoice.ROCK)),
            bestOf = 5,
        )
        assertTrue(state.rounds.isEmpty())
        assertEquals(0, state.scoreOne)
        assertEquals(0, state.scoreTwo)
    }

    @Test
    fun duplicateThrowFromSamePlayerIsIgnored() {
        val state = engine.replayThrows(
            listOf(
                RpsThrow(PlayerId.ONE, 0, RpsChoice.ROCK),
                RpsThrow(PlayerId.ONE, 0, RpsChoice.PAPER),
                RpsThrow(PlayerId.TWO, 0, RpsChoice.SCISSORS),
            ),
            bestOf = 5,
        )
        // The first throw (ROCK) stands and beats SCISSORS.
        assertEquals(listOf(PlayerId.ONE), state.rounds)
        assertEquals(1, state.scoreOne)
    }

    @Test
    fun outOfOrderRoundsApplyInRoundOrder() {
        val throws = listOf(
            RpsThrow(PlayerId.ONE, 1, RpsChoice.PAPER),
            RpsThrow(PlayerId.TWO, 1, RpsChoice.ROCK),
            RpsThrow(PlayerId.ONE, 0, RpsChoice.ROCK),
            RpsThrow(PlayerId.TWO, 0, RpsChoice.SCISSORS),
        )
        val state = engine.replayThrows(throws, bestOf = 5)
        assertEquals(listOf(PlayerId.ONE, PlayerId.ONE), state.rounds)
    }

    @Test
    fun seriesDecidedEarlyIgnoresLaterThrows() {
        val throws = listOf(
            RpsThrow(PlayerId.ONE, 0, RpsChoice.ROCK),
            RpsThrow(PlayerId.TWO, 0, RpsChoice.SCISSORS),
            RpsThrow(PlayerId.ONE, 1, RpsChoice.ROCK),
            RpsThrow(PlayerId.TWO, 1, RpsChoice.SCISSORS),
            RpsThrow(PlayerId.ONE, 2, RpsChoice.ROCK),
            RpsThrow(PlayerId.TWO, 2, RpsChoice.SCISSORS),
            RpsThrow(PlayerId.ONE, 3, RpsChoice.SCISSORS),
            RpsThrow(PlayerId.TWO, 3, RpsChoice.ROCK),
            RpsThrow(PlayerId.ONE, 4, RpsChoice.SCISSORS),
            RpsThrow(PlayerId.TWO, 4, RpsChoice.ROCK),
        )
        val state = engine.replayThrows(throws, bestOf = 5)
        assertEquals(3, state.rounds.size)
        assertEquals(3, state.scoreOne)
        assertEquals(0, state.scoreTwo)
        assertEquals(PlayerId.ONE, engine.winner(state))
    }

    /** A full best-of-5 series both devices fold from the same ordered move list. */
    private fun seriesMoveList(): List<String> = listOf(
        RpsThrow(PlayerId.ONE, 0, RpsChoice.ROCK) to RpsThrow(PlayerId.TWO, 0, RpsChoice.SCISSORS),
        RpsThrow(PlayerId.ONE, 1, RpsChoice.PAPER) to RpsThrow(PlayerId.TWO, 1, RpsChoice.ROCK),
        RpsThrow(PlayerId.ONE, 2, RpsChoice.SCISSORS) to RpsThrow(PlayerId.TWO, 2, RpsChoice.ROCK),
        RpsThrow(PlayerId.ONE, 3, RpsChoice.ROCK) to RpsThrow(PlayerId.TWO, 3, RpsChoice.ROCK),
        RpsThrow(PlayerId.ONE, 4, RpsChoice.PAPER) to RpsThrow(PlayerId.TWO, 4, RpsChoice.SCISSORS),
    ).flatMap { (one, two) -> listOf(engine.throwToJson(one), engine.throwToJson(two)) }

    private fun replay(moveList: List<String>) =
        engine.replayThrows(moveList.mapNotNull { engine.moveFromJson(it) }, bestOf = 5)

    @Test
    fun twoDeviceSimulationReachesIdenticalSeries() {
        val moves = seriesMoveList()
        val deviceA = replay(moves)
        val deviceB = replay(moves)
        // One wins rounds 0 and 1, Two wins rounds 2 and 4, round 3 ties.
        assertEquals(2, deviceA.scoreOne)
        assertEquals(2, deviceA.scoreTwo)
        assertEquals(deviceA, deviceB)
        assertEquals(5, deviceA.rounds.size)
        assertNull(engine.winner(deviceA))
        assertTrue(engine.isDraw(deviceA))
    }

    @Test
    fun replayFromFreshIsPureAndNeverDoubleCounts() {
        val moves = seriesMoveList()
        assertEquals(replay(moves), replay(moves))
        assertEquals(replay(moves), replay(moves))
        // A prefix replay (first 2 rounds) scores only those rounds,
        // and replaying the full list afterwards gives the full
        // result, not the prefix plus the full list.
        val prefix = moves.take(4)
        val prefixReplay = replay(prefix)
        assertEquals(2, prefixReplay.scoreOne)
        assertEquals(0, prefixReplay.scoreTwo)
        assertEquals(2, prefixReplay.rounds.size)
        assertFalse(engine.isDraw(prefixReplay))
        assertEquals(2, replay(moves).scoreOne)
        assertEquals(2, replay(moves).scoreTwo)
    }
}
