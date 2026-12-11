package com.duoplay.app.domain.engine

import com.duoplay.app.domain.model.LiveMove

/**
 * Ordered-move state for one online match. Pure Kotlin, no Android or
 * Supabase imports, so it is unit-tested with standalone kotlinc + JUnit.
 *
 * [expectedSequence] is the sequence number of the next move that may be
 * applied. [seenMoveIds] holds the ids of every move already applied (plus
 * buffered moves dropped as wrong-player, so a redelivery is recognised
 * as a duplicate). [bufferedMoves] holds out-of-order moves that arrived
 * early, sorted by sequence ascending. [lastMoveByPlayerId] is the player
 * who made the last applied move, or null before any move.
 *
 * The machine assumes strict turn alternation by default: after a move,
 * the other player moves next. Games where one player can move twice in
 * a row (for example Dots and Boxes, which grants an extra turn on a
 * claim) use the unordered variant of [OnlineMatchSync.applyIncoming]
 * with `enforceTurn = false`, which keeps every ordering guarantee
 * (sequence order, buffering, dedupe, stale rejection) but does not
 * check whose turn it is; the screen owns the turn from its engine
 * state instead.
 */
data class OnlineMatchSyncState(
    val expectedSequence: Int = 0,
    val seenMoveIds: Set<String> = emptySet(),
    val bufferedMoves: List<LiveMove> = emptyList(),
    val lastMoveByPlayerId: String? = null,
)

/** Why an incoming move was refused. */
enum class MoveRejectReason {
    /** A move with this id was already applied, buffered, or dropped. */
    DUPLICATE,
    /** The move came from a player whose turn it was not. */
    WRONG_PLAYER,
    /** The move's sequence was already applied. */
    STALE,
}

/** The outcome of feeding one move into [OnlineMatchSync.applyIncoming]. */
sealed interface ApplyMoveResult {
    val state: OnlineMatchSyncState

    /**
     * The move was applied. [applied] holds the move itself plus any
     * buffered moves that could now be applied in sequence order, in
     * the order they must be applied to the game engine.
     */
    data class Accepted(
        override val state: OnlineMatchSyncState,
        val applied: List<LiveMove>,
    ) : ApplyMoveResult

    /** The move arrived early and is held until the gap before it fills. */
    data class Buffered(override val state: OnlineMatchSyncState) : ApplyMoveResult

    /** The move was refused; [reason] says why. The state is unchanged. */
    data class Rejected(
        override val state: OnlineMatchSyncState,
        val reason: MoveRejectReason,
    ) : ApplyMoveResult
}

/**
 * Deterministic ordered-move state machine for live online play.
 *
 * Own moves go through [applyIncoming] too, with [expectedPlayerId] set to
 * the local player: the move is accepted in order, and when the same move
 * comes back through the Realtime subscription it is recognised by id and
 * rejected as [MoveRejectReason.DUPLICATE], so no move is ever applied
 * twice. Out-of-order moves are buffered and applied in sequence order
 * when the gap fills, never out of order.
 */
object OnlineMatchSync {

    /**
     * Feeds one incoming move into [state].
     *
     * [expectedPlayerId] is the player whose turn it is for
     * [OnlineMatchSyncState.expectedSequence] — the caller derives it from
     * the sequence number and the two player ids. Buffered moves are
     * checked against turn alternation when they drain: a buffered move
     * from the same player as the previous applied move is dropped (its
     * id is remembered, so a redelivery is a duplicate) and the sequence
     * stays open for a valid move from the other player.
     *
     * [enforceTurn] selects the mode. `true` (the default) is the strict
     * path: the in-order move must come from [expectedPlayerId] and the
     * drain drops a buffered move from the same player as the previous
     * applied move. `false` is the unordered variant: the player check
     * is skipped for the in-order move and for the drain, so the same
     * player may move twice in a row. Sequence ordering, buffering,
     * dedupe by id and stale rejection are identical in both modes.
     * Unordered mode is for games where the engine, not alternation,
     * decides whose turn it is (Dots and Boxes extra turns, Memory
     * Match keeping the turn on a match, Battleship hits, Checkers
     * multi-jumps, Reversi passes); the screen publishes the turn from
     * its engine state through `GameViewModel.setOnlineTurn`.
     */
    fun applyIncoming(
        state: OnlineMatchSyncState,
        move: LiveMove,
        expectedPlayerId: String,
        enforceTurn: Boolean = true,
    ): ApplyMoveResult {
        if (move.id in state.seenMoveIds) {
            return ApplyMoveResult.Rejected(state, MoveRejectReason.DUPLICATE)
        }
        if (state.bufferedMoves.any { it.id == move.id }) {
            return ApplyMoveResult.Rejected(state, MoveRejectReason.DUPLICATE)
        }
        if (move.sequence < state.expectedSequence) {
            return ApplyMoveResult.Rejected(state, MoveRejectReason.STALE)
        }
        if (move.sequence > state.expectedSequence) {
            if (state.bufferedMoves.any { it.sequence == move.sequence }) {
                return ApplyMoveResult.Rejected(state, MoveRejectReason.DUPLICATE)
            }
            val buffered = (state.bufferedMoves + move).sortedBy { it.sequence }
            return ApplyMoveResult.Buffered(state.copy(bufferedMoves = buffered))
        }
        if (enforceTurn && move.playerId != expectedPlayerId) {
            return ApplyMoveResult.Rejected(state, MoveRejectReason.WRONG_PLAYER)
        }
        val applied = mutableListOf<LiveMove>()
        var next = accept(state, move, applied)
        next = drain(next, applied, enforceTurn)
        return ApplyMoveResult.Accepted(next, applied)
    }

    /** Applies [move] to [state] as the next in-order move. Caller must have validated it. */
    private fun accept(
        state: OnlineMatchSyncState,
        move: LiveMove,
        applied: MutableList<LiveMove>,
    ): OnlineMatchSyncState {
        applied.add(move)
        return state.copy(
            expectedSequence = state.expectedSequence + 1,
            seenMoveIds = state.seenMoveIds + move.id,
            lastMoveByPlayerId = move.playerId,
        )
    }

    /**
     * Applies buffered moves in sequence order while the next expected
     * sequence is buffered. In strict mode (enforceTurn = true) a
     * buffered move from the same player as the previous applied move
     * breaks alternation, so it is dropped and the drain stops: the
     * sequence stays open for a valid move. In unordered mode
     * (enforceTurn = false) the same-player check is skipped and the
     * buffered move applies like any other.
     */
    private fun drain(
        state: OnlineMatchSyncState,
        applied: MutableList<LiveMove>,
        enforceTurn: Boolean,
    ): OnlineMatchSyncState {
        var next = state
        while (true) {
            val head = next.bufferedMoves.firstOrNull()
                ?: return next
            if (head.sequence != next.expectedSequence) return next
            val remaining = next.bufferedMoves.drop(1)
            if (enforceTurn && head.playerId == next.lastMoveByPlayerId) {
                return next.copy(
                    bufferedMoves = remaining,
                    seenMoveIds = next.seenMoveIds + head.id,
                )
            }
            next = accept(next.copy(bufferedMoves = remaining), head, applied)
        }
    }

    /** The sequence number the next move (from either player) must carry. */
    fun nextSequence(state: OnlineMatchSyncState): Int = state.expectedSequence

    /**
     * True when [move] is a simultaneous-collision twin: its sequence is
     * already past, but its id was never seen, applied, or buffered.
     * This happens when both devices pick the same next sequence at the
     * same moment (possible in simultaneous games, where both players
     * submit at once) — each device applies its own move first, so the
     * partner's twin arrives stale. A genuinely duplicate move has its
     * id in [OnlineMatchSyncState.seenMoveIds] and returns false, and a
     * move still buffered returns false, so this never re-admits a move
     * that was already applied. Callers that accept such a twin must
     * append it to their move list without touching the sync state.
     */
    fun isUnseenStaleMove(state: OnlineMatchSyncState, move: LiveMove): Boolean =
        move.sequence < state.expectedSequence &&
            move.id !in state.seenMoveIds &&
            state.bufferedMoves.none { it.id == move.id }

    /**
     * True when [myPlayerId] is to move. Before any move the starting
     * player moves first; afterwards the player who did not make the
     * last applied move is to move.
     */
    fun isMyTurn(
        state: OnlineMatchSyncState,
        myPlayerId: String,
        startingPlayerId: String,
    ): Boolean {
        val last = state.lastMoveByPlayerId
        return if (last == null) myPlayerId == startingPlayerId else myPlayerId != last
    }
}
