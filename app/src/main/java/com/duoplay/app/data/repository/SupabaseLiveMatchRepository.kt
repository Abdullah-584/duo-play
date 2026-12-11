package com.duoplay.app.data.repository

import com.duoplay.app.data.remote.SupabaseClientProvider
import com.duoplay.app.data.remote.SupabaseConfig
import com.duoplay.app.domain.model.LiveMove
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.repository.LiveMatchRepository
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Supabase live moves, backed by the public.moves table.
 *
 * Used only when [SupabaseConfig.isConfigured] is true (see [AppModule]).
 * When Supabase is unconfigured writes fail gracefully with
 * [Result.failure] and reads return empty results instead of crashing.
 *
 * [observeMoves] exposes live inserts through a Supabase Realtime
 * postgres-changes channel on public.moves, one channel per match
 * ("duoplay-moves-<matchId>"), following the same pattern as
 * [SupabaseChatRepository.observeMessages]: it emits the stored moves
 * first, then re-reads the table on every new insert and emits only
 * moves not seen before, so the stream never duplicates a move. The
 * receiving side still orders moves with OnlineMatchSync, so a move
 * that arrives out of order is held, not applied early.
 */
@Singleton
class SupabaseLiveMatchRepository @Inject constructor() : LiveMatchRepository {

    private fun client(): SupabaseClient? = SupabaseClientProvider.getClient()

    private fun notConfigured(): IllegalStateException =
        IllegalStateException("Supabase is not configured. Add supabase.url and supabase.anonKey to local.properties.")

    /**
     * Idempotent for the same match id: when a row with [record.id]
     * already exists (rematch or reconnect, or the partner device
     * creating the same match) the call succeeds without inserting a
     * duplicate row.
     */
    override suspend fun createOnlineMatch(record: MatchRecord): Result<Unit> =
        runCatching {
            val supabase = client() ?: throw notConfigured()
            val existing = supabase.from("matches").select {
                filter { eq("id", record.id) }
            }.decodeSingleOrNull<MatchRecord>()
            if (existing == null) {
                supabase.from("matches").insert(record)
            }
            Unit
        }

    override suspend fun sendMove(move: LiveMove): Result<Unit> =
        runCatching {
            val supabase = client() ?: throw notConfigured()
            supabase.from("moves").insert(move)
            Unit
        }

    override suspend fun movesFor(matchId: String): List<LiveMove> {
        val supabase = client() ?: return emptyList()
        return runCatching {
            supabase.from("moves").select {
                filter { eq("match_id", matchId) }
                order("sequence", Order.ASCENDING)
            }.decodeList<LiveMove>()
        }.getOrDefault(emptyList())
    }

    /**
     * Live stream of moves for [matchId] via Realtime. Emits the stored
     * moves first, then re-reads the table on every new insert on
     * public.moves and emits only moves not seen before. Emits nothing
     * when unconfigured.
     */
    override fun observeMoves(matchId: String): Flow<LiveMove> = flow {
        val supabase = client() ?: return@flow
        val seenIds = mutableSetOf<String>()
        suspend fun emitUnseen() {
            for (move in movesFor(matchId)) {
                if (seenIds.add(move.id)) emit(move)
            }
        }
        emitUnseen()
        val channel = supabase.realtime.channel("duoplay-moves-$matchId")
        val changes = channel.postgresChangeFlow<PostgresAction.Insert>(schema = "public") {
            table = "moves"
        }
        channel.subscribe()
        changes.collect {
            emitUnseen()
        }
    }

    /**
     * Best-effort no-op: the matches table has no status column, so
     * there is nothing to update server-side. The finished result is
     * written into the same matches row by
     * [MatchRepository.updateMatchResult] when the game ends.
     * Returns success when configured so callers can treat ending a
     * match as always safe; fails when unconfigured.
     */
    override suspend fun endOnlineMatch(matchId: String): Result<Unit> =
        runCatching {
            client() ?: throw notConfigured()
            Unit
        }
}
