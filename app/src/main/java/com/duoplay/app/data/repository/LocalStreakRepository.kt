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
 */
@Singleton
class LocalStreakRepository @Inject constructor(
    private val prefs: PreferencesStore,
) : StreakRepository {

    override suspend fun streak(pairId: String): StreakInfo {
        val lastPlayedDate = prefs.getLastPlayedDate()
        val today = DateUtils.todayString()
        val alive = lastPlayedDate != null && StreakCalculator.isStreakAlive(lastPlayedDate, today)
        return StreakInfo(
            currentDays = if (alive) prefs.getStreakCurrentDays() else 0,
            longestDays = prefs.getStreakLongestDays(),
            lastPlayedDate = lastPlayedDate,
            freezesLeft = 0,
            nextFreezeEarnsAt = 7,
        )
    }

    override suspend fun recordPlayedToday(pairId: String, today: String): StreakInfo {
        val lastPlayedDate = prefs.getLastPlayedDate()
        val currentDays = prefs.getStreakCurrentDays()
        val (newDays, _) = StreakCalculator.updateStreak(lastPlayedDate, today, currentDays)
        val longestDays = maxOf(prefs.getStreakLongestDays(), newDays)
        prefs.setLastPlayedDate(today)
        prefs.setStreak(newDays, longestDays)
        return StreakInfo(
            currentDays = newDays,
            longestDays = longestDays,
            lastPlayedDate = today,
            freezesLeft = 0,
            nextFreezeEarnsAt = 7,
        )
    }

    override suspend fun restoreStreak(pairId: String, missedDate: String, previousDays: Int): StreakInfo {
        val longestDays = maxOf(prefs.getStreakLongestDays(), previousDays)
        prefs.setLastPlayedDate(missedDate)
        prefs.setStreak(previousDays, longestDays)
        return StreakInfo(
            currentDays = previousDays,
            longestDays = longestDays,
            lastPlayedDate = missedDate,
            freezesLeft = 0,
            nextFreezeEarnsAt = 7,
        )
    }
}
