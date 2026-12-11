package com.duoplay.app.core.util

import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/**
 * Date helpers for streaks and daily content. Dates are yyyy-MM-dd strings
 * (the ISO format produced by [LocalDate.toString]). JVM only: no Android
 * classes are used here, so this file is unit-testable on a plain JVM.
 *
 * ONE DATE RULE (Phase 4): a streak day / daily-challenge day is a UTC
 * calendar date. The server is the authority — Supabase `current_date`
 * is UTC — and both phones must agree, so the client never uses the
 * device-local date for streaks or daily content. A player in Karachi
 * (UTC+5) and a player in London therefore share the same "today",
 * and a streak can never break or continue differently on the two
 * phones because of timezones. All streak/daily call sites must use
 * [todayString] / [yesterdayString] here, never `LocalDate.now()`
 * directly. (User-facing note reminder dates are calendar dates the
 * user picks, not streak days, and may stay device-local.)
 */
object DateUtils {
    /** Today in UTC, formatted yyyy-MM-dd. */
    fun todayString(): String = LocalDate.now(ZoneOffset.UTC).toString()

    /** Yesterday in UTC, formatted yyyy-MM-dd. */
    fun yesterdayString(): String = LocalDate.now(ZoneOffset.UTC).minusDays(1).toString()

    /**
     * Whole days from [a] to [b] (positive when [b] is after [a]).
     * Both arguments must be yyyy-MM-dd strings; throws
     * [java.time.format.DateTimeParseException] otherwise.
     */
    fun daysBetween(a: String, b: String): Long =
        ChronoUnit.DAYS.between(LocalDate.parse(a), LocalDate.parse(b))
}
