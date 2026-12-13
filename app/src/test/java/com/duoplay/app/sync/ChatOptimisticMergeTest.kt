package com.duoplay.app.sync

import com.duoplay.app.core.util.ChatOptimisticMerge
import com.duoplay.app.core.util.ChatSendStatus
import com.duoplay.app.domain.model.ChatMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Optimistic chat state machine (Phase 2 item 11): Pending on send,
 * echo flips to Sent exactly once, Failed stays for retry with the
 * same id, ordering is sent-time then id, and history pages merge
 * over overlap without duplicates.
 */
class ChatOptimisticMergeTest {

    private fun message(id: String, sentAt: Long, text: String = id) =
        ChatMessage(
            id = id,
            pairId = "pair-1",
            senderId = "me",
            text = text,
            reaction = null,
            sentAtEpochMs = sentAt,
        )

    private fun ids(list: List<com.duoplay.app.core.util.ChatUiMessage>) =
        list.map { it.id }

    private fun statuses(list: List<com.duoplay.app.core.util.ChatUiMessage>) =
        list.map { it.status }

    @Test
    fun `send inserts a pending bubble immediately`() {
        val list = ChatOptimisticMerge.addPending(emptyList(), message("a", 100))
        assertEquals(listOf("a"), ids(list))
        assertEquals(listOf(ChatSendStatus.Pending), statuses(list))
    }

    @Test
    fun `server echo flips pending to sent without duplicating`() {
        var list = ChatOptimisticMerge.addPending(emptyList(), message("a", 100))
        list = ChatOptimisticMerge.applyServer(list, message("a", 100))
        assertEquals(listOf("a"), ids(list))
        assertEquals(listOf(ChatSendStatus.Sent), statuses(list))
    }

    @Test
    fun `duplicate echo is a no-op`() {
        var list = ChatOptimisticMerge.addPending(emptyList(), message("a", 100))
        list = ChatOptimisticMerge.applyServer(list, message("a", 100))
        list = ChatOptimisticMerge.applyServer(list, message("a", 100))
        list = ChatOptimisticMerge.applyServerAll(list, listOf(message("a", 100)))
        assertEquals(1, list.size)
        assertEquals(ChatSendStatus.Sent, list.single().status)
    }

    @Test
    fun `send success flips to sent before the echo arrives`() {
        var list = ChatOptimisticMerge.addPending(emptyList(), message("a", 100))
        list = ChatOptimisticMerge.markSent(list, "a")
        assertEquals(ChatSendStatus.Sent, list.single().status)
        // The later echo still dedupes.
        list = ChatOptimisticMerge.applyServer(list, message("a", 100))
        assertEquals(1, list.size)
    }

    @Test
    fun `failed send stays in place and retry flips back to pending then sent`() {
        var list = ChatOptimisticMerge.addPending(
            ChatOptimisticMerge.applyServer(emptyList(), message("old", 50)),
            message("a", 100),
        )
        list = ChatOptimisticMerge.markFailed(list, "a")
        assertEquals(listOf("old", "a"), ids(list))
        assertEquals(
            listOf(ChatSendStatus.Sent, ChatSendStatus.Failed),
            statuses(list),
        )
        // Retry resends the same id: Pending again, then the echo
        // (or duplicate-is-success) flips it to Sent, still one copy.
        list = ChatOptimisticMerge.markPending(list, "a")
        assertEquals(ChatSendStatus.Pending, list.last().status)
        list = ChatOptimisticMerge.applyServer(list, message("a", 100))
        assertEquals(listOf("old", "a"), ids(list))
        assertEquals(ChatSendStatus.Sent, list.last().status)
    }

    @Test
    fun `a failed bubble that actually landed flips to sent on page merge`() {
        var list = ChatOptimisticMerge.addPending(emptyList(), message("a", 100))
        list = ChatOptimisticMerge.markFailed(list, "a")
        // The next history page proves the row is on the server.
        list = ChatOptimisticMerge.applyServerAll(list, listOf(message("a", 100)))
        assertEquals(ChatSendStatus.Sent, list.single().status)
    }

    @Test
    fun `markFailed and markPending never move a sent bubble`() {
        var list = ChatOptimisticMerge.applyServer(emptyList(), message("a", 100))
        list = ChatOptimisticMerge.markFailed(list, "a")
        assertEquals(ChatSendStatus.Sent, list.single().status)
        list = ChatOptimisticMerge.markPending(list, "a")
        assertEquals(ChatSendStatus.Sent, list.single().status)
    }

    @Test
    fun `out of order arrival sorts by sent time then id`() {
        var list = ChatOptimisticMerge.applyServer(emptyList(), message("b", 200))
        list = ChatOptimisticMerge.applyServer(list, message("a", 100))
        list = ChatOptimisticMerge.addPending(list, message("c", 150))
        assertEquals(listOf("a", "c", "b"), ids(list))
        // Same millisecond: id breaks the tie, stable on both phones.
        list = ChatOptimisticMerge.applyServer(list, message("a2", 100))
        assertEquals(listOf("a", "a2", "c", "b"), ids(list))
    }

    @Test
    fun `pagination page merge dedupes the boundary overlap`() {
        // Latest page already shown: m3, m4, m5. Older page re-reads
        // the boundary millisecond, so it overlaps on m3.
        var list = ChatOptimisticMerge.applyServerAll(
            emptyList(),
            listOf(message("m3", 300), message("m4", 400), message("m5", 500)),
        )
        list = ChatOptimisticMerge.applyServerAll(
            list,
            listOf(message("m1", 100), message("m2", 200), message("m3", 300)),
        )
        assertEquals(listOf("m1", "m2", "m3", "m4", "m5"), ids(list))
        assertEquals(100L, ChatOptimisticMerge.oldestSentEpochMs(list))
    }

    @Test
    fun `oldest cursor ignores pending and failed bubbles`() {
        var list = ChatOptimisticMerge.applyServer(emptyList(), message("m5", 500))
        list = ChatOptimisticMerge.addPending(list, message("p", 100))
        assertEquals(500L, ChatOptimisticMerge.oldestSentEpochMs(list))
        list = ChatOptimisticMerge.markFailed(list, "p")
        assertEquals(500L, ChatOptimisticMerge.oldestSentEpochMs(list))
        assertNull(
            ChatOptimisticMerge.oldestSentEpochMs(
                ChatOptimisticMerge.addPending(emptyList(), message("p", 100)),
            ),
        )
    }

    @Test
    fun `double addPending of the same id keeps one bubble`() {
        var list = ChatOptimisticMerge.addPending(emptyList(), message("a", 100))
        list = ChatOptimisticMerge.addPending(list, message("a", 100))
        assertEquals(1, list.size)
        assertEquals(ChatSendStatus.Pending, list.single().status)
    }
}
