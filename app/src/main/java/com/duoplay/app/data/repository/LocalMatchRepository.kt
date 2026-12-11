package com.duoplay.app.data.repository

import com.duoplay.app.data.local.AppDatabase
import com.duoplay.app.data.local.toDomain
import com.duoplay.app.data.local.toEntity
import com.duoplay.app.domain.model.GameStats
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.HeadToHeadStats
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
        upsert(record)
        return Result.success(Unit)
    }

    /**
     * True upsert: replaces the row with the same id when one exists
     * (the online start row), inserts when it does not, so one online
     * game is one row. The Room insert already replaces on conflict.
     */
    override suspend fun updateMatchResult(record: MatchRecord): Result<Unit> {
        upsert(record)
        return Result.success(Unit)
    }

    private suspend fun upsert(record: MatchRecord) {
        records.removeAll { it.id == record.id }
        records.add(record)
        runCatching { db.matchDao().insert(record.toEntity()) }
    }

    override suspend fun recentMatches(pairId: String, limit: Int): List<MatchRecord> =
        recordsFor(pairId)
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
