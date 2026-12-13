package com.duoplay.app.domain.engine

import com.duoplay.app.domain.model.LiveMove

/**
 * FIFO outbox for online moves that have been drawn locally but not
 * yet accepted by the server (Phase 2 item 2). Pure Kotlin, no
 * Android or Supabase imports, so it is unit-tested standalone.
 *
 * Order is load-bearing: moves carry sequence numbers and the
 * partner applies them in order, so only the HEAD of the queue is
 * ever sent. A stuck head blocks later moves until it lands — sending
 * a later move first would open a sequence gap on the partner's
 * phone and it would sit buffered anyway.
 *
 * Backoff is per move: after the 1st failure the head is due again
 * in 1s, after the 2nd in 2s, after the 3rd and every later failure
 * in 5s (the cap). The caller (GameViewModel) owns the retry loop
 * and the actual send; this class only decides what is due when.
 * A move the server reports as a duplicate (same client UUID already
 * stored) counts as sent — the caller calls [markSent] for it.
 */
class MoveOutbox {

    private data class Entry(
        val move: LiveMove,
        var failures: Int = 0,
        var nextRetryAtMs: Long = 0L,
    )

    private val queue = ArrayDeque<Entry>()

    /** Moves waiting to be accepted by the server, head included. */
    val pendingCount: Int
        get() = synchronized(queue) { queue.size }

    val isEmpty: Boolean
        get() = pendingCount == 0

    /**
     * Queues [move] behind any moves already waiting. Enqueueing an
     * id that is already queued is a no-op: the same move must never
     * be sent twice from the outbox (the server would dedupe it, but
     * the queue order bookkeeping would not).
     */
    fun enqueue(move: LiveMove) {
        synchronized(queue) {
            if (queue.none { it.move.id == move.id }) {
                queue.addLast(Entry(move))
            }
        }
    }

    /** The head move — the only one that may be sent next — or null. */
    fun peek(): LiveMove? = synchronized(queue) { queue.firstOrNull()?.move }

    /**
     * Removes the move with [id] after the server accepted it (or
     * reported it as a duplicate, which is the same thing). Unknown
     * ids are ignored.
     */
    fun markSent(id: String) {
        synchronized(queue) {
            queue.removeAll { it.move.id == id }
        }
    }

    /**
     * Records a failed send of [id] at [nowMs] and returns the epoch
     * ms when it becomes due again (nowMs + 1s / 2s / 5s cap by
     * failure count). Unknown ids return [nowMs] (due immediately —
     * there is nothing to wait for).
     */
    fun recordFailure(id: String, nowMs: Long): Long = synchronized(queue) {
        val entry = queue.firstOrNull { it.move.id == id } ?: return nowMs
        entry.failures += 1
        entry.nextRetryAtMs = nowMs + backoffMs(entry.failures)
        entry.nextRetryAtMs
    }

    /**
     * The moves due to send at [nowMs]: the head only, and only when
     * its backoff has expired. Later moves are never due while an
     * earlier one is still queued, however old they are.
     */
    fun dueMoves(nowMs: Long): List<LiveMove> = synchronized(queue) {
        val head = queue.firstOrNull() ?: return emptyList()
        if (head.nextRetryAtMs <= nowMs) listOf(head.move) else emptyList()
    }

    /**
     * Epoch ms when the head becomes due, or null when the queue is
     * empty. The retry loop sleeps until this instead of polling.
     */
    fun nextRetryAtMs(): Long? = synchronized(queue) {
        queue.firstOrNull()?.nextRetryAtMs
    }

    /**
     * Drops queued moves belonging to any match other than [matchId].
     * Called when a (possibly different) match becomes active: a move
     * queued for a finished/abandoned match can never be accepted
     * there, and as head it would block the new match's moves forever.
     * Moves for [matchId] itself survive, so rejoining the same match
     * still delivers what was drawn before leaving.
     */
    fun retainOnlyMatch(matchId: String) {
        synchronized(queue) {
            queue.removeAll { it.move.matchId != matchId }
        }
    }

    /**
     * Makes the head due immediately, ignoring its backoff. Used on
     * foreground / network return / READY, where waiting out a backoff
     * chosen while offline would only delay delivery.
     */
    fun makeHeadDueNow() {
        synchronized(queue) {
            queue.firstOrNull()?.nextRetryAtMs = 0L
        }
    }

    /** Drops every queued move (match stopped / replaced). */
    fun clear() {
        synchronized(queue) { queue.clear() }
    }

    companion object {
        /** Retry delay after [failures] failed sends: 1s, 2s, then 5s cap. */
        fun backoffMs(failures: Int): Long = when {
            failures <= 1 -> 1_000L
            failures == 2 -> 2_000L
            else -> 5_000L
        }
    }
}
