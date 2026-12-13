package com.duoplay.app.core.util

import com.duoplay.app.domain.model.Pair

/**
 * Picks "my pair" out of every pair row the user belongs to
 * (Phase 3 item 5).
 *
 * A user can legitimately have MORE than one pair row: unpairing
 * archives the old pair instead of deleting it, and pairing again
 * inserts a fresh row, so after one unpair + re-pair the user is in
 * two rows (one archived, one live) — as player one, player two, or
 * one of each. Reading with `decodeSingleOrNull` then fails (more
 * than one row) and the failure used to be swallowed as "no pair",
 * leaving a re-paired user looking unpaired everywhere.
 *
 * Selection rule: a LIVE pair (not archived) always wins over an
 * archived one; within the same class the most recently created
 * pair wins, so history screens load the latest archived pair when
 * there is no live one. Ties keep the first row in list order.
 */
object PairSelection {

    fun chooseMyPair(pairs: List<Pair>): Pair? {
        if (pairs.isEmpty()) return null
        val live = pairs.filter { it.archivedAtEpochMs == null }
        val pool = if (live.isNotEmpty()) live else pairs
        return pool.maxByOrNull { it.createdAtEpochMs }
    }
}
