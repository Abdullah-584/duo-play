package com.duoplay.app.sync

import com.duoplay.app.domain.engine.DrawAndGuessEngine
import com.duoplay.app.domain.engine.DrawAndGuessEngine.DrawOnlineMove
import com.duoplay.app.domain.engine.DrawAndGuessEngine.DrawOnlineStroke
import com.duoplay.app.domain.engine.OnlineSetup
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawAndGuessOnlineTest {

    private val engine = DrawAndGuessEngine()
    private val seed = OnlineSetup.seedForMatch("match-draw-1")

    private val stroke = DrawOnlineStroke(
        points = listOf(100f to 100f, 200f to 150f, 300f to 120f),
        colorArgb = -16777216,
        width = 8f,
    )

    @Test
    fun roundSetupJsonRoundTrip() {
        val move = DrawOnlineMove.RoundSetup(0, "cat")
        assertEquals("""{"type":"setup","round":0,"word":"cat"}""", engine.moveToJson(move))
        assertEquals(move, engine.moveFromJson(engine.moveToJson(move)))
        val spaced = DrawOnlineMove.RoundSetup(1, "ice cream")
        assertEquals(spaced, engine.moveFromJson(engine.moveToJson(spaced)))
    }

    @Test
    fun strokeJsonRoundTrip() {
        val move = DrawOnlineMove.Stroke(0, stroke)
        val json = engine.moveToJson(move)
        assertEquals(
            """{"type":"stroke","round":0,"points":[[100,100],[200,150],[300,120]],"color":-16777216,"width":8.0}""",
            json,
        )
        assertEquals(move, engine.moveFromJson(json))
    }

    @Test
    fun guessJsonRoundTrip() {
        val move = DrawOnlineMove.Guess(0, "cat", 42)
        assertEquals("""{"type":"guess","round":0,"text":"cat","secondsLeft":42}""", engine.moveToJson(move))
        assertEquals(move, engine.moveFromJson(engine.moveToJson(move)))
    }

    @Test
    fun moveFromJsonRejectsMalformedPayloads() {
        assertNull(engine.moveFromJson("not json"))
        assertNull(engine.moveFromJson(""))
        assertNull(engine.moveFromJson("{}"))
        // The match setup envelope is not a round payload.
        assertNull(engine.moveFromJson("""{"type":"setup","seed":123}"""))
        assertNull(engine.moveFromJson("""{"type":"setup","round":3,"word":"cat"}"""))
        assertNull(engine.moveFromJson("""{"type":"setup","round":0,"word":""}"""))
        assertNull(engine.moveFromJson("""{"type":"setup","round":0,"word":"zzznotaword"}"""))
        assertNull(engine.moveFromJson("""{"type":"setup","round":0}"""))
        assertNull(engine.moveFromJson("""{"type":"stroke","round":0,"points":[],"color":0,"width":8.0}"""))
        assertNull(engine.moveFromJson("""{"type":"stroke","round":0,"points":[[100,100]],"color":0,"width":0.5}"""))
        assertNull(engine.moveFromJson("""{"type":"stroke","round":0,"points":[[1001,100]],"color":0,"width":8.0}"""))
        assertNull(engine.moveFromJson("""{"type":"stroke","round":0,"points":[[100]],"color":0,"width":8.0}"""))
        assertNull(engine.moveFromJson("""{"type":"guess","round":0,"text":"","secondsLeft":10}"""))
        assertNull(engine.moveFromJson("""{"type":"guess","round":0,"text":"cat","secondsLeft":61}"""))
        assertNull(engine.moveFromJson("""{"type":"guess","round":0,"text":"cat","secondsLeft":-1}"""))
        assertNull(engine.moveFromJson("""{"type":"guess","round":0,"text":"cat"}"""))
        assertNull(engine.moveFromJson("""{"type":"unknown","round":0}"""))
    }

    @Test
    fun drawerSwapsEveryRound() {
        assertEquals(PlayerId.ONE, engine.drawerForRound(0))
        assertEquals(PlayerId.TWO, engine.drawerForRound(1))
        assertEquals(PlayerId.ONE, engine.drawerForRound(2))
        assertEquals(PlayerId.TWO, engine.guesserForRound(0))
        assertEquals(PlayerId.ONE, engine.guesserForRound(1))
    }

    @Test
    fun wordForRoundIsDeterministicFromSeed() {
        val word0 = engine.wordForRound(seed, 0)
        assertEquals(word0, engine.wordForRound(seed, 0))
        assertEquals(engine.wordForRound(seed, 1), engine.wordForRound(seed, 1))
        assertTrue(word0 in engine.wordBank)
        assertTrue(engine.wordForRound(seed, 1) in engine.wordBank)
    }

    @Test
    fun matchSetupSeedIsShared() {
        assertEquals(seed, OnlineSetup.seedForMatch("match-draw-1"))
        val envelope = OnlineSetup.buildSetupJsonForMatch("match-draw-1")
        assertEquals(seed, OnlineSetup.parseSetupJson(envelope)?.seed)
    }

    @Test
    fun twoDevicesFoldingSameMovesReachIdenticalState() {
        val word0 = engine.wordForRound(seed, 0)
        val word1 = engine.wordForRound(seed, 1)
        val word2 = engine.wordForRound(seed, 2)
        val moves = listOf(
            engine.roundSetupJson(0, word0),
            engine.strokeJson(0, stroke),
            engine.guessJson(0, "dog", 50),
            engine.guessJson(0, "  ${word0.uppercase()}  ", 37),
            engine.roundSetupJson(1, word1),
            engine.guessJson(1, word1, 50),
            engine.roundSetupJson(2, word2),
            engine.guessJson(2, "wrong", 10),
        )
        val deviceA = engine.foldOnlineMoves(moves, seed)
        val deviceB = engine.foldOnlineMoves(moves, seed)
        assertEquals(deviceA, deviceB)
        assertEquals(seed, deviceA.seed)
        // Round 0: guesser TWO solved with 37 seconds left: 100 + 37 * 10.
        val round0 = deviceA.rounds[0]!!
        assertEquals(word0, round0.word)
        assertEquals(listOf(stroke), round0.strokes)
        assertEquals(listOf("dog", word0.uppercase()), round0.guesses)
        assertEquals(PlayerId.TWO, round0.solvedBy)
        assertEquals(engine.scoreFor(37), round0.points)
        // Round 1: guesser ONE solved with 50 seconds left.
        assertEquals(PlayerId.ONE, deviceA.rounds[1]!!.solvedBy)
        assertEquals(engine.scoreFor(50), deviceA.rounds[1]!!.points)
        // Round 2: no correct guess, unsolved.
        assertNull(deviceA.rounds[2]!!.solvedBy)
        assertEquals(engine.scoreFor(50), deviceA.scoreOne)
        assertEquals(engine.scoreFor(37), deviceA.scoreTwo)
        // Round 2 is unsolved, so the game is not over and has no winner yet.
        assertNull(deviceA.winner)
        assertTrue(deviceA.scoreOne > deviceA.scoreTwo)
    }

    @Test
    fun correctGuessEndsRoundAndLaterGuessesIgnored() {
        val word0 = engine.wordForRound(seed, 0)
        val moves = listOf(
            engine.roundSetupJson(0, word0),
            engine.guessJson(0, word0, 40),
            engine.guessJson(0, word0, 59),
            engine.guessJson(0, "other", 59),
        )
        val state = engine.foldOnlineMoves(moves, seed)
        assertEquals(PlayerId.TWO, state.rounds[0]!!.solvedBy)
        assertEquals(engine.scoreFor(40), state.scoreTwo)
        assertEquals(listOf(word0), state.rounds[0]!!.guesses)
    }

    @Test
    fun strokesAndGuessesBeforeRoundSetupAreIgnored() {
        val moves = listOf(
            engine.strokeJson(0, stroke),
            engine.guessJson(0, "cat", 30),
            engine.roundSetupJson(0, "cat"),
            engine.strokeJson(0, stroke),
        )
        val state = engine.foldOnlineMoves(moves, seed)
        assertEquals(listOf(stroke), state.rounds[0]!!.strokes)
        assertTrue(state.rounds[0]!!.guesses.isEmpty())
    }

    @Test
    fun replayFromFreshReproducesSameState() {
        // Regression (Group A): replaying the whole ordered move list
        // from a fresh state must reproduce the same state, scores and
        // winner — re-applying moves onto current state is not a no-op
        // (a stroke would draw twice, a guess would score twice).
        val word0 = engine.wordForRound(seed, 0)
        val word1 = engine.wordForRound(seed, 1)
        val moves = listOf(
            engine.roundSetupJson(0, word0),
            engine.strokeJson(0, stroke),
            engine.guessJson(0, word0, 37),
            engine.roundSetupJson(1, word1),
            engine.guessJson(1, word1, 50),
        )
        val firstReplay = engine.foldOnlineMoves(moves, seed)
        val secondReplay = engine.foldOnlineMoves(moves, seed)
        assertEquals(firstReplay, secondReplay)
        assertEquals(engine.scoreFor(37), secondReplay.scoreTwo)
        assertEquals(engine.scoreFor(50), secondReplay.scoreOne)
        // Replaying the list with its own moves appended again changes
        // nothing: duplicate strokes draw once, duplicate correct
        // guesses do not score twice.
        val replayedWithDuplicates = engine.foldOnlineMoves(moves + moves, seed)
        assertEquals(firstReplay, replayedWithDuplicates)
        // A prefix fold followed by a full fresh fold agrees with the
        // full fold: no state leaks between replays.
        val prefix = engine.foldOnlineMoves(moves.take(3), seed)
        assertEquals(PlayerId.TWO, prefix.rounds[0]!!.solvedBy)
        assertEquals(firstReplay, engine.foldOnlineMoves(moves, seed))
    }
}
