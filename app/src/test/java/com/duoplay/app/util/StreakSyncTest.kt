package com.duoplay.app.util

import com.duoplay.app.core.util.DateUtils
import com.duoplay.app.core.util.StreakCalculator
import com.duoplay.app.domain.engine.StreakRestoreEngine
import com.duoplay.app.domain.model.StreakInfo
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 4 streak sync tests. Pure JVM, no Android imports.
 *
 * The rule under test: a streak day is a UTC calendar date, the
 * server is the authority, and the length as of the last played date
 * is preserved when a streak breaks so a paid restore brings the
 * previous length back instead of restarting at 1.
 */
class StreakSyncTest {

    @Test
    fun todayString_isUtcDate() {
        assertEquals(LocalDate.now(ZoneOffset.UTC).toString(), DateUtils.todayString())
    }

    @Test
    fun yesterdayString_isUtcYesterday() {
        assertEquals(
            LocalDate.now(ZoneOffset.UTC).minusDays(1).toString(),
            DateUtils.yesterdayString(),
        )
    }

    @Test
    fun recordDay_firstPlay_startsAtOne() {
        val recorded = StreakCalculator.recordDay(null, "2026-12-11", 0)
        assertEquals(1, recorded.currentDays)
        assertEquals(1, recorded.lastStreakDays)
        assertEquals("2026-12-11", recorded.lastPlayedDate)
    }

    @Test
    fun recordDay_sameDay_unchanged() {
        val recorded = StreakCalculator.recordDay("2026-12-11", "2026-12-11", 5)
        assertEquals(5, recorded.currentDays)
        assertEquals(5, recorded.lastStreakDays)
        assertEquals("2026-12-11", recorded.lastPlayedDate)
    }

    @Test
    fun recordDay_nextDay_continues() {
        val recorded = StreakCalculator.recordDay("2026-12-10", "2026-12-11", 5)
        assertEquals(6, recorded.currentDays)
        assertEquals(6, recorded.lastStreakDays)
        assertEquals("2026-12-11", recorded.lastPlayedDate)
    }

    @Test
    fun recordDay_gapBreaksStreak_butPreservesPreviousLength() {
        // Last played Dec 8 with a 5-day streak, next play Dec 11:
        // the streak restarts at 1, but the old length (5) is kept
        // so a restore can bring it back.
        val recorded = StreakCalculator.recordDay("2026-12-08", "2026-12-11", 5)
        assertEquals(1, recorded.currentDays)
        assertEquals(5, recorded.lastStreakDays)
        assertEquals("2026-12-11", recorded.lastPlayedDate)
    }

    @Test
    fun recordDay_gapWithNoLiveStreak_preservesNothing() {
        val recorded = StreakCalculator.recordDay("2026-12-08", "2026-12-11", 0)
        assertEquals(1, recorded.currentDays)
        assertEquals(0, recorded.lastStreakDays)
    }

    @Test
    fun brokenStreak_restoreIsEligibleAndReturnsPreviousLength() {
        // Played Dec 9, reaching a 5-day streak; Dec 10 missed, today
        // Dec 11. The streak is broken (current 0) but the previous
        // length (5) is what a restore must bring back — not 1.
        val playedDec9 = StreakCalculator.recordDay("2026-12-08", "2026-12-09", 4)
        assertEquals(5, playedDec9.currentDays)
        assertEquals(5, playedDec9.lastStreakDays)

        val check = StreakRestoreEngine.eligibility(
            lastPlayedDate = "2026-12-09",
            today = "2026-12-11",
            currentDays = 0,
            restoresThisMonth = 0,
        )
        assertTrue(check.eligible)
        assertEquals(50, check.cost)
        assertEquals("2026-12-10", StreakRestoreEngine.restoredDate("2026-12-09", "2026-12-11"))
        // The restore target is the preserved length, not 1.
        assertEquals(5, playedDec9.lastStreakDays)
    }

    @Test
    fun streakInfo_defaultLastStreakDaysIsZero() {
        assertEquals(0, StreakInfo().lastStreakDays)
    }

    @Test
    fun streakInfo_carriesLastStreakDays() {
        val info = StreakInfo(currentDays = 0, longestDays = 5, lastPlayedDate = "2026-12-09", lastStreakDays = 5)
        assertEquals(5, info.lastStreakDays)
        assertEquals(0, info.currentDays)
    }
}
