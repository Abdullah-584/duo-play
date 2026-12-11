package com.duoplay.app.sync

import com.duoplay.app.domain.engine.OnlineSetup
import com.duoplay.app.domain.engine.QuizAnswer
import com.duoplay.app.domain.engine.QuizDuelEngine
import com.duoplay.app.domain.engine.SimultaneousSync
import com.duoplay.app.domain.engine.SimultaneousSyncState
import com.duoplay.app.domain.engine.SubmitResult
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuizDuelOnlineTest {

    private val engine = QuizDuelEngine()
    private val seed = 98765L

    @Test
    fun setupJsonRoundTrip() {
        val setup = engine.setupFromJson(engine.setupToJson(seed, 10))
        assertEquals(seed, setup?.seed)
        assertEquals(10, setup?.count)
    }

    @Test
    fun setupJsonForMatchIsDeterministicPerMatchId() {
        val first = engine.setupJsonForMatch("match-abc", 10)
        val second = engine.setupJsonForMatch("match-abc", 10)
        assertEquals(first, second)
        val other = engine.setupJsonForMatch("match-def", 10)
        assertNotEquals(first, other)
        assertEquals(OnlineSetup.seedForMatch("match-abc"), engine.setupFromJson(first)?.seed)
    }

    @Test
    fun sameSeedGivesSameQuestionsOnBothSides() {
        val deviceA = engine.questionsForAll(10, seed)
        val deviceB = engine.questionsForAll(10, seed)
        assertEquals(deviceA.map { it.id }, deviceB.map { it.id })
        val otherSeed = engine.questionsForAll(10, seed + 1)
        assertNotEquals(deviceA.map { it.id }, otherSeed.map { it.id })
    }

    @Test
    fun answerJsonRoundTrip() {
        val answer = QuizAnswer(PlayerId.TWO, 3, 2, 1234L)
        assertEquals(answer, engine.moveFromJson(engine.moveToJson(answer)))
        assertEquals(
            """{"type":"answer","player":"ONE","q":0,"choice":1,"ms":500}""",
            engine.answerToJson(QuizAnswer(PlayerId.ONE, 0, 1, 500L)),
        )
    }

    @Test
    fun answerFromJsonRejectsMalformedPayloads() {
        assertNull(engine.moveFromJson("not json"))
        assertNull(engine.moveFromJson(""))
        assertNull(engine.moveFromJson("{}"))
        assertNull(engine.moveFromJson("""{"type":"move","player":"ONE","q":0,"choice":1,"ms":500}"""))
        assertNull(engine.moveFromJson("""{"type":"answer","player":"THREE","q":0,"choice":1,"ms":500}"""))
        assertNull(engine.moveFromJson("""{"type":"answer","q":0,"choice":1,"ms":500}"""))
        assertNull(engine.moveFromJson("""{"type":"answer","player":"ONE","q":-1,"choice":1,"ms":500}"""))
        assertNull(engine.moveFromJson("""{"type":"answer","player":"ONE","q":201,"choice":1,"ms":500}"""))
        assertNull(engine.moveFromJson("""{"type":"answer","player":"ONE","q":0,"choice":4,"ms":500}"""))
        assertNull(engine.moveFromJson("""{"type":"answer","player":"ONE","q":0,"choice":-1,"ms":500}"""))
        assertNull(engine.moveFromJson("""{"type":"answer","player":"ONE","q":0,"choice":1,"ms":-5}"""))
        assertNull(engine.moveFromJson("""{"type":"answer","player":"ONE","q":0,"choice":1}"""))
    }

    @Test
    fun numericStringsParseLikeTicTacToe() {
        // kotlinx intOrNull parses a numeric string, the same leniency
        // TicTacToeEngine and OnlineSetup already have; a non-numeric
        // string is still rejected (see the test above).
        assertEquals(
            QuizAnswer(PlayerId.ONE, 0, 1, 500L),
            engine.moveFromJson("""{"type":"answer","player":"ONE","q":0,"choice":"1","ms":500}"""),
        )
    }

    @Test
    fun setupFromJsonRejectsMalformedPayloads() {
        assertNull(engine.setupFromJson("not json"))
        assertNull(engine.setupFromJson("{}"))
        assertNull(engine.setupFromJson("""{"type":"move","seed":1,"count":10}"""))
        assertNull(engine.setupFromJson("""{"type":"setup","count":10}"""))
        assertNull(engine.setupFromJson("""{"type":"setup","seed":1}"""))
        assertNull(engine.setupFromJson("""{"type":"setup","seed":1,"count":0}"""))
        assertNull(engine.setupFromJson("""{"type":"setup","seed":1,"count":202}"""))
    }

    @Test
    fun simultaneousSyncResolvesQuestionOnlyWithBothAnswersInPlayerOrder() {
        var state = SimultaneousSyncState<QuizAnswer>(playerOneId = "ONE", playerTwoId = "TWO")
        // Player TWO answers first; the round still resolves in player order.
        state = (SimultaneousSync.submit(
            state, 0, "TWO", QuizAnswer(PlayerId.TWO, 0, 1, 2500L),
        ) as SubmitResult.Waiting).state
        assertFalse(SimultaneousSync.isResolved(state, 0))
        val resolved = SimultaneousSync.submit(
            state, 0, "ONE", QuizAnswer(PlayerId.ONE, 0, 2, 1200L),
        ) as SubmitResult.Resolved
        assertEquals(PlayerId.ONE, resolved.playerOneValue.player)
        assertEquals(PlayerId.TWO, resolved.playerTwoValue.player)
        // A duplicate answer from the same player is ignored.
        val duplicate = SimultaneousSync.submit(
            resolved.state, 0, "ONE", QuizAnswer(PlayerId.ONE, 0, 0, 100L),
        )
        assertTrue(duplicate is SubmitResult.Ignored)
    }

    /** The ordered move list both devices fold: setup first, then one answer per player per question. */
    private fun duelMoveList(): List<String> {
        val questions = engine.questionsForAll(10, seed)
        val moves = mutableListOf(engine.setupToJson(seed, 10))
        for (q in 0..9) {
            val correct = questions[q].correctIndex
            val oneChoice = if (q % 2 == 0) correct else (correct + 1) % 4
            moves += engine.answerToJson(QuizAnswer(PlayerId.ONE, q, oneChoice, 1200L))
            moves += engine.answerToJson(QuizAnswer(PlayerId.TWO, q, correct, 2500L))
        }
        return moves
    }

    private fun replay(moveList: List<String>) =
        engine.replayAnswers(
            engine.questionsForAll(10, seed),
            moveList.mapNotNull { engine.moveFromJson(it) },
        )

    @Test
    fun twoDeviceSimulationReachesIdenticalScoresAndWinner() {
        val moves = duelMoveList()
        val deviceA = replay(moves)
        val deviceB = replay(moves)
        // Player One is correct on the 5 even questions at 1200 ms (880 each);
        // Player Two is correct on all 10 at 2500 ms (750 each).
        assertEquals(4400, deviceA.scoreOne)
        assertEquals(7500, deviceA.scoreTwo)
        assertEquals(deviceA, deviceB)
        assertTrue(deviceA.duelOver)
        assertEquals(PlayerId.TWO, engine.duelWinner(deviceA.scoreOne, deviceA.scoreTwo))
    }

    @Test
    fun replayFromFreshIsPureAndNeverDoubleCounts() {
        val moves = duelMoveList()
        // Replaying the same list again returns exactly the same result.
        assertEquals(replay(moves), replay(moves))
        assertEquals(replay(moves), replay(moves))
        // A prefix replay (first 4 questions) scores only those questions,
        // and replaying the full list afterwards gives the full result,
        // not the prefix plus the full list.
        val prefix = moves.take(1 + 4 * 2)
        val prefixReplay = replay(prefix)
        assertEquals(1760, prefixReplay.scoreOne)
        assertEquals(3000, prefixReplay.scoreTwo)
        assertFalse(prefixReplay.duelOver)
        assertEquals(4400, replay(moves).scoreOne)
        assertEquals(7500, replay(moves).scoreTwo)
    }

    @Test
    fun duplicateAnswerForSameQuestionIsIgnored() {
        val moves = duelMoveList().toMutableList()
        // Player One answers question 0 a second time with a different choice.
        moves += engine.answerToJson(QuizAnswer(PlayerId.ONE, 0, 0, 100L))
        assertEquals(4400, replay(moves).scoreOne)
        assertEquals(7500, replay(moves).scoreTwo)
    }
}
