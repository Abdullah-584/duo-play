package com.duoplay.app.data.repository

import com.duoplay.app.data.local.AppDatabase
import com.duoplay.app.data.local.toDomain
import com.duoplay.app.data.local.toEntity
import com.duoplay.app.domain.engine.OnlineMatchRecorder
import com.duoplay.app.domain.model.GameStats
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.HeadToHeadStats
import com.duoplay.app.domain.model.MATCH_STATUS_FINISHED
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.headToHeadFrom
import com.duoplay.app.domain.model.perGameStatsFrom
import com.duoplay.app.domain.repository.MatchRepository
import com.duoplay.app.domain.repository.PairingRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Offline-first match history. Records live in an in-memory list and are
 * mirrored into Room ([AppDatabase]) so they survive an app restart with
 * no Supabase keys. Head-to-head and per-game stats are computed from the
 * stored [MatchRecord]s; the winner is matched to player one / player two
 * through the current pair from [PairingRepository].
 *
 * Status (Phase 2): every record written here is a finished game —
 * [recordMatch] and [updateMatchResult] both force status 'finished'
 * — so the in-memory list never holds an active or abandoned row. The
 * Room mirror does not persist the status column (the table has no such
 * column; see AppDatabase): rows reloaded from Room default to
 * 'finished' on [toDomain], which is correct because only finished
 * rows were ever stored. [recentMatches] still filters on status, so
 * the contract matches the Supabase implementation.
 */
@Singleton
class LocalMatchRepository @Inject constructor(
    private val pairingRepository: PairingRepository,
    private val db: AppDatabase,
) : MatchRepository {

    private val records = mutableListOf<MatchRecord>()
    private val loadedPairs = mutableSetOf<String>()

    private suspend fun ensureLoaded(pairId: String) {
        if (!loadedPairs.add(pairId)) return
        runCatching {
            val fromDb = db.matchDao().byPair(pairId).map { it.toDomain() }
            for (record in fromDb) {
                if (records.none { it.id == record.id }) records.add(record)
            }
        }
    }

    private suspend fun recordsFor(pairId: String): List<MatchRecord> {
        ensureLoaded(pairId)
        return records.filter { it.pairId == pairId }
    }

    override suspend fun recordMatch(record: MatchRecord): Result<Unit> {
        upsert(record.copy(status = MATCH_STATUS_FINISHED))
        return Result.success(Unit)
    }

    /**
     * True upsert: replaces the row with the same id when one exists
     * (the online start row), inserts when it does not, so one online
     * game is one row. The Room insert already replaces on conflict.
     * The stored copy is forced to status 'finished' — this is the
     * local equivalent of the server's end_match('finished').
     *
     * First-writer-wins (Phase 2 workstream 4, same guard as the
     * Supabase implementation): a row with this id that already holds
     * a finished result is left alone, so a second write for the same
     * match can never overwrite the first result. Local rows are
     * always finished, so in practice this means "insert when missing,
     * skip when present". A rematch uses a fresh match id, so the
     * guard never blocks the next game's result.
     */
    override suspend fun updateMatchResult(record: MatchRecord): Result<Unit> {
        val existing = recordsFor(record.pairId).firstOrNull { it.id == record.id }
        if (!OnlineMatchRecorder.shouldWriteResult(existing?.status)) {
            return Result.success(Unit)
        }
        upsert(record.copy(status = MATCH_STATUS_FINISHED))
        return Result.success(Unit)
    }

    private suspend fun upsert(record: MatchRecord) {
        records.removeAll { it.id == record.id }
        records.add(record)
        runCatching { db.matchDao().insert(record.toEntity()) }
    }

    /** Finished matches only (see the class doc): active and abandoned
     * rows never appear in history. Newest first. */
    override suspend fun recentMatches(pairId: String, limit: Int): List<MatchRecord> =
        recordsFor(pairId)
            .filter { it.status == MATCH_STATUS_FINISHED }
            .sortedByDescending { it.playedAtEpochMs }
            .take(limit)

    override suspend fun headToHead(pairId: String): HeadToHeadStats {
        val pair = pairingRepository.myPair()?.takeIf { it.id == pairId }
        return headToHeadFrom(recordsFor(pairId), pair)
    }

    override suspend fun perGameStats(pairId: String): Map<GameType, GameStats> {
        val pair = pairingRepository.myPair()?.takeIf { it.id == pairId }
        return perGameStatsFrom(recordsFor(pairId), pair)
    }
}
