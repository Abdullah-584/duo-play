package com.duoplay.app.domain.engine

/**
 * Device clock corrected to server time (Phase 2 item 9). Pure
 * Kotlin, unit-tested standalone.
 *
 * Online timers (Reaction, Draw and Guess, Quiz) must agree between
 * two phones whose device clocks can differ by seconds. The view
 * model fetches server_time() at match start, bracketing the call
 * with local send/receive timestamps; [offsetMs] assumes the server
 * stamped its answer halfway through the round trip, which bounds
 * the error to half the round-trip time. Until the first fetch
 * lands the offset is 0 and [nowMs] is the plain device clock.
 */
class ServerClock {

    /** Milliseconds to add to the device clock to get server time. */
    var offsetMs: Long = 0L
        private set

    /**
     * Records one server-time sample: [serverMs] is the server's
     * epoch ms, [sentAtMs] / [receivedAtMs] the local epoch ms just
     * before sending and just after receiving. Returns the new
     * [offsetMs].
     */
    fun update(serverMs: Long, sentAtMs: Long, receivedAtMs: Long): Long {
        offsetMs = offsetMs(serverMs, sentAtMs, receivedAtMs)
        return offsetMs
    }

    /** Server epoch ms corresponding to local epoch ms [localNowMs]. */
    fun nowMs(localNowMs: Long): Long = localNowMs + offsetMs

    companion object {
        /**
         * Offset for one sample: the server time minus the midpoint
         * of the local send/receive bracket. Positive means the
         * device clock is behind the server.
         */
        fun offsetMs(serverMs: Long, sentAtMs: Long, receivedAtMs: Long): Long =
            serverMs - (sentAtMs + receivedAtMs) / 2
    }
}
