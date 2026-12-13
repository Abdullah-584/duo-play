package com.duoplay.app.domain.engine

import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.Pair
import com.duoplay.app.domain.model.REASON_DAILY_CHALLENGE
import com.duoplay.app.domain.model.REASON_DAILY_TASK
import com.duoplay.app.domain.model.REASON_STREAK_30
import com.duoplay.app.domain.model.REASON_STREAK_7

/**
 * The client-side mirror of the server-side economy rules in
 * supabase/migration_phase3.sql. The server is the authority — it
 * computes every amount from the stored rows and never trusts an
 * amount the client sends — but the client needs the same constants
 * to build the request (which milestone, which daily kind) and to
 * validate it before sending it.
 *
 * Amounts are deliberately NOT duplicated here: they come from the
 * existing engines ([HeartsEngine], [DareEngine], [ThemeShop]) and
 * [StreakRestoreEngine], so there is one source of truth in Kotlin.
 * The tests in EconomyServerRulesTest assert these values against
 * the amounts documented in migration_phase3.sql, so a drift in
 * either place fails a test.
 *
 * Per-match XP, daily XP and milestone XP (v1.19, Fix 2) ARE
 * constants here: the XP amounts live in no engine yet, and the
 * server functions in supabase/migration_phase6.sql pin the same
 * numbers (match win 40 / draw 20 / loss 10 / bot win 20; daily
 * challenge 50-150 and task 50-100 in steps of 10; milestone 7-day
 * 50, 30-day 100).
 */
object EconomyServerRules {

    /** Match award for one player: win 10 vs partner, 5 vs the bot, draw 3, loss 1. */
    fun matchAwardAmount(record: MatchRecord, playerId: String, pair: Pair?): Int =
        HeartsEngine.heartsForMatch(record, playerId, pair)

    /** Ledger reason for one player's match award: match_win / bot_win / match_draw / match_loss. */
    fun matchAwardReason(record: MatchRecord, playerId: String, pair: Pair?): String =
        HeartsEngine.reasonForMatch(record, playerId, pair)

    // -- Per-match XP (v1.19, Fix 2) -----------------------------------------
    // Banked server-side by award_match_xp (supabase/migration_phase6.sql),
    // which reads the same stored match row and pays both members:
    // win 40, draw 20, loss 10, bot win 20. The server is the authority;
    // the client only computes the caller's expected amount so it can
    // show the banked value the function returns.

    /** XP for one match: win 40 vs partner, 20 vs the bot, draw 20, loss 10. */
    const val XP_MATCH_WIN = 40
    const val XP_MATCH_DRAW = 20
    const val XP_MATCH_LOSS = 10
    const val XP_MATCH_BOT_WIN = 20

    /** XP one player earns for a finished match. */
    fun matchXpAmount(record: MatchRecord, playerId: String, pair: Pair?): Int =
        when {
            record.winnerId == null -> XP_MATCH_DRAW
            record.winnerId == playerId ->
                if (record.mode == com.duoplay.app.domain.model.GameMode.BOT) XP_MATCH_BOT_WIN
                else XP_MATCH_WIN
            else -> XP_MATCH_LOSS
        }

    /** Ledger reason for one player's match XP: xp_match_win / xp_bot_win / xp_match_draw / xp_match_loss. */
    fun matchXpReason(record: MatchRecord, playerId: String, pair: Pair?): String =
        when {
            record.winnerId == null -> "xp_match_draw"
            record.winnerId == playerId ->
                if (record.mode == com.duoplay.app.domain.model.GameMode.BOT) "xp_bot_win"
                else "xp_match_win"
            else -> "xp_match_loss"
        }

    // -- Daily XP (v1.19, Fix 2) ---------------------------------------------
    // DailyChallengeEngine generates xpReward client-side with
    // Kotlin Random seeded from the date hash: challenge 50-150 step 10,
    // task 50-100 step 10. Postgres cannot reproduce Kotlin's Random,
    // so the server cannot compute the value itself — instead the
    // 4-argument claim_daily overload (migration_phase6) validates the
    // client-sent amount against these ranges and steps, and banks it
    // atomically with the hearts. The exposure is bounded: at most 150
    // XP, once per day per kind, and the claim itself stays gated by
    // the once-per-day hearts ledger.

    /** XP a daily challenge may pay: 50-150 in steps of 10. */
    fun isValidChallengeXp(xp: Int): Boolean = xp in 50..150 && xp % 10 == 0

    /** XP a daily task may pay: 50-100 in steps of 10. */
    fun isValidTaskXp(xp: Int): Boolean = xp in 50..100 && xp % 10 == 0

    /** XP a daily claim of [kind] may pay, or false when the kind/xp pair is invalid. */
    fun isValidDailyXp(kind: String, xp: Int): Boolean =
        when {
            kind == "challenge" -> isValidChallengeXp(xp)
            kind.startsWith("task:") && kind.removePrefix("task:").matches(Regex("[A-Za-z0-9_-]+")) ->
                isValidTaskXp(xp)
            else -> false
        }

    /** Ledger reason for a daily XP award: "xp_daily_challenge:<date>" or "xp_daily_task:<id>:<date>". */
    fun dailyXpReason(kind: String, date: String): String? =
        when {
            kind == "challenge" -> "xp_daily_challenge:$date"
            kind.startsWith("task:") && kind.removePrefix("task:").matches(Regex("[A-Za-z0-9_-]+")) ->
                "xp_daily_task:${kind.removePrefix("task:")}:$date"
            else -> null
        }

    // -- Milestone XP (v1.19, Fix 2) -----------------------------------------
    // Banked by award_milestone alongside the hearts (migration_phase6
    // redefinition): 7-day 50 XP, 30-day 100 XP.

    /** XP a streak milestone pays: 7 days 50, 30 days 100, anything else null. */
    fun milestoneXpAmount(days: Int): Int? =
        when (days) {
            7 -> 50
            30 -> 100
            else -> null
        }

    /** Ledger reason for a milestone XP award: "xp_streak_7:<date>" or "xp_streak_30:<date>". */
    fun milestoneXpReason(days: Int, date: String): String? =
        when (days) {
            7 -> "xp_streak_7:$date"
            30 -> "xp_streak_30:$date"
            else -> null
        }


    /** Daily kinds the server accepts: "challenge" or "task:<id>". */
    fun isValidDailyKind(kind: String): Boolean =
        kind == "challenge" || (kind.startsWith("task:") && kind.removePrefix("task:").matches(Regex("[A-Za-z0-9_-]+")))

    /** Hearts a daily claim pays: challenge 15, task 5, anything else null (rejected server-side). */
    fun dailyAmount(kind: String): Int? =
        when {
            kind == "challenge" -> HeartsEngine.DAILY_CHALLENGE
            kind.startsWith("task:") && kind.removePrefix("task:").matches(Regex("[A-Za-z0-9_-]+")) ->
                HeartsEngine.DAILY_TASK
            else -> null
        }

    /** Ledger reason for a daily claim: "daily_challenge:<date>" or "daily_task:<id>:<date>". */
    fun dailyReason(kind: String, date: String): String? =
        when {
            kind == "challenge" -> "$REASON_DAILY_CHALLENGE:$date"
            kind.startsWith("task:") && kind.removePrefix("task:").matches(Regex("[A-Za-z0-9_-]+")) ->
                "$REASON_DAILY_TASK:${kind.removePrefix("task:")}:$date"
            else -> null
        }

    /** Milestone days the server accepts: 7 or 30. */
    fun isValidMilestoneDays(days: Int): Boolean = days == 7 || days == 30

    /** Hearts a streak milestone pays: 7 days 25, 30 days 100, anything else null. */
    fun milestoneAmount(days: Int): Int? =
        when (days) {
            7 -> HeartsEngine.STREAK_7_BONUS
            30 -> HeartsEngine.STREAK_30_BONUS
            else -> null
        }

    /** Ledger reason for a milestone: "streak_7:<date>" or "streak_30:<date>". */
    fun milestoneReason(days: Int, date: String): String? =
        when (days) {
            7 -> "$REASON_STREAK_7:$date"
            30 -> "$REASON_STREAK_30:$date"
            else -> null
        }
}
