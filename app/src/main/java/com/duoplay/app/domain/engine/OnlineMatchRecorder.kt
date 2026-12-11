package com.duoplay.app.domain.engine

import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.MatchRecord

/**
 * Decides how a finished game is persisted, so an online game writes
 * exactly one matches row.
 *
 * An online game already has a row: [com.duoplay.app.domain.repository.LiveMatchRepository.createOnlineMatch]
 * inserts the start row (no winner, 0-0) so the moves have a foreign-key
 * target. Recording the finished result must update that row instead of
 * inserting a second one, or Stats counts the start row as an extra
 * draw. LOCAL and BOT games have no start row, so they keep inserting
 * a fresh row. When an online game ends without a start row (the match
 * was never created, or was stopped before the game ended) the result
 * is inserted, so no result is lost.
 *
 * Pure logic, no Android classes.
 */
object OnlineMatchRecorder {

    /** How to persist one finished game. */
    data class PersistPlan(
        /** The record to write; its id is the online match id when updating. */
        val record: MatchRecord,
        /** True when the record updates an existing row, false to insert. */
        val updateExisting: Boolean,
    )

    /**
     * Plans persistence for a finished game. [finished] is the result
     * record (built with a fresh id); [onlineMatchId] is the id of the
     * start row created for the active online match, or null when there
     * is none. In ONLINE mode with a match id the plan updates that row
     * (winner, scores and played time, id replaced with the match id);
     * every other case inserts [finished] unchanged.
     */
    fun planResult(
        finished: MatchRecord,
        mode: GameMode,
        onlineMatchId: String?,
    ): PersistPlan {
        return if (mode == GameMode.ONLINE && onlineMatchId != null) {
            PersistPlan(record = finished.copy(id = onlineMatchId), updateExisting = true)
        } else {
            PersistPlan(record = finished, updateExisting = false)
        }
    }
}
