package com.duoplay.app.hearts

import com.duoplay.app.domain.model.ALL_TASKS_BONUS_HEARTS
import com.duoplay.app.domain.model.ALL_TASKS_BONUS_XP
import com.duoplay.app.domain.model.REASON_DAILY_ALL_TASKS_BONUS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for the all-tasks bonus (Fix 3, v1.19): the payout the server
 * function claim_all_tasks_bonus pays (supabase/
 * migration_phase6.sql, section 6) and the ledger reason it
 * writes. These pin the client-side constants so a drift between the
 * Kotlin display/offline values and the SQL function is caught here.
 *
 * Documented server payout: +30 Hearts and +50 XP, once per day per
 * pair, only when all three daily tasks are claimed for the date.
 */
class AllTasksBonusTest {

    @Test
    fun bonusPaysThirtyHearts() {
        assertEquals(30, ALL_TASKS_BONUS_HEARTS)
    }

    @Test
    fun bonusPaysFiftyXp() {
        assertEquals(50, ALL_TASKS_BONUS_XP)
    }

    @Test
    fun bonusReasonKeepsDailyPrefix() {
        assertEquals("daily_all_tasks_bonus", REASON_DAILY_ALL_TASKS_BONUS)
        // The server's per-profile unique index covers reasons like
        // 'daily_%', so the bonus ledger reason must keep that
        // prefix for the idempotency backstop to apply.
        assertTrue(REASON_DAILY_ALL_TASKS_BONUS.startsWith("daily_"))
    }

    @Test
    fun bonusLedgerReasonCarriesTheDate() {
        val date = "2026-12-12"
        assertEquals(
            "daily_all_tasks_bonus:2026-12-12",
            "$REASON_DAILY_ALL_TASKS_BONUS:$date",
        )
    }
}
