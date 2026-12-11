package com.duoplay.app.domain.engine

import com.duoplay.app.data.content.CoupleQuestion
import com.duoplay.app.data.content.CoupleQuizBank
import com.duoplay.app.domain.model.PlayerId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.random.Random

/**
 * Couple Quiz. One partner answers questions about the other; each
 * answer matching the stored correct option scores one point.
 * No bot makes sense here: local/online only.
 */
class CoupleQuizEngine {

    /** Counts how many answers match the questions' correct options, by position. */
    fun score(answers: List<Int>, questions: List<CoupleQuestion>): Int {
        var total = 0
        for (index in questions.indices) {
            if (index < answers.size && answers[index] == questions[index].correctIndex) total++
        }
        return total
    }

    /** Percentage score from 0 to 100. */
    fun percentage(answers: List<Int>, questions: List<CoupleQuestion>): Int {
        if (questions.isEmpty()) return 0
        return (score(answers, questions) * 100) / questions.size
    }

    /** True when every answered question was correct. */
    fun isPerfect(answers: List<Int>, questions: List<CoupleQuestion>): Boolean =
        questions.isNotEmpty() && score(answers, questions) == questions.size

    // ---- Live online play -------------------------------------------------
    //
    // Who Knows Me Best is a simultaneous / shared-state game: there is
    // no turn. The host (player ONE) sends the setup envelope as
    // sequence 0; both devices pick the same questions from the seed.
    // Each player then answers every question at their own pace, one
    // move per answer. Both devices score with score(answers,
    // questions) once both players have answered all questions.
    //
    // Payloads (the "type" field tells them apart; extra fields are
    // ignored by the parsers):
    //   setup   {"type":"setup","seed":123,"count":10}
    //   answer  {"type":"answer","q":0,"choice":2,"player":1}
    // "player" is the sender's slot (1 or 2), because a LiveMove's
    // playerId is a profile id the screen cannot map to a slot, and
    // both players send answers for the same questions.
    //
    // Shared derivation, identical on both devices (documented exactly):
    // questions = CoupleQuizBank.questions at the indices produced by
    // shuffling the bank indices 0..size-1 with Random(seed) and taking
    // the first `count` of them, in that shuffled order. The screen
    // must not reveal the partner's answer to a question before you
    // have answered it yourself.
    //
    // Truth or Dare cards are NOT synced move-by-move: they are local
    // to each device from the daily deck. Only the quiz part is synced.
    //
    // Replay: the screen rebuilds the shared state from scratch on
    // every onlineMoves change by folding the whole ordered move list
    // from a fresh state (see foldOnlineMoves). The first answer per
    // player per question wins; later answers for the same question are
    // ignored, so replaying the list reproduces the same answers.

    /** Questions in one online quiz. */
    companion object {
        const val ONLINE_QUESTION_COUNT = 10
    }

    /**
     * The questions for an online quiz: the bank indices shuffled with
     * Random([seed]), the first [count] taken in shuffled order.
     */
    fun questionsFor(seed: Long, count: Int = ONLINE_QUESTION_COUNT): List<CoupleQuestion> {
        val safeCount = count.coerceIn(1, CoupleQuizBank.questions.size)
        val indices = CoupleQuizBank.questions.indices.shuffled(Random(seed)).take(safeCount)
        return indices.map { CoupleQuizBank.questions[it] }
    }

    /** One online Couple Quiz payload. */
    sealed interface CoupleQuizOnlineMove {
        data class Setup(val seed: Long, val count: Int) : CoupleQuizOnlineMove
        data class Answer(val question: Int, val choice: Int, val player: PlayerId) : CoupleQuizOnlineMove
    }

    /**
     * Encodes an online payload as the LiveMove JSON, following
     * [TicTacToeEngine.moveToJson]. The setup envelope is the
     * OnlineSetup envelope with the question count merged in as an
     * extra field, so OnlineSetup.parseSetupJson reads it too.
     */
    fun moveToJson(move: CoupleQuizOnlineMove): String = when (move) {
        is CoupleQuizOnlineMove.Setup ->
            OnlineSetup.buildSetupJson(move.seed, """{"count":${move.count}}""")
        is CoupleQuizOnlineMove.Answer -> {
            val player = if (move.player == PlayerId.ONE) 1 else 2
            """{"type":"answer","q":${move.question},"choice":${move.choice},"player":$player}"""
        }
    }

    /** Builds the setup envelope for [seed] with [count] questions. */
    fun setupJson(seed: Long, count: Int = ONLINE_QUESTION_COUNT): String =
        moveToJson(CoupleQuizOnlineMove.Setup(seed, count))

    /** Builds an answer payload for question [question]. */
    fun answerJson(question: Int, choice: Int, player: PlayerId): String =
        moveToJson(CoupleQuizOnlineMove.Answer(question, choice, player))

    /**
     * Decodes a LiveMove payload produced by [moveToJson]. Returns null
     * for malformed JSON, a missing or unknown type, a missing or
     * non-numeric seed, a count outside 1..60, a question index outside
     * 0..59, a choice outside 0..3, or a player slot other than 1 or 2,
     * so a corrupt payload can never crash a game.
     */
    fun moveFromJson(moveJson: String): CoupleQuizOnlineMove? {
        val obj = runCatching {
            Json.parseToJsonElement(moveJson).jsonObject
        }.getOrNull() ?: return null
        val type = obj["type"]?.jsonPrimitive?.let { if (it.isString) it.content else null }
            ?: return null
        return when (type) {
            "setup" -> {
                val seed = obj["seed"]?.jsonPrimitive?.longOrNull ?: return null
                val count = obj["count"]?.jsonPrimitive?.intOrNull ?: return null
                if (count !in 1..CoupleQuizBank.questions.size) return null
                CoupleQuizOnlineMove.Setup(seed, count)
            }
            "answer" -> {
                val question = obj["q"]?.jsonPrimitive?.intOrNull ?: return null
                if (question !in CoupleQuizBank.questions.indices) return null
                val choice = obj["choice"]?.jsonPrimitive?.intOrNull ?: return null
                if (choice !in 0..3) return null
                val player = when (obj["player"]?.jsonPrimitive?.intOrNull) {
                    1 -> PlayerId.ONE
                    2 -> PlayerId.TWO
                    else -> return null
                }
                CoupleQuizOnlineMove.Answer(question, choice, player)
            }
            else -> null
        }
    }

    /**
     * The shared online state, rebuilt by folding the ordered move list
     * from a fresh state on every change. Answers are stored per
     * question index (null = not answered yet); the first answer per
     * player per question wins. Scores are only meaningful once
     * [isComplete] is true.
     */
    data class CoupleQuizOnlineState(
        val seed: Long? = null,
        val count: Int = ONLINE_QUESTION_COUNT,
        val questions: List<CoupleQuestion> = emptyList(),
        val answersOne: List<Int?> = emptyList(),
        val answersTwo: List<Int?> = emptyList(),
    ) {
        /** True when both players have answered every question. */
        val isComplete: Boolean
            get() = questions.isNotEmpty() &&
                answersOne.size == questions.size && answersOne.all { it != null } &&
                answersTwo.size == questions.size && answersTwo.all { it != null }
        val isOver: Boolean get() = isComplete
        val winner: PlayerId?
            get() = when {
                !isComplete -> null
                else -> {
                    val (one, two) = scores()
                    when {
                        one > two -> PlayerId.ONE
                        two > one -> PlayerId.TWO
                        else -> null
                    }
                }
            }
        /** Scores (correct answers) for player ONE and player TWO; 0,0 until complete. */
        fun scores(): Pair<Int, Int> {
            if (!isComplete) return 0 to 0
            val engine = CoupleQuizEngine()
            return engine.score(answersOne.map { it!! }, questions) to
                engine.score(answersTwo.map { it!! }, questions)
        }
    }

    /**
     * Folds the ordered LiveMove payloads of one online match into the
     * shared state, replaying from a fresh state. The setup must come
     * first (later setups are ignored) and fixes the questions via
     * [questionsFor]; answers for a question index beyond the quiz, or
     * before any setup, are ignored.
     */
    fun foldOnlineMoves(moveJsons: List<String>): CoupleQuizOnlineState {
        var state = CoupleQuizOnlineState()
        for (json in moveJsons) {
            val move = moveFromJson(json) ?: continue
            when (move) {
                is CoupleQuizOnlineMove.Setup -> {
                    if (state.seed == null) {
                        val questions = questionsFor(move.seed, move.count)
                        state = CoupleQuizOnlineState(
                            seed = move.seed,
                            count = move.count,
                            questions = questions,
                            answersOne = List(questions.size) { null },
                            answersTwo = List(questions.size) { null },
                        )
                    }
                }
                is CoupleQuizOnlineMove.Answer -> {
                    if (move.question !in state.answersOne.indices) continue
                    val answers = if (move.player == PlayerId.ONE) state.answersOne else state.answersTwo
                    if (answers[move.question] != null) continue
                    val updated = answers.toMutableList()
                    updated[move.question] = move.choice
                    state = if (move.player == PlayerId.ONE) {
                        state.copy(answersOne = updated)
                    } else {
                        state.copy(answersTwo = updated)
                    }
                }
            }
        }
        return state
    }
}
