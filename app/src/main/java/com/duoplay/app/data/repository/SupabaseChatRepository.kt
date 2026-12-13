package com.duoplay.app.data.repository

import com.duoplay.app.core.util.ChatMessageJson
import com.duoplay.app.core.util.SupabaseIdGuard
import com.duoplay.app.core.util.readResult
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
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
 * Supabase chat, backed by the public.messages table.
 *
 * Used only when [SupabaseConfig.isConfigured] is true (see [AppModule]).
 * Reads are Result reads (Phase 2 item 12): a placeholder pair id, an
 * unconfigured client, or a network/RLS error is [Result.failure],
 * never an empty page — callers gate on pairing and the UI shows
 * "Couldn't load — Retry". Writes fail with [Result.failure] too,
 * except a duplicate id, which is success (see [sendMessage]).
 * Messages are returned oldest first within a page.
 *
 * [observeMessages] additionally exposes live inserts through a Supabase
 * Realtime postgres-changes channel on public.messages, decoded from
 * the payload (Phase 2 item 6/11), so a chat screen can show the
 * partner's messages as they arrive without re-selecting the table.
 * It emits nothing while Supabase is unconfigured or the pair id is a
 * placeholder (the unpaired-online screen shows a pairing prompt).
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

        /** Rows per backfill range read (see [messagesSince]). */
        private const val BACKFILL_PAGE_SIZE = 500

        /** Backfill attempts before the failure reaches the collector. */
        private const val BACKFILL_ATTEMPTS = 3
        private const val BACKFILL_RETRY_DELAY_MS = 2_000L
    }

    private fun client(): SupabaseClient? = SupabaseClientProvider.getClient()

    private fun notConfigured(): IllegalStateException =
        IllegalStateException("Supabase is not configured. Add supabase.url and supabase.anonKey to local.properties.")

    private fun placeholder(what: String): IllegalStateException =
        IllegalStateException("$what is a placeholder id; pair first instead of reading chat for it.")

    /**
     * One messages row as stored. Decoded separately from
     * [ChatMessage] because `sender_id` is nullable in the schema
     * (`on delete set null`): decoding the domain type directly would
     * fail the whole page when a sender deleted their account. A null
     * sender maps to an empty id (never "mine" on either phone).
     */
    @Serializable
    private data class MessageRow(
        @SerialName("id") val id: String,
        @SerialName("pair_id") val pairId: String,
        @SerialName("sender_id") val senderId: String? = null,
        @SerialName("text") val text: String,
        @SerialName("reaction") val reaction: String? = null,
        @SerialName("sent_at_epoch_ms") val sentAtEpochMs: Long = 0L,
    ) {
        fun toDomain(): ChatMessage = ChatMessage(
            id = id,
            pairId = pairId,
            senderId = senderId.orEmpty(),
            text = text,
            reaction = reaction,
            sentAtEpochMs = sentAtEpochMs,
        )
    }

    override suspend fun messagesPage(
        pairId: String,
        beforeEpochMs: Long?,
        limit: Int,
    ): Result<List<ChatMessage>> {
        if (SupabaseIdGuard.isPlaceholder(pairId)) {
            return Result.failure(placeholder("pairId"))
        }
        val supabase = client() ?: return Result.failure(notConfigured())
        return readResult {
            supabase.from("messages").select {
                filter {
                    eq("pair_id", pairId)
                    if (beforeEpochMs != null) lt("sent_at_epoch_ms", beforeEpochMs)
                }
                // Newest first so the limit keeps the most recent
                // page; id breaks same-millisecond ties the same way
                // the UI orders them. Reversed below to oldest-first.
                order("sent_at_epoch_ms", Order.DESCENDING)
                order("id", Order.DESCENDING)
                limit(limit.toLong())
            }.decodeList<MessageRow>().map { it.toDomain() }.reversed()
        }
    }

    /**
     * Range read for reconnect / decode-failure backfill: every
     * message sent at or after [sinceEpochMs], oldest first. The
     * boundary millisecond is included on purpose — a message sharing
     * it with the last seen one must not be skipped; the caller
     * dedupes by id. Pages internally so a long offline stretch
     * cannot overflow one response.
     */
    private suspend fun messagesSince(
        supabase: SupabaseClient,
        pairId: String,
        sinceEpochMs: Long,
    ): List<ChatMessage> {
        val collected = mutableListOf<ChatMessage>()
        var cursor = sinceEpochMs
        while (true) {
            val page = supabase.from("messages").select {
                filter {
                    eq("pair_id", pairId)
                    gte("sent_at_epoch_ms", cursor)
                }
                order("sent_at_epoch_ms", Order.ASCENDING)
                order("id", Order.ASCENDING)
                limit(BACKFILL_PAGE_SIZE.toLong())
            }.decodeList<MessageRow>().map { it.toDomain() }
            collected += page
            if (page.size < BACKFILL_PAGE_SIZE) return collected
            val nextCursor = page.last().sentAtEpochMs
            // A full page inside one millisecond cannot advance the
            // cursor; stop rather than loop forever (the next payload
            // or reconnect backfills again).
            if (nextCursor == cursor) return collected
            cursor = nextCursor
        }
    }

    override suspend fun sendMessage(message: ChatMessage): Result<Unit> =
        try {
            SupabaseIdGuard.requireReal(message.pairId, "pairId").getOrThrow()
            SupabaseIdGuard.requireReal(message.senderId, "senderId").getOrThrow()
            val supabase = client() ?: throw notConfigured()
            supabase.from("messages").insert(message)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Retry after an ambiguous failure: the first attempt
            // landed, so the same client-generated id hits the
            // primary key. The message is stored exactly once —
            // that is success, not an error to show.
            if (ChatMessageJson.isDuplicateKeyError(e)) {
                Result.success(Unit)
            } else {
                Result.failure(e)
            }
        }

    /** One event for the serialized emit loop in [observeMessages]. */
    private sealed interface ChatSignal {
        /** A decoded Realtime insert payload. */
        data class Payload(val message: ChatMessage) : ChatSignal

        /** Re-read since the last seen sent time (reconnect / decode failure). */
        data object Backfill : ChatSignal
    }

    /**
     * Live stream of messages for [pairId] via Realtime. Emits the
     * latest page first, then each new message decoded from the
     * insert payload; the stream never emits the same id twice.
     *
     * Realtime contract (Phase 2 item 6/11):
     * - Filtered server-side (`pair_id = <this pair>`) on a per-pair
     *   channel (`duoplay-messages-<pairId>`).
     * - Payload-first: an insert is decoded from
     *   `PostgresAction.Insert.record` ([ChatMessageJson]) and
     *   emitted directly — no table re-select per message.
     * - Gap repair: a decode failure, the first subscribe (a message
     *   may have landed between the initial page and the join), and
     *   every reconnect re-read the range since the last seen sent
     *   time ([messagesSince]) and emit what is new, deduped by id.
     *   A backfill that keeps failing propagates to the collector
     *   after [BACKFILL_ATTEMPTS] tries, so the UI can show
     *   "Couldn't load — Retry" instead of silently going stale.
     * - The channel is unsubscribed when collection ends (try/finally
     *   with [NonCancellable]); subscribe failures propagate.
     * - Emits nothing when unconfigured or [pairId] is a placeholder;
     *   an initial-page failure propagates (it is a load failure,
     *   not an empty chat).
     */
    override fun observeMessages(pairId: String): Flow<ChatMessage> = flow {
        if (SupabaseIdGuard.isPlaceholder(pairId)) return@flow
        val supabase = client() ?: return@flow
        val seenIds = mutableSetOf<String>()
        var lastSeenSentAtEpochMs = 0L

        suspend fun emitOnce(message: ChatMessage) {
            if (message.sentAtEpochMs > lastSeenSentAtEpochMs) {
                lastSeenSentAtEpochMs = message.sentAtEpochMs
            }
            if (seenIds.add(message.id)) emit(message)
        }

        suspend fun backfill() {
            var lastFailure: Exception? = null
            repeat(BACKFILL_ATTEMPTS) { attempt ->
                try {
                    for (message in messagesSince(supabase, pairId, lastSeenSentAtEpochMs)) {
                        emitOnce(message)
                    }
                    return
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastFailure = e
                    if (attempt < BACKFILL_ATTEMPTS - 1) delay(BACKFILL_RETRY_DELAY_MS)
                }
            }
            throw lastFailure ?: IllegalStateException("Chat backfill failed.")
        }

        // Initial latest page; a failure here is a load failure and
        // propagates (Phase 2 item 12) instead of an empty chat.
        for (message in messagesPage(pairId, beforeEpochMs = null).getOrThrow()) {
            emitOnce(message)
        }
        val channel = supabase.channel("duoplay-messages-$pairId")
        // Serialized signal queue: payloads and backfills emit in one
        // order, so exactly-once by id holds across both paths.
        val signals = Channel<ChatSignal>(Channel.UNLIMITED)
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
            // Catch-up: a message sent between the first page and the join.
            signals.trySend(ChatSignal.Backfill)
            coroutineScope {
                launch {
                    var subscribedBefore = false
                    channel.status.collect { status ->
                        if (status == RealtimeChannel.Status.SUBSCRIBED) {
                            // First SUBSCRIBED is the join above (already
                            // queued a catch-up); a later one is a
                            // reconnect — backfill what was missed.
                            if (subscribedBefore) signals.trySend(ChatSignal.Backfill)
                            subscribedBefore = true
                        }
                    }
                }
                launch {
                    changes.collect { action ->
                        val decoded = ChatMessageJson.decodeRecord(action.record)
                        if (decoded != null && decoded.pairId == pairId) {
                            signals.trySend(ChatSignal.Payload(decoded))
                        } else {
                            // Undecodable payload: never drop the
                            // message — repair from the table.
                            signals.trySend(ChatSignal.Backfill)
                        }
                    }
                }
                try {
                    for (signal in signals) {
                        when (signal) {
                            is ChatSignal.Payload -> emitOnce(signal.message)
                            ChatSignal.Backfill -> backfill()
                        }
                    }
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
