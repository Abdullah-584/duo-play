package com.duoplay.app.core.util

import com.duoplay.app.domain.model.ChatMessage

/**
 * Merging live chat messages into the list a screen shows. Pure Kotlin,
 * no Android imports, so it is unit-tested with standalone kotlinc +
 * JUnit.
 *
 * Superseded for the chat screen by [ChatOptimisticMerge] (Phase 2
 * item 11), which also carries Pending/Sent/Failed state; this
 * plain-list merge remains for callers that only need dedupe.
 *
 * A message sent on this device arrives twice: once when it is sent and
 * once as the Realtime echo of the stored row (Supabase), or once from
 * the stored list and once from the live flow (local). Both paths carry
 * the same message id, so merging dedupes by id and keeps the list
 * sorted oldest-first by [ChatMessage.sentAtEpochMs]. A merge never
 * reorders, duplicates or drops a message: the result always holds
 * exactly one copy of every id seen so far.
 */
object ChatMessageMerge {

    /**
     * Returns [existing] with [incoming] added, unless a message with
     * the same id is already present (a Realtime echo or a re-delivered
     * stored message), in which case [existing] is returned unchanged.
     * The result is sorted oldest-first by sent time.
     */
    fun merge(existing: List<ChatMessage>, incoming: ChatMessage): List<ChatMessage> {
        if (existing.any { it.id == incoming.id }) return existing
        return (existing + incoming).sortedBy { it.sentAtEpochMs }
    }

    /** Merges each message in [incoming] in order (see [merge]). */
    fun mergeAll(existing: List<ChatMessage>, incoming: List<ChatMessage>): List<ChatMessage> {
        var merged = existing
        for (message in incoming) merged = merge(merged, message)
        return merged
    }
}
