package com.duoplay.app.core.util

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Pure scheduling rules for reminders (Phase 5). No Android imports:
 * the WorkManager code in `notifications/` only translates these
 * decisions into work requests. Times are epoch milliseconds; the
 * daily reminder uses the device-local clock (a "play at 8pm"
 * reminder is a local-time concept, unlike streak days, which are
 * UTC — see [DateUtils]).
 */
object ReminderScheduling {

    /** The daily reminder fires at 8pm local time. */
    const val DAILY_REMINDER_HOUR = 20

    /** Unique-work name for one note's reminder (one work per note). */
    fun noteReminderWorkName(noteId: String): String = "note-reminder-$noteId"

    /** Unique-work name for the periodic daily reminder. */
    const val DAILY_REMINDER_WORK_NAME = "daily-reminder-8pm"

    /** Milliseconds to wait before firing a reminder at [reminderEpochMs]. Never negative. */
    fun delayUntilMs(reminderEpochMs: Long, nowMs: Long): Long =
        (reminderEpochMs - nowMs).coerceAtLeast(0L)

    /**
     * True when a note reminder should be scheduled: a time is set and
     * it is still in the future. A missing or past reminder is never
     * scheduled (and any existing work for the note is cancelled).
     */
    fun shouldScheduleNoteReminder(reminderEpochMs: Long?, nowMs: Long): Boolean =
        reminderEpochMs != null && reminderEpochMs > nowMs

    /**
     * Epoch ms of the next daily reminder after [nowMs]: today at
     * [hour] local time, or tomorrow at [hour] when today has passed.
     * [zone] is injectable so tests can pin it (production passes the
     * device default).
     */
    fun nextDailyReminderMs(nowMs: Long, hour: Int = DAILY_REMINDER_HOUR, zone: ZoneId = ZoneId.systemDefault()): Long {
        val now = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zone)
        var next = now.withHour(hour).withMinute(0).withSecond(0).withNano(0)
        if (!next.toInstant().toEpochMilli().let { it > nowMs }) {
            next = next.plusDays(1)
        }
        return next.toInstant().toEpochMilli()
    }

    /** Initial delay for the periodic daily reminder, from [nowMs]. */
    fun dailyReminderInitialDelayMs(nowMs: Long, hour: Int = DAILY_REMINDER_HOUR, zone: ZoneId = ZoneId.systemDefault()): Long =
        (nextDailyReminderMs(nowMs, hour, zone) - nowMs).coerceAtLeast(0L)
}
