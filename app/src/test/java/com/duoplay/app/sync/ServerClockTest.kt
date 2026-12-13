package com.duoplay.app.sync

import com.duoplay.app.domain.engine.ServerClock
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerClockTest {

    @Test
    fun offsetUsesRoundTripMidpoint() {
        // Sent at 1000, received at 1200, server said 5000: the server
        // stamped it around local 1100, so the device is 3900 behind.
        assertEquals(3_900L, ServerClock.offsetMs(serverMs = 5_000L, sentAtMs = 1_000L, receivedAtMs = 1_200L))
    }

    @Test
    fun offsetNegativeWhenDeviceClockIsAhead() {
        assertEquals(-2_000L, ServerClock.offsetMs(serverMs = 3_000L, sentAtMs = 4_900L, receivedAtMs = 5_100L))
    }

    @Test
    fun offsetZeroWhenClocksAgree() {
        assertEquals(0L, ServerClock.offsetMs(serverMs = 1_100L, sentAtMs = 1_000L, receivedAtMs = 1_200L))
    }

    @Test
    fun nowMsIsDeviceClockBeforeFirstSample() {
        val clock = ServerClock()
        assertEquals(0L, clock.offsetMs)
        assertEquals(42_000L, clock.nowMs(42_000L))
    }

    @Test
    fun updateThenNowMsAppliesOffset() {
        val clock = ServerClock()
        val offset = clock.update(serverMs = 5_000L, sentAtMs = 1_000L, receivedAtMs = 1_200L)
        assertEquals(3_900L, offset)
        assertEquals(3_900L, clock.offsetMs)
        assertEquals(5_900L, clock.nowMs(2_000L))
    }
}
