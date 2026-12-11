package com.duoplay.app.sync

import com.duoplay.app.domain.engine.OnlineMatchRecorder
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.MATCH_STATUS_ABANDONED
import com.duoplay.app.domain.model.MATCH_STATUS_ACTIVE
import com.duoplay.app.domain.model.MATCH_STATUS_FINISHED
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The result-once rule (Phase 2 workstream 4): exactly one effective
 * result write per online game. Writer side — only slot ONE writes on
 * two devices; server side — only an 'active' row (or no row) accepts
 * a result, so the first writer wins and a late write is a no-op.
 */
class OnlineMatchResultOnceTest {

    // Writer side: who writes the result.

    @Test
    fun `slot ONE writes an online result on two devices`() {
        assertTrue(
            OnlineMatchRecorder.isResultWriter(
                mySlot = PlayerId.ONE,
                mode = GameMode.ONLINE,
                onlineConfigured = true,
                hasOnlineMatch = true,
            ),
        )
    }

    @Test
    fun `slot TWO skips an online result on two devices`() {
        assertFalse(
            OnlineMatchRecorder.isResultWriter(
                mySlot = PlayerId.TWO,
                mode = GameMode.ONLINE,
                onlineConfigured = true,
                hasOnlineMatch = true,
            ),
        )
    }

    @Test
    fun `single shared phone always writes`() {
        // One shared phone (Supabase unconfigured): the only device
        // writes, whichever slot it is playing as.
        assertTrue(
            OnlineMatchRecorder.isResultWriter(
                mySlot = PlayerId.TWO,
                mode = GameMode.ONLINE,
                onlineConfigured = false,
                hasOnlineMatch = true,
            ),
        )
    }

    @Test
    fun `online game without a match row always writes`() {
        // No start row (the match was never created): the result is
        // inserted, never lost, whichever slot this device is.
        assertTrue(
            OnlineMatchRecorder.isResultWriter(
                mySlot = PlayerId.TWO,
                mode = GameMode.ONLINE,
                onlineConfigured = true,
                hasOnlineMatch = false,
            ),
        )
    }

    @Test
    fun `local and bot games always write`() {
        assertTrue(
            OnlineMatchRecorder.isResultWriter(
                mySlot = PlayerId.TWO,
                mode = GameMode.LOCAL,
                onlineConfigured = true,
                hasOnlineMatch = false,
            ),
        )
        assertTrue(
            OnlineMatchRecorder.isResultWriter(
                mySlot = PlayerId.TWO,
                mode = GameMode.BOT,
                onlineConfigured = true,
                hasOnlineMatch = false,
            ),
        )
    }

    // Server side: which rows accept a result.

    @Test
    fun `no existing row accepts a result`() {
        assertTrue(OnlineMatchRecorder.shouldWriteResult(null))
    }

    @Test
    fun `active row accepts a result`() {
        assertTrue(OnlineMatchRecorder.shouldWriteResult(MATCH_STATUS_ACTIVE))
    }

    @Test
    fun `finished row rejects a second result`() {
        assertFalse(OnlineMatchRecorder.shouldWriteResult(MATCH_STATUS_FINISHED))
    }

    @Test
    fun `abandoned row rejects a late result`() {
        assertFalse(OnlineMatchRecorder.shouldWriteResult(MATCH_STATUS_ABANDONED))
    }
}
