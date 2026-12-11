package com.duoplay.app.data.repository

import com.duoplay.app.domain.model.LiveMove
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.repository.LiveMatchRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * In-memory live moves, used when Supabase is not configured.
 *
 * Moves live in per-match lists and are also pushed to a per-match
 * shared flow, so online mode works on one device (both players on the
 * same phone, or a single device driving both sides in tests) with no
 * keys and no network. Nothing is persisted: a restart drops the
 * moves, and two devices cannot see each other through this
 * implementation — that needs the Supabase implementation. Sending a
 * move for a match that was never created is accepted; creating the
 * match first is the normal path and keeps the two implementations
 * consistent.
 */
@Singleton
class LocalLiveMatchRepository @Inject constructor() : LiveMatchRepository {

    private val lock = Any()
    private val movesByMatch = mutableMapOf<String, MutableList<LiveMove>>()
    private val flowsByMatch = mutableMapOf<String, MutableSharedFlow<LiveMove>>()

    private fun flowFor(matchId: String): MutableSharedFlow<LiveMove> {
        synchronized(lock) {
            return flowsByMatch.getOrPut(matchId) {
                MutableSharedFlow(extraBufferCapacity = 64)
            }
        }
    }

    /**
     * Idempotent for the same match id: the per-match move list and
     * flow are created once with getOrPut, so a second create for the
     * same id is a no-op success and cannot duplicate anything. (This
     * implementation stores no matches row itself; the row lives in
     * [com.duoplay.app.domain.repository.MatchRepository].)
     */
    override suspend fun createOnlineMatch(record: MatchRecord): Result<Unit> {
        synchronized(lock) {
            movesByMatch.getOrPut(record.id) { mutableListOf() }
            flowFor(record.id)
        }
        return Result.success(Unit)
    }

    override suspend fun sendMove(move: LiveMove): Result<Unit> {
        val added = synchronized(lock) {
            val moves = movesByMatch.getOrPut(move.matchId) { mutableListOf() }
            if (moves.none { it.id == move.id }) {
                moves.add(move)
                moves.sortBy { it.sequence }
                true
            } else {
                false
            }
        }
        if (added) flowFor(move.matchId).tryEmit(move)
        return Result.success(Unit)
    }

    override suspend fun movesFor(matchId: String): List<LiveMove> {
        synchronized(lock) {
            return movesByMatch[matchId]
                ?.sortedBy { it.sequence }
                ?.toList()
                ?: emptyList()
        }
    }

    /**
     * Emits the stored moves for [matchId] first (oldest sequence
     * first), then every move sent afterwards. A move sent between the
     * snapshot and the subscription is emitted twice at most; callers
     * dedupe by id through OnlineMatchSync.
     */
    override fun observeMoves(matchId: String): Flow<LiveMove> = flow {
        for (move in movesFor(matchId)) emit(move)
        flowFor(matchId).collect { emit(it) }
    }

    /**
     * Best-effort no-op: there is no status to update, and the stored
     * moves are kept so the match can still be replayed from
     * [movesFor]. Always succeeds.
     */
    override suspend fun endOnlineMatch(matchId: String): Result<Unit> =
        Result.success(Unit)
}
