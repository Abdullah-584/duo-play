package com.duoplay.app.sync

import com.duoplay.app.core.util.ChatMessageMerge
import com.duoplay.app.domain.model.ChatMessage
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Dedupe/merge for live chat (Phase 2 workstream 4): a message sent on
 * this device arrives twice — once when sent, once as the Realtime echo
 * — and must appear exactly once, in sent order.
 */
class ChatMessageMergeTest {

    private fun message(id: String, sentAt: Long, text: String = id) =
        ChatMessage(
            id = id,
            pairId = "pair-1",
            senderId = "me",
            text = text,
            reaction = null,
            sentAtEpochMs = sentAt,
        )

    @Test
    fun `merging a new message appends it`() {
        val merged = ChatMessageMerge.merge(listOf(message("a", 100)), message("b", 200))
        assertEquals(listOf("a", "b"), merged.map { it.id })
    }

    @Test
    fun `merging the same id twice keeps one copy`() {
        val first = ChatMessageMerge.merge(emptyList(), message("a", 100))
        val second = ChatMessageMerge.merge(first, message("a", 100))
        assertEquals(listOf("a"), second.map { it.id })
    }

    @Test
    fun `echo with different text but same id is still a duplicate`() {
        val first = ChatMessageMerge.merge(emptyList(), message("a", 100, "hello"))
        val second = ChatMessageMerge.merge(first, message("a", 100, "hello"))
        assertEquals(1, second.size)
        assertEquals("hello", second.single().text)
    }

    @Test
    fun `merge keeps oldest first even when messages arrive out of order`() {
        val merged = ChatMessageMerge.merge(
            listOf(message("b", 200)),
            message("a", 100),
        )
        assertEquals(listOf("a", "b"), merged.map { it.id })
    }

    @Test
    fun `mergeAll dedupes a batch with repeats`() {
        val existing = listOf(message("a", 100))
        val incoming = listOf(message("b", 200), message("a", 100), message("c", 300))
        val merged = ChatMessageMerge.mergeAll(existing, incoming)
        assertEquals(listOf("a", "b", "c"), merged.map { it.id })
    }

    @Test
    fun `mergeAll on empty keeps stored order`() {
        val incoming = listOf(message("c", 300), message("a", 100), message("b", 200))
        val merged = ChatMessageMerge.mergeAll(emptyList(), incoming)
        assertEquals(listOf("a", "b", "c"), merged.map { it.id })
    }
}
