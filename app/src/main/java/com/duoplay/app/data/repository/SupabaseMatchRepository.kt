package com.duoplay.app.data.repository

import com.duoplay.app.data.remote.SupabaseClientProvider
import com.duoplay.app.data.remote.SupabaseConfig
import com.duoplay.app.domain.model.GameStats
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.HeadToHeadStats
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.headToHeadFrom
import com.duoplay.app.domain.model.perGameStatsFrom
import com.duoplay.app.domain.repository.MatchRepository
import com.duoplay.app.domain.repository.PairingRepository
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Order
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Supabase match history, backed by the public.matches table.
 *
 * Used only when [SupabaseConfig.isConfigured] is true (see [AppModule]).
 * When Supabase is unconfigured [recordMatch] fails gracefully with
 * [Result.failure] and the read methods return empty results instead of
 * crashing. Head-to-head and per-game stats are computed from the stored
 * [MatchRecord]s; the winner is matched to player one / player two through
 * the current pair from [PairingRepository].
 */
@Singleton
class SupabaseMatchRepository @Inject constructor(
    private val pairingRepository: PairingRepository,
) : MatchRepository {

    private fun client(): SupabaseClient? = SupabaseClientProvider.getClient()

    private fun notConfigured(): IllegalStateException =
        IllegalStateException("Supabase is not configured. Add supabase.url and supabase.anonKey to local.properties.")

    override suspend fun recordMatch(record: MatchRecord): Result<Unit> =
        runCatching {
            val supabase = client() ?: throw notConfigured()
            supabase.from("matches").insert(record)
            Unit
        }

    /**
     * Updates the row with [record.id] in place (winner, scores and
     * played time), so an online game keeps the single row its start
     * row created; inserts the row when no row with that id exists, so
     * a result is never lost. Only the result columns are updated — the
     * pair, game and mode come from the start row and are left alone.
     */
    override suspend fun updateMatchResult(record: MatchRecord): Result<Unit> =
        runCatching {
            val supabase = client() ?: throw notConfigured()
            val existing = supabase.from("matches").select {
                filter { eq("id", record.id) }
            }.decodeSingleOrNull<MatchRecord>()
            if (existing == null) {
                supabase.from("matches").insert(record)
            } else {
                supabase.from("matches").update(buildJsonObject {
                    put("winner_id", record.winnerId)
                    put("score_one", record.scoreOne)
                    put("score_two", record.scoreTwo)
                    put("played_at_epoch_ms", record.playedAtEpochMs)
                }) {
                    filter { eq("id", record.id) }
                }
            }
            Unit
        }

    override suspend fun recentMatches(pairId: String, limit: Int): List<MatchRecord> {
        val supabase = client() ?: return emptyList()
        return runCatching {
            supabase.from("matches").select {
                filter { eq("pair_id", pairId) }
                order("played_at_epoch_ms", Order.DESCENDING)
                limit(limit.toLong())
            }.decodeList<MatchRecord>()
        }.getOrDefault(emptyList())
    }

    private suspend fun allMatches(pairId: String): List<MatchRecord> {
        val supabase = client() ?: return emptyList()
        return runCatching {
            supabase.from("matches").select {
                filter { eq("pair_id", pairId) }
            }.decodeList<MatchRecord>()
        }.getOrDefault(emptyList())
    }

    override suspend fun headToHead(pairId: String): HeadToHeadStats {
        val pair = pairingRepository.myPair()?.takeIf { it.id == pairId }
        return headToHeadFrom(allMatches(pairId), pair)
    }

    override suspend fun perGameStats(pairId: String): Map<GameType, GameStats> {
        val pair = pairingRepository.myPair()?.takeIf { it.id == pairId }
        return perGameStatsFrom(allMatches(pairId), pair)
    }
}
