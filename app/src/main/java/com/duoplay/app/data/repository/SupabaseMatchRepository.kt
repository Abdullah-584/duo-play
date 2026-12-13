package com.duoplay.app.data.repository

import com.duoplay.app.core.util.SupabaseIdGuard
import com.duoplay.app.data.remote.SupabaseClientProvider
import com.duoplay.app.data.remote.SupabaseConfig
import com.duoplay.app.domain.engine.OnlineMatchRecorder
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
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.postgrest.rpc
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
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
 * the current pair from [PairingRepository]. Reads count only finished
 * matches (status = 'finished', Phase 2): an active match has no result
 * yet and an abandoned match never got one, so neither belongs in stats
 * or history. The pure stats helpers filter the same way as a second
 * layer, so a caller handed unfiltered rows still gets correct stats.
 *
 * Id guards (see [SupabaseIdGuard]): a record whose pair id is a
 * placeholder ("local", "player_one", ...) or whose winner id is a
 * local slot label ("ONE" / "TWO") is never sent to Supabase — the
 * tables use uuid foreign keys, so a placeholder would fail the
 * foreign key at best. Reads with a placeholder pair id return empty
 * results instead of querying.
 */
@Singleton
class SupabaseMatchRepository @Inject constructor(
    private val pairingRepository: PairingRepository,
) : MatchRepository {

    private fun client(): SupabaseClient? = SupabaseClientProvider.getClient()

    private fun notConfigured(): IllegalStateException =
        IllegalStateException("Supabase is not configured. Add supabase.url and supabase.anonKey to local.properties.")

    /** Parameters for the public.end_match rpc (see supabase/migration_phase2.sql). */
    @Serializable
    private data class EndMatchParams(
        @SerialName("p_match_id") val matchId: String,
        @SerialName("p_status") val status: String,
    )

    override suspend fun recordMatch(record: MatchRecord): Result<Unit> =
        runCatching {
            SupabaseIdGuard.requireReal(record.pairId, "pairId").getOrThrow()
            SupabaseIdGuard.requireRealWinnerId(record.winnerId).getOrThrow()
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
     * Afterwards the row is flipped to status 'finished' through the
     * server function public.end_match, which only transitions an
     * 'active' row: a result recorded twice (both devices finishing
     * the same game) does not re-finish the row, and a result for a
     * match already abandoned stays out of stats. The insert branch
     * writes the record as-is, and a record built by the app carries
     * status 'finished' by default, so it is finished from the start.
     *
     * First-writer-wins (Phase 2 workstream 4): the update is skipped
     * entirely — still returning success — when the existing row is
     * already 'finished' (see
     * [OnlineMatchRecorder.shouldWriteResult]). Both phones can finish
     * the same game and both call this; without the guard the second
     * phone's upsert would overwrite the first phone's winner and
     * scores, and the two phones do not always compute them at the
     * same moment (a rejoining phone starts from 0-0 local scores).
     * The client-side rule (only the slot-ONE phone writes) means the
     * guard normally never fires; it is the backstop for a race or a
     * future caller. A rematch uses a fresh match id, so the guard
     * never blocks the next game's result.
     */
    override suspend fun updateMatchResult(record: MatchRecord): Result<Unit> =
        runCatching {
            SupabaseIdGuard.requireReal(record.id, "matchId").getOrThrow()
            SupabaseIdGuard.requireReal(record.pairId, "pairId").getOrThrow()
            SupabaseIdGuard.requireRealWinnerId(record.winnerId).getOrThrow()
            val supabase = client() ?: throw notConfigured()
            val existing = supabase.from("matches").select {
                filter { eq("id", record.id) }
            }.decodeSingleOrNull<MatchRecord>()
            if (!OnlineMatchRecorder.shouldWriteResult(existing?.status)) {
                // Already finished (or abandoned): the result is already
                // written, and a second write must not overwrite it.
                return@runCatching
            }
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
            supabase.postgrest.rpc("end_match", EndMatchParams(record.id, "finished"))
            Unit
        }

    override suspend fun recentMatches(pairId: String, limit: Int): List<MatchRecord> {
        if (SupabaseIdGuard.isPlaceholder(pairId)) return emptyList()
        val supabase = client() ?: return emptyList()
        return runCatching {
            supabase.from("matches").select {
                filter {
                    eq("pair_id", pairId)
                    eq("status", "finished")
                }
                order("played_at_epoch_ms", Order.DESCENDING)
                limit(limit.toLong())
            }.decodeList<MatchRecord>()
        }.getOrDefault(emptyList())
    }

    private suspend fun allMatches(pairId: String): List<MatchRecord> {
        if (SupabaseIdGuard.isPlaceholder(pairId)) return emptyList()
        val supabase = client() ?: return emptyList()
        return runCatching {
            supabase.from("matches").select {
                filter {
                    eq("pair_id", pairId)
                    eq("status", "finished")
                }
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
