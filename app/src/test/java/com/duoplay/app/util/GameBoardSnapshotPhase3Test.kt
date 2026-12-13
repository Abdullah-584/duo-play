package com.duoplay.app.util

import com.duoplay.app.core.util.GameBoardSnapshot
import com.duoplay.app.data.content.CardKind
import com.duoplay.app.data.content.CoupleQuizBank
import com.duoplay.app.domain.engine.BattleshipEngine
import com.duoplay.app.domain.engine.BattleshipMove
import com.duoplay.app.domain.engine.DrawAndGuessEngine
import com.duoplay.app.domain.engine.ReactionPhase
import com.duoplay.app.domain.engine.ShipType
import com.duoplay.app.domain.engine.ShotResult
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for the Phase 3 (programme v2) board snapshots: the five
 * games that used to lose their board on rotation / process death
 * (Sea Battle, Couple Quiz, Draw and Guess, Reaction, Word Duel).
 * Each game gets a fresh-state round-trip, a mid-game round-trip with
 * scores/turn/phase/round, a finished-state round-trip where the game
 * has one, corrupt-input rejection, and a pin of the timer-restore
 * choice where the game has a timer.
 */
class GameBoardSnapshotPhase3Test {

    // ---- Sea Battle ---------------------------------------------------

    private fun battleshipFleet(engine: BattleshipEngine): GameBoardSnapshot.BattleshipBoard {
        var state = engine.newGame()
        // Player ONE fleet down the left edge, player TWO down the right.
        ShipType.entries.forEachIndexed { index, ship ->
            assertTrue(engine.placeShip(state, PlayerId.ONE, ship, index * 2, 0, true))
            assertTrue(engine.placeShip(state, PlayerId.TWO, ship, index * 2, 5, true))
        }
        return GameBoardSnapshot.BattleshipBoard(
            state = state,
            phase = GameBoardSnapshot.BattleshipPhase.FIRING,
            placingIndex = 4,
            horizontal = false,
            scoreOne = 2,
            scoreTwo = 1,
        )
    }

    @Test
    fun battleship_roundTripFreshBoard() {
        val board = GameBoardSnapshot.BattleshipBoard()
        assertEquals(
            board,
            GameBoardSnapshot.decodeBattleship(GameBoardSnapshot.encodeBattleship(board)),
        )
    }

    @Test
    fun battleship_roundTripMidPlacement() {
        val engine = BattleshipEngine()
        val state = engine.newGame()
        assertTrue(engine.placeShip(state, PlayerId.ONE, ShipType.CARRIER, 0, 0, true))
        assertTrue(engine.placeShip(state, PlayerId.ONE, ShipType.BATTLESHIP, 2, 0, false))
        val board = GameBoardSnapshot.BattleshipBoard(
            state = state,
            phase = GameBoardSnapshot.BattleshipPhase.PLACING_ONE,
            placingIndex = 2,
            horizontal = false,
        )
        assertEquals(
            board,
            GameBoardSnapshot.decodeBattleship(GameBoardSnapshot.encodeBattleship(board)),
        )
    }

    @Test
    fun battleship_roundTripMidGameWithShotsTurnAndScores() {
        val engine = BattleshipEngine()
        var board = battleshipFleet(engine)
        // ONE hits (keeps the turn), then misses (turn passes to TWO).
        var result = engine.shoot(board.state, BattleshipMove(0, 5))
        assertEquals(ShotResult.HIT, result.second)
        board = board.copy(state = result.first, lastShot = result.second)
        result = engine.shoot(board.state, BattleshipMove(9, 9))
        assertEquals(ShotResult.MISS, result.second)
        board = board.copy(state = result.first, lastShot = result.second)
        assertEquals(PlayerId.TWO, board.state.currentPlayer)
        assertEquals(
            board,
            GameBoardSnapshot.decodeBattleship(GameBoardSnapshot.encodeBattleship(board)),
        )
    }

    @Test
    fun battleship_roundTripFinishedGame() {
        val engine = BattleshipEngine()
        var board = battleshipFleet(engine)
        // ONE sinks the whole TWO fleet (every hit keeps the turn).
        for (ship in board.state.shipsTwo) {
            for ((row, col) in ship.cells()) {
                board = board.copy(state = engine.shoot(board.state, BattleshipMove(row, col)).first)
            }
        }
        assertEquals(PlayerId.ONE, board.state.winner)
        board = board.copy(lastShot = ShotResult.SUNK, scoreOne = 3)
        assertEquals(
            board,
            GameBoardSnapshot.decodeBattleship(GameBoardSnapshot.encodeBattleship(board)),
        )
    }

    @Test
    fun battleship_malformedReturnsNull() {
        val good = GameBoardSnapshot.encodeBattleship(battleshipFleet(BattleshipEngine()))
        assertNull(GameBoardSnapshot.decodeBattleship(""))
        assertNull(GameBoardSnapshot.decodeBattleship("garbage"))
        assertNull(GameBoardSnapshot.decodeBattleship(good.dropLast(3)))
        assertNull(GameBoardSnapshot.decodeBattleship(good.replaceFirst("bat:", "ttt:")))
        // Shot bitstring too short.
        assertNull(GameBoardSnapshot.decodeBattleship("bat:010:010:::1:.:2,4,1,-1,0,0"))
        // Overlapping ships (carrier and battleship on the same cells).
        val overlap = "bat:${"0".repeat(100)}:${"0".repeat(100)}:0,0,0,1|1,0,0,1::1:.:0,2,1,-1,0,0"
        assertNull(GameBoardSnapshot.decodeBattleship(overlap))
        // Ship running off the board.
        val offBoard = "bat:${"0".repeat(100)}:${"0".repeat(100)}:0,0,8,1::1:.:0,1,1,-1,0,0"
        assertNull(GameBoardSnapshot.decodeBattleship(offBoard))
        // Stored winner that disagrees with the board.
        assertNull(GameBoardSnapshot.decodeBattleship(good.replace(":1:.:", ":1:1:")))
        // Out-of-range phase / placing index / score.
        assertNull(GameBoardSnapshot.decodeBattleship(good.replace(",4,0,-1,2,1", ",9,0,-1,2,1")))
        assertNull(GameBoardSnapshot.decodeBattleship(good.replace(",2,1", ",-1,1")))
    }

    // ---- Couple Quiz --------------------------------------------------

    private fun coupleBoard(): GameBoardSnapshot.CoupleQuizBoard {
        val ids = CoupleQuizBank.questions.take(10).map { it.id }
        return GameBoardSnapshot.CoupleQuizBoard(questionIds = ids)
    }

    @Test
    fun coupleQuiz_roundTripFreshQuiz() {
        val board = coupleBoard()
        assertEquals(
            board,
            GameBoardSnapshot.decodeCoupleQuiz(GameBoardSnapshot.encodeCoupleQuiz(board)),
        )
    }

    @Test
    fun coupleQuiz_roundTripMidQuizPlayerTwoToAnswer() {
        val board = coupleBoard().copy(
            index = 3,
            answersOne = listOf(0, 1, 2, 3),
            answersTwo = listOf(1, 1, 0),
            phase = GameBoardSnapshot.CoupleQuizPhase.PLAYER_TWO,
            scoreOne = 1,
            scoreTwo = 2,
        )
        assertEquals(
            board,
            GameBoardSnapshot.decodeCoupleQuiz(GameBoardSnapshot.encodeCoupleQuiz(board)),
        )
    }

    @Test
    fun coupleQuiz_roundTripFinishedQuizAndTruthDareCard() {
        val finished = coupleBoard().copy(
            index = 9,
            answersOne = List(10) { 0 },
            answersTwo = List(10) { 1 },
            scoreOne = 4,
            scoreTwo = 6,
            quizDone = true,
        )
        assertEquals(
            finished,
            GameBoardSnapshot.decodeCoupleQuiz(GameBoardSnapshot.encodeCoupleQuiz(finished)),
        )
        val cards = coupleBoard().copy(
            subMode = GameBoardSnapshot.CoupleSubMode.TRUTH_DARE,
            cardFilter = CardKind.DARE,
            cardIndex = 2,
            revealed = true,
            customDare = "Sing: a song, loudly! | now",
        )
        assertEquals(
            cards,
            GameBoardSnapshot.decodeCoupleQuiz(GameBoardSnapshot.encodeCoupleQuiz(cards)),
        )
    }

    @Test
    fun coupleQuiz_malformedReturnsNull() {
        val good = GameBoardSnapshot.encodeCoupleQuiz(coupleBoard())
        assertNull(GameBoardSnapshot.decodeCoupleQuiz(""))
        assertNull(GameBoardSnapshot.decodeCoupleQuiz("cqz:"))
        assertNull(GameBoardSnapshot.decodeCoupleQuiz(good.dropLast(2)))
        // Unknown question id.
        assertNull(GameBoardSnapshot.decodeCoupleQuiz(good.replaceFirst(":1,", ":99999,")))
        // Duplicate question ids.
        val ids = CoupleQuizBank.questions.take(10).map { it.id }
        val duplicate = coupleBoard().copy(questionIds = ids.dropLast(1) + ids.first())
        assertNull(
            GameBoardSnapshot.decodeCoupleQuiz(GameBoardSnapshot.encodeCoupleQuiz(duplicate)),
        )
        // Answers that break the turn flow (player TWO ahead).
        val brokenFlow = coupleBoard().copy(
            index = 1,
            answersOne = listOf(0),
            answersTwo = listOf(0, 1),
            phase = GameBoardSnapshot.CoupleQuizPhase.PLAYER_ONE,
        )
        assertNull(
            GameBoardSnapshot.decodeCoupleQuiz(GameBoardSnapshot.encodeCoupleQuiz(brokenFlow)),
        )
        // Choice outside the question's options.
        val badChoice = coupleBoard().copy(
            answersOne = listOf(9),
            phase = GameBoardSnapshot.CoupleQuizPhase.PLAYER_TWO,
        )
        assertNull(
            GameBoardSnapshot.decodeCoupleQuiz(GameBoardSnapshot.encodeCoupleQuiz(badChoice)),
        )
        // Corrupt free-text token.
        assertNull(GameBoardSnapshot.decodeCoupleQuiz(good.dropLast(1) + "!"))
    }

    // ---- Draw and Guess -----------------------------------------------

    private fun drawStroke(
        colorArgb: Int = -16777216,
        width: Float = 8f,
    ) = DrawAndGuessEngine.DrawOnlineStroke(
        points = listOf(0f to 0f, 100f to 250f, 1000f to 1000f),
        colorArgb = colorArgb,
        width = width,
    )

    @Test
    fun drawAndGuess_roundTripFreshRoundRestoresPaused() {
        val board = GameBoardSnapshot.DrawAndGuessBoard(word = "cat")
        val restored = GameBoardSnapshot.decodeDrawAndGuess(
            GameBoardSnapshot.encodeDrawAndGuess(board),
        )
        // Timer choice pinned: a fresh round saved with the timer
        // running restores paused; everything else is identical.
        assertEquals(board.copy(timerRunning = false), restored)
        assertFalse(restored!!.timerRunning)
        assertEquals(60, restored.timeLeft)
    }

    @Test
    fun drawAndGuess_roundTripMidRoundWithStrokesAndScores() {
        val board = GameBoardSnapshot.DrawAndGuessBoard(
            word = "elephant",
            strokes = listOf(drawStroke(), drawStroke(colorArgb = -65536, width = 14f)),
            brushColorArgb = -65536,
            brushSize = 14f,
            guess = "elephnt",
            timeLeft = 37,
            round = 2,
            scoreOne = 450,
            scoreTwo = 300,
            message = "Not quite. Keep guessing.",
            roundOver = false,
            timerRunning = true,
        )
        val restored = GameBoardSnapshot.decodeDrawAndGuess(
            GameBoardSnapshot.encodeDrawAndGuess(board),
        )
        assertEquals(board.copy(timerRunning = false), restored)
    }

    @Test
    fun drawAndGuess_inProgressStrokeMergesIntoFinishedStrokes() {
        val finished = drawStroke()
        val inProgress = drawStroke(colorArgb = -16711936, width = 4f)
        val board = GameBoardSnapshot.DrawAndGuessBoard(
            word = "dog",
            strokes = listOf(finished),
            currentStroke = inProgress,
            timeLeft = 12,
            round = 3,
            roundOver = true,
            timerRunning = false,
        )
        val restored = GameBoardSnapshot.decodeDrawAndGuess(
            GameBoardSnapshot.encodeDrawAndGuess(board),
        )
        assertEquals(
            board.copy(strokes = listOf(finished, inProgress), currentStroke = null),
            restored,
        )
    }

    @Test
    fun drawAndGuess_longStrokeIsDownsampledNotRejected() {
        val points = (0..2000).map { (it % 1000).toFloat() to (it % 1000).toFloat() }
        val board = GameBoardSnapshot.DrawAndGuessBoard(
            word = "cat",
            strokes = listOf(DrawAndGuessEngine.DrawOnlineStroke(points, -16777216, 8f)),
            timerRunning = false,
        )
        val restored = GameBoardSnapshot.decodeDrawAndGuess(
            GameBoardSnapshot.encodeDrawAndGuess(board),
        )
        assertTrue(restored != null)
        assertTrue(restored!!.strokes.single().points.size <= 251)
        assertEquals(0f to 0f, restored.strokes.single().points.first())
    }

    @Test
    fun drawAndGuess_malformedReturnsNull() {
        val good = GameBoardSnapshot.encodeDrawAndGuess(
            GameBoardSnapshot.DrawAndGuessBoard(word = "cat", strokes = listOf(drawStroke())),
        )
        assertNull(GameBoardSnapshot.decodeDrawAndGuess(""))
        assertNull(GameBoardSnapshot.decodeDrawAndGuess("dag:cat"))
        assertNull(GameBoardSnapshot.decodeDrawAndGuess(good.dropLast(4)))
        // Word not in the bank.
        assertNull(GameBoardSnapshot.decodeDrawAndGuess(good.replace("dag:cat:", "dag:zzzzz:")))
        // Stroke point off the normalised canvas.
        assertNull(GameBoardSnapshot.decodeDrawAndGuess(good.replace("100.250", "1001.250")))
        // Time left / round out of range.
        assertNull(GameBoardSnapshot.decodeDrawAndGuess(good.replace(":60,1,0,0:", ":61,1,0,0:")))
        assertNull(GameBoardSnapshot.decodeDrawAndGuess(good.replace(":60,1,0,0:", ":60,9,0,0:")))
        // Garbage stroke field.
        assertNull(GameBoardSnapshot.decodeDrawAndGuess(good.replace("-16777216,80,", "x,y,")))
    }

    // ---- Reaction -----------------------------------------------------

    @Test
    fun reaction_roundTripFreshSeries() {
        val board = GameBoardSnapshot.ReactionBoard()
        assertEquals(
            board,
            GameBoardSnapshot.decodeReaction(GameBoardSnapshot.encodeReaction(board)),
        )
    }

    @Test
    fun reaction_roundTripMidSeriesBetweenAttempts() {
        val board = GameBoardSnapshot.ReactionBoard(
            phase = ReactionPhase.WAITING,
            roundWinners = listOf(PlayerId.ONE, null, PlayerId.TWO, PlayerId.ONE),
            scoreOne = 2,
            scoreTwo = 1,
            attemptPlayer = PlayerId.TWO,
            timeOneMs = 243,
            timeTwoMs = null,
            lastTimeMs = 243,
            message = "Player One: 243ms. Player Two: tap Start when ready.",
        )
        assertEquals(
            board,
            GameBoardSnapshot.decodeReaction(GameBoardSnapshot.encodeReaction(board)),
        )
    }

    @Test
    fun reaction_roundTripFinishedSeries() {
        val board = GameBoardSnapshot.ReactionBoard(
            phase = ReactionPhase.DONE,
            roundWinners = listOf(
                PlayerId.ONE, PlayerId.TWO, PlayerId.ONE,
                PlayerId.ONE, PlayerId.TWO, PlayerId.ONE,
            ),
            scoreOne = 4,
            scoreTwo = 2,
            lastTimeMs = 210,
            message = "Player One takes the round.",
        )
        assertEquals(
            board,
            GameBoardSnapshot.decodeReaction(GameBoardSnapshot.encodeReaction(board)),
        )
    }

    @Test
    fun reaction_readyAndGoRestoreToWaitingNotStaleClock() {
        for (phase in listOf(ReactionPhase.READY, ReactionPhase.GO)) {
            val board = GameBoardSnapshot.ReactionBoard(
                phase = phase,
                roundWinners = listOf(PlayerId.ONE),
                scoreOne = 1,
                scoreTwo = 0,
                attemptPlayer = PlayerId.TWO,
                timeOneMs = 260,
                lastTimeMs = 260,
                message = "Wait for green, then tap as fast as you can.",
                botPlaying = true,
            )
            val restored = GameBoardSnapshot.decodeReaction(
                GameBoardSnapshot.encodeReaction(board),
            )
            // Timer choice pinned: the interrupted attempt restarts
            // from WAITING, scores/winners/attempt player survive,
            // and no green timestamp exists to measure against.
            assertEquals(ReactionPhase.WAITING, restored!!.phase)
            assertEquals(board.roundWinners, restored.roundWinners)
            assertEquals(1, restored.scoreOne)
            assertEquals(PlayerId.TWO, restored.attemptPlayer)
            assertEquals(260L, restored.timeOneMs)
            assertEquals("Tap Start to continue round 2.", restored.message)
            assertFalse(restored.botPlaying)
        }
    }

    @Test
    fun reaction_malformedReturnsNull() {
        val good = GameBoardSnapshot.encodeReaction(
            GameBoardSnapshot.ReactionBoard(
                roundWinners = listOf(PlayerId.ONE, PlayerId.TWO),
                scoreOne = 1,
                scoreTwo = 1,
            ),
        )
        assertNull(GameBoardSnapshot.decodeReaction(""))
        assertNull(GameBoardSnapshot.decodeReaction("rea:0"))
        assertNull(GameBoardSnapshot.decodeReaction(good.dropLast(2)))
        // Score that disagrees with the round winners.
        assertNull(GameBoardSnapshot.decodeReaction(good.replace(":1,1:", ":2,1:")))
        // Unknown winner cell / phase / attempt player.
        assertNull(GameBoardSnapshot.decodeReaction(good.replace(":12:", ":13:")))
        assertNull(GameBoardSnapshot.decodeReaction(good.replaceFirst("rea:0:", "rea:9:")))
        assertNull(GameBoardSnapshot.decodeReaction(good.replace(":1:1,1:", ":.:1,1:")))
        // Negative reaction time other than the -1 "none" marker.
        assertNull(GameBoardSnapshot.decodeReaction(good.replace("-1,-1,-1", "-5,-1,-1")))
    }

    // ---- Word Duel ----------------------------------------------------

    private fun wordBoard() = GameBoardSnapshot.WordDuelBoard(
        answer = "apple",
        scrambleWord = "banana",
        scrambled = "nabana",
    )

    @Test
    fun wordDuel_roundTripFreshDuel() {
        val board = wordBoard()
        assertEquals(
            board,
            GameBoardSnapshot.decodeWordDuel(GameBoardSnapshot.encodeWordDuel(board)),
        )
    }

    @Test
    fun wordDuel_roundTripMidWordleRound() {
        val board = wordBoard().copy(
            guess = "pap",
            guesses = listOf("paper", "grape"),
            attempts = 2,
            round = 3,
            scoreOne = 800,
            scoreTwo = 400,
            message = "",
        )
        assertEquals(
            board,
            GameBoardSnapshot.decodeWordDuel(GameBoardSnapshot.encodeWordDuel(board)),
        )
    }

    @Test
    fun wordDuel_roundTripScrambleAndFinishedDuel() {
        val scramble = wordBoard().copy(
            subMode = GameBoardSnapshot.WordSubMode.SCRAMBLE,
            attempts = 3,
            round = 2,
            scoreOne = 600,
            message = "Not quite. Try again.",
        )
        assertEquals(
            scramble,
            GameBoardSnapshot.decodeWordDuel(GameBoardSnapshot.encodeWordDuel(scramble)),
        )
        val finished = wordBoard().copy(
            guesses = listOf("apple"),
            attempts = 1,
            round = 6,
            scoreOne = 2400,
            scoreTwo = 1800,
            message = "Correct! 1000 points.",
            roundOver = true,
            botThinking = true,
        )
        val restored = GameBoardSnapshot.decodeWordDuel(
            GameBoardSnapshot.encodeWordDuel(finished),
        )
        // botThinking restores false; everything else identical.
        assertEquals(finished.copy(botThinking = false), restored)
    }

    @Test
    fun wordDuel_malformedReturnsNull() {
        val good = GameBoardSnapshot.encodeWordDuel(wordBoard())
        assertNull(GameBoardSnapshot.decodeWordDuel(""))
        assertNull(GameBoardSnapshot.decodeWordDuel("wdu:0:apple"))
        assertNull(GameBoardSnapshot.decodeWordDuel(good.dropLast(3)))
        // Answer not five letters.
        assertNull(GameBoardSnapshot.decodeWordDuel(good.replace(":apple:", ":app:")))
        // Scramble that is not a rearrangement of the word.
        assertNull(GameBoardSnapshot.decodeWordDuel(good.replace(":nabana:", ":nabanz:")))
        // More guesses than the six attempts.
        val tooMany = wordBoard().copy(guesses = List(7) { "paper" }, attempts = 7)
        assertNull(GameBoardSnapshot.decodeWordDuel(GameBoardSnapshot.encodeWordDuel(tooMany)))
        // Round out of range.
        assertNull(GameBoardSnapshot.decodeWordDuel(good.replace(":0,1,0,0:", ":0,9,0,0:")))
        // Corrupt free-text token.
        assertNull(GameBoardSnapshot.decodeWordDuel(good.replace(":t:", ":x:")))
    }
}
