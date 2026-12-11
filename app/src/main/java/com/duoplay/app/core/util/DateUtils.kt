package com.duoplay.app.core.util

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Date helpers for streaks and daily content. Dates are yyyy-MM-dd strings
 * (the ISO format produced by [LocalDate.toString]). JVM only: no Android
 * classes are used here, so this file is unit-testable on a plain JVM.
 */
object DateUtils {
    /** Today in the device's default timezone, formatted yyyy-MM-dd. */
    fun todayString(): String = LocalDate.now().toString()

    /** Yesterday in the device's default timezone, formatted yyyy-MM-dd. */
    fun yesterdayString(): String = LocalDate.now().minusDays(1).toString()

    /**
     * Whole days from [a] to [b] (positive when [b] is after [a]).
     * Both arguments must be yyyy-MM-dd strings; throws
     * [java.time.format.DateTimeParseException] otherwise.
     */
    fun daysBetween(a: String, b: String): Long =
        ChronoUnit.DAYS.between(LocalDate.parse(a), LocalDate.parse(b))
}
