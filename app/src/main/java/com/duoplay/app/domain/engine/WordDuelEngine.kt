package com.duoplay.app.domain.engine

import com.duoplay.app.data.content.WordList
import com.duoplay.app.domain.model.PlayerId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.random.Random

/** Result for one letter of a Wordle-style guess. */
enum class LetterResult { CORRECT, PRESENT, ABSENT }

/** The shared setup for one online Word Duel, decoded from a setup envelope. */
data class WordSetup(
    val seed: Long,
    val word: String,
    val scramble: String,
)

/** One player's guess in one round of an online Word Duel, sent as a LiveMove payload. */
data class WordGuess(
    val player: PlayerId,
    val round: Int,
    val guess: String,
)

/**
 * The resolved outcome of one Word Duel round: who solved it, in how
 * many attempts, the points each side scored, and whether the round is
 * finished. A round is finished when both players are done — solved,
 * or out of their 6 attempts.
 */
data class WordRoundResult(
    val solvedOne: Boolean,
    val solvedTwo: Boolean,
    val attemptsOne: Int,
    val attemptsTwo: Int,
    val scoreOne: Int,
    val scoreTwo: Int,
    val roundOver: Boolean,
)

/**
 * The result of replaying a whole online Word Duel from scratch: the
 * shared scores and the per-round outcomes. Pure function of the
 * ordered move list, so replaying the same list always gives the same
 * result and never double-counts.
 */
data class WordDuelReplay(
    val scoreOne: Int,
    val scoreTwo: Int,
    val rounds: Map<Int, WordRoundResult>,
    val duelOver: Boolean,
)

class WordDuelEngine {

    val fiveLetterWords: List<String> = WordList.fiveLetterWords
    val scrambleWords: List<String> = WordList.scrambleWords

    /** True when the word is a known five-letter word (case-insensitive). */
    fun isValidWord(word: String): Boolean {
        val lower = word.trim().lowercase()
        return lower.length == 5 && lower in WordList.fiveLetterWords.toSet()
    }

    /**
     * Wordle-style feedback with correct duplicate-letter handling:
     * exact matches are marked CORRECT first, then remaining letters
     * are marked PRESENT only up to the number of times they still
     * occur unmatched in the answer.
     */
    fun feedback(guess: String, answer: String): List<LetterResult> {
        val g = guess.trim().lowercase()
        val a = answer.trim().lowercase()
        require(g.length == a.length) { "Guess and answer must have the same length" }
        val result = MutableList(g.length) { LetterResult.ABSENT }
        val remaining = mutableMapOf<Char, Int>()
        for (i in g.indices) {
            if (g[i] == a[i]) {
                result[i] = LetterResult.CORRECT
            } else {
                remaining[a[i]] = (remaining[a[i]] ?: 0) + 1
            }
        }
        for (i in g.indices) {
            if (result[i] == LetterResult.CORRECT) continue
            val count = remaining[g[i]] ?: 0
            if (count > 0) {
                result[i] = LetterResult.PRESENT
                remaining[g[i]] = count - 1
            }
        }
        return result
    }

    fun isCorrectGuess(guess: String, answer: String): Boolean =
        feedback(guess, answer).all { it == LetterResult.CORRECT }

    /** Shuffles a word's letters; retries so the result differs when possible. */
    fun scramble(word: String, random: Random = Random.Default): String {
        val letters = word.toList()
        if (letters.toSet().size <= 1) return word
        repeat(10) {
            val shuffled = letters.shuffled(random).joinToString("")
            if (shuffled != word) return shuffled
        }
        return letters.shuffled(random).joinToString("")
    }

    fun randomWord(random: Random = Random.Default): String = fiveLetterWords.random(random)

    fun randomScrambleWord(random: Random = Random.Default): String = scrambleWords.random(random)

    /**
     * The shared answer word for [round] of an online duel, picked
     * deterministically from [seed]: round 0 is
     * `fiveLetterWords[seed mod size]`, later rounds step forward by
     * round, so both devices derive the same word for every round
     * without either device choosing it. Using a different word per
     * round (instead of one word for the whole duel) keeps rounds 2-5
     * from being free solves once round 1 reveals the word.
     */
    fun wordForRound(seed: Long, round: Int): String {
        require(round >= 0) { "Round cannot be negative" }
        val size = fiveLetterWords.size.toLong()
        val raw = (seed + round.toLong() * 97L) % size
        val index = ((raw + size) % size).toInt()
        return fiveLetterWords[index]
    }

    /** The deterministic scramble of the round's answer word, from the same seed. */
    fun scrambleForRound(seed: Long, round: Int): String =
        scramble(wordForRound(seed, round), Random(seed + round.toLong()))

    /**
     * Builds the setup envelope for [matchId], deriving the seed with
     * [OnlineSetup.seedForMatch] so both devices derive the same words.
     * The `word` and `scramble` fields carry the round 0 word and its
     * scramble; later rounds are derived from the seed with
     * [wordForRound]. The host sends this as the first move of the match.
     */
    fun setupJsonForMatch(matchId: String): String {
        val seed = OnlineSetup.seedForMatch(matchId)
        return setupToJson(seed)
    }

    /** Builds a setup envelope for an explicit [seed] (tests and callers that already have one). */
    fun setupToJson(seed: Long): String {
        val word = wordForRound(seed, 0)
        val scrambled = scrambleForRound(seed, 0)
        return OnlineSetup.buildSetupJson(
            seed,
            """{"word":"$word","scramble":"$scrambled"}""",
        )
    }

    /**
     * Decodes a setup envelope produced by [setupToJson] or
     * [setupJsonForMatch]. Returns null for malformed JSON, a missing
     * or non-"setup" type, a missing or non-numeric seed, a word that
     * is not a known five-letter word, or a scramble that is not a
     * rearrangement of the word's letters.
     */
    fun setupFromJson(json: String): WordSetup? {
        val envelope = OnlineSetup.parseSetupJson(json) ?: return null
        val extra = runCatching {
            envelope.extraJson?.let { Json.parseToJsonElement(it).jsonObject }
        }.getOrNull() ?: return null
        val word = stringField(extra, "word") ?: return null
        if (!isValidWord(word)) return null
        val scramble = stringField(extra, "scramble") ?: return null
        if (scramble.length != 5 || scramble.lowercase().toList().sorted() != word.toList().sorted()) return null
        return WordSetup(seed = envelope.seed, word = word, scramble = scramble.lowercase())
    }

    /**
     * Encodes one guess as the LiveMove payload for online play, for
     * example `{"type":"guess","player":"ONE","round":0,"guess":"paper"}`.
     * The `player` field carries the sender's slot because the
     * transport's player id is an opaque profile id the screen cannot
     * map to a slot.
     */
    fun guessToJson(guess: WordGuess): String =
        """{"type":"guess","player":"${guess.player.name}","round":${guess.round},"guess":"${guess.guess.lowercase()}"}"""

    /** Alias following the TicTacToeEngine online naming. */
    fun moveToJson(guess: WordGuess): String = guessToJson(guess)

    /**
     * Decodes a guess payload produced by [guessToJson]. Returns null
     * for malformed JSON, a missing or non-"guess" type, an unknown
     * player, a round outside 0..4, or a guess that is not 5 letters,
     * so a corrupt payload can never crash a game.
     */
    fun guessFromJson(json: String): WordGuess? {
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
            if (round !in 0..4) return@runCatching null
            val guess = stringField(obj, "guess") ?: return@runCatching null
            val lower = guess.lowercase()
            if (lower.length != 5 || !lower.all { it.isLetter() }) return@runCatching null
            WordGuess(player = player, round = round, guess = lower)
        }.getOrNull()
    }

    /** Alias following the TicTacToeEngine online naming. */
    fun moveFromJson(json: String): WordGuess? = guessFromJson(json)

    /**
     * Resolves one round from both players' guesses, in the order they
     * were sent. Only the first 6 guesses per player count. The first
     * player to solve scores [scoreFor] on the attempt that solved it;
     * a player who never solves scores 0 for the round. The round is
     * over when both players are done (solved, or 6 attempts used).
     * Both devices compute this from the shared guess history, never
     * from local-only state, so they always agree on the round winner.
     */
    fun resolveRound(word: String, guessesOne: List<String>, guessesTwo: List<String>): WordRoundResult {
        val answer = word.trim().lowercase()
        val one = guessesOne.take(6)
        val two = guessesTwo.take(6)
        val solvedOneIndex = one.indexOfFirst { it.equals(answer, ignoreCase = true) }
        val solvedTwoIndex = two.indexOfFirst { it.equals(answer, ignoreCase = true) }
        val solvedOne = solvedOneIndex >= 0
        val solvedTwo = solvedTwoIndex >= 0
        val scoreOne = if (solvedOne) scoreFor(solvedOneIndex + 1) else 0
        val scoreTwo = if (solvedTwo) scoreFor(solvedTwoIndex + 1) else 0
        val doneOne = solvedOne || one.size >= 6
        val doneTwo = solvedTwo || two.size >= 6
        return WordRoundResult(
            solvedOne = solvedOne,
            solvedTwo = solvedTwo,
            attemptsOne = one.size,
            attemptsTwo = two.size,
            scoreOne = scoreOne,
            scoreTwo = scoreTwo,
            roundOver = doneOne && doneTwo,
        )
    }

    /**
     * Replays a whole online duel from scratch. [seed] is the shared
     * setup seed; [guesses] are the parsed guess moves in sequence
     * order. Words come from [wordForRound] on both devices, so the
     * scores depend only on the shared move list. The duel is over
     * once all 5 rounds are over. This is a pure function of its
     * inputs: calling it again on the same list returns the same result.
     */
    fun replayGuesses(seed: Long, guesses: List<WordGuess>): WordDuelReplay {
        val byRound = mutableMapOf<Int, MutableMap<PlayerId, MutableList<String>>>()
        for (guess in guesses) {
            val perRound = byRound.getOrPut(guess.round) { mutableMapOf() }
            perRound.getOrPut(guess.player) { mutableListOf() }.add(guess.guess)
        }
        var scoreOne = 0
        var scoreTwo = 0
        val rounds = mutableMapOf<Int, WordRoundResult>()
        for (round in 0..4) {
            val perRound = byRound[round]
            val result = resolveRound(
                word = wordForRound(seed, round),
                guessesOne = perRound?.get(PlayerId.ONE).orEmpty(),
                guessesTwo = perRound?.get(PlayerId.TWO).orEmpty(),
            )
            rounds[round] = result
            scoreOne += result.scoreOne
            scoreTwo += result.scoreTwo
        }
        return WordDuelReplay(
            scoreOne = scoreOne,
            scoreTwo = scoreTwo,
            rounds = rounds,
            duelOver = rounds.values.all { it.roundOver },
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

    /** Fewer attempts score more: 1st try 1000 down to 100 on the 6th, 0 after that. */
    fun scoreFor(attemptsUsed: Int): Int {
        return when (attemptsUsed) {
            1 -> 1000
            2 -> 800
            3 -> 600
            4 -> 400
            5 -> 200
            6 -> 100
            else -> 0
        }
    }
}
