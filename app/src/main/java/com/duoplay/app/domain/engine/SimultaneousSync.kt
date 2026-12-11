package com.duoplay.app.domain.engine

/**
 * Why a simultaneous submission was ignored. The state is unchanged.
 */
enum class SubmitIgnoreReason {
    /** This player already submitted for this round. */
    DUPLICATE,

    /** The round is already resolved; late submissions are ignored. */
    ALREADY_RESOLVED,

    /** The player id is neither of the two players in this match. */
    UNKNOWN_PLAYER,
}

/** The outcome of feeding one submission into [SimultaneousSync.submit]. */
sealed interface SubmitResult<T> {
    val state: SimultaneousSyncState<T>

    /**
     * The submission was recorded but the round is not resolved yet:
     * the other player has not submitted for this round.
     */
    data class Waiting<T>(override val state: SimultaneousSyncState<T>) : SubmitResult<T>

    /**
     * Both players have now submitted for [round]. [playerOneValue] and
     * [playerTwoValue] are the two submissions in player order, so the
     * caller can resolve the round (compare throws, compare reaction
     * times, score both answers) without caring who submitted first.
     */
    data class Resolved<T>(
        override val state: SimultaneousSyncState<T>,
        val round: Int,
        val playerOneValue: T,
        val playerTwoValue: T,
    ) : SubmitResult<T>

    /** The submission was ignored; [reason] says why. */
    data class Ignored<T>(
        override val state: SimultaneousSyncState<T>,
        val reason: SubmitIgnoreReason,
    ) : SubmitResult<T>
}

/**
 * Collector state for one simultaneous match. [playerOneId] and
 * [playerTwoId] are the two players, in match order. [pending] holds
 * submissions that arrived without their pair yet, keyed by round index
 * then player id; [resolved] holds finished rounds, keyed by round
 * index, as (player one value, player two value) pairs. Immutable and
 * copy-based: every [SimultaneousSync.submit] returns a new state.
 */
data class SimultaneousSyncState<T>(
    val playerOneId: String,
    val playerTwoId: String,
    val pending: Map<Int, Map<String, T>> = emptyMap(),
    val resolved: Map<Int, Pair<T, T>> = emptyMap(),
)

/**
 * Pure-Kotlin collector for simultaneous games — games where both
 * players act in the same round instead of taking turns, so
 * [OnlineMatchSync] does not apply. Each player submits one value per
 * round (a Rock Paper Scissors throw, a reaction time in milliseconds,
 * an answer); the round resolves when both values are present.
 *
 * Guarantees: one submission per player per round (a second submission
 * from the same player is ignored as a duplicate, and a submission for
 * an already resolved round is ignored); rounds may arrive in any order
 * (a round 2 submission waits in [SimultaneousSyncState.pending] until
 * its pair arrives, independently of round 1); the resolved pair is
 * always in player order, never arrival order. There is no sequence
 * number and no turn check — the screen owns the round index and sends
 * each submission as its own LiveMove.
 */
object SimultaneousSync {

    /**
     * Records [value] from [playerId] for [round] in [state].
     * Returns [SubmitResult.Resolved] when this submission completes
     * the round, [SubmitResult.Waiting] when the other player has not
     * submitted yet, and [SubmitResult.Ignored] for a duplicate, a
     * submission for an already resolved round, or an unknown player.
     */
    fun <T> submit(
        state: SimultaneousSyncState<T>,
        round: Int,
        playerId: String,
        value: T,
    ): SubmitResult<T> {
        if (playerId != state.playerOneId && playerId != state.playerTwoId) {
            return SubmitResult.Ignored(state, SubmitIgnoreReason.UNKNOWN_PLAYER)
        }
        if (state.resolved.containsKey(round)) {
            return SubmitResult.Ignored(state, SubmitIgnoreReason.ALREADY_RESOLVED)
        }
        val roundPending = state.pending[round].orEmpty()
        if (roundPending.containsKey(playerId)) {
            return SubmitResult.Ignored(state, SubmitIgnoreReason.DUPLICATE)
        }
        val updatedRound = roundPending + (playerId to value)
        val oneValue = updatedRound[state.playerOneId]
        val twoValue = updatedRound[state.playerTwoId]
        if (oneValue != null && twoValue != null) {
            val resolvedPair = oneValue to twoValue
            val next = state.copy(
                pending = state.pending - round,
                resolved = state.resolved + (round to resolvedPair),
            )
            return SubmitResult.Resolved(next, round, oneValue, twoValue)
        }
        val next = state.copy(pending = state.pending + (round to updatedRound))
        return SubmitResult.Waiting(next)
    }

    /** The resolved pair for [round], or null when it is not resolved yet. */
    fun <T> resolvedPair(state: SimultaneousSyncState<T>, round: Int): Pair<T, T>? =
        state.resolved[round]

    /** True when [round] has both submissions and is resolved. */
    fun <T> isResolved(state: SimultaneousSyncState<T>, round: Int): Boolean =
        state.resolved.containsKey(round)

    /** Round indexes with a submission waiting for its pair. */
    fun <T> pendingRounds(state: SimultaneousSyncState<T>): Set<Int> = state.pending.keys
}
