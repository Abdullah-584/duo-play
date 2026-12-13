package com.duoplay.app.data.repository

import com.duoplay.app.core.util.SupabaseIdGuard
import com.duoplay.app.core.util.readResult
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

/**
 * Supabase match history, backed by the public.matches table.
 *
 * Used only when [SupabaseConfig.isConfigured] is true (see [AppModule]).
 * When Supabase is unconfigured [recordMatch] fails gracefully with
 * [Result.failure]; the reads are Result reads (Phase 2 item 12) —
 * unconfigured, placeholder pair id, or a network/RLS error is
 * [Result.failure], never an empty history. Head-to-head and per-game stats are computed from the stored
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
 * foreign key at best. Reads with a placeholder pair id fail instead
 * of querying (callers gate on pairing).
 */
@Singleton
class SupabaseMatchRepository @Inject constructor(
    private val pairingRepository: PairingRepository,
) : MatchRepository {

    private fun client(): SupabaseClient? = SupabaseClientProvider.getClient()

    private fun notConfigured(): IllegalStateException =
        IllegalStateException("Supabase is not configured. Add supabase.url and supabase.anonKey to local.properties.")

    /** Parameters for the public.finish_match rpc (migration_phase7). */
    @Serializable
    private data class FinishMatchParams(
        @SerialName("p_match_id") val matchId: String,
        @SerialName("p_winner_id") val winnerId: String?,
        @SerialName("p_score_one") val scoreOne: Int,
        @SerialName("p_score_two") val scoreTwo: Int,
    )

    override suspend fun recordMatch(record: MatchRecord): Result<Unit> =
        runCatching {
            SupabaseIdGuard.requireReal(record.pairId, "pairId").getOrThrow()
            SupabaseIdGuard.requireRealWinnerId(record.winnerId).getOrThrow()
            val supabase = client() ?: throw notConfigured()
            // Idempotent per match id (Phase 3, programme v2): a
            // retry after a lost response used to hit the primary
            // key and fail forever, even though the result (and its
            // awards) had landed. An existing finished row is left
            // exactly as stored — first writer wins.
            val existing = supabase.from("matches").select {
                filter { eq("id", record.id) }
            }.decodeSingleOrNull<MatchRecord>()
            if (existing == null) {
                supabase.from("matches").insert(record)
            }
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
                // Phase 3 / migration_phase8: direct UPDATE on matches
                // is revoked; finish_match (SECURITY DEFINER) writes
                // the result idempotently, first finisher wins.
                supabase.postgrest.rpc(
                    "finish_match",
                    FinishMatchParams(record.id, record.winnerId, record.scoreOne, record.scoreTwo),
                )
            }
            Unit
        }

    private fun placeholderPair(): IllegalStateException =
        IllegalStateException("pairId is a placeholder id; pair first instead of reading match history for it.")

    override suspend fun recentMatches(pairId: String, limit: Int): Result<List<MatchRecord>> {
        if (SupabaseIdGuard.isPlaceholder(pairId)) return Result.failure(placeholderPair())
        val supabase = client() ?: return Result.failure(notConfigured())
        return readResult {
            supabase.from("matches").select {
                filter {
                    eq("pair_id", pairId)
                    eq("status", "finished")
                }
                order("played_at_epoch_ms", Order.DESCENDING)
                limit(limit.toLong())
            }.decodeList<MatchRecord>()
        }
    }

    private suspend fun allMatches(pairId: String): Result<List<MatchRecord>> {
        if (SupabaseIdGuard.isPlaceholder(pairId)) return Result.failure(placeholderPair())
        val supabase = client() ?: return Result.failure(notConfigured())
        return readResult {
            supabase.from("matches").select {
                filter {
                    eq("pair_id", pairId)
                    eq("status", "finished")
                }
            }.decodeList<MatchRecord>()
        }
    }

    override suspend fun headToHead(pairId: String): Result<HeadToHeadStats> {
        val pair = pairingRepository.myPair()?.takeIf { it.id == pairId }
        return allMatches(pairId).map { headToHeadFrom(it, pair) }
    }

    override suspend fun perGameStats(pairId: String): Result<Map<GameType, GameStats>> {
        val pair = pairingRepository.myPair()?.takeIf { it.id == pairId }
        return allMatches(pairId).map { perGameStatsFrom(it, pair) }
    }
}
