package com.duoplay.app.sync

import com.duoplay.app.domain.engine.HangmanEngine
import com.duoplay.app.domain.engine.HangmanGuess
import com.duoplay.app.domain.engine.HangmanSetup
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HangmanDuelOnlineTest {

    private val engine = HangmanEngine()

    @Test
    fun setterSwapsEveryRound() {
        assertEquals(PlayerId.ONE, engine.setterForRound(0))
        assertEquals(PlayerId.TWO, engine.setterForRound(1))
        assertEquals(PlayerId.ONE, engine.setterForRound(2))
        assertEquals(PlayerId.TWO, engine.setterForRound(3))
        assertEquals(PlayerId.ONE, engine.setterForRound(4))
        assertEquals(PlayerId.TWO, engine.guesserForRound(0))
        assertEquals(PlayerId.ONE, engine.guesserForRound(1))
    }

    @Test
    fun setupJsonRoundTrip() {
        val setup = HangmanSetup(2, "apple")
        assertEquals(setup, engine.setupFromJson(engine.setupToJson(setup)))
        assertEquals(
            """{"type":"setup","round":0,"word":"apple"}""",
            engine.setupToJson(HangmanSetup(0, "apple")),
        )
    }

    @Test
    fun setupFromJsonRejectsMalformedPayloads() {
        assertNull(engine.setupFromJson("not json"))
        assertNull(engine.setupFromJson(""))
        assertNull(engine.setupFromJson("{}"))
        assertNull(engine.setupFromJson("""{"type":"guess","round":0,"word":"apple"}"""))
        assertNull(engine.setupFromJson("""{"type":"setup","round":5,"word":"apple"}"""))
        assertNull(engine.setupFromJson("""{"type":"setup","round":-1,"word":"apple"}"""))
        assertNull(engine.setupFromJson("""{"type":"setup","round":0,"word":"a"}"""))
        assertNull(engine.setupFromJson("""{"type":"setup","round":0,"word":"abcdefghijklm"}"""))
        assertNull(engine.setupFromJson("""{"type":"setup","round":0,"word":"app1e"}"""))
        assertNull(engine.setupFromJson("""{"type":"setup","round":0}"""))
    }

    @Test
    fun guessJsonRoundTrip() {
        val guess = HangmanGuess(PlayerId.TWO, 1, 'a')
        assertEquals(guess, engine.moveFromJson(engine.moveToJson(guess)))
        assertEquals(
            """{"type":"guess","player":"TWO","round":0,"letter":"a"}""",
            engine.guessToJson(HangmanGuess(PlayerId.TWO, 0, 'A')),
        )
    }

    @Test
    fun guessFromJsonRejectsMalformedPayloads() {
        assertNull(engine.moveFromJson("not json"))
        assertNull(engine.moveFromJson(""))
        assertNull(engine.moveFromJson("{}"))
        assertNull(engine.moveFromJson("""{"type":"setup","player":"TWO","round":0,"letter":"a"}"""))
        assertNull(engine.moveFromJson("""{"type":"guess","player":"THREE","round":0,"letter":"a"}"""))
        assertNull(engine.moveFromJson("""{"type":"guess","round":0,"letter":"a"}"""))
        assertNull(engine.moveFromJson("""{"type":"guess","player":"TWO","round":5,"letter":"a"}"""))
        assertNull(engine.moveFromJson("""{"type":"guess","player":"TWO","round":0,"letter":"ab"}"""))
        assertNull(engine.moveFromJson("""{"type":"guess","player":"TWO","round":0,"letter":"1"}"""))
        assertNull(engine.moveFromJson("""{"type":"guess","player":"TWO","round":0,"letter":""}"""))
        assertNull(engine.moveFromJson("""{"type":"guess","player":"TWO","round":0}"""))
    }

    @Test
    fun replaySolveScoresTheGuesserAndIgnoresSetterGuesses() {
        val replay = engine.replayDuel(
            setups = listOf(HangmanSetup(0, "apple")),
            guesses = listOf(
                // A guess from the setter is not the guesser's move and is ignored.
                HangmanGuess(PlayerId.ONE, 0, 'z'),
                HangmanGuess(PlayerId.TWO, 0, 'a'),
                HangmanGuess(PlayerId.TWO, 0, 'p'),
                // A repeated letter is a no-op in the engine.
                HangmanGuess(PlayerId.TWO, 0, 'a'),
                HangmanGuess(PlayerId.TWO, 0, 'l'),
                HangmanGuess(PlayerId.TWO, 0, 'e'),
            ),
        )
        val round = replay.rounds[0]!!
        assertTrue(round.roundOver)
        assertEquals(PlayerId.TWO, round.winner)
        assertEquals(0, round.state.wrongGuesses)
        assertEquals("apple", engine.maskedWord(round.state).replace(" ", "").lowercase())
        assertEquals(0, replay.scoreOne)
        assertEquals(1, replay.scoreTwo)
        assertFalse(replay.duelOver)
    }

    @Test
    fun replayFullGallowsScoresTheSetter() {
        val replay = engine.replayDuel(
            setups = listOf(HangmanSetup(1, "apple")),
            guesses = listOf('b', 'c', 'd', 'f', 'g', 'h').map {
                HangmanGuess(PlayerId.ONE, 1, it)
            },
        )
        val round = replay.rounds[1]!!
        assertTrue(round.roundOver)
        assertEquals(PlayerId.TWO, round.winner)
        assertEquals(6, round.state.wrongGuesses)
        assertEquals(0, replay.scoreOne)
        assertEquals(1, replay.scoreTwo)
    }

    @Test
    fun replayIgnoresGuessesForRoundsWithNoSetup() {
        val replay = engine.replayDuel(
            setups = emptyList(),
            guesses = listOf(HangmanGuess(PlayerId.ONE, 2, 'a')),
        )
        assertTrue(replay.rounds.isEmpty())
        assertEquals(0, replay.scoreOne)
        assertEquals(0, replay.scoreTwo)
        assertFalse(replay.duelOver)
    }

    /** The ordered move list both devices fold: a setup then guesses per round. */
    private fun duelMoveList(): List<String> {
        val moves = mutableListOf<String>()
        // Round 0: setter ONE, word apple, guesser TWO solves.
        moves += engine.setupToJson(HangmanSetup(0, "apple"))
        for (letter in listOf('a', 'p', 'l', 'e')) {
            moves += engine.guessToJson(HangmanGuess(PlayerId.TWO, 0, letter))
        }
        // Round 1: setter TWO, word mango, guesser ONE solves.
        moves += engine.setupToJson(HangmanSetup(1, "mango"))
        for (letter in listOf('m', 'a', 'n', 'g', 'o')) {
            moves += engine.guessToJson(HangmanGuess(PlayerId.ONE, 1, letter))
        }
        // Round 2: setter ONE, word tiger, guesser TWO fails (6 wrong).
        moves += engine.setupToJson(HangmanSetup(2, "tiger"))
        for (letter in listOf('b', 'c', 'd', 'f', 'h', 'j')) {
            moves += engine.guessToJson(HangmanGuess(PlayerId.TWO, 2, letter))
        }
        // Round 3: setter TWO, word piano, guesser ONE fails (6 wrong).
        moves += engine.setupToJson(HangmanSetup(3, "piano"))
        for (letter in listOf('b', 'c', 'd', 'e', 'f', 'g')) {
            moves += engine.guessToJson(HangmanGuess(PlayerId.ONE, 3, letter))
        }
        // Round 4: setter ONE, word ocean, guesser TWO solves.
        moves += engine.setupToJson(HangmanSetup(4, "ocean"))
        for (letter in listOf('o', 'c', 'e', 'a', 'n')) {
            moves += engine.guessToJson(HangmanGuess(PlayerId.TWO, 4, letter))
        }
        return moves
    }

    private fun replay(moveList: List<String>) = engine.replayDuel(
        setups = moveList.mapNotNull { engine.setupFromJson(it) },
        guesses = moveList.mapNotNull { engine.moveFromJson(it) },
    )

    @Test
    fun twoDeviceSimulationReachesIdenticalScoresAndWinner() {
        val moves = duelMoveList()
        val deviceA = replay(moves)
        val deviceB = replay(moves)
        // Player One wins rounds 1 (solve) and 2 (setter, guesser failed);
        // Player Two wins rounds 0, 3 and 4.
        assertEquals(2, deviceA.scoreOne)
        assertEquals(3, deviceA.scoreTwo)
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
        val prefix = moves.take(1 + 4 + 1 + 5)
        val prefixReplay = replay(prefix)
        assertEquals(1, prefixReplay.scoreOne)
        assertEquals(1, prefixReplay.scoreTwo)
        assertFalse(prefixReplay.duelOver)
        assertEquals(2, replay(moves).scoreOne)
        assertEquals(3, replay(moves).scoreTwo)
    }
}
