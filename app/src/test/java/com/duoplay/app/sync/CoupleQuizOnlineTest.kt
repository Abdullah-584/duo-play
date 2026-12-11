package com.duoplay.app.sync

import com.duoplay.app.data.content.CoupleQuizBank
import com.duoplay.app.domain.engine.CoupleQuizEngine
import com.duoplay.app.domain.engine.CoupleQuizEngine.CoupleQuizOnlineMove
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoupleQuizOnlineTest {

    private val engine = CoupleQuizEngine()
    private val seed = 987654321L

    @Test
    fun setupJsonRoundTrip() {
        val move = CoupleQuizOnlineMove.Setup(seed, 10)
        assertEquals("""{"type":"setup","seed":987654321,"count":10}""", engine.moveToJson(move))
        assertEquals(move, engine.moveFromJson(engine.moveToJson(move)))
    }

    @Test
    fun answerJsonRoundTrip() {
        val move = CoupleQuizOnlineMove.Answer(3, 2, PlayerId.TWO)
        assertEquals("""{"type":"answer","q":3,"choice":2,"player":2}""", engine.moveToJson(move))
        assertEquals(move, engine.moveFromJson(engine.moveToJson(move)))
        val first = CoupleQuizOnlineMove.Answer(0, 0, PlayerId.ONE)
        assertEquals(first, engine.moveFromJson(engine.moveToJson(first)))
    }

    @Test
    fun moveFromJsonRejectsMalformedPayloads() {
        assertNull(engine.moveFromJson("not json"))
        assertNull(engine.moveFromJson(""))
        assertNull(engine.moveFromJson("{}"))
        assertNull(engine.moveFromJson("""{"type":"setup","seed":1}"""))
        assertNull(engine.moveFromJson("""{"type":"setup","seed":1,"count":0}"""))
        assertNull(engine.moveFromJson("""{"type":"setup","seed":1,"count":61}"""))
        assertNull(engine.moveFromJson("""{"type":"setup","seed":"x","count":10}"""))
        assertNull(engine.moveFromJson("""{"type":"answer","q":60,"choice":1,"player":1}"""))
        assertNull(engine.moveFromJson("""{"type":"answer","q":-1,"choice":1,"player":1}"""))
        assertNull(engine.moveFromJson("""{"type":"answer","q":0,"choice":4,"player":1}"""))
        assertNull(engine.moveFromJson("""{"type":"answer","q":0,"choice":-1,"player":1}"""))
        assertNull(engine.moveFromJson("""{"type":"answer","q":0,"choice":1,"player":3}"""))
        assertNull(engine.moveFromJson("""{"type":"answer","q":0,"choice":1}"""))
        assertNull(engine.moveFromJson("""{"type":"unknown","q":0}"""))
    }

    @Test
    fun questionsForIsDeterministicFromSeed() {
        val first = engine.questionsFor(seed, 10)
        val second = engine.questionsFor(seed, 10)
        assertEquals(first.map { it.id }, second.map { it.id })
        assertEquals(10, first.size)
        assertEquals(first.map { it.id }.toSet().size, 10)
        assertTrue(first.all { it in CoupleQuizBank.questions })
        val otherSeed = engine.questionsFor(seed + 1, 10)
        assertNotEquals(first.map { it.id }, otherSeed.map { it.id })
        assertEquals(5, engine.questionsFor(seed, 5).size)
    }

    @Test
    fun twoDevicesFoldingSameMovesReachIdenticalScores() {
        val questions = engine.questionsFor(seed, 10)
        val moves = mutableListOf(engine.setupJson(seed, 10))
        // Player ONE answers every question correctly; player TWO
        // always picks option 0. Moves arrive interleaved.
        for (q in questions.indices) {
            moves += engine.answerJson(q, 0, PlayerId.TWO)
            moves += engine.answerJson(q, questions[q].correctIndex, PlayerId.ONE)
        }
        val deviceA = engine.foldOnlineMoves(moves)
        val deviceB = engine.foldOnlineMoves(moves)
        assertEquals(deviceA, deviceB)
        assertEquals(seed, deviceA.seed)
        assertEquals(questions.map { it.id }, deviceA.questions.map { it.id })
        assertTrue(deviceA.isComplete)
        val expectedOne = engine.score(questions.map { it.correctIndex }, questions)
        val expectedTwo = engine.score(List(10) { 0 }, questions)
        assertEquals(expectedOne to expectedTwo, deviceA.scores())
        assertEquals(10, expectedOne)
        assertEquals(expectedTwo, deviceA.scores().second)
        val expectedWinner = when {
            expectedOne > expectedTwo -> PlayerId.ONE
            expectedTwo > expectedOne -> PlayerId.TWO
            else -> null
        }
        assertEquals(expectedWinner, deviceA.winner)
    }

    @Test
    fun scoresAreZeroUntilBothPlayersFinish() {
        val questions = engine.questionsFor(seed, 10)
        val moves = mutableListOf(engine.setupJson(seed, 10))
        for (q in questions.indices) {
            moves += engine.answerJson(q, questions[q].correctIndex, PlayerId.ONE)
        }
        val state = engine.foldOnlineMoves(moves)
        assertTrue(!state.isComplete)
        assertEquals(0 to 0, state.scores())
        assertNull(state.winner)
        assertEquals(questions.size, state.answersOne.count { it != null })
        assertEquals(0, state.answersTwo.count { it != null })
    }

    @Test
    fun answersStaySeparatePerPlayer() {
        // The fold keeps each player's answers apart, which is what
        // lets the screen hide the partner's answer to a question
        // until you have answered it yourself.
        val moves = listOf(
            engine.setupJson(seed, 10),
            engine.answerJson(0, 2, PlayerId.ONE),
            engine.answerJson(0, 1, PlayerId.TWO),
            engine.answerJson(1, 0, PlayerId.TWO),
        )
        val state = engine.foldOnlineMoves(moves)
        assertEquals(2, state.answersOne[0])
        assertEquals(1, state.answersTwo[0])
        assertNull(state.answersOne[1])
        assertEquals(0, state.answersTwo[1])
    }

    @Test
    fun answersBeforeSetupAreIgnored() {
        val moves = listOf(
            engine.answerJson(0, 1, PlayerId.ONE),
            engine.setupJson(seed, 10),
            engine.answerJson(0, 1, PlayerId.ONE),
        )
        val state = engine.foldOnlineMoves(moves)
        assertEquals(1, state.answersOne[0])
    }

    @Test
    fun replayFromFreshReproducesSameState() {
        // Regression (Group A): replaying the whole ordered move list
        // from a fresh state must reproduce the same state, scores and
        // winner — re-applying moves onto current state is not a no-op.
        val questions = engine.questionsFor(seed, 10)
        val moves = mutableListOf(engine.setupJson(seed, 10))
        for (q in questions.indices) {
            moves += engine.answerJson(q, questions[q].correctIndex, PlayerId.ONE)
            moves += engine.answerJson(q, 0, PlayerId.TWO)
        }
        val firstReplay = engine.foldOnlineMoves(moves)
        val secondReplay = engine.foldOnlineMoves(moves)
        assertEquals(firstReplay, secondReplay)
        assertEquals(firstReplay.scores(), secondReplay.scores())
        assertEquals(firstReplay.winner, secondReplay.winner)
        // Replaying the list with its own moves appended again changes
        // nothing: the first answer per player per question wins, so a
        // redelivered answer (even with a different choice) is ignored.
        val changedAnswer = engine.answerJson(0, (questions[0].correctIndex + 1) % 4, PlayerId.ONE)
        val replayedWithDuplicates = engine.foldOnlineMoves(moves + moves.drop(1) + changedAnswer)
        assertEquals(firstReplay, replayedWithDuplicates)
        // A prefix fold followed by a full fresh fold agrees with the
        // full fold: no state leaks between replays.
        val prefix = engine.foldOnlineMoves(moves.take(5))
        assertTrue(!prefix.isComplete)
        assertEquals(firstReplay, engine.foldOnlineMoves(moves))
    }
}
