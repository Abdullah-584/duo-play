package com.duoplay.app.domain.engine

import com.duoplay.app.domain.model.PlayerId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** Pure state machine for Reaction Race. No bot makes sense here: local/online only. */
enum class ReactionPhase { WAITING, READY, GO, TOO_EARLY, DONE }

data class ReactionState(
    val phase: ReactionPhase = ReactionPhase.WAITING,
    val reactionMs: Long? = null,
    val scoreOne: Int = 0,
    val scoreTwo: Int = 0,
    val roundsPlayed: Int = 0,
)

class ReactionEngine {

    /** Starts a fresh round: waiting for the signal. */
    fun startRound(): ReactionState = ReactionState(phase = ReactionPhase.WAITING)

    fun reset(): ReactionState = startRound()

    /** Moves a waiting round into the ready (countdown) phase. */
    fun ready(state: ReactionState): ReactionState =
        if (state.phase == ReactionPhase.WAITING) state.copy(phase = ReactionPhase.READY) else state

    /** The light turns green: players may now tap. */
    fun onGreen(state: ReactionState): ReactionState =
        if (state.phase == ReactionPhase.WAITING || state.phase == ReactionPhase.READY) {
            state.copy(phase = ReactionPhase.GO)
        } else {
            state
        }

    /**
     * Records a tap. Tapping before GO is too early; tapping on GO
     * records the reaction time and finishes the round.
     */
    fun tap(state: ReactionState, reactionMs: Long): ReactionState {
        return when (state.phase) {
            ReactionPhase.GO -> {
                require(reactionMs >= 0) { "Reaction time cannot be negative" }
                state.copy(phase = ReactionPhase.DONE, reactionMs = reactionMs)
            }
            ReactionPhase.WAITING, ReactionPhase.READY -> state.copy(phase = ReactionPhase.TOO_EARLY)
            ReactionPhase.TOO_EARLY, ReactionPhase.DONE -> state
        }
    }

    /** Awards a finished round to a player and returns a fresh waiting state. */
    fun applyRoundResult(state: ReactionState, winner: PlayerId?): ReactionState {
        val scoreOne = state.scoreOne + if (winner == PlayerId.ONE) 1 else 0
        val scoreTwo = state.scoreTwo + if (winner == PlayerId.TWO) 1 else 0
        return ReactionState(
            phase = ReactionPhase.WAITING,
            scoreOne = scoreOne,
            scoreTwo = scoreTwo,
            roundsPlayed = state.roundsPlayed + 1,
        )
    }

    /** Fastest tap wins a round: lower reaction time wins. Null means no valid tap. */
    fun roundWinner(reactionOneMs: Long?, reactionTwoMs: Long?): PlayerId? {
        return when {
            reactionOneMs == null && reactionTwoMs == null -> null
            reactionOneMs == null -> PlayerId.TWO
            reactionTwoMs == null -> PlayerId.ONE
            reactionOneMs < reactionTwoMs -> PlayerId.ONE
            reactionTwoMs < reactionOneMs -> PlayerId.TWO
            else -> null
        }
    }

    /** Best of 7: first player to 4 round wins takes the series. */
    fun seriesWinner(scores: List<PlayerId?>): PlayerId? {
        val one = scores.count { it == PlayerId.ONE }
        val two = scores.count { it == PlayerId.TWO }
        return when {
            one >= 4 -> PlayerId.ONE
            two >= 4 -> PlayerId.TWO
            else -> null
        }
    }

    /** Best of 7 from running totals: first to 4 wins. */
    fun seriesWinner(scoreOne: Int, scoreTwo: Int): PlayerId? {
        return when {
            scoreOne >= 4 -> PlayerId.ONE
            scoreTwo >= 4 -> PlayerId.TWO
            else -> null
        }
    }

    fun seriesWinner(state: ReactionState): PlayerId? = seriesWinner(state.scoreOne, state.scoreTwo)

    // ---- Live online play -------------------------------------------------
    //
    // Reaction Race is a simultaneous / shared-state game: there is no
    // turn. The host (player ONE) sends the match setup envelope
    // {"type":"setup","seed":N} as sequence 0, then one "go" per round.
    // Best of 7, first to 4 (rounds are 0-based, 0..6).
    //
    // Payloads (the "type" field tells them apart; extra fields are
    // ignored by the parsers):
    //   go   {"type":"go","round":0,"delayMs":2300}
    //   tap  {"type":"tap","round":0,"ms":243,"player":1}
    //        ms is the tap time in milliseconds, or -1 for a tap made
    //        before green (too early), which counts as no valid tap for
    //        that round. "player" is the sender's slot (1 or 2), because
    //        a LiveMove's playerId is a profile id the screen cannot map
    //        to a slot, and both players send taps for the same round.
    //
    // Green timing is approximate, not millisecond-perfect: the "go"
    // move arrives on each device, and each device waits delayMs and
    // then shows green and measures its own tap from its own green
    // display, so network latency makes the two green times differ by a
    // small amount. Each player sends exactly one tap per round.
    //
    // Replay: the screen rebuilds the shared state from scratch on
    // every onlineMoves change by folding the whole ordered move list
    // from a fresh state (see foldOnlineMoves). Taps are collected with
    // SimultaneousSync, rebuilt from the same list each time; a round
    // resolves only when both taps are present, so a too-early tap by
    // one player alone never ends the round for the other.

    /** Rounds in one online series (0-based). First to 4 wins. */
    companion object {
        const val ONLINE_ROUNDS = 7
        const val ONLINE_WINS_NEEDED = 4
    }

    /**
     * The green delay for [round], derived deterministically from the
     * match [seed]: 1500ms plus Random(seed + round) in 0..2499, so
     * 1500..3999ms. The host sends this delay in the "go" move, so both
     * devices wait the same delay even though only the host derives it.
     */
    fun delayForRound(seed: Long, round: Int): Long =
        1500L + kotlin.random.Random(seed + round).nextLong(2500L)

    /** One online Reaction Race payload. */
    sealed interface ReactionOnlineMove {
        data class Go(val round: Int, val delayMs: Long) : ReactionOnlineMove
        data class Tap(val round: Int, val ms: Long, val player: PlayerId) : ReactionOnlineMove
    }

    /**
     * Encodes an online payload as the LiveMove JSON, following
     * [TicTacToeEngine.moveToJson].
     */
    fun moveToJson(move: ReactionOnlineMove): String = when (move) {
        is ReactionOnlineMove.Go ->
            """{"type":"go","round":${move.round},"delayMs":${move.delayMs}}"""
        is ReactionOnlineMove.Tap -> {
            val player = if (move.player == PlayerId.ONE) 1 else 2
            """{"type":"tap","round":${move.round},"ms":${move.ms},"player":$player}"""
        }
    }

    /** Builds a "go" payload for [round] with [delayMs]. */
    fun goJson(round: Int, delayMs: Long): String =
        moveToJson(ReactionOnlineMove.Go(round, delayMs))

    /** Builds a tap payload for [round]. Use ms = -1 for a too-early tap. */
    fun tapJson(round: Int, ms: Long, player: PlayerId): String =
        moveToJson(ReactionOnlineMove.Tap(round, ms, player))

    /**
     * Decodes a LiveMove payload produced by [moveToJson]. Returns null
     * for malformed JSON, a missing or unknown type, a round outside
     * 0..6, a delay outside 500..10000ms, a tap time other than -1 or
     * 0..30000ms, or a player slot other than 1 or 2, so a corrupt
     * payload can never crash a game. The match setup envelope
     * {"type":"setup","seed":N} is not a round payload and returns null
     * here; the screen parses it with OnlineSetup.parseSetupJson.
     */
    fun moveFromJson(moveJson: String): ReactionOnlineMove? {
        val obj = runCatching {
            Json.parseToJsonElement(moveJson).jsonObject
        }.getOrNull() ?: return null
        val type = obj["type"]?.jsonPrimitive?.let { if (it.isString) it.content else null }
            ?: return null
        val round = obj["round"]?.jsonPrimitive?.intOrNull ?: return null
        if (round !in 0 until ONLINE_ROUNDS) return null
        return when (type) {
            "go" -> {
                val delayMs = obj["delayMs"]?.jsonPrimitive?.longOrNull ?: return null
                if (delayMs !in 500L..10000L) return null
                ReactionOnlineMove.Go(round, delayMs)
            }
            "tap" -> {
                val ms = obj["ms"]?.jsonPrimitive?.longOrNull ?: return null
                if (ms != -1L && ms !in 0L..30000L) return null
                val player = when (obj["player"]?.jsonPrimitive?.intOrNull) {
                    1 -> PlayerId.ONE
                    2 -> PlayerId.TWO
                    else -> return null
                }
                ReactionOnlineMove.Tap(round, ms, player)
            }
            else -> null
        }
    }

    /** Converts a tap payload value to a reaction time: -1 means no valid tap. */
    fun tapMsToReaction(ms: Long): Long? = if (ms < 0) null else ms

    /**
     * The shared online state, rebuilt by folding the ordered move list
     * from a fresh state on every change. [goDelays] holds the delay
     * for each round the host has started; [roundWinners] holds the
     * winner of each resolved round (null entry = drawn round, both
     * too early or equal times); [tappedPlayers] holds, per round, the
     * players who have already tapped, so the screen can show "Waiting
     * for your partner's tap" and never send a second tap.
     */
    data class ReactionOnlineState(
        val seed: Long? = null,
        val goDelays: Map<Int, Long> = emptyMap(),
        val roundWinners: Map<Int, PlayerId?> = emptyMap(),
        val tappedPlayers: Map<Int, Set<PlayerId>> = emptyMap(),
    ) {
        val scoreOne: Int get() = roundWinners.values.count { it == PlayerId.ONE }
        val scoreTwo: Int get() = roundWinners.values.count { it == PlayerId.TWO }
        /** The series winner once someone reaches 4, else null. */
        val seriesWinner: PlayerId?
            get() = when {
                scoreOne >= ONLINE_WINS_NEEDED -> PlayerId.ONE
                scoreTwo >= ONLINE_WINS_NEEDED -> PlayerId.TWO
                else -> null
            }
        /** True once the series is decided or all 7 rounds are resolved. */
        val isOver: Boolean
            get() = seriesWinner != null || roundWinners.size >= ONLINE_ROUNDS
        /** The first round with no "go" yet and no resolved winner, or null when over. */
        val currentRound: Int?
            get() {
                if (isOver) return null
                return (0 until ONLINE_ROUNDS).firstOrNull { it !in roundWinners }
            }
    }

    /**
     * Folds the ordered LiveMove payloads of one online match into the
     * shared state, replaying from a fresh state. [matchSeed] is the
     * seed from the match setup envelope (OnlineSetup.parseSetupJson).
     * Taps feed a fresh SimultaneousSync collector keyed by round, so
     * a round resolves only with both players' taps, in player order,
     * duplicates and late taps are ignored, and the winner comes from
     * [roundWinner] on both devices. A "go" for a round that already
     * has one is ignored (the first go wins).
     */
    fun foldOnlineMoves(moveJsons: List<String>, matchSeed: Long?): ReactionOnlineState {
        var goDelays = emptyMap<Int, Long>()
        var sync = SimultaneousSyncState<Long>(playerOneId = "ONE", playerTwoId = "TWO")
        val tapped = mutableMapOf<Int, MutableSet<PlayerId>>()
        for (json in moveJsons) {
            val move = moveFromJson(json) ?: continue
            when (move) {
                is ReactionOnlineMove.Go -> {
                    if (move.round !in goDelays) goDelays = goDelays + (move.round to move.delayMs)
                }
                is ReactionOnlineMove.Tap -> {
                    val key = if (move.player == PlayerId.ONE) "ONE" else "TWO"
                    tapped.getOrPut(move.round) { mutableSetOf() } += move.player
                    sync = SimultaneousSync.submit(sync, move.round, key, move.ms).state
                }
            }
        }
        val winners = mutableMapOf<Int, PlayerId?>()
        for (round in 0 until ONLINE_ROUNDS) {
            val pair = SimultaneousSync.resolvedPair(sync, round) ?: continue
            winners[round] = roundWinner(tapMsToReaction(pair.first), tapMsToReaction(pair.second))
        }
        return ReactionOnlineState(
            seed = matchSeed,
            goDelays = goDelays,
            roundWinners = winners,
            tappedPlayers = tapped.mapValues { it.value.toSet() },
        )
    }
}
