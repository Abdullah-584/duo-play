package com.duoplay.app.domain.engine

import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.MATCH_STATUS_ACTIVE
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId

/**
 * Decides how a finished game is persisted, so an online game writes
 * exactly one matches row.
 *
 * An online game already has a row: the server created the start row
 * (no winner, 0-0, status 'active') when
 * [com.duoplay.app.domain.repository.LiveMatchRepository.createOnlineMatch]
 * returned the shared match id, so the moves have a foreign-key
 * target. Recording the finished result must update that row instead
 * of inserting a second one, or Stats counts the start row as an extra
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

    /**
     * The result-once rule, writer side (Phase 2 workstream 4): in an
     * online game on two devices, ONLY the slot-ONE phone writes the
     * finished result (and the hearts + streak that go with it). Both
     * phones fold the same ordered move list through the same engine,
     * so they compute the same winner and scores — but they do not
     * always compute them at the same moment (a rejoining phone starts
     * from 0-0 local scores; Draw and Guess timers run per device), so
     * a second write could overwrite the first result with a different
     * one, and a second hearts award would credit both players twice
     * (awards are not idempotent). The slot-TWO phone therefore skips
     * its write entirely; if the slot-ONE phone never records (its app
     * died at game end), the match stays 'active' and out of stats —
     * a lost result, not a wrong one. The rule only applies on two
     * devices ([onlineConfigured] and a real [hasOnlineMatch] id): on
     * one shared phone, or when no online match was started, the
     * single device always writes, as before.
     */
    fun isResultWriter(
        mySlot: PlayerId,
        mode: GameMode,
        onlineConfigured: Boolean,
        hasOnlineMatch: Boolean,
    ): Boolean {
        if (mode == GameMode.ONLINE && onlineConfigured && hasOnlineMatch) {
            return mySlot == PlayerId.ONE
        }
        return true
    }

    /**
     * The result-once rule, server side (the backstop for [isResultWriter]):
     * a result may only be written into a match row that does not exist
     * yet ([existingStatus] null — the insert branch) or is still
     * 'active'. A row that is already 'finished' already has its result
     * — a second write is a no-op success, so the first writer wins and
     * a late or duplicate write can never overwrite it. A row that is
     * 'abandoned' ended without a result; a late result must not
     * resurrect it. Repositories must call this before updating and
     * skip the update (still returning success) when it is false, so a
     * rematch — a fresh match id — is never blocked by the guard.
     */
    fun shouldWriteResult(existingStatus: String?): Boolean =
        existingStatus == null || existingStatus == MATCH_STATUS_ACTIVE
}
