package com.duoplay.app.data.repository

import com.duoplay.app.data.remote.SupabaseClientProvider
import com.duoplay.app.data.remote.SupabaseConfig
import com.duoplay.app.domain.model.ChatMessage
import com.duoplay.app.domain.repository.ChatRepository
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

    private fun client(): SupabaseClient? = SupabaseClientProvider.getClient()

    private fun notConfigured(): IllegalStateException =
        IllegalStateException("Supabase is not configured. Add supabase.url and supabase.anonKey to local.properties.")

    override suspend fun messages(pairId: String, limit: Int): List<ChatMessage> {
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
            val supabase = client() ?: throw notConfigured()
            supabase.from("messages").insert(message)
            Unit
        }

    /**
     * Live stream of messages for [pairId] via Realtime. Emits the current
     * messages first, then re-reads the table on every new insert on
     * public.messages and emits only messages not seen before, so the
     * stream never duplicates a message. Emits nothing when unconfigured.
     */
    fun observeMessages(pairId: String): Flow<ChatMessage> = flow {
        val supabase = client() ?: return@flow
        val seenIds = mutableSetOf<String>()
        suspend fun emitUnseen() {
            for (message in messages(pairId)) {
                if (seenIds.add(message.id)) emit(message)
            }
        }
        emitUnseen()
        val channel = supabase.realtime.channel("duoplay-messages")
        val changes = channel.postgresChangeFlow<PostgresAction.Insert>(schema = "public") {
            table = "messages"
        }
        channel.subscribe()
        changes.collect {
            emitUnseen()
        }
    }
}
