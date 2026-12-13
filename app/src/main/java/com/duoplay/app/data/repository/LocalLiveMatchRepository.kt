package com.duoplay.app.data.repository

import com.duoplay.app.domain.model.ActiveMatchInvite
import com.duoplay.app.domain.model.FinishResult
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MATCH_STATUS_ABANDONED
import com.duoplay.app.domain.model.MATCH_STATUS_ACTIVE
import com.duoplay.app.domain.model.MATCH_STATUS_FINISHED
import com.duoplay.app.domain.model.LiveMove
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.OnlineMatchInfo
import com.duoplay.app.domain.repository.LiveMatchRepository
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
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
 * [createOnlineMatch] returns the active match for that pair+game
 * (resumed=true with its move count when one was already running),
 * creating a fresh one when there is none; [startNewOnlineMatch]
 * abandons the running one and starts fresh; [finishOnlineMatch] is
 * idempotent exactly like finish_match (first result wins, the second
 * caller gets it back with alreadyFinished=true). The moves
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

    /** Lifecycle/result per match id, mirroring the matches row. */
    private data class MatchMeta(
        val pairId: String,
        val gameType: GameType,
        var status: String = MATCH_STATUS_ACTIVE,
        var winnerId: String? = null,
        var scoreOne: Int = 0,
        var scoreTwo: Int = 0,
        var lastActivityEpochMs: Long = System.currentTimeMillis(),
    )

    private val metaByMatch = mutableMapOf<String, MatchMeta>()

    /** Latest joinable invite per pair, refreshed on every mutation. */
    private val inviteFlows = mutableMapOf<String, MutableStateFlow<ActiveMatchInvite?>>()

    private fun flowFor(matchId: String): MutableSharedFlow<LiveMove> {
        synchronized(lock) {
            return flowsByMatch.getOrPut(matchId) {
                MutableSharedFlow(extraBufferCapacity = 64)
            }
        }
    }

    private fun inviteFlowFor(pairId: String): MutableStateFlow<ActiveMatchInvite?> {
        synchronized(lock) {
            return inviteFlows.getOrPut(pairId) { MutableStateFlow(currentInviteLocked(pairId)) }
        }
    }

    /** Caller must hold [lock]. Latest active match for [pairId] with
     * activity inside the 10-minute invite window, or null. */
    private fun currentInviteLocked(pairId: String): ActiveMatchInvite? {
        val cutoff = System.currentTimeMillis() - INVITE_WINDOW_MS
        return metaByMatch.entries
            .filter { (_, meta) ->
                meta.pairId == pairId &&
                    meta.status == MATCH_STATUS_ACTIVE &&
                    meta.lastActivityEpochMs >= cutoff
            }
            .maxByOrNull { it.value.lastActivityEpochMs }
            ?.let { (matchId, meta) ->
                ActiveMatchInvite(matchId, meta.gameType, meta.lastActivityEpochMs)
            }
    }

    /** Caller must hold [lock]. */
    private fun refreshInviteLocked(pairId: String) {
        inviteFlows[pairId]?.value = currentInviteLocked(pairId)
    }

    /** Caller must hold [lock]. Creates + registers a fresh match. */
    private fun newMatchLocked(record: MatchRecord): String {
        val matchId = java.util.UUID.randomUUID().toString()
        activeMatches[record.pairId to record.gameType.id] = matchId
        metaByMatch[matchId] = MatchMeta(record.pairId, record.gameType)
        movesByMatch.getOrPut(matchId) { mutableListOf() }
        flowFor(matchId)
        refreshInviteLocked(record.pairId)
        return matchId
    }

    /**
     * Returns the active match for ([record.pairId], [record.gameType]),
     * creating it when there is none — the same contract as the
     * server's get_or_create_active_match, including resumed/moveCount
     * when a match was already running. The client-generated id in
     * [record] is ignored, exactly as the server ignores it. Calling
     * this again for the same pair+game returns the same match until
     * it is finished, ended, or replaced by [startNewOnlineMatch], so
     * a reconnect rejoins the in-progress match.
     */
    override suspend fun createOnlineMatch(record: MatchRecord): Result<OnlineMatchInfo> {
        synchronized(lock) {
            val existingId = activeMatches[record.pairId to record.gameType.id]
            if (existingId != null && metaByMatch[existingId]?.status == MATCH_STATUS_ACTIVE) {
                return Result.success(
                    OnlineMatchInfo(
                        matchId = existingId,
                        resumed = true,
                        moveCount = movesByMatch[existingId]?.size ?: 0,
                    ),
                )
            }
            val matchId = newMatchLocked(record)
            return Result.success(OnlineMatchInfo(matchId, resumed = false, moveCount = 0))
        }
    }

    override suspend fun startNewOnlineMatch(record: MatchRecord): Result<OnlineMatchInfo> {
        synchronized(lock) {
            val existingId = activeMatches[record.pairId to record.gameType.id]
            if (existingId != null) {
                metaByMatch[existingId]?.let { meta ->
                    if (meta.status == MATCH_STATUS_ACTIVE) meta.status = MATCH_STATUS_ABANDONED
                }
                activeMatches.remove(record.pairId to record.gameType.id)
            }
            val matchId = newMatchLocked(record)
            return Result.success(OnlineMatchInfo(matchId, resumed = false, moveCount = 0))
        }
    }

    /**
     * Mirrors finish_match: first finisher writes the result
     * (alreadyFinished=false); a second call returns the stored result
     * unchanged (alreadyFinished=true). An abandoned match with moves
     * still accepts the result; abandoned (or unknown) with no moves
     * returns unchanged with alreadyFinished=true.
     */
    override suspend fun finishOnlineMatch(
        matchId: String,
        winnerId: String?,
        scoreOne: Int,
        scoreTwo: Int,
    ): Result<FinishResult> {
        synchronized(lock) {
            val meta = metaByMatch[matchId]
                ?: return Result.success(
                    FinishResult(MATCH_STATUS_ABANDONED, null, 0, 0, alreadyFinished = true),
                )
            val hasMoves = movesByMatch[matchId]?.isNotEmpty() == true
            val result = when {
                meta.status == MATCH_STATUS_FINISHED ->
                    FinishResult(meta.status, meta.winnerId, meta.scoreOne, meta.scoreTwo, true)
                meta.status == MATCH_STATUS_ABANDONED && !hasMoves ->
                    FinishResult(meta.status, meta.winnerId, meta.scoreOne, meta.scoreTwo, true)
                else -> {
                    meta.status = MATCH_STATUS_FINISHED
                    meta.winnerId = winnerId
                    meta.scoreOne = scoreOne
                    meta.scoreTwo = scoreTwo
                    meta.lastActivityEpochMs = System.currentTimeMillis()
                    FinishResult(meta.status, winnerId, scoreOne, scoreTwo, alreadyFinished = false)
                }
            }
            if (meta.status != MATCH_STATUS_ACTIVE) {
                activeMatches.entries.removeAll { it.value == matchId }
            }
            refreshInviteLocked(meta.pairId)
            return Result.success(result)
        }
    }

    override suspend fun sendMove(move: LiveMove): Result<Unit> {
        val added = synchronized(lock) {
            val moves = movesByMatch.getOrPut(move.matchId) { mutableListOf() }
            if (moves.none { it.id == move.id }) {
                moves.add(move)
                moves.sortBy { it.sequence }
                metaByMatch[move.matchId]?.let { meta ->
                    meta.lastActivityEpochMs = System.currentTimeMillis()
                    refreshInviteLocked(meta.pairId)
                }
                true
            } else {
                // Duplicate id: submit_move returns 'duplicate', which
                // the caller treats as success — same here.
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

    override suspend fun movesSince(matchId: String, afterSequence: Int): Result<List<LiveMove>> =
        Result.success(movesFor(matchId).filter { it.sequence > afterSequence })

    override suspend fun serverTimeMs(): Result<Long> =
        Result.success(System.currentTimeMillis())

    /**
     * Emits the stored moves for [matchId] first (oldest sequence
     * first), calls [onSubscribed] (the local READY signal — there is
     * no channel to drop, so [onDisconnected] never fires), then emits
     * every move sent afterwards. A move sent between the snapshot and
     * the subscription is emitted twice at most; callers dedupe by id
     * through OnlineMatchSync.
     */
    override fun observeMoves(
        matchId: String,
        onSubscribed: () -> Unit,
        onDisconnected: () -> Unit,
    ): Flow<LiveMove> = flow {
        for (move in movesFor(matchId)) emit(move)
        onSubscribed()
        flowFor(matchId).collect { emit(it) }
    }

    /**
     * On one shared phone the partner is in the game by definition:
     * emits true and stays open until the collector goes away.
     */
    override fun observeMatchPresence(matchId: String, partnerId: String): Flow<Boolean> = flow {
        emit(true)
        awaitCancellation()
    }

    override fun observeActiveMatchInvite(pairId: String): Flow<ActiveMatchInvite?> = flow {
        val inviteFlow = inviteFlowFor(pairId)
        synchronized(lock) { refreshInviteLocked(pairId) }
        inviteFlow.collect { emit(it) }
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
            metaByMatch[matchId]?.let { meta ->
                if (meta.status == MATCH_STATUS_ACTIVE) meta.status = MATCH_STATUS_ABANDONED
                refreshInviteLocked(meta.pairId)
            }
        }
        return Result.success(Unit)
    }

    private companion object {
        /** Invite window: last activity within 10 minutes (design item 8). */
        const val INVITE_WINDOW_MS = 10L * 60L * 1_000L
    }
}
