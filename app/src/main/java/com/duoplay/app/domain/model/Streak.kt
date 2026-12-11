package com.duoplay.app.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The play streak for a pair.
 *
 * @param currentDays consecutive days played, up to and including the last
 *   played date. 0 when no streak is alive.
 * @param longestDays best streak ever recorded for this pair.
 * @param lastPlayedDate last day played, yyyy-MM-dd, or null when the pair
 *   has never played.
 * @param lastStreakDays streak length as of the last played date.
 *   While the streak is alive this equals [currentDays]; when the
 *   streak breaks it keeps the old length, so a paid restore can
 *   bring the previous length back (Phase 4) instead of restarting
 *   at 1. 0 when the pair has never played.
 * @param freezesLeft streak freezes banked (a freeze saves a streak for one
 *   missed day). 0 until the freeze feature is earned.
 * @param nextFreezeEarnsAt streak length (in days) at which the next freeze
 *   is earned. The first freeze is earned at a 7 day streak.
 */
@Serializable
data class StreakInfo(
    @SerialName("current_days")
    val currentDays: Int = 0,
    @SerialName("longest_days")
    val longestDays: Int = 0,
    @SerialName("last_played_date")
    val lastPlayedDate: String? = null,
    @SerialName("last_streak_days")
    val lastStreakDays: Int = 0,
    @SerialName("freezes_left")
    val freezesLeft: Int = 0,
    @SerialName("next_freeze_earns_at")
    val nextFreezeEarnsAt: Int = 7,
)
