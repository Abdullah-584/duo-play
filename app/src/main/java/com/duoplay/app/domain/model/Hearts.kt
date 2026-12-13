package com.duoplay.app.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Reason codes recorded on a [HeartTransaction]. Amount is positive for earn, negative for spend. */
const val REASON_MATCH_WIN = "match_win"
const val REASON_MATCH_DRAW = "match_draw"
const val REASON_MATCH_LOSS = "match_loss"
const val REASON_BOT_WIN = "bot_win"
const val REASON_DAILY_CHALLENGE = "daily_challenge"
const val REASON_DAILY_TASK = "daily_task"
/**
 * Ledger reason for the all-tasks bonus (Fix 3, v1.19): the server
 * writes "daily_all_tasks_bonus:<date>" (see
 * supabase/migration_phase6.sql, section 6). It keeps the
 * "daily_" prefix on purpose: the per-profile unique index
 * idx_hearts_tx_one_daily_or_milestone covers reasons like
 * 'daily_%', so the bonus is idempotent per profile by the same
 * backstop as the daily challenge/task claims.
 */
const val REASON_DAILY_ALL_TASKS_BONUS = "daily_all_tasks_bonus"
/**
 * All-tasks bonus payout (Fix 3, v1.19): +30 Hearts and +50 XP, once
 * per day per pair. The server function claim_all_tasks_bonus is the
 * authority — it computes these amounts itself and never trusts a
 * client-sent value; these constants only let the client display the
 * reward and mirror it in offline mode.
 */
const val ALL_TASKS_BONUS_HEARTS = 30
const val ALL_TASKS_BONUS_XP = 50
const val REASON_STREAK_7 = "streak_7"
const val REASON_STREAK_30 = "streak_30"
const val REASON_THEME_PURCHASE = "theme_purchase"
const val REASON_TREAT = "treat"
const val REASON_DARE_SEND = "dare_send"
const val REASON_DARE_REWARD = "dare_reward"
const val REASON_STREAK_RESTORE = "streak_restore"

/**
 * One hearts movement for a profile. [amount] is positive when hearts are
 * earned and negative when they are spent. [matchId] is set only for
 * match-result earnings.
 */
@Serializable
data class HeartTransaction(
    @SerialName("id")
    val id: String,
    @SerialName("profile_id")
    val profileId: String,
    @SerialName("pair_id")
    val pairId: String,
    @SerialName("amount")
    val amount: Int,
    @SerialName("reason")
    val reason: String,
    @SerialName("match_id")
    val matchId: String? = null,
    @SerialName("created_at_epoch_ms")
    val createdAtEpochMs: Long = 0L,
)

/** Lifecycle of a treat request between partners. */
@Serializable
enum class TreatStatus {
    REQUESTED,
    ACCEPTED,
    DONE,
    DECLINED,
}

/** Lifecycle of a dare sent between partners. */
@Serializable
enum class DareStatus {
    SENT,
    ACCEPTED,
    COMPLETED,
    DECLINED,
}

/**
 * A request for a real-world treat (coffee, a meal, a date) paid for with
 * hearts. The hearts are spent when the request is made; accepting and
 * completing it is a social promise, not a second payment.
 */
@Serializable
data class TreatRequest(
    @SerialName("id")
    val id: String,
    @SerialName("pair_id")
    val pairId: String,
    @SerialName("from_profile_id")
    val fromProfileId: String,
    @SerialName("to_profile_id")
    val toProfileId: String,
    @SerialName("treat_id")
    val treatId: String,
    @SerialName("treat_name")
    val treatName: String,
    @SerialName("cost")
    val cost: Int,
    @SerialName("custom_name")
    val customName: String? = null,
    @SerialName("status")
    val status: TreatStatus = TreatStatus.REQUESTED,
    @SerialName("created_at_epoch_ms")
    val createdAtEpochMs: Long = 0L,
    @SerialName("updated_at_epoch_ms")
    val updatedAtEpochMs: Long = 0L,
)

/**
 * A dare sent to a partner. Sending costs hearts; completing an accepted
 * dare earns hearts back as a reward.
 */
@Serializable
data class DareRequest(
    @SerialName("id")
    val id: String,
    @SerialName("pair_id")
    val pairId: String,
    @SerialName("from_profile_id")
    val fromProfileId: String,
    @SerialName("to_profile_id")
    val toProfileId: String,
    @SerialName("dare_text")
    val dareText: String,
    @SerialName("source_card_id")
    val sourceCardId: Int? = null,
    @SerialName("status")
    val status: DareStatus = DareStatus.SENT,
    @SerialName("created_at_epoch_ms")
    val createdAtEpochMs: Long = 0L,
    @SerialName("updated_at_epoch_ms")
    val updatedAtEpochMs: Long = 0L,
)

/**
 * Record of a streak restore: one missed day bought back with hearts.
 * [monthKey] is yyyy-MM and caps restores at two per month.
 */
@Serializable
data class StreakRestoreRecord(
    @SerialName("id")
    val id: String,
    @SerialName("pair_id")
    val pairId: String,
    @SerialName("profile_id")
    val profileId: String,
    @SerialName("restored_date")
    val restoredDate: String,
    @SerialName("previous_streak_days")
    val previousStreakDays: Int,
    @SerialName("cost")
    val cost: Int,
    @SerialName("month_key")
    val monthKey: String,
    @SerialName("created_at_epoch_ms")
    val createdAtEpochMs: Long = 0L,
)

/** One theme a profile owns. The default theme is owned by everyone. */
@Serializable
data class ThemeOwnership(
    @SerialName("profile_id")
    val profileId: String,
    @SerialName("theme_id")
    val themeId: String,
    @SerialName("purchased_at_epoch_ms")
    val purchasedAtEpochMs: Long = 0L,
)

/**
 * Result of a successful all-tasks bonus claim (Fix 3, v1.19): the
 * caller's NEW totals as returned by the server function
 * claim_all_tasks_bonus, which pays +30 Hearts and +50 XP in one
 * transaction. The payout itself is fixed server-side; these are the
 * balances after it lands.
 */
@Serializable
data class AllTasksBonusResult(
    @SerialName("hearts_balance")
    val heartsBalance: Int,
    @SerialName("xp")
    val xp: Int,
)
