package com.duoplay.app.core.util

import com.duoplay.app.domain.model.ChatMessage

/** Delivery state of one chat bubble on this device (Phase 2 item 11). */
enum class ChatSendStatus {
    /** Shown immediately on send; the server has not accepted it yet. */
    Pending,

    /** Accepted by the server (send succeeded, or the Realtime echo arrived). */
    Sent,

    /** The send failed; the bubble stays in place and can be retried. */
    Failed,
}

/**
 * One chat message as the screen shows it: the message plus its local
 * delivery state. Partner messages and history are always
 * [ChatSendStatus.Sent]; only a message sent from this device passes
 * through Pending (and possibly Failed).
 */
data class ChatUiMessage(
    val message: ChatMessage,
    val status: ChatSendStatus,
) {
    val id: String get() = message.id
}

/**
 * Optimistic chat state machine (Phase 2 item 11). Pure Kotlin, no
 * Android imports, so it is unit-tested with standalone kotlinc +
 * JUnit.
 *
 * Rules:
 * - Identity is the message id (a client-generated UUID). A message
 *   sent on this device is inserted [ChatSendStatus.Pending] at once;
 *   the server echo carries the same id and flips it to
 *   [ChatSendStatus.Sent] instead of adding a second copy — exactly
 *   once, however many times the echo is delivered.
 * - A failed send flips the bubble to [ChatSendStatus.Failed] in
 *   place; retrying flips it back to Pending and resends the SAME id,
 *   so a retry after an ambiguous failure (the row actually landed)
 *   is a server duplicate, which the repository treats as success.
 * - Ordering is oldest-first by sent time, ties broken by id, so two
 *   messages sent in the same millisecond have a stable order on both
 *   phones.
 * - History pages merge through the same path ([applyServerAll]):
 *   overlap with what is already shown dedupes by id, and a page copy
 *   of a Pending/Failed bubble proves it reached the server, so it
 *   flips to Sent.
 */
object ChatOptimisticMerge {

    /** Oldest-first order: sent time, then id as the stable tie-break. */
    val ORDER: Comparator<ChatUiMessage> =
        compareBy<ChatUiMessage> { it.message.sentAtEpochMs }.thenBy { it.message.id }

    private fun sorted(list: List<ChatUiMessage>): List<ChatUiMessage> = list.sortedWith(ORDER)

    /**
     * Inserts [message] as Pending (the optimistic bubble). If the id
     * is already shown the list is returned unchanged — a double tap
     * or a re-entrant send must not duplicate the bubble; retrying a
     * Failed bubble goes through [markPending] instead.
     */
    fun addPending(existing: List<ChatUiMessage>, message: ChatMessage): List<ChatUiMessage> {
        if (existing.any { it.id == message.id }) return existing
        return sorted(existing + ChatUiMessage(message, ChatSendStatus.Pending))
    }

    /**
     * Applies one server-known message (Realtime payload, backfill row
     * or history page row). A known id is replaced by the server copy
     * and flipped to Sent (the echo of an optimistic send, or proof a
     * Failed bubble actually landed); an unknown id is inserted as
     * Sent. Applying the same message twice is a no-op the second
     * time, apart from re-sorting.
     */
    fun applyServer(existing: List<ChatUiMessage>, incoming: ChatMessage): List<ChatUiMessage> {
        val index = existing.indexOfFirst { it.id == incoming.id }
        val merged = if (index >= 0) {
            existing.toMutableList().also {
                it[index] = ChatUiMessage(incoming, ChatSendStatus.Sent)
            }
        } else {
            existing + ChatUiMessage(incoming, ChatSendStatus.Sent)
        }
        return sorted(merged)
    }

    /** Applies a batch (initial page, older page, backfill) in order. */
    fun applyServerAll(
        existing: List<ChatUiMessage>,
        incoming: List<ChatMessage>,
    ): List<ChatUiMessage> {
        var merged = existing
        for (message in incoming) merged = applyServer(merged, message)
        return merged
    }

    /** Flips the bubble with [id] to Failed (no-op when unknown or already Sent). */
    fun markFailed(existing: List<ChatUiMessage>, id: String): List<ChatUiMessage> =
        existing.map { ui ->
            if (ui.id == id && ui.status != ChatSendStatus.Sent) {
                ui.copy(status = ChatSendStatus.Failed)
            } else {
                ui
            }
        }

    /** Flips the bubble with [id] back to Pending for a retry (no-op when Sent). */
    fun markPending(existing: List<ChatUiMessage>, id: String): List<ChatUiMessage> =
        existing.map { ui ->
            if (ui.id == id && ui.status == ChatSendStatus.Failed) {
                ui.copy(status = ChatSendStatus.Pending)
            } else {
                ui
            }
        }

    /**
     * Flips the bubble with [id] to Sent when the send call itself
     * succeeded, without waiting for the echo (which may be delayed
     * while the socket reconnects; when it arrives it dedupes).
     */
    fun markSent(existing: List<ChatUiMessage>, id: String): List<ChatUiMessage> =
        existing.map { ui ->
            if (ui.id == id) ui.copy(status = ChatSendStatus.Sent) else ui
        }

    /**
     * The sent time of the oldest server-known message shown, or null
     * when none is loaded. This is the pagination cursor: the next
     * older page is read strictly before it (the ViewModel adds the
     * boundary millisecond back so same-millisecond neighbours are
     * re-read and deduped instead of skipped). Pending/Failed bubbles
     * never move the cursor — they are not on the server yet.
     */
    fun oldestSentEpochMs(existing: List<ChatUiMessage>): Long? =
        existing.filter { it.status == ChatSendStatus.Sent }
            .minOfOrNull { it.message.sentAtEpochMs }
}
