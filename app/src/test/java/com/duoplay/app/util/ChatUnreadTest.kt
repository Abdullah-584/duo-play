package com.duoplay.app.util

import com.duoplay.app.core.util.ChatUnread
import com.duoplay.app.domain.model.ChatMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unread-chat rules for the Home bell dot (v1.19 Fix 1): a partner
 * message is unread when it was sent after the per-pair last-read
 * watermark, and the watermark only ever moves forward.
 */
class ChatUnreadTest {

    private fun message(id: String, senderId: String, sentAt: Long) =
        ChatMessage(
            id = id,
            pairId = "pair-1",
            senderId = senderId,
            text = id,
            reaction = null,
            sentAtEpochMs = sentAt,
        )

    @Test
    fun `partner message after the watermark is unread`() {
        val messages = listOf(message("a", "partner", 200))
        assertTrue(ChatUnread.hasUnread(messages, "me", 100))
    }

    @Test
    fun `partner message at exactly the watermark is read`() {
        val messages = listOf(message("a", "partner", 100))
        assertFalse(ChatUnread.hasUnread(messages, "me", 100))
    }

    @Test
    fun `partner message before the watermark is read`() {
        val messages = listOf(message("a", "partner", 50))
        assertFalse(ChatUnread.hasUnread(messages, "me", 100))
    }

    @Test
    fun `own messages after the watermark are never unread`() {
        val messages = listOf(message("a", "me", 200), message("b", "me", 300))
        assertFalse(ChatUnread.hasUnread(messages, "me", 100))
    }

    @Test
    fun `no messages means nothing unread`() {
        assertFalse(ChatUnread.hasUnread(emptyList(), "me", 100))
    }

    @Test
    fun `no watermark yet means every partner message is unread`() {
        val messages = listOf(message("a", "partner", 200))
        assertTrue(ChatUnread.hasUnread(messages, "me", 0))
    }

    @Test
    fun `newer own message does not hide an older unread partner message`() {
        val messages = listOf(
            message("a", "partner", 200),
            message("b", "me", 300),
        )
        assertTrue(ChatUnread.hasUnread(messages, "me", 100))
    }

    @Test
    fun `read partner message plus newer own message is not unread`() {
        val messages = listOf(
            message("a", "partner", 50),
            message("b", "me", 300),
        )
        assertFalse(ChatUnread.hasUnread(messages, "me", 100))
    }

    @Test
    fun `watermark advances to the newest message`() {
        val messages = listOf(
            message("a", "partner", 100),
            message("b", "me", 300),
            message("c", "partner", 200),
        )
        assertEquals(300L, ChatUnread.latestReadWatermark(messages, 0))
    }

    @Test
    fun `watermark never moves backwards`() {
        val messages = listOf(message("a", "partner", 100))
        assertEquals(500L, ChatUnread.latestReadWatermark(messages, 500))
    }

    @Test
    fun `watermark stays put when there are no messages`() {
        assertEquals(500L, ChatUnread.latestReadWatermark(emptyList(), 500))
    }

    @Test
    fun `watermark starts at zero with no messages and no prior value`() {
        assertEquals(0L, ChatUnread.latestReadWatermark(emptyList(), 0))
    }
}
