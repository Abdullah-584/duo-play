package com.duoplay.app.util

import com.duoplay.app.core.util.StreakCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for StreakCalculator. Pure JVM, no Android imports. */
class StreakCalculatorTest {

    @Test
    fun firstDay_nullLastDate_returnsOne() {
        val (days, continued) = StreakCalculator.updateStreak(null, "2026-12-09", 0)
        assertEquals(1, days)
        assertFalse(continued)
    }

    @Test
    fun firstDay_nullLastDate_withExistingCount_stillStartsAtOne() {
        val (days, continued) = StreakCalculator.updateStreak(null, "2026-12-09", 5)
        assertEquals(1, days)
        assertFalse(continued)
    }

    @Test
    fun sameDay_streakStaysSame() {
        val (days, continued) = StreakCalculator.updateStreak("2026-12-09", "2026-12-09", 5)
        assertEquals(5, days)
        assertFalse(continued)
    }

    @Test
    fun sameDay_secondPlayDoesNotCountAsContinuation() {
        val (days, continued) = StreakCalculator.updateStreak("2026-12-08", "2026-12-08", 3)
        assertEquals(3, days)
        assertFalse(continued)
    }

    @Test
    fun nextDay_streakContinues() {
        val (days, continued) = StreakCalculator.updateStreak("2026-12-08", "2026-12-09", 5)
        assertEquals(6, days)
        assertTrue(continued)
    }

    @Test
    fun nextDay_fromOne_goesToTwo() {
        val (days, continued) = StreakCalculator.updateStreak("2026-12-08", "2026-12-09", 1)
        assertEquals(2, days)
        assertTrue(continued)
    }

    @Test
    fun gapOfTwoDays_resetsToOne() {
        val (days, continued) = StreakCalculator.updateStreak("2026-12-07", "2026-12-09", 5)
        assertEquals(1, days)
        assertFalse(continued)
    }

    @Test
    fun gapOfOneWeek_resetsToOne() {
        val (days, continued) = StreakCalculator.updateStreak("2026-12-02", "2026-12-09", 30)
        assertEquals(1, days)
        assertFalse(continued)
    }

    @Test
    fun longStreak_brokenByGap_resetsToOne() {
        val (days, continued) = StreakCalculator.updateStreak("2026-11-01", "2026-12-09", 38)
        assertEquals(1, days)
        assertFalse(continued)
    }

    @Test
    fun isStreakAlive_sameDay_true() {
        assertTrue(StreakCalculator.isStreakAlive("2026-12-09", "2026-12-09"))
    }

    @Test
    fun isStreakAlive_nextDay_true() {
        assertTrue(StreakCalculator.isStreakAlive("2026-12-08", "2026-12-09"))
    }

    @Test
    fun isStreakAlive_gapOfTwoDays_false() {
        assertFalse(StreakCalculator.isStreakAlive("2026-12-07", "2026-12-09"))
    }

    @Test
    fun isStreakAlive_nullLastDate_false() {
        assertFalse(StreakCalculator.isStreakAlive(null, "2026-12-09"))
    }

    @Test
    fun isStreakAlive_oldDate_false() {
        assertFalse(StreakCalculator.isStreakAlive("2026-01-01", "2026-12-09"))
    }

    @Test
    fun invalidLastDate_resetsToOne() {
        val (days, continued) = StreakCalculator.updateStreak("not-a-date", "2026-12-09", 5)
        assertEquals(1, days)
        assertFalse(continued)
    }

    @Test
    fun invalidToday_resetsToOne() {
        val (days, continued) = StreakCalculator.updateStreak("2026-12-08", "not-a-date", 5)
        assertEquals(1, days)
        assertFalse(continued)
    }

    @Test
    fun futureLastDate_keepsStreak() {
        val (days, continued) = StreakCalculator.updateStreak("2026-12-10", "2026-12-09", 4)
        assertEquals(4, days)
        assertFalse(continued)
    }

    @Test
    fun monthBoundary_nextDayContinues() {
        val (days, continued) = StreakCalculator.updateStreak("2026-11-30", "2026-12-01", 2)
        assertEquals(3, days)
        assertTrue(continued)
    }
}
