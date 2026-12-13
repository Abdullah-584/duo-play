package com.duoplay.app.sync

import com.duoplay.app.data.repository.LocalLiveMatchRepository
import com.duoplay.app.domain.model.ActiveMatchInvite
import com.duoplay.app.domain.model.FinishResult
import com.duoplay.app.domain.model.LiveMove
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.OnlineMatchInfo
import com.duoplay.app.domain.repository.LiveMatchRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow

/**
 * Scriptable [LiveMatchRepository] for Phase 2 reliability tests
 * (design item 13). Storage semantics (resumed/moveCount, finish
 * idempotency, invite) delegate to [LocalLiveMatchRepository]; the
 * transport faults a real network produces are scripted on top:
 *
 * - [failNextSends]: the next N sendMove calls fail (dropped
 *   connection) before sends start succeeding again.
 * - [sendDelayMs]: every send takes this long (slow network).
 * - [failNextMovesSince]: the next N range reads fail (poll/backfill
 *   failure).
 * - [duplicateDeliveries]: observeMoves emits every move twice
 *   (realtime echo + backfill overlap).
 * - [reorderDeliveries]: observeMoves emits stored moves in reverse
 *   sequence order and swaps live moves in pairs (out-of-order
 *   arrival the sync state must buffer).
 */
class FakeLiveMatchRepository : LiveMatchRepository {

    private val local = LocalLiveMatchRepository()
    private val liveFlow = MutableSharedFlow<LiveMove>(extraBufferCapacity = 64)

    var failNextSends: Int = 0
    var sendDelayMs: Long = 0L
    var failNextMovesSince: Int = 0
    var duplicateDeliveries: Boolean = false
    var reorderDeliveries: Boolean = false

    /** Every sendMove attempt, successful or not, in order. */
    val sendAttempts = mutableListOf<String>()

    override suspend fun createOnlineMatch(record: MatchRecord): Result<OnlineMatchInfo> =
        local.createOnlineMatch(record)

    override suspend fun startNewOnlineMatch(record: MatchRecord): Result<OnlineMatchInfo> =
        local.startNewOnlineMatch(record)

    override suspend fun finishOnlineMatch(
        matchId: String,
        winnerId: String?,
        scoreOne: Int,
        scoreTwo: Int,
    ): Result<FinishResult> = local.finishOnlineMatch(matchId, winnerId, scoreOne, scoreTwo)

    override suspend fun sendMove(move: LiveMove): Result<Unit> {
        sendAttempts.add(move.id)
        if (sendDelayMs > 0) delay(sendDelayMs)
        if (failNextSends > 0) {
            failNextSends -= 1
            return Result.failure(IllegalStateException("scripted send failure"))
        }
        val result = local.sendMove(move)
        if (result.isSuccess) liveFlow.tryEmit(move)
        return result
    }

    override suspend fun movesFor(matchId: String): List<LiveMove> = local.movesFor(matchId)

    override suspend fun movesSince(matchId: String, afterSequence: Int): Result<List<LiveMove>> {
        if (failNextMovesSince > 0) {
            failNextMovesSince -= 1
            return Result.failure(IllegalStateException("scripted movesSince failure"))
        }
        return local.movesSince(matchId, afterSequence)
    }

    override suspend fun serverTimeMs(): Result<Long> = local.serverTimeMs()

    override fun observeMoves(
        matchId: String,
        onSubscribed: () -> Unit,
        onDisconnected: () -> Unit,
    ): Flow<LiveMove> = flow {
        val stored = local.movesFor(matchId)
        val ordered = if (reorderDeliveries) stored.reversed() else stored
        for (move in ordered) {
            emit(move)
            if (duplicateDeliveries) emit(move)
        }
        onSubscribed()
        var held: LiveMove? = null
        liveFlow.collect { move ->
            if (move.matchId != matchId) return@collect
            if (reorderDeliveries) {
                val previous = held
                if (previous == null) {
                    held = move
                } else {
                    held = null
                    emit(move)
                    if (duplicateDeliveries) emit(move)
                    emit(previous)
                    if (duplicateDeliveries) emit(previous)
                }
            } else {
                emit(move)
                if (duplicateDeliveries) emit(move)
            }
        }
    }

    override fun observeMatchPresence(matchId: String, partnerId: String): Flow<Boolean> =
        local.observeMatchPresence(matchId, partnerId)

    override fun observeActiveMatchInvite(pairId: String): Flow<ActiveMatchInvite?> =
        local.observeActiveMatchInvite(pairId)

    override suspend fun endOnlineMatch(matchId: String): Result<Unit> =
        local.endOnlineMatch(matchId)
}
