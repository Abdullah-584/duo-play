package com.duoplay.app.hearts

import com.duoplay.app.domain.engine.EconomyServerRules
import com.duoplay.app.domain.model.Achievements
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 3 (programme v2) claim hardening: the daily claim window,
 * real task ids, the SQL-derivable daily XP formula, match-XP
 * amounts, and achievement daily-claim counting over server-shaped
 * ledger reasons.
 */
class EconomyClaimsPhase3Test {

    private val today = "2026-12-13"

    @Test
    fun claimableWindowIsTodayAndYesterdayOnly() {
        assertTrue(EconomyServerRules.isClaimableDailyDate(today, today))
        assertTrue(EconomyServerRules.isClaimableDailyDate("2026-12-12", today))
        // Back-dated claims were each a fresh once-per-day key.
        assertFalse(EconomyServerRules.isClaimableDailyDate("2026-12-11", today))
        assertFalse(EconomyServerRules.isClaimableDailyDate("2020-01-01", today))
        assertFalse(EconomyServerRules.isClaimableDailyDate("2026-12-14", today))
    }

    @Test
    fun claimableWindowRejectsMalformedDates() {
        assertFalse(EconomyServerRules.isClaimableDailyDate("2026-13-01", today))
        assertFalse(EconomyServerRules.isClaimableDailyDate("2026-02-30", today))
        assertFalse(EconomyServerRules.isClaimableDailyDate("13-12-2026", today))
        assertFalse(EconomyServerRules.isClaimableDailyDate("", today))
        assertFalse(EconomyServerRules.isClaimableDailyDate(today, "not-a-date"))
    }

    @Test
    fun claimableWindowCrossesMonthAndYear() {
        assertTrue(EconomyServerRules.isClaimableDailyDate("2026-11-30", "2026-12-01"))
        assertTrue(EconomyServerRules.isClaimableDailyDate("2026-12-31", "2027-01-01"))
        assertFalse(EconomyServerRules.isClaimableDailyDate("2026-12-30", "2027-01-01"))
    }

    @Test
    fun onlyRealDailyItemsForTheDateAreClaimable() {
        assertTrue(EconomyServerRules.isValidDailyKindForDate("challenge", today))
        for (n in 1..3) {
            assertTrue(
                EconomyServerRules.isValidDailyKindForDate("task:daily-$today-task-$n", today),
            )
        }
        // Invented ids, a fourth task, and another date's tasks are
        // not items the engine generated for this date.
        assertFalse(EconomyServerRules.isValidDailyKindForDate("task:win-3-games", today))
        assertFalse(EconomyServerRules.isValidDailyKindForDate("task:daily-$today-task-4", today))
        assertFalse(EconomyServerRules.isValidDailyKindForDate("task:daily-$today-task-0", today))
        assertFalse(
            EconomyServerRules.isValidDailyKindForDate("task:daily-2026-12-12-task-1", today),
        )
        assertFalse(EconomyServerRules.isValidDailyKindForDate("weekly", today))
        assertFalse(EconomyServerRules.isValidDailyKindForDate("task:", today))
    }

    @Test
    fun derivedDailyXpIsPinnedForSqlParity() {
        // Exact values migration_phase8's PL/pgSQL FNV-1a must
        // reproduce for the cutover (see derivedDailyXpAmount).
        assertEquals(150, EconomyServerRules.derivedDailyXpAmount("challenge", "2026-12-13"))
        assertEquals(80, EconomyServerRules.derivedDailyXpAmount("challenge", "2026-12-14"))
        assertEquals(
            50,
            EconomyServerRules.derivedDailyXpAmount("task:daily-2026-12-13-task-1", "2026-12-13"),
        )
        assertEquals(
            100,
            EconomyServerRules.derivedDailyXpAmount("task:daily-2026-12-13-task-2", "2026-12-13"),
        )
        assertEquals(
            90,
            EconomyServerRules.derivedDailyXpAmount("task:daily-2026-12-13-task-3", "2026-12-13"),
        )
        assertNull(EconomyServerRules.derivedDailyXpAmount("task:made-up", "2026-12-13"))
        assertNull(EconomyServerRules.derivedDailyXpAmount("weekly", "2026-12-13"))
    }

    @Test
    fun derivedDailyXpStaysInDocumentedRanges() {
        for (day in 1..28) {
            val date = "2027-02-" + day.toString().padStart(2, '0')
            val challenge = EconomyServerRules.derivedDailyXpAmount("challenge", date)!!
            assertTrue(challenge in 50..150 && challenge % 10 == 0)
            for (n in 1..3) {
                val task =
                    EconomyServerRules.derivedDailyXpAmount("task:daily-$date-task-$n", date)!!
                assertTrue(task in 50..100 && task % 10 == 0)
            }
        }
    }

    @Test
    fun matchXpAmountsAreOnlyTheServerAmounts() {
        assertTrue(EconomyServerRules.isValidMatchXp(40))
        assertTrue(EconomyServerRules.isValidMatchXp(20))
        assertTrue(EconomyServerRules.isValidMatchXp(10))
        assertFalse(EconomyServerRules.isValidMatchXp(0))
        assertFalse(EconomyServerRules.isValidMatchXp(30))
        assertFalse(EconomyServerRules.isValidMatchXp(-10))
        assertFalse(EconomyServerRules.isValidMatchXp(1000))
    }

    @Test
    fun achievementDailyCountsSeeServerShapedReasons() {
        val reasons = listOf(
            "daily_task:daily-2026-12-13-task-1:2026-12-13",
            "daily_task:daily-2026-12-13-task-2:2026-12-13",
            "daily_task", // legacy offline bare row
            "daily_challenge:2026-12-13",
            "daily_challenge", // legacy offline bare row
            "daily_all_tasks_bonus:2026-12-13", // not a task claim
            "match_win",
            "streak_7:2026-12-13",
        )
        assertEquals(3, Achievements.countDailyTaskClaims(reasons))
        assertEquals(2, Achievements.countDailyChallengeClaims(reasons))
        assertEquals(0, Achievements.countDailyTaskClaims(emptyList()))
        assertEquals(0, Achievements.countDailyChallengeClaims(emptyList()))
    }
}
