package com.duoplay.app.domain.engine

import com.duoplay.app.domain.model.BotDifficulty
import com.duoplay.app.domain.model.PlayerId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.random.Random

/** The shared setup for one round of an online Hangman Duel: the setter's word. */
data class HangmanSetup(
    val round: Int,
    val word: String,
)

/** One letter guess in one round of an online Hangman Duel, sent as a LiveMove payload. */
data class HangmanGuess(
    val player: PlayerId,
    val round: Int,
    val letter: Char,
)

/**
 * The replayed outcome of one Hangman Duel round: the word, the
 * letter state, who won the round (the guesser on a solve, the setter
 * when the gallows fills up), and whether the round is finished.
 */
data class HangmanRoundReplay(
    val round: Int,
    val word: String,
    val state: HangmanState,
    val winner: PlayerId?,
    val roundOver: Boolean,
)

/**
 * The result of replaying a whole online Hangman Duel from scratch:
 * the shared scores and the per-round outcomes. Pure function of the
 * ordered move list, so replaying the same list always gives the same
 * result and never double-counts.
 */
data class HangmanDuelReplay(
    val scoreOne: Int,
    val scoreTwo: Int,
    val rounds: Map<Int, HangmanRoundReplay>,
    val duelOver: Boolean,
)

/** Total rounds in an online Hangman Duel. */
const val HANGMAN_DUEL_ROUNDS: Int = 5

/**
 * Hangman Duel. One player picks a word, the other guesses letters.
 * No bot is required by the game design, but botMove is provided as a
 * letter-frequency guesser over the word bank for solo practice.
 */
data class HangmanState(
    val word: String,
    val guessed: Set<Char> = emptySet(),
    val wrongGuesses: Int = 0,
    val maxWrong: Int = 6,
)

class HangmanEngine {

    /** Word bank used for random games and for the frequency bot. */
    val wordBank: List<String> = listOf(
        "apple", "banana", "orange", "grapes", "mango", "lemon", "peach", "melon",
        "tiger", "elephant", "giraffe", "monkey", "rabbit", "dolphin", "penguin", "eagle",
        "guitar", "piano", "violin", "trumpet", "drums", "flute", "concert", "melody",
        "planet", "rocket", "galaxy", "comet", "star", "moon", "mars", "venus",
        "castle", "bridge", "garden", "forest", "river", "mountain", "ocean", "desert",
        "school", "library", "museum", "market", "hospital", "airport", "station", "hotel",
        "happy", "brave", "clever", "gentle", "honest", "kind", "proud", "calm",
        "winter", "summer", "autumn", "spring", "sunny", "rainy", "cloudy", "snowy",
        "computer", "keyboard", "mouse", "screen", "laptop", "tablet", "phone", "camera",
        "football", "cricket", "tennis", "hockey", "boxing", "swimming", "running", "cycling",
        "doctor", "teacher", "farmer", "pilot", "artist", "writer", "singer", "baker",
        "chocolate", "sandwich", "pizza", "pasta", "cheese", "bread", "butter", "honey",
        "journey", "adventure", "treasure", "mystery", "secret", "puzzle", "riddle", "magic",
    )

    fun newGame(word: String, maxWrong: Int = 6): HangmanState =
        HangmanState(word = word.trim().lowercase(), maxWrong = maxWrong)

    fun newGame(random: Random = Random.Default, maxWrong: Int = 6): HangmanState =
        newGame(wordBank.random(random), maxWrong)

    fun reset(word: String, maxWrong: Int = 6): HangmanState = newGame(word, maxWrong)

    fun guess(state: HangmanState, letter: Char): HangmanState {
        val lower = letter.lowercaseChar()
        if (!lower.isLetter()) return state
        if (isWon(state) || isLost(state)) return state
        if (lower in state.guessed) return state
        val guessed = state.guessed + lower
        val wrong = if (lower in state.word) state.wrongGuesses else state.wrongGuesses + 1
        return state.copy(guessed = guessed, wrongGuesses = wrong)
    }

    fun isWon(state: HangmanState): Boolean =
        state.word.isNotEmpty() && state.word.all { it in state.guessed }

    fun isLost(state: HangmanState): Boolean = state.wrongGuesses >= state.maxWrong

    /**
     * The setter for [round] of an online duel: player ONE on even
     * rounds, player TWO on odd rounds. The other player guesses.
     * Both devices derive this from the round index, never from a
     * payload, so they always agree on roles.
     */
    fun setterForRound(round: Int): PlayerId =
        if (round % 2 == 0) PlayerId.ONE else PlayerId.TWO

    /** The guesser for [round]: the player who is not the setter. */
    fun guesserForRound(round: Int): PlayerId = setterForRound(round).other()

    /**
     * Encodes one round's setup as the LiveMove payload for online
     * play, for example `{"type":"setup","round":0,"word":"apple"}`.
     * The setter sends this as the first move of the round. The word
     * travels in the payload because only the setter knows it; the
     * guesser's screen must never display it, only the masked word.
     */
    fun setupToJson(setup: HangmanSetup): String =
        """{"type":"setup","round":${setup.round},"word":"${setup.word.lowercase()}"}"""

    /**
     * Decodes a setup payload produced by [setupToJson]. Returns null
     * for malformed JSON, a missing or non-"setup" type, a round
     * outside 0..4, or a word that is not 2..12 letters, so a corrupt
     * payload can never crash a game.
     */
    fun setupFromJson(json: String): HangmanSetup? {
        return runCatching {
            val obj = Json.parseToJsonElement(json).jsonObject
            val type = stringField(obj, "type")
            if (type != "setup") return@runCatching null
            val round = obj["round"]?.jsonPrimitive?.intOrNull ?: return@runCatching null
            if (round !in 0 until HANGMAN_DUEL_ROUNDS) return@runCatching null
            val word = stringField(obj, "word") ?: return@runCatching null
            val lower = word.lowercase()
            if (lower.length !in 2..12 || !lower.all { it.isLetter() }) return@runCatching null
            HangmanSetup(round = round, word = lower)
        }.getOrNull()
    }

    /**
     * Encodes one letter guess as the LiveMove payload for online play,
     * for example `{"type":"guess","player":"TWO","round":0,"letter":"a"}`.
     * The `player` field carries the sender's slot because the
     * transport's player id is an opaque profile id the screen cannot
     * map to a slot.
     */
    fun guessToJson(guess: HangmanGuess): String =
        """{"type":"guess","player":"${guess.player.name}","round":${guess.round},"letter":"${guess.letter.lowercaseChar()}"}"""

    /** Alias following the TicTacToeEngine online naming. */
    fun moveToJson(guess: HangmanGuess): String = guessToJson(guess)

    /**
     * Decodes a guess payload produced by [guessToJson]. Returns null
     * for malformed JSON, a missing or non-"guess" type, an unknown
     * player, a round outside 0..4, or a letter that is not a single
     * letter, so a corrupt payload can never crash a game.
     */
    fun guessFromJson(json: String): HangmanGuess? {
        return runCatching {
            val obj = Json.parseToJsonElement(json).jsonObject
            val type = stringField(obj, "type")
            if (type != "guess") return@runCatching null
            val player = when (stringField(obj, "player")) {
                "ONE" -> PlayerId.ONE
                "TWO" -> PlayerId.TWO
                else -> return@runCatching null
            }
            val round = obj["round"]?.jsonPrimitive?.intOrNull ?: return@runCatching null
            if (round !in 0 until HANGMAN_DUEL_ROUNDS) return@runCatching null
            val letter = stringField(obj, "letter") ?: return@runCatching null
            if (letter.length != 1 || !letter[0].isLetter()) return@runCatching null
            HangmanGuess(player = player, round = round, letter = letter[0].lowercaseChar())
        }.getOrNull()
    }

    /** Alias following the TicTacToeEngine online naming. */
    fun moveFromJson(json: String): HangmanGuess? = guessFromJson(json)

    /**
     * Replays a whole online duel from scratch. [setups] are the parsed
     * setup moves and [guesses] the parsed guess moves, both in
     * sequence order. Rounds replay in round order: a round with no
     * setup has no state and its guesses are ignored; a round's
     * guesses apply only from its guesser (the setter never guesses)
     * through [guess]. The round winner is the guesser on a solve and
     * the setter when the gallows fills up. The duel is over once all
     * 5 rounds are over. This is a pure function of its inputs: calling
     * it again on the same lists returns the same result.
     */
    fun replayDuel(setups: List<HangmanSetup>, guesses: List<HangmanGuess>): HangmanDuelReplay {
        val setupByRound = setups.associateBy { it.round }
        val guessesByRound = guesses.groupBy { it.round }
        var scoreOne = 0
        var scoreTwo = 0
        val rounds = mutableMapOf<Int, HangmanRoundReplay>()
        for (round in 0 until HANGMAN_DUEL_ROUNDS) {
            val setup = setupByRound[round] ?: continue
            val guesser = guesserForRound(round)
            val setter = setterForRound(round)
            var state = newGame(setup.word)
            for (guess in guessesByRound[round].orEmpty()) {
                if (guess.player != guesser) continue
                state = guess(state, guess.letter)
            }
            val winner = when {
                isWon(state) -> guesser
                isLost(state) -> setter
                else -> null
            }
            val roundOver = winner != null
            if (winner == PlayerId.ONE) scoreOne++ else if (winner == PlayerId.TWO) scoreTwo++
            rounds[round] = HangmanRoundReplay(
                round = round,
                word = setup.word,
                state = state,
                winner = winner,
                roundOver = roundOver,
            )
        }
        return HangmanDuelReplay(
            scoreOne = scoreOne,
            scoreTwo = scoreTwo,
            rounds = rounds,
            duelOver = rounds.size == HANGMAN_DUEL_ROUNDS && rounds.values.all { it.roundOver },
        )
    }

    /**
     * Reads a string field from a JSON object, or null when the field is
     * missing, is not a JSON string, or the element is not a primitive.
     * Never throws, so a corrupt payload can never crash a game.
     */
    private fun stringField(obj: JsonObject, key: String): String? {
        val primitive = runCatching { obj[key]?.jsonPrimitive }.getOrNull() ?: return null
        return if (primitive.isString) primitive.content else null
    }

    /** Masked word, e.g. "_ A _" for a three-letter word with A revealed. */
    fun maskedWord(state: HangmanState): String =
        state.word.map { ch -> if (ch in state.guessed) ch.uppercaseChar().toString() else "_" }
            .joinToString(" ")

    fun remainingGuesses(state: HangmanState): Int = (state.maxWrong - state.wrongGuesses).coerceAtLeast(0)

    /**
     * Letter-frequency guesser: keeps only bank words matching the known
     * pattern and the wrong letters, then picks the most frequent
     * unguessed letter among them. Falls back to global frequency order.
     */
    fun botMove(state: HangmanState, difficulty: BotDifficulty, random: Random = Random.Default): Char? {
        if (isWon(state) || isLost(state)) return null
        val pattern = state.word.map { if (it in state.guessed) it else null }
        val wrongLetters = state.guessed.filter { it !in state.word }.toSet()
        val candidates = wordBank.filter { word ->
            word.length == state.word.length &&
                word.withIndex().all { (index, ch) ->
                    val known = pattern[index]
                    if (known != null) ch == known else ch !in wrongLetters && ch !in state.guessed
                }
        }
        val frequency = mutableMapOf<Char, Int>()
        val source = candidates.ifEmpty { wordBank.filter { it.length == state.word.length } }
        for (word in source) {
            for (ch in word) {
                if (ch !in state.guessed) frequency[ch] = (frequency[ch] ?: 0) + 1
            }
        }
        if (frequency.isEmpty()) {
            val fallback = "etaoinshrdlcumwfgypbvkjxqz"
            return fallback.firstOrNull { it !in state.guessed }
        }
        val bestScore = frequency.values.max()
        val best = frequency.filter { it.value == bestScore }.keys.toList()
        return when (difficulty) {
            BotDifficulty.EASY -> {
                // Easy sometimes picks a random unguessed letter.
                if (random.nextInt(3) == 0) {
                    ('a'..'z').filter { it !in state.guessed }.randomOrNull(random)
                } else {
                    best.random(random)
                }
            }
            else -> best.random(random)
        }
    }
}
