package com.duoplay.app.domain.engine

import com.duoplay.app.data.content.QuizBank
import com.duoplay.app.data.content.QuizCategory
import com.duoplay.app.data.content.QuizQuestion
import com.duoplay.app.domain.model.PlayerId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.random.Random

/** One player's answer to one duel question, sent as a LiveMove payload. */
data class QuizAnswer(
    val player: PlayerId,
    val questionIndex: Int,
    val choice: Int,
    val millisTaken: Long,
)

/** The shared setup for one online Quiz Duel, decoded from a setup envelope. */
data class QuizSetup(
    val seed: Long,
    val count: Int,
)

/**
 * The result of replaying a whole online Quiz Duel from scratch: the
 * shared scores, every accepted answer (first answer per player per
 * question wins), and whether the duel is finished. Pure function of
 * the ordered move list, so replaying the same list always gives the
 * same result and never double-counts.
 */
data class QuizDuelReplay(
    val scoreOne: Int,
    val scoreTwo: Int,
    val answers: Map<Int, Map<PlayerId, QuizAnswer>>,
    val duelOver: Boolean,
)

/**
 * Quiz Duel. Both players answer the same questions; faster correct
 * answers score more points.
 *
 * Online play: the host (player ONE) sends a setup envelope as the
 * first move, `{"type":"setup","seed":<long>,"count":10}`, and both
 * devices build the identical question list with
 * [questionsForAll(count, seed)]. Each player then sends one answer
 * per question, `{"type":"answer","player":"ONE","q":0,"choice":2,
 * "ms":1234}`. The `player` field carries the sender's slot because
 * the transport's player id is an opaque profile id the screen cannot
 * map to a slot. Both devices replay the whole ordered move list from
 * scratch with [replayAnswers] on every change — never folding onto
 * current state — so both sides always agree on scores and winner.
 */
class QuizDuelEngine {

    fun questionsFor(category: QuizCategory, count: Int, seed: Long): List<QuizQuestion> {
        require(count >= 0) { "Count cannot be negative" }
        val pool = QuizBank.questions.filter { it.category == category }
        return pool.shuffled(Random(seed)).take(count)
    }

    fun questionsForAll(count: Int, seed: Long): List<QuizQuestion> {
        require(count >= 0) { "Count cannot be negative" }
        return QuizBank.questions.shuffled(Random(seed)).take(count)
    }

    /**
     * Faster correct answers score more: 1000 at instant, losing
     * 1 point per 10 ms, never below 100 for a correct answer.
     * A wrong answer scores 0.
     */
    fun pointsFor(correct: Boolean, millisTaken: Long): Int {
        if (!correct) return 0
        val taken = millisTaken.coerceAtLeast(0)
        return (1000 - (taken / 10)).toInt().coerceIn(100, 1000)
    }

    fun duelWinner(scoreOne: Int, scoreTwo: Int): PlayerId? {
        return when {
            scoreOne > scoreTwo -> PlayerId.ONE
            scoreTwo > scoreOne -> PlayerId.TWO
            else -> null
        }
    }

    /**
     * Builds the setup envelope for [matchId], deriving the seed with
     * [OnlineSetup.seedForMatch] so both devices derive the same
     * questions. The host sends this as the first move of the match.
     */
    fun setupJsonForMatch(matchId: String, count: Int = 10): String =
        OnlineSetup.buildSetupJsonForMatch(matchId, """{"count":$count}""")

    /** Builds a setup envelope for an explicit [seed] (tests and callers that already have one). */
    fun setupToJson(seed: Long, count: Int = 10): String =
        OnlineSetup.buildSetupJson(seed, """{"count":$count}""")

    /**
     * Decodes a setup envelope produced by [setupToJson] or
     * [setupJsonForMatch]. Returns null for malformed JSON, a missing
     * or non-"setup" type, a missing or non-numeric seed, or a missing
     * or non-numeric count outside 1..201.
     */
    fun setupFromJson(json: String): QuizSetup? {
        val envelope = OnlineSetup.parseSetupJson(json) ?: return null
        val count = runCatching {
            envelope.extraJson?.let { Json.parseToJsonElement(it).jsonObject["count"]?.jsonPrimitive?.intOrNull }
        }.getOrNull() ?: return null
        if (count !in 1..QuizBank.questions.size) return null
        return QuizSetup(seed = envelope.seed, count = count)
    }

    /**
     * Encodes one answer as the LiveMove payload for online play, for
     * example `{"type":"answer","player":"ONE","q":0,"choice":2,"ms":1234}`.
     */
    fun answerToJson(answer: QuizAnswer): String =
        """{"type":"answer","player":"${answer.player.name}","q":${answer.questionIndex},"choice":${answer.choice},"ms":${answer.millisTaken}}"""

    /** Alias following the TicTacToeEngine online naming. */
    fun moveToJson(answer: QuizAnswer): String = answerToJson(answer)

    /**
     * Decodes an answer payload produced by [answerToJson]. Returns null
     * for malformed JSON, a missing or non-"answer" type, an unknown
     * player, a question index outside 0..200, a choice outside 0..3,
     * or a missing or negative answer time, so a corrupt payload can
     * never crash a game.
     */
    fun answerFromJson(json: String): QuizAnswer? {
        return runCatching {
            val obj = Json.parseToJsonElement(json).jsonObject
            val typeElement = obj["type"]?.jsonPrimitive
            val type = if (typeElement?.isString == true) typeElement.content else null
            if (type != "answer") return@runCatching null
            val playerElement = obj["player"]?.jsonPrimitive
            val player = when (if (playerElement?.isString == true) playerElement.content else null) {
                "ONE" -> PlayerId.ONE
                "TWO" -> PlayerId.TWO
                else -> return@runCatching null
            }
            val questionIndex = obj["q"]?.jsonPrimitive?.intOrNull ?: return@runCatching null
            if (questionIndex !in 0..200) return@runCatching null
            val choice = obj["choice"]?.jsonPrimitive?.intOrNull ?: return@runCatching null
            if (choice !in 0..3) return@runCatching null
            val millis = obj["ms"]?.jsonPrimitive?.longOrNull ?: return@runCatching null
            if (millis < 0) return@runCatching null
            QuizAnswer(player = player, questionIndex = questionIndex, choice = choice, millisTaken = millis)
        }.getOrNull()
    }

    /** Alias following the TicTacToeEngine online naming. */
    fun moveFromJson(json: String): QuizAnswer? = answerFromJson(json)

    /**
     * Replays a whole online duel from scratch. [questions] is the
     * shared list both devices built from the setup seed; [answers]
     * are the parsed answer moves in sequence order. The first answer
     * per player per question wins (later duplicates are ignored);
     * answers for questions outside the list are ignored. Scores come
     * from [pointsFor] against the shared questions, so both devices
     * agree exactly. The duel is over once every question has both
     * players' answers. This is a pure function of its inputs: calling
     * it again on the same list returns the same result.
     */
    fun replayAnswers(questions: List<QuizQuestion>, answers: List<QuizAnswer>): QuizDuelReplay {
        val accepted = mutableMapOf<Int, MutableMap<PlayerId, QuizAnswer>>()
        for (answer in answers) {
            if (answer.questionIndex !in questions.indices) continue
            val perQuestion = accepted.getOrPut(answer.questionIndex) { mutableMapOf() }
            perQuestion.putIfAbsent(answer.player, answer)
        }
        var scoreOne = 0
        var scoreTwo = 0
        for ((index, question) in questions.withIndex()) {
            val perQuestion = accepted[index] ?: continue
            perQuestion[PlayerId.ONE]?.let { answer ->
                scoreOne += pointsFor(answer.choice == question.correctIndex, answer.millisTaken)
            }
            perQuestion[PlayerId.TWO]?.let { answer ->
                scoreTwo += pointsFor(answer.choice == question.correctIndex, answer.millisTaken)
            }
        }
        val duelOver = questions.isNotEmpty() &&
            questions.indices.all { index -> accepted[index]?.size == 2 }
        return QuizDuelReplay(
            scoreOne = scoreOne,
            scoreTwo = scoreTwo,
            answers = accepted,
            duelOver = duelOver,
        )
    }
}
