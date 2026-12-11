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
 *
 * Match identity mirrors the server (Phase 2): the active match is
 * keyed by (pair, game), not by the client id in the record.
 * [createOnlineMatch] returns the active match id for that pair+game,
 * creating a fresh one when there is none; [endOnlineMatch] clears
 * the active match, so the next create starts a new one. The moves
 * themselves stay keyed by the match id the caller uses (the returned
 * id in the app flow), and are kept after the match ends so it can
 * still be replayed from [movesFor].
 */
@Singleton
class LocalLiveMatchRepository @Inject constructor() : LiveMatchRepository {

    private val lock = Any()
    private val movesByMatch = mutableMapOf<String, MutableList<LiveMove>>()
    private val flowsByMatch = mutableMapOf<String, MutableSharedFlow<LiveMove>>()

    /** Active match id per (pairId, gameType id), mirroring the server's
     * partial unique index: at most one active match per pair+game. */
    private val activeMatches = mutableMapOf<Pair<String, String>, String>()

    private fun flowFor(matchId: String): MutableSharedFlow<LiveMove> {
        synchronized(lock) {
            return flowsByMatch.getOrPut(matchId) {
                MutableSharedFlow(extraBufferCapacity = 64)
            }
        }
    }

    /**
     * Returns the active match id for ([record.pairId],
     * [record.gameType]), creating it when there is none — the same
     * contract as the server's get_or_create_active_match. The
     * client-generated id in [record] is ignored, exactly as the
     * server ignores it. Calling this again for the same pair+game
     * returns the same id until [endOnlineMatch] clears it, so a
     * rematch or a reconnect rejoins the in-progress match.
     */
    override suspend fun createOnlineMatch(record: MatchRecord): Result<String> {
        val matchId = synchronized(lock) {
            activeMatches.getOrPut(record.pairId to record.gameType.id) {
                java.util.UUID.randomUUID().toString()
            }
        }
        synchronized(lock) {
            movesByMatch.getOrPut(matchId) { mutableListOf() }
            flowFor(matchId)
        }
        return Result.success(matchId)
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
     * Ends the active match with this id: the next create for the same
     * pair+game starts a fresh match. The stored moves are kept so the
     * match can still be replayed from [movesFor]. Ending an unknown
     * id is a no-op success, mirroring the server (end_match on a
     * finished/abandoned match is a no-op). Always succeeds.
     */
    override suspend fun endOnlineMatch(matchId: String): Result<Unit> {
        synchronized(lock) {
            activeMatches.entries.removeAll { it.value == matchId }
        }
        return Result.success(Unit)
    }
}
