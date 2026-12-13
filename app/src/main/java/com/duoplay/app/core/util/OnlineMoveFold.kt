package com.duoplay.app.core.util

/**
 * Incremental fold bookkeeping for online game screens (Phase 2
 * item 10). A screen keeps [appliedCount] = how many entries of
 * `GameViewModel.onlineMoves` it has already folded into its board,
 * keyed by the online match id so a new match starts from zero.
 * Each time the move list changes it asks which slice is new:
 *
 * - Growing list: the tail `appliedCount until totalCount` — fold
 *   only those moves onto the already-folded state.
 * - Same size: null — nothing new, skip the fold entirely.
 * - Shrinking list: the list was reset (new match, start-new from a
 *   resume offer, leaving online mode), so the whole current list
 *   must be refolded from a fresh board: `0 until totalCount`.
 *   When the list reset to empty this is the empty range `0..-1`,
 *   whose `first` is still 0, so callers can treat any range with
 *   `first == 0` as "rebuild from fresh" uniformly.
 *
 * Negative counts are coerced to zero rather than crashing a
 * composition: they can only come from a caller bug, and refolding
 * from fresh is the safe recovery.
 */
fun rangeToApply(appliedCount: Int, totalCount: Int): IntRange? {
    val applied = appliedCount.coerceAtLeast(0)
    val total = totalCount.coerceAtLeast(0)
    return when {
        total < applied -> 0 until total
        total == applied -> null
        else -> applied until total
    }
}
