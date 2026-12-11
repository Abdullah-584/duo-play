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
     * Result of recording one play day: the new streak length, the
     * length preserved as [lastStreakDays], and the new last played
     * date. [lastStreakDays] is the streak length as of the last
     * played date: it follows the current streak while it is alive,
     * and it is PRESERVED when the streak breaks (gap > 1 day), so a
     * paid restore can bring the previous length back instead of 1.
     * Pure logic, covered by the standalone tests.
     */
    data class RecordedDay(
        val currentDays: Int,
        val lastStreakDays: Int,
        val lastPlayedDate: String,
    )

    /**
     * Applies one play day ([today], a UTC yyyy-MM-dd date) to a streak
     * described by [lastPlayedDate] and [currentDays], mirroring the
     * server-side `record_streak_day` function so offline and online
     * play agree. Same day: unchanged. Next day: +1. Gap of more than
     * one day: the streak restarts at 1, but the old length is kept in
     * [RecordedDay.lastStreakDays]. A missing/unparseable last played
     * date starts a new streak at 1.
     */
    fun recordDay(lastPlayedDate: String?, today: String, currentDays: Int): RecordedDay {
        val todayDate = parseOrNull(today) ?: return RecordedDay(1, 1, today)
        val last = parseOrNull(lastPlayedDate)
        if (last == null) return RecordedDay(1, 1, today)
        return when (val gap = ChronoUnit.DAYS.between(last, todayDate)) {
            0L -> {
                val current = if (currentDays <= 0) 1 else currentDays
                RecordedDay(current, current, last.toString())
            }
            1L -> {
                val current = currentDays + 1
                RecordedDay(current, current, today)
            }
            else -> if (gap > 1L) {
                // Streak broke: restart at 1, but remember the old
                // length so a restore can bring it back. When there
                // was no live streak (currentDays 0) there is nothing
                // to remember.
                RecordedDay(1, currentDays.coerceAtLeast(0), today)
            } else {
                val current = if (currentDays <= 0) 1 else currentDays
                RecordedDay(current, current, last.toString())
            }
        }
    }

    /**
     * Returns the new streak length plus whether the streak continued
     * (true only when [today] is exactly the day after [lastPlayedDate]).
     */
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
