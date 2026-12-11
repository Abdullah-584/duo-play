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
 */
object EconomyServerRules {

    /** Match award for one player: win 10 vs partner, 5 vs the bot, draw 3, loss 1. */
    fun matchAwardAmount(record: MatchRecord, playerId: String, pair: Pair?): Int =
        HeartsEngine.heartsForMatch(record, playerId, pair)

    /** Ledger reason for one player's match award: match_win / bot_win / match_draw / match_loss. */
    fun matchAwardReason(record: MatchRecord, playerId: String, pair: Pair?): String =
        HeartsEngine.reasonForMatch(record, playerId, pair)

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
