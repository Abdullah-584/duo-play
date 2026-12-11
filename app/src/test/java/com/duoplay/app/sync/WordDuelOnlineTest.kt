package com.duoplay.app.sync

import com.duoplay.app.data.content.WordList
import com.duoplay.app.domain.engine.OnlineSetup
import com.duoplay.app.domain.engine.WordDuelEngine
import com.duoplay.app.domain.engine.WordGuess
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WordDuelOnlineTest {

    private val engine = WordDuelEngine()
    private val seed = 4242L

    /** Valid five-letter guesses that are wrong for [word], for failed rounds. */
    private fun wrongGuesses(word: String, count: Int): List<String> =
        listOf("about", "above", "actor", "acute", "admit", "adopt", "adult", "after", "again", "agent")
            .filter { it != word }
            .take(count)

    @Test
    fun wordForRoundIsDeterministicFromSeed() {
        assertEquals(engine.wordForRound(seed, 0), engine.wordForRound(seed, 0))
        // Round 0 is fiveLetterWords[seed mod size], exactly as documented.
        val size = WordList.fiveLetterWords.size.toLong()
        val raw = seed % size
        val expected = WordList.fiveLetterWords[((raw + size) % size).toInt()]
        assertEquals(expected, engine.wordForRound(seed, 0))
        assertNotEquals(engine.wordForRound(seed, 0), engine.wordForRound(seed, 1))
        assertNotEquals(engine.wordForRound(seed, 0), engine.wordForRound(seed + 1, 0))
    }

    @Test
    fun setupJsonRoundTrip() {
        val setup = engine.setupFromJson(engine.setupToJson(seed))
        assertEquals(seed, setup?.seed)
        assertEquals(engine.wordForRound(seed, 0), setup?.word)
        assertEquals(engine.scrambleForRound(seed, 0), setup?.scramble)
        assertEquals(
            setup?.scramble?.toList()?.sorted(),
            setup?.word?.toList()?.sorted(),
        )
    }

    @Test
    fun setupJsonForMatchIsDeterministicPerMatchId() {
        val first = engine.setupJsonForMatch("match-abc")
        assertEquals(first, engine.setupJsonForMatch("match-abc"))
        assertNotEquals(first, engine.setupJsonForMatch("match-def"))
        assertEquals(OnlineSetup.seedForMatch("match-abc"), engine.setupFromJson(first)?.seed)
    }

    @Test
    fun guessJsonRoundTrip() {
        val guess = WordGuess(PlayerId.TWO, 2, "paper")
        assertEquals(guess, engine.moveFromJson(engine.moveToJson(guess)))
        assertEquals(
            """{"type":"guess","player":"ONE","round":0,"guess":"apple"}""",
            engine.guessToJson(WordGuess(PlayerId.ONE, 0, "apple")),
        )
    }

    @Test
    fun guessFromJsonRejectsMalformedPayloads() {
        assertNull(engine.moveFromJson("not json"))
        assertNull(engine.moveFromJson(""))
        assertNull(engine.moveFromJson("{}"))
        assertNull(engine.moveFromJson("""{"type":"move","player":"ONE","round":0,"guess":"apple"}"""))
        assertNull(engine.moveFromJson("""{"type":"guess","player":"THREE","round":0,"guess":"apple"}"""))
        assertNull(engine.moveFromJson("""{"type":"guess","round":0,"guess":"apple"}"""))
        assertNull(engine.moveFromJson("""{"type":"guess","player":"ONE","round":5,"guess":"apple"}"""))
        assertNull(engine.moveFromJson("""{"type":"guess","player":"ONE","round":-1,"guess":"apple"}"""))
        assertNull(engine.moveFromJson("""{"type":"guess","player":"ONE","round":0,"guess":"app"}"""))
        assertNull(engine.moveFromJson("""{"type":"guess","player":"ONE","round":0,"guess":"apples"}"""))
        assertNull(engine.moveFromJson("""{"type":"guess","player":"ONE","round":0,"guess":"app1e"}"""))
        assertNull(engine.moveFromJson("""{"type":"guess","player":"ONE","round":0}"""))
    }

    @Test
    fun setupFromJsonRejectsMalformedPayloads() {
        assertNull(engine.setupFromJson("not json"))
        assertNull(engine.setupFromJson("{}"))
        assertNull(engine.setupFromJson("""{"type":"move","seed":1,"word":"apple","scramble":"paple"}"""))
        assertNull(engine.setupFromJson("""{"type":"setup","seed":1,"word":"zzzzz","scramble":"zzzzz"}"""))
        assertNull(engine.setupFromJson("""{"type":"setup","seed":1,"word":"apple","scramble":"abcde"}"""))
        assertNull(engine.setupFromJson("""{"type":"setup","seed":1,"word":"apple"}"""))
        assertNull(engine.setupFromJson("""{"type":"setup","seed":1}"""))
    }

    @Test
    fun resolveRoundScoresFirstSolverByAttempts() {
        val result = engine.resolveRound(
            word = "apple",
            guessesOne = listOf("paper", "apple"),
            guessesTwo = listOf("about", "above", "actor", "acute", "admit", "adopt"),
        )
        assertTrue(result.solvedOne)
        assertFalse(result.solvedTwo)
        assertEquals(2, result.attemptsOne)
        assertEquals(6, result.attemptsTwo)
        assertEquals(800, result.scoreOne)
        assertEquals(0, result.scoreTwo)
        assertTrue(result.roundOver)
    }

    @Test
    fun resolveRoundIsNotOverUntilBothPlayersAreDone() {
        val result = engine.resolveRound(
            word = "apple",
            guessesOne = listOf("apple"),
            guessesTwo = listOf("about", "above"),
        )
        assertTrue(result.solvedOne)
        assertFalse(result.solvedTwo)
        assertFalse(result.roundOver)
    }

    @Test
    fun resolveRoundCountsOnlyFirstSixGuesses() {
        val result = engine.resolveRound(
            word = "apple",
            guessesOne = listOf("about", "above", "actor", "acute", "admit", "adopt", "apple"),
            guessesTwo = listOf("apple"),
        )
        assertFalse(result.solvedOne)
        assertEquals(6, result.attemptsOne)
        assertEquals(0, result.scoreOne)
        assertEquals(1000, result.scoreTwo)
    }

    /** The ordered move list both devices fold: setup first, then guesses per round. */
    private fun duelMoveList(): List<String> {
        val moves = mutableListOf(engine.setupToJson(seed))
        for (round in 0..4) {
            val word = engine.wordForRound(seed, round)
            if (round % 2 == 0) {
                moves += engine.guessToJson(WordGuess(PlayerId.ONE, round, wrongGuesses(word, 1).first()))
                moves += engine.guessToJson(WordGuess(PlayerId.ONE, round, word))
            } else {
                for (wrong in wrongGuesses(word, 6)) {
                    moves += engine.guessToJson(WordGuess(PlayerId.ONE, round, wrong))
                }
            }
            moves += engine.guessToJson(WordGuess(PlayerId.TWO, round, word))
        }
        return moves
    }

    private fun replay(moveList: List<String>) =
        engine.replayGuesses(seed, moveList.mapNotNull { engine.moveFromJson(it) })

    @Test
    fun twoDeviceSimulationReachesIdenticalScoresAndWinner() {
        val moves = duelMoveList()
        val deviceA = replay(moves)
        val deviceB = replay(moves)
        // Player One solves the 3 even rounds in 2 attempts (800 each);
        // Player Two solves all 5 rounds in 1 attempt (1000 each).
        assertEquals(2400, deviceA.scoreOne)
        assertEquals(5000, deviceA.scoreTwo)
        assertEquals(deviceA, deviceB)
        assertTrue(deviceA.duelOver)
        assertEquals(PlayerId.TWO, deviceA.let {
            when {
                it.scoreOne > it.scoreTwo -> PlayerId.ONE
                it.scoreTwo > it.scoreOne -> PlayerId.TWO
                else -> null
            }
        })
    }

    @Test
    fun replayFromFreshIsPureAndNeverDoubleCounts() {
        val moves = duelMoveList()
        assertEquals(replay(moves), replay(moves))
        assertEquals(replay(moves), replay(moves))
        // A prefix replay (rounds 0-1) scores only those rounds, and
        // replaying the full list afterwards gives the full result,
        // not the prefix plus the full list.
        val prefix = moves.take(1 + 3 + 7)
        val prefixReplay = replay(prefix)
        assertEquals(800, prefixReplay.scoreOne)
        assertEquals(2000, prefixReplay.scoreTwo)
        assertFalse(prefixReplay.duelOver)
        assertEquals(2400, replay(moves).scoreOne)
        assertEquals(5000, replay(moves).scoreTwo)
    }
}
