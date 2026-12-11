package com.duoplay.app.core.util

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Pure streak math. Dates are yyyy-MM-dd strings.
 *
 * Rules:
 * - No previous play date: the streak starts at 1.
 * - Same day as the last played date: the streak stays the same.
 * - The day after the last played date: the streak continues (+1).
 * - A gap of more than one day: the streak resets to 1.
 * - An unparseable date is treated as "no previous play date".
 */
object StreakCalculator {
    /**
     * Returns the new streak length plus whether the streak continued
     * (true only when [today] is exactly the day after [lastPlayedDate]).
     */
    fun updateStreak(lastPlayedDate: String?, today: String, currentDays: Int): Pair<Int, Boolean> {
        val last = parseOrNull(lastPlayedDate)
        val todayDate = parseOrNull(today) ?: return Pair(1, false)
        if (last == null) return Pair(1, false)
        return when (val gap = ChronoUnit.DAYS.between(last, todayDate)) {
            0L -> Pair(if (currentDays <= 0) 1 else currentDays, false)
            1L -> Pair(currentDays + 1, true)
            else -> if (gap > 1L) Pair(1, false) else Pair(if (currentDays <= 0) 1 else currentDays, false)
        }
    }

    /**
     * True when the streak is still alive on [today]: the last played date
     * is today or yesterday. False when there is no last played date, the
     * gap is more than one day, or either date is unparseable.
     */
    fun isStreakAlive(lastPlayedDate: String?, today: String): Boolean {
        val last = parseOrNull(lastPlayedDate) ?: return false
        val todayDate = parseOrNull(today) ?: return false
        val gap = ChronoUnit.DAYS.between(last, todayDate)
        return gap in 0L..1L
    }

    private fun parseOrNull(value: String?): LocalDate? =
        try {
            value?.let { LocalDate.parse(it) }
        } catch (e: Exception) {
            null
        }
}
