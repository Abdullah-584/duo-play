package com.duoplay.app.util

import com.duoplay.app.core.util.ReminderScheduling
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

/** Unit tests for ReminderScheduling. Pure JVM, no Android imports. */
class ReminderSchedulingTest {

    @Test
    fun workNames_areStablePerNote() {
        assertEquals("note-reminder-abc", ReminderScheduling.noteReminderWorkName("abc"))
        assertEquals("daily-reminder-8pm", ReminderScheduling.DAILY_REMINDER_WORK_NAME)
        assertTrue(ReminderScheduling.noteReminderWorkName("a") != ReminderScheduling.noteReminderWorkName("b"))
    }

    @Test
    fun delayUntil_futureReminder_isTheGap() {
        assertEquals(5_000L, ReminderScheduling.delayUntilMs(10_000L, 5_000L))
    }

    @Test
    fun delayUntil_pastReminder_isZeroNeverNegative() {
        assertEquals(0L, ReminderScheduling.delayUntilMs(5_000L, 10_000L))
        assertEquals(0L, ReminderScheduling.delayUntilMs(5_000L, 5_000L))
    }

    @Test
    fun shouldSchedule_futureReminder_true() {
        assertTrue(ReminderScheduling.shouldScheduleNoteReminder(10_000L, 5_000L))
    }

    @Test
    fun shouldSchedule_nullOrPastReminder_false() {
        assertFalse(ReminderScheduling.shouldScheduleNoteReminder(null, 5_000L))
        assertFalse(ReminderScheduling.shouldScheduleNoteReminder(5_000L, 5_000L))
        assertFalse(ReminderScheduling.shouldScheduleNoteReminder(1_000L, 5_000L))
    }

    @Test
    fun nextDailyReminder_morning_isTodayAt8pm() {
        // 2026-12-11 10:00 UTC -> 20:00 the same day.
        val now = 1_796_983_200_000L // 2026-12-11T10:00:00Z
        val next = ReminderScheduling.nextDailyReminderMs(now, 20, ZoneOffset.UTC)
        assertEquals(1_797_019_200_000L, next) // 2026-12-11T20:00:00Z
    }

    @Test
    fun nextDailyReminder_after8pm_isTomorrowAt8pm() {
        // 2026-12-11 21:00 UTC -> 20:00 the next day.
        val now = 1_797_022_800_000L // 2026-12-11T21:00:00Z
        val next = ReminderScheduling.nextDailyReminderMs(now, 20, ZoneOffset.UTC)
        assertEquals(1_797_105_600_000L, next) // 2026-12-12T20:00:00Z
    }

    @Test
    fun nextDailyReminder_exactly8pm_isTomorrow() {
        // At exactly 20:00 the "next" reminder is tomorrow, not now.
        val now = 1_797_019_200_000L // 2026-12-11T20:00:00Z
        val next = ReminderScheduling.nextDailyReminderMs(now, 20, ZoneOffset.UTC)
        assertEquals(1_797_105_600_000L, next) // 2026-12-12T20:00:00Z
    }

    @Test
    fun dailyInitialDelay_matchesNextReminder() {
        val now = 1_796_983_200_000L
        val delay = ReminderScheduling.dailyReminderInitialDelayMs(now, 20, ZoneOffset.UTC)
        assertEquals(36_000_000L, delay) // 10 hours
    }
}
