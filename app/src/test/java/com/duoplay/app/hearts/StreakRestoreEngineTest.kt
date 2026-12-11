package com.duoplay.app.hearts

import com.duoplay.app.domain.engine.StreakRestoreEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreakRestoreEngineTest {

    @Test
    fun monthKeyExtractsYearMonth() {
        assertEquals("2026-12", StreakRestoreEngine.monthKey("2026-12-09"))
        assertEquals("2026-01", StreakRestoreEngine.monthKey("2026-01-31"))
    }

    @Test
    fun monthKeyEmptyWhenMalformed() {
        assertEquals("", StreakRestoreEngine.monthKey(""))
        assertEquals("", StreakRestoreEngine.monthKey("2026"))
        assertEquals("", StreakRestoreEngine.monthKey("2026/12/09"))
        assertEquals("", StreakRestoreEngine.monthKey("abcd-12-09"))
        assertEquals("", StreakRestoreEngine.monthKey("2026-13-09"))
        assertEquals("", StreakRestoreEngine.monthKey("2026-00-09"))
    }

    @Test
    fun costForRestoreFirstThenSecondThenNone() {
        assertEquals(50, StreakRestoreEngine.costForRestore(0))
        assertEquals(100, StreakRestoreEngine.costForRestore(1))
        assertNull(StreakRestoreEngine.costForRestore(2))
        assertNull(StreakRestoreEngine.costForRestore(3))
    }

    @Test
    fun maxRestoresPerMonthIsTwo() {
        assertEquals(2, StreakRestoreEngine.MAX_RESTORES_PER_MONTH)
    }

    @Test
    fun gapTwoIsEligibleWithFirstRestoreCost() {
        val check = StreakRestoreEngine.eligibility("2026-12-07", "2026-12-09", 0, 0)
        assertTrue(check.eligible)
        assertNull(check.reason)
        assertEquals(50, check.cost)
    }

    @Test
    fun gapTwoSecondRestoreCostsOneHundred() {
        val check = StreakRestoreEngine.eligibility("2026-12-07", "2026-12-09", 0, 1)
        assertTrue(check.eligible)
        assertEquals(100, check.cost)
    }

    @Test
    fun gapThreeIsNotEligible() {
        val check = StreakRestoreEngine.eligibility("2026-12-06", "2026-12-09", 0, 0)
        assertFalse(check.eligible)
        assertEquals("More than one day was missed.", check.reason)
        assertNull(check.cost)
    }

    @Test
    fun gapFourOrMoreIsNotEligibleForMoreThan48Hours() {
        val check = StreakRestoreEngine.eligibility("2026-12-05", "2026-12-09", 0, 0)
        assertFalse(check.eligible)
        assertEquals("It has been more than 48 hours since the missed day.", check.reason)
        assertNull(check.cost)
    }

    @Test
    fun gapOneIsNotEligibleBecauseNothingMissed() {
        val check = StreakRestoreEngine.eligibility("2026-12-08", "2026-12-09", 3, 0)
        assertFalse(check.eligible)
        assertEquals("No streak to restore yet.", check.reason)
    }

    @Test
    fun noLastPlayedDateIsNotEligible() {
        val check = StreakRestoreEngine.eligibility(null, "2026-12-09", 0, 0)
        assertFalse(check.eligible)
        assertEquals("No streak to restore yet.", check.reason)
    }

    @Test
    fun aliveStreakIsNotEligible() {
        val check = StreakRestoreEngine.eligibility("2026-12-07", "2026-12-09", 5, 0)
        assertFalse(check.eligible)
        assertEquals("No streak to restore yet.", check.reason)
    }

    @Test
    fun twoRestoresAlreadyUsedIsNotEligible() {
        val check = StreakRestoreEngine.eligibility("2026-12-07", "2026-12-09", 0, 2)
        assertFalse(check.eligible)
        assertEquals("You have already used 2 restores this month.", check.reason)
        assertNull(check.cost)
    }

    @Test
    fun malformedDatesAreNotEligible() {
        val check = StreakRestoreEngine.eligibility("not-a-date", "2026-12-09", 0, 0)
        assertFalse(check.eligible)
        assertEquals("No streak to restore yet.", check.reason)
    }

    @Test
    fun restoredDateIsDayAfterLastPlayed() {
        assertEquals("2026-12-08", StreakRestoreEngine.restoredDate("2026-12-07", "2026-12-09"))
        assertEquals("2027-01-01", StreakRestoreEngine.restoredDate("2026-12-31", "2027-01-02"))
    }

    @Test
    fun restoredDateNullWhenUnparseable() {
        assertNull(StreakRestoreEngine.restoredDate(null, "2026-12-09"))
        assertNull(StreakRestoreEngine.restoredDate("not-a-date", "2026-12-09"))
        assertNull(StreakRestoreEngine.restoredDate("2026-12-07", "not-a-date"))
    }
}
