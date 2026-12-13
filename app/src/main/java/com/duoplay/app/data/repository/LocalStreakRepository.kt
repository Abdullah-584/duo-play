package com.duoplay.app.data.repository

import com.duoplay.app.core.util.DateUtils
import com.duoplay.app.core.util.StreakCalculator
import com.duoplay.app.data.local.PreferencesStore
import com.duoplay.app.domain.model.StreakInfo
import com.duoplay.app.domain.repository.StreakRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Offline-first streaks. The last played date and the current/longest
 * streak counters are persisted in [PreferencesStore], so the streak
 * survives app restarts with no Supabase keys. Streak math lives in
 * [StreakCalculator]. The first freeze is earned at a 7 day streak;
 * [StreakInfo.freezesLeft] stays 0 until freeze earning is implemented.
 *
 * Dates follow the Phase 4 rule: a streak day is a UTC calendar date
 * ([DateUtils.todayString]), never the device-local date.
 *
 * [StreakInfo.lastStreakDays] is the streak length as of the last
 * played date: it follows the live streak while it is alive, and it
 * keeps the old length after the streak breaks, so a paid restore
 * brings the previous length back instead of restarting at 1.
 */
@Singleton
class LocalStreakRepository @Inject constructor(
    private val prefs: PreferencesStore,
) : StreakRepository {

    /** Local read: always succeeds (Phase 2 item 12). */
    override suspend fun streak(pairId: String): Result<StreakInfo> {
        val lastPlayedDate = prefs.getLastPlayedDate()
        val today = DateUtils.todayString()
        val alive = lastPlayedDate != null && StreakCalculator.isStreakAlive(lastPlayedDate, today)
        return Result.success(StreakInfo(
            currentDays = if (alive) prefs.getStreakCurrentDays() else 0,
            longestDays = prefs.getStreakLongestDays(),
            lastPlayedDate = lastPlayedDate,
            lastStreakDays = prefs.getLastStreakDays(),
            freezesLeft = 0,
            nextFreezeEarnsAt = 7,
        ))
    }

    override suspend fun recordPlayedToday(pairId: String, today: String): StreakInfo {
        val lastPlayedDate = prefs.getLastPlayedDate()
        val currentDays = prefs.getStreakCurrentDays()
        val recorded = StreakCalculator.recordDay(lastPlayedDate, today, currentDays)
        val longestDays = maxOf(prefs.getStreakLongestDays(), recorded.currentDays)
        prefs.setLastPlayedDate(recorded.lastPlayedDate)
        prefs.setStreak(recorded.currentDays, longestDays)
        prefs.setLastStreakDays(recorded.lastStreakDays)
        return StreakInfo(
            currentDays = recorded.currentDays,
            longestDays = longestDays,
            lastPlayedDate = recorded.lastPlayedDate,
            lastStreakDays = recorded.lastStreakDays,
            freezesLeft = 0,
            nextFreezeEarnsAt = 7,
        )
    }

    override suspend fun restoreStreak(pairId: String, missedDate: String, previousDays: Int): StreakInfo {
        val longestDays = maxOf(prefs.getStreakLongestDays(), previousDays)
        prefs.setLastPlayedDate(missedDate)
        prefs.setStreak(previousDays, longestDays)
        prefs.setLastStreakDays(previousDays)
        return StreakInfo(
            currentDays = previousDays,
            longestDays = longestDays,
            lastPlayedDate = missedDate,
            lastStreakDays = previousDays,
            freezesLeft = 0,
            nextFreezeEarnsAt = 7,
        )
    }
}
