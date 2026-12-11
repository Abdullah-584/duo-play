package com.duoplay.app.domain.engine

import java.time.LocalDate

/**
 * Streak restore rules: buy back a single missed day with hearts, at most
 * twice per month. Dates are yyyy-MM-dd strings. Pure logic, no Android
 * classes (java.time is plain JVM, as in DateUtils).
 */
object StreakRestoreEngine {
    const val MAX_RESTORES_PER_MONTH = 2

    /** yyyy-MM month key for [date], or "" when [date] is malformed. */
    fun monthKey(date: String): String {
        if (date.length < 7) return ""
        if (date[4] != '-') return ""
        val year = date.take(4)
        val month = date.substring(5, 7)
        if (!year.all { it.isDigit() } || !month.all { it.isDigit() }) return ""
        val monthValue = month.toInt()
        if (monthValue !in 1..12) return ""
        return date.take(7)
    }

    /** Hearts cost of the next restore this month: 50 for the first, 100 for the second, null after that. */
    fun costForRestore(restoresThisMonth: Int): Int? = when (restoresThisMonth) {
        0 -> 50
        1 -> 100
        else -> null
    }

    data class RestoreCheck(val eligible: Boolean, val reason: String?, val cost: Int?)

    /**
     * Checks whether a broken streak can be restored.
     *
     * Eligible only when a streak exists to restore ([lastPlayedDate] is set
     * and the streak is already broken, [currentDays] == 0), exactly one day
     * was missed (the gap between [lastPlayedDate] and [today] is exactly
     * 2 days), and fewer than [MAX_RESTORES_PER_MONTH] restores have been
     * used this month. The gap of exactly 2 days is the 48-hour proxy: the
     * missed day ended less than 48 hours ago. A gap of 3 days means two
     * days were missed; a gap of 4 or more means the missed day itself is
     * more than 48 hours in the past.
     *
     * Ineligible reasons are picked in this order: no streak to restore,
     * more than one day missed, more than 48 hours since the missed day,
     * restore limit for the month reached.
     */
    fun eligibility(
        lastPlayedDate: String?,
        today: String,
        currentDays: Int,
        restoresThisMonth: Int,
    ): RestoreCheck {
        val lastPlayed = lastPlayedDate?.let { parseOrNull(it) }
        val todayDate = parseOrNull(today)
        if (lastPlayed == null || todayDate == null || currentDays != 0) {
            return RestoreCheck(false, "No streak to restore yet.", null)
        }
        val gap = java.time.temporal.ChronoUnit.DAYS.between(lastPlayed, todayDate)
        if (gap < 2) {
            return RestoreCheck(false, "No streak to restore yet.", null)
        }
        if (gap == 3L) {
            return RestoreCheck(false, "More than one day was missed.", null)
        }
        if (gap > 3L) {
            return RestoreCheck(false, "It has been more than 48 hours since the missed day.", null)
        }
        if (restoresThisMonth >= MAX_RESTORES_PER_MONTH) {
            return RestoreCheck(false, "You have already used 2 restores this month.", null)
        }
        val cost = costForRestore(restoresThisMonth)
        if (cost == null) {
            return RestoreCheck(false, "You have already used 2 restores this month.", null)
        }
        return RestoreCheck(true, null, cost)
    }

    /**
     * The missed day that would be restored: the day after
     * [lastPlayedDate], or null when the date cannot be parsed.
     */
    fun restoredDate(lastPlayedDate: String?, today: String): String? {
        val lastPlayed = lastPlayedDate?.let { parseOrNull(it) } ?: return null
        parseOrNull(today) ?: return null
        return lastPlayed.plusDays(1).toString()
    }

    private fun parseOrNull(value: String): LocalDate? = try {
        LocalDate.parse(value)
    } catch (e: Exception) {
        null
    }
}
