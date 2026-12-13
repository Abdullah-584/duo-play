package com.duoplay.app.core.util

import com.duoplay.app.domain.model.ChatMessage

/**
 * Unread-chat rules (v1.19 Fix 1): the bell dot on Home.
 *
 * [ChatMessage] carries no read marker, so "read" is a client-side
 * watermark per pair: the epoch ms of the newest message the user has
 * had open in Chat (see PreferencesStore chat last-read). A partner
 * message is unread when it was sent after that watermark. The
 * watermark only ever moves forward ([latestReadWatermark] takes the
 * max), so a message once read can never become unread again.
 *
 * Pure Kotlin (no Android imports) so the rules are covered by the
 * standalone unit tests.
 */
object ChatUnread {

    /**
     * True when any message from someone other than [myId] was sent
     * after [lastReadEpochMs]. A message sent exactly at the watermark
     * was already on screen when the watermark was taken, so it counts
     * as read. Own messages never count: sending one is not news.
     * An empty list, or no watermark at all (0), behaves honestly —
     * with no messages there is nothing unread; with no watermark
     * every partner message is unread.
     */
    fun hasUnread(messages: List<ChatMessage>, myId: String, lastReadEpochMs: Long): Boolean =
        messages.any { it.senderId != myId && it.sentAtEpochMs > lastReadEpochMs }

    /**
     * The watermark after having seen [messages]: the newest message
     * timestamp, or [currentWatermark] when that is newer (for
     * example the chat was opened with no messages yet). Never moves
     * backwards; an empty list leaves the watermark unchanged.
     */
    fun latestReadWatermark(messages: List<ChatMessage>, currentWatermark: Long): Long {
        val newest = messages.maxOfOrNull { it.sentAtEpochMs } ?: return currentWatermark
        return maxOf(currentWatermark, newest)
    }
}
