package com.duoplay.app.data.repository

import com.duoplay.app.core.util.SupabaseIdGuard
import com.duoplay.app.data.remote.SupabaseClientProvider
import com.duoplay.app.data.remote.SupabaseConfig
import com.duoplay.app.domain.model.LiveMove
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.repository.LiveMatchRepository
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.postgrest.rpc
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.RealtimeChannel
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Supabase live moves, backed by the public.moves table.
 *
 * Used only when [SupabaseConfig.isConfigured] is true (see [AppModule]).
 * When Supabase is unconfigured writes fail gracefully with
 * [Result.failure] and reads return empty results instead of crashing.
 *
 * Match identity is owned by the server (Phase 2):
 * [createOnlineMatch] calls public.get_or_create_active_match through
 * PostgREST rpc (supabase-kt 3.8.0: `supabase.postgrest.rpc(name,
 * params)` with a @Serializable params value, decoded with
 * decodeSingle — the same decode shape the select calls below use),
 * so both phones get the SAME match id for one pair+game. The old
 * select-then-insert let each phone create its own row with its own
 * client UUID, so the two devices played in two different matches and
 * never saw each other's moves. [endOnlineMatch] calls public.end_match
 * to flip the match to 'abandoned' (only from 'active').
 *
 * [observeMoves] exposes live inserts through a Supabase Realtime
 * postgres-changes channel on public.moves, one channel per match
 * ("duoplay-moves-<matchId>"), following the same pattern as
 * [SupabaseChatRepository.observeMessages]: it emits the stored moves
 * first, then re-reads the table on every new insert and emits only
 * moves not seen before, so the stream never duplicates a move. The
 * receiving side still orders moves with OnlineMatchSync, so a move
 * that arrives out of order is held, not applied early.
 *
 * Id guards (see [SupabaseIdGuard]): a move or match whose match,
 * pair or player id is a placeholder is never sent to Supabase, and
 * reads with a placeholder match id return empty results / emit
 * nothing. [GameViewModel] refuses to start an online match without
 * a real pair and profile, so the guards are a backstop, not the
 * normal path.
 */
@Singleton
class SupabaseLiveMatchRepository @Inject constructor() : LiveMatchRepository {

    companion object {
        /**
         * How long the channel join may take before it is a failure
         * (the client's own join timeout is 10 seconds). A refused or
         * stalled join must surface as an error, not hang in WAITING.
         */
        private const val SUBSCRIBE_TIMEOUT_MS = 15_000L
    }

    private fun client(): SupabaseClient? = SupabaseClientProvider.getClient()

    private fun notConfigured(): IllegalStateException =
        IllegalStateException("Supabase is not configured. Add supabase.url and supabase.anonKey to local.properties.")

    /**
     * Parameters for the public.get_or_create_active_match rpc (see
     * supabase/migration_phase2.sql).
     */
    @Serializable
    private data class GetOrCreateMatchParams(
        @SerialName("p_pair_id") val pairId: String,
        @SerialName("p_game_type") val gameType: String,
    )

    /** One row of the TABLE(match_id uuid) the function returns. */
    @Serializable
    private data class MatchIdRow(
        @SerialName("match_id") val matchId: String,
    )

    /** Parameters for the public.end_match rpc. */
    @Serializable
    private data class EndMatchParams(
        @SerialName("p_match_id") val matchId: String,
        @SerialName("p_status") val status: String,
    )

    /**
     * Returns the server match id for ([record.pairId],
     * [record.gameType]): the active match for that pair+game, created
     * when there is none. The client-generated id in [record] is only
     * a template and is ignored — both phones get the same server id,
     * so their moves land in one match. Idempotent in the server
     * sense: calling it again for the same pair+game returns the same
     * active match id until the match is ended.
     */
    override suspend fun createOnlineMatch(record: MatchRecord): Result<String> =
        runCatching {
            SupabaseIdGuard.requireReal(record.pairId, "pairId").getOrThrow()
            val supabase = client() ?: throw notConfigured()
            supabase.postgrest.rpc(
                "get_or_create_active_match",
                GetOrCreateMatchParams(record.pairId, record.gameType.id),
            ).decodeSingle<MatchIdRow>().matchId
        }

    override suspend fun sendMove(move: LiveMove): Result<Unit> =
        runCatching {
            SupabaseIdGuard.requireReal(move.id, "moveId").getOrThrow()
            SupabaseIdGuard.requireReal(move.matchId, "matchId").getOrThrow()
            SupabaseIdGuard.requireReal(move.pairId, "pairId").getOrThrow()
            SupabaseIdGuard.requireReal(move.playerId, "playerId").getOrThrow()
            val supabase = client() ?: throw notConfigured()
            supabase.from("moves").insert(move)
            Unit
        }

    override suspend fun movesFor(matchId: String): List<LiveMove> {
        if (SupabaseIdGuard.isPlaceholder(matchId)) return emptyList()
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
     * moves first, then re-reads the table on every new insert for this
     * match and emits only moves not seen before. Emits nothing when
     * unconfigured.
     *
     * Realtime contract (Phase 2 workstream 4):
     * - Filtered server-side (`match_id = <this match>`): the old
     *   unfiltered subscription re-read the table on every insert in
     *   ANY match, which was wasteful and could surface another
     *   match's moves to the caller.
     * - The channel is unsubscribed when collection ends (try/finally
     *   with [NonCancellable], because a cancelled collector cannot
     *   run suspending cleanup otherwise); cancelling the collect job
     *   alone used to leave the channel subscribed.
     * - Subscribe failures and collect errors are NOT swallowed: the
     *   join is awaited (with a timeout, so a refused or stalled join
     *   fails instead of hanging in WAITING forever) and any failure
     *   propagates to the collector, which surfaces it as connection
     *   ERROR (see GameViewModel) instead of crashing the app.
     * - Reconnect catch-up: the socket client re-joins the channel
     *   after a drop, and every re-SUBSCRIBE re-reads the table, so
     *   moves stored while disconnected are fetched even when no new
     *   insert arrives to trigger a re-read. A re-read also runs
     *   right after the first subscribe, covering moves stored
     *   between the first read and the join.
     */
    override fun observeMoves(matchId: String): Flow<LiveMove> = flow {
        if (SupabaseIdGuard.isPlaceholder(matchId)) return@flow
        val supabase = client() ?: return@flow
        val seenIds = mutableSetOf<String>()
        suspend fun emitUnseen() {
            for (move in movesFor(matchId)) {
                if (seenIds.add(move.id)) emit(move)
            }
        }
        emitUnseen()
        val channel = supabase.channel("duoplay-moves-$matchId")
        // One conflated signal per event: several inserts arriving at
        // once collapse into a single re-read, and the re-read (not
        // the event) is what emits, so a move is never emitted twice.
        // Only this loop emits, so emission is never concurrent.
        val signals = Channel<Unit>(Channel.CONFLATED)
        try {
            val changes = channel.postgresChangeFlow<PostgresAction.Insert>(schema = "public") {
                table = "moves"
                filter { eq("match_id", matchId) }
            }
            try {
                withTimeout(SUBSCRIBE_TIMEOUT_MS) {
                    channel.subscribe(blockUntilSubscribed = true)
                }
            } catch (e: TimeoutCancellationException) {
                throw IllegalStateException("Timed out joining the live match channel", e)
            }
            // Catch-up: a move stored between the first read and the join.
            emitUnseen()
            coroutineScope {
                launch {
                    var subscribedBefore = false
                    channel.status.collect { status ->
                        if (status == RealtimeChannel.Status.SUBSCRIBED) {
                            // First SUBSCRIBED is the join above (already
                            // caught up); a later one is a reconnect.
                            if (subscribedBefore) signals.trySend(Unit)
                            subscribedBefore = true
                        }
                    }
                }
                launch {
                    changes.collect { signals.trySend(Unit) }
                }
                try {
                    for (ignored in signals) emitUnseen()
                } finally {
                    signals.close()
                }
            }
        } finally {
            withContext(NonCancellable) {
                runCatching { channel.unsubscribe() }
            }
        }
    }

    /**
     * Ends the match through public.end_match ('abandoned'): the
     * server flips the status only from 'active', so ending a match
     * that is already finished (its result was recorded) is a harmless
     * no-op and can never un-finish it. This is what a rematch does to
     * the old match before creating the new one. Fails when
     * unconfigured.
     */
    override suspend fun endOnlineMatch(matchId: String): Result<Unit> =
        runCatching {
            SupabaseIdGuard.requireReal(matchId, "matchId").getOrThrow()
            val supabase = client() ?: throw notConfigured()
            supabase.postgrest.rpc("end_match", EndMatchParams(matchId, "abandoned"))
            Unit
        }
}
