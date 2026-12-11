package com.duoplay.app.domain.engine

import com.duoplay.app.data.content.DrawWordBank
import com.duoplay.app.domain.model.PlayerId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.random.Random

/**
 * Draw and Guess. One player draws the word while the other guesses
 * within 60 seconds. No bot makes sense here: local/online only.
 * The canvas itself is Compose UI; this engine owns the word bank,
 * guess checking and scoring.
 */
data class DrawGuessState(
    val word: String,
    val guesses: List<String> = emptyList(),
    val timeLeftSeconds: Int = 60,
)

class DrawAndGuessEngine {

    val wordBank: List<String> = DrawWordBank.words

    fun newGame(word: String, timeLeftSeconds: Int = 60): DrawGuessState =
        DrawGuessState(word = word.trim().lowercase(), timeLeftSeconds = timeLeftSeconds)

    fun newGame(random: Random = Random.Default, timeLeftSeconds: Int = 60): DrawGuessState =
        newGame(wordBank.random(random), timeLeftSeconds)

    fun reset(word: String, timeLeftSeconds: Int = 60): DrawGuessState = newGame(word, timeLeftSeconds)

    fun randomWord(random: Random = Random.Default): String = wordBank.random(random)

    /** Case-insensitive and ignores leading/trailing whitespace. */
    fun isCorrectGuess(guess: String, word: String): Boolean =
        guess.trim().lowercase() == word.trim().lowercase()

    fun addGuess(state: DrawGuessState, guess: String): DrawGuessState {
        if (state.timeLeftSeconds <= 0) return state
        if (isCorrectGuess(guess, state.word)) return state.copy(guesses = state.guesses + guess)
        return state.copy(guesses = state.guesses + guess)
    }

    fun isSolved(state: DrawGuessState): Boolean =
        state.guesses.any { isCorrectGuess(it, state.word) }

    /** Faster correct guesses score more: 100 base plus 10 per second left. */
    fun scoreFor(secondsLeft: Int): Int {
        if (secondsLeft <= 0) return 0
        return 100 + secondsLeft * 10
    }

    fun tick(state: DrawGuessState): DrawGuessState {
        if (state.timeLeftSeconds <= 0) return state
        return state.copy(timeLeftSeconds = state.timeLeftSeconds - 1)
    }

    // ---- Live online play -------------------------------------------------
    //
    // Draw and Guess is a simultaneous / shared-state game: there is no
    // turn. The host (player ONE) sends the match setup envelope
    // {"type":"setup","seed":N} as sequence 0 (parsed with
    // OnlineSetup.parseSetupJson). Roles then swap per round: the drawer
    // for round r (0-based) is player ONE when r is even, player TWO when
    // r is odd. The drawer sends one setup per round, then one move per
    // finished stroke; the guesser sends one move per guess. A correct
    // guess ends the round immediately; roles swap next round. Three
    // rounds, like the local game.
    //
    // Payloads (the "type" field tells them apart; extra fields are
    // ignored by the parsers):
    //   round setup  {"type":"setup","round":0,"word":"cat"}
    //   stroke       {"type":"stroke","round":0,"points":[[120,80],[140,95]],
    //                 "color":-16777216,"width":8.0}
    //   guess        {"type":"guess","round":0,"text":"cat","secondsLeft":42}
    //
    // The drawer of a round is fixed by the round number, and only the
    // drawer sends setups/strokes for it while only the guesser sends
    // guesses, so no payload needs a player slot: the sender is implied
    // by the round. The word is sent in the round setup so both devices
    // agree on it, and the guesser's device must never display it.
    //
    // Stroke points are normalised to 0..1000 in both axes so both
    // screen sizes render the same drawing; points are batched per
    // finished stroke, never one move per point. "color" is the ARGB int
    // of the brush colour and "width" its stroke width, so the guesser
    // renders the stroke exactly as drawn. "secondsLeft" is stamped on
    // the guess by the guesser at guess time, so both devices score the
    // round from the same number of seconds (scoreFor(secondsLeft))
    // instead of from two local timers that differ by network latency.
    //
    // Replay: the screen rebuilds the shared state from scratch on
    // every onlineMoves change by folding the whole ordered move list
    // from a fresh state (see foldOnlineMoves). Re-applying a move onto
    // current state is not a no-op here (a stroke would draw twice, a
    // guess would score twice), so the fold never mutates in place.

    /** Rounds in one online game (0-based; displayed as round + 1). */
    companion object {
        const val ONLINE_ROUNDS = 3
        const val MAX_STROKE_POINTS = 500
    }

    /** The drawer for [round]: player ONE on even rounds, player TWO on odd rounds. */
    fun drawerForRound(round: Int): PlayerId =
        if (round % 2 == 0) PlayerId.ONE else PlayerId.TWO

    /** The guesser for [round]: the player who is not the drawer. */
    fun guesserForRound(round: Int): PlayerId = drawerForRound(round).other()

    /**
     * The word for [round], derived deterministically from the match
     * [seed]: Random(seed + round) picks one word from the bank. The
     * drawer sends this word in the round setup, so both devices agree
     * on it even though only the drawer derives it.
     */
    fun wordForRound(seed: Long, round: Int): String =
        wordBank[Random(seed + round).nextInt(wordBank.size)]

    /** One finished stroke: normalised points plus the brush used. */
    data class DrawOnlineStroke(
        val points: List<Pair<Float, Float>>,
        val colorArgb: Int,
        val width: Float,
    )

    /** One online Draw and Guess payload. */
    sealed interface DrawOnlineMove {
        data class RoundSetup(val round: Int, val word: String) : DrawOnlineMove
        data class Stroke(val round: Int, val stroke: DrawOnlineStroke) : DrawOnlineMove
        data class Guess(val round: Int, val text: String, val secondsLeft: Int) : DrawOnlineMove
    }

    /**
     * Encodes an online payload as the LiveMove JSON, following
     * [TicTacToeEngine.moveToJson]. Points are written as integers
     * (they are normalised to 0..1000, so whole numbers lose nothing).
     */
    fun moveToJson(move: DrawOnlineMove): String = when (move) {
        is DrawOnlineMove.RoundSetup ->
            """{"type":"setup","round":${move.round},"word":"${escapeJson(move.word)}"}"""
        is DrawOnlineMove.Stroke -> {
            val points = move.stroke.points.joinToString(",") { (x, y) ->
                "[${x.toInt()},${y.toInt()}]"
            }
            """{"type":"stroke","round":${move.round},"points":[$points],"color":${move.stroke.colorArgb},"width":${move.stroke.width}}"""
        }
        is DrawOnlineMove.Guess ->
            """{"type":"guess","round":${move.round},"text":"${escapeJson(move.text)}","secondsLeft":${move.secondsLeft}}"""
    }

    /** Builds a round-setup payload for [round] with [word]. */
    fun roundSetupJson(round: Int, word: String): String =
        moveToJson(DrawOnlineMove.RoundSetup(round, word))

    /** Builds a stroke payload for [round]. */
    fun strokeJson(round: Int, stroke: DrawOnlineStroke): String =
        moveToJson(DrawOnlineMove.Stroke(round, stroke))

    /** Builds a guess payload for [round]. */
    fun guessJson(round: Int, text: String, secondsLeft: Int): String =
        moveToJson(DrawOnlineMove.Guess(round, text, secondsLeft))

    /**
     * Decodes a LiveMove payload produced by [moveToJson]. Returns null
     * for malformed JSON, a missing or unknown type, a round outside
     * 0..2, a blank word or a word not in the bank, a stroke with no
     * points, more than 500 points, a point outside 0..1000 or a width
     * outside 1..30, or a guess with seconds left outside 0..60, so a
     * corrupt payload can never crash a game. The match setup envelope
     * {"type":"setup","seed":N} is not a round payload and returns null
     * here; the screen parses it with OnlineSetup.parseSetupJson.
     */
    fun moveFromJson(moveJson: String): DrawOnlineMove? {
        val obj = runCatching {
            Json.parseToJsonElement(moveJson).jsonObject
        }.getOrNull() ?: return null
        val type = obj["type"]?.jsonPrimitive?.let { if (it.isString) it.content else null }
            ?: return null
        val round = obj["round"]?.jsonPrimitive?.intOrNull ?: return null
        if (round !in 0 until ONLINE_ROUNDS) return null
        return when (type) {
            "setup" -> {
                val word = obj["word"]?.jsonPrimitive?.let { if (it.isString) it.content else null }
                    ?: return null
                val clean = word.trim().lowercase()
                if (clean.isEmpty() || clean !in wordBank) return null
                DrawOnlineMove.RoundSetup(round, clean)
            }
            "stroke" -> {
                val pointsArray = runCatching {
                    obj["points"]?.jsonArray
                }.getOrNull() ?: return null
                if (pointsArray.isEmpty() || pointsArray.size > MAX_STROKE_POINTS) return null
                val points = mutableListOf<Pair<Float, Float>>()
                for (point in pointsArray) {
                    val pair = runCatching { point.jsonArray }.getOrNull() ?: return null
                    if (pair.size != 2) return null
                    val x = pair[0].jsonPrimitive.floatOrNull ?: return null
                    val y = pair[1].jsonPrimitive.floatOrNull ?: return null
                    if (x !in 0f..1000f || y !in 0f..1000f) return null
                    points += x to y
                }
                val color = obj["color"]?.jsonPrimitive?.intOrNull ?: return null
                val width = obj["width"]?.jsonPrimitive?.floatOrNull ?: return null
                if (width !in 1f..30f) return null
                DrawOnlineMove.Stroke(round, DrawOnlineStroke(points, color, width))
            }
            "guess" -> {
                val text = obj["text"]?.jsonPrimitive?.let { if (it.isString) it.content else null }
                    ?: return null
                if (text.isBlank()) return null
                val secondsLeft = obj["secondsLeft"]?.jsonPrimitive?.intOrNull ?: return null
                if (secondsLeft !in 0..60) return null
                DrawOnlineMove.Guess(round, text.trim(), secondsLeft)
            }
            else -> null
        }
    }

    /** One round of the shared online state. */
    data class DrawOnlineRound(
        val word: String,
        val strokes: List<DrawOnlineStroke> = emptyList(),
        val guesses: List<String> = emptyList(),
        /** The guesser when a correct guess ended the round, else null. */
        val solvedBy: PlayerId? = null,
        /** Points the guesser scored for solving the round (0 if unsolved). */
        val points: Int = 0,
    )

    /**
     * The shared online state, rebuilt by folding the ordered move list
     * from a fresh state on every change. [seed] comes from the match
     * setup envelope; [rounds] holds one entry per round that has a
     * setup. A round is solved by the first correct guess in sequence
     * order; later guesses for a solved round are ignored. Strokes and
     * guesses for a round with no setup yet are ignored.
     */
    data class DrawOnlineState(
        val seed: Long? = null,
        val rounds: Map<Int, DrawOnlineRound> = emptyMap(),
        val scoreOne: Int = 0,
        val scoreTwo: Int = 0,
    ) {
        /** True when every round has a setup and a correct guess. */
        val isOver: Boolean
            get() = (0 until ONLINE_ROUNDS).all { rounds[it]?.solvedBy != null }
        val winner: PlayerId?
            get() = when {
                !isOver -> null
                scoreOne > scoreTwo -> PlayerId.ONE
                scoreTwo > scoreOne -> PlayerId.TWO
                else -> null
            }
    }

    /**
     * Folds the ordered LiveMove payloads of one online match into the
     * shared state, replaying from a fresh state. [matchSeed] is the
     * seed from the match setup envelope (OnlineSetup.parseSetupJson);
     * pass null when no setup has arrived yet. Guesses are checked with
     * [isCorrectGuess] against the round word; the first correct guess
     * scores scoreFor(secondsLeft stamped on the guess) for the
     * guesser. Duplicate strokes (same points, colour and width, sent
     * twice) draw once.
     */
    fun foldOnlineMoves(moveJsons: List<String>, matchSeed: Long?): DrawOnlineState {
        var rounds = emptyMap<Int, DrawOnlineRound>()
        var scoreOne = 0
        var scoreTwo = 0
        for (json in moveJsons) {
            val move = moveFromJson(json) ?: continue
            when (move) {
                is DrawOnlineMove.RoundSetup -> {
                    if (move.round !in rounds) {
                        rounds = rounds + (move.round to DrawOnlineRound(word = move.word))
                    }
                }
                is DrawOnlineMove.Stroke -> {
                    val round = rounds[move.round] ?: continue
                    if (move.stroke in round.strokes) continue
                    rounds = rounds + (move.round to round.copy(strokes = round.strokes + move.stroke))
                }
                is DrawOnlineMove.Guess -> {
                    val round = rounds[move.round] ?: continue
                    if (round.solvedBy != null) continue
                    if (isCorrectGuess(move.text, round.word)) {
                        val guesser = guesserForRound(move.round)
                        val points = scoreFor(move.secondsLeft)
                        if (guesser == PlayerId.ONE) scoreOne += points else scoreTwo += points
                        rounds = rounds + (
                            move.round to round.copy(
                                guesses = round.guesses + move.text,
                                solvedBy = guesser,
                                points = points,
                            )
                            )
                    } else {
                        rounds = rounds + (move.round to round.copy(guesses = round.guesses + move.text))
                    }
                }
            }
        }
        return DrawOnlineState(seed = matchSeed, rounds = rounds, scoreOne = scoreOne, scoreTwo = scoreTwo)
    }

    private fun escapeJson(text: String): String =
        text.replace("\\", "\\\\").replace("\"", "\\\"")
}
