package com.duoplay.app.data.repository

import com.duoplay.app.core.util.DateUtils
import com.duoplay.app.core.util.StreakCalculator
import com.duoplay.app.core.util.SupabaseIdGuard
import com.duoplay.app.core.util.readResult
import com.duoplay.app.data.remote.SupabaseClientProvider
import com.duoplay.app.domain.model.StreakInfo
import com.duoplay.app.domain.repository.StreakRepository
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.rpc
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Streaks synced through the database (Phase 4).
 *
 * Used only when Supabase is configured (see AppModule); offline the
 * [LocalStreakRepository] keeps the streak in preferences with the
 * same rules. The server is the authority on the streak: the
 * `record_streak_day` function computes the new length from the
 * stored row and the server (UTC) date, so both phones always agree,
 * and `restore_streak` derives the restored length from the stored
 * `last_streak_days` instead of trusting the client.
 *
 * Date rule: a streak day is a UTC calendar date. The client passes
 * no date to the server for recording — the server uses its own
 * `current_date` — and the [today] argument of [recordPlayedToday]
 * is accepted for the interface only.
 */
@Singleton
class SupabaseStreakRepository @Inject constructor() : StreakRepository {

    private fun client(): SupabaseClient? = SupabaseClientProvider.getClient()

    private fun notConfigured(): IllegalStateException =
        IllegalStateException("Supabase is not configured. Add supabase.url and supabase.anonKey to local.properties.")

    override suspend fun streak(pairId: String): Result<StreakInfo> {
        // Result read (Phase 2 item 12): placeholder / unconfigured /
        // network failure is a failure, never a zero streak. No row
        // yet is a successful empty streak.
        if (SupabaseIdGuard.isPlaceholder(pairId)) {
            return Result.failure(
                IllegalStateException("pairId is a placeholder id; pair first instead of reading a streak for it."),
            )
        }
        val supabase = client() ?: return Result.failure(notConfigured())
        return readResult { readStreak(supabase, pairId) }
    }

    private suspend fun readStreak(supabase: SupabaseClient, pairId: String): StreakInfo {
        val row = supabase.from("streaks").select {
            filter { eq("pair_id", pairId) }
        }.decodeSingleOrNull<StreakRow>() ?: return StreakInfo()
        val info = row.toStreakInfo()
        // The server never zeroes current_days: a streak is broken
        // when the UTC gap from last_played_date to today is more
        // than one day. Present it as 0 here (like the local
        // repository does) while keeping lastStreakDays, so the
        // restore eligibility check sees a broken streak.
        val alive = info.lastPlayedDate != null &&
            StreakCalculator.isStreakAlive(info.lastPlayedDate, DateUtils.todayString())
        return if (alive) info else info.copy(currentDays = 0)
    }

    override suspend fun recordPlayedToday(pairId: String, today: String): StreakInfo {
        SupabaseIdGuard.requireReal(pairId, "pairId").getOrThrow()
        val supabase = client() ?: throw notConfigured()
        // The server decides the date (its own current_date, UTC) and
        // the new length from the stored row — idempotent per day.
        val result = supabase.postgrest.rpc(
            "record_streak_day",
            RecordStreakDayParams(pairId),
        ).decodeSingle<RecordStreakDayResult>()
        return StreakInfo(
            currentDays = result.currentDays,
            longestDays = result.longestDays,
            lastPlayedDate = result.lastPlayedDate,
            lastStreakDays = result.lastStreakDays,
            freezesLeft = 0,
            nextFreezeEarnsAt = 7,
        )
    }

    override suspend fun restoreStreak(pairId: String, missedDate: String, previousDays: Int): StreakInfo {
        // The paid restore itself runs through
        // HeartsRepository.recordRestore -> restore_streak, which
        // already updated the server streak row to the restored
        // length. Here we just re-read the authoritative row, so the
        // UI shows the length the server actually restored. A failed
        // re-read throws, as this write-shaped method always has.
        return streak(pairId).getOrThrow()
    }
}

/** One row of public.streaks (all columns, so decoding never drops one). */
@Serializable
private data class StreakRow(
    @SerialName("id") val id: String = "",
    @SerialName("pair_id") val pairId: String = "",
    @SerialName("current_days") val currentDays: Int = 0,
    @SerialName("longest_days") val longestDays: Int = 0,
    @SerialName("last_played_date") val lastPlayedDate: String? = null,
    @SerialName("last_streak_days") val lastStreakDays: Int = 0,
    @SerialName("freezes_left") val freezesLeft: Int = 0,
    @SerialName("next_freeze_earns_at") val nextFreezeEarnsAt: Int = 7,
) {
    fun toStreakInfo(): StreakInfo = StreakInfo(
        currentDays = currentDays,
        longestDays = longestDays,
        lastPlayedDate = lastPlayedDate,
        lastStreakDays = lastStreakDays,
        freezesLeft = freezesLeft,
        nextFreezeEarnsAt = nextFreezeEarnsAt,
    )
}

@Serializable
private data class RecordStreakDayParams(
    @SerialName("p_pair_id") val pairId: String,
)

@Serializable
private data class RecordStreakDayResult(
    @SerialName("current_days") val currentDays: Int = 0,
    @SerialName("longest_days") val longestDays: Int = 0,
    @SerialName("last_played_date") val lastPlayedDate: String? = null,
    @SerialName("last_streak_days") val lastStreakDays: Int = 0,
)
