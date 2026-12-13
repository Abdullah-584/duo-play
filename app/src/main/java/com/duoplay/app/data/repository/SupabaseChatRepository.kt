package com.duoplay.app.data.repository

import com.duoplay.app.core.util.SupabaseIdGuard
import com.duoplay.app.data.remote.SupabaseClientProvider
import com.duoplay.app.data.remote.SupabaseConfig
import com.duoplay.app.domain.model.ChatMessage
import com.duoplay.app.domain.repository.ChatRepository
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Order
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
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Supabase chat, backed by the public.messages table.
 *
 * Used only when [SupabaseConfig.isConfigured] is true (see [AppModule]).
 * When Supabase is unconfigured writes fail gracefully with
 * [Result.failure] and reads return empty lists instead of crashing.
 * Messages are returned oldest first, capped at [limit] most recent.
 *
 * [observeMessages] additionally exposes live inserts through a Supabase
 * Realtime postgres-changes channel on public.messages, so a chat screen
 * can show the partner's messages as they arrive. It emits nothing while
 * Supabase is unconfigured.
 */
@Singleton
class SupabaseChatRepository @Inject constructor() : ChatRepository {

    companion object {
        /**
         * How long the channel join may take before it is a failure
         * (the client's own join timeout is 10 seconds). A refused or
         * stalled join must surface as an error, not hang silently.
         */
        private const val SUBSCRIBE_TIMEOUT_MS = 15_000L
    }

    private fun client(): SupabaseClient? = SupabaseClientProvider.getClient()

    private fun notConfigured(): IllegalStateException =
        IllegalStateException("Supabase is not configured. Add supabase.url and supabase.anonKey to local.properties.")

    override suspend fun messages(pairId: String, limit: Int): List<ChatMessage> {
        if (SupabaseIdGuard.isPlaceholder(pairId)) return emptyList()
        val supabase = client() ?: return emptyList()
        return runCatching {
            supabase.from("messages").select {
                filter { eq("pair_id", pairId) }
                order("sent_at_epoch_ms", Order.DESCENDING)
                limit(limit.toLong())
            }.decodeList<ChatMessage>().reversed()
        }.getOrDefault(emptyList())
    }

    override suspend fun sendMessage(message: ChatMessage): Result<Unit> =
        runCatching {
            SupabaseIdGuard.requireReal(message.pairId, "pairId").getOrThrow()
            SupabaseIdGuard.requireReal(message.senderId, "senderId").getOrThrow()
            val supabase = client() ?: throw notConfigured()
            supabase.from("messages").insert(message)
            Unit
        }

    /**
     * Live stream of messages for [pairId] via Realtime. Emits the current
     * messages first, then re-reads the table on every new insert for
     * this pair and emits only messages not seen before, so the stream
     * never duplicates a message. Emits nothing when unconfigured.
     *
     * Realtime contract (Phase 2 workstream 4, same as
     * SupabaseLiveMatchRepository.observeMoves):
     * - Filtered server-side (`pair_id = <this pair>`) on a per-pair
     *   channel (`duoplay-messages-<pairId>`): the old single shared
     *   channel name for ALL pairs with no filter re-read the table on
     *   every insert in any pair.
     * - The channel is unsubscribed when collection ends (try/finally
     *   with [NonCancellable]).
     * - Subscribe failures and collect errors propagate to the
     *   collector (ChatViewModel surfaces them) instead of being
     *   swallowed or crashing the app.
     * - Reconnect catch-up: every re-SUBSCRIBE re-reads the table, so
     *   messages sent while disconnected are fetched even when no new
     *   insert arrives to trigger a re-read; a re-read also runs right
     *   after the first subscribe.
     *
     * Id guards (see [SupabaseIdGuard]): a message whose pair or sender id
     * is a placeholder is never sent, and reads with a placeholder pair id
     * return empty results / emit nothing.
     */
    override fun observeMessages(pairId: String): Flow<ChatMessage> = flow {
        if (SupabaseIdGuard.isPlaceholder(pairId)) return@flow
        val supabase = client() ?: return@flow
        val seenIds = mutableSetOf<String>()
        suspend fun emitUnseen() {
            for (message in messages(pairId)) {
                if (seenIds.add(message.id)) emit(message)
            }
        }
        emitUnseen()
        val channel = supabase.channel("duoplay-messages-$pairId")
        // One conflated signal per event (see SupabaseLiveMatchRepository).
        val signals = Channel<Unit>(Channel.CONFLATED)
        try {
            val changes = channel.postgresChangeFlow<PostgresAction.Insert>(schema = "public") {
                table = "messages"
                filter { eq("pair_id", pairId) }
            }
            try {
                withTimeout(SUBSCRIBE_TIMEOUT_MS) {
                    channel.subscribe(blockUntilSubscribed = true)
                }
            } catch (e: TimeoutCancellationException) {
                throw IllegalStateException("Timed out joining the live chat channel", e)
            }
            // Catch-up: a message sent between the first read and the join.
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
}
