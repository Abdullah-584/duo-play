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


    /**
     * True when [date] may still be claimed on [todayUtc]: today, or
     * yesterday as a midnight grace (a challenge finished just before
     * UTC midnight and claimed just after). Anything older is a
     * back-dated claim: the server functions historically accepted
     * any non-future date, so each arbitrary past date was a fresh
     * once-per-day ledger key and daily rewards could be farmed
     * without limit (Phase 3, programme v2). The client refuses
     * those dates before the rpc; migration_phase8 must enforce the
     * same window server-side (p_date >= current_date - 1).
     */
    fun isClaimableDailyDate(date: String, todayUtc: String): Boolean {
        val parsed = parseIsoDate(date) ?: return false
        val today = parseIsoDate(todayUtc) ?: return false
        return parsed == today || parsed == today.minusDays(1)
    }

    private fun parseIsoDate(date: String): java.time.LocalDate? =
        try {
            if (!date.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}"))) null
            else java.time.LocalDate.parse(date)
        } catch (e: java.time.format.DateTimeParseException) {
            null
        }

    /**
     * True when [kind] names a real daily item for [date]: the
     * challenge, or one of the three tasks DailyChallengeEngine
     * generates for that date ("task:daily-<date>-task-1..3"). The
     * looser [isValidDailyKind] accepted any task id, so invented
     * ids were each a fresh claim (and three invented ids unlocked
     * the all-tasks bonus). Claim paths use this stricter check;
     * migration_phase8 must enforce it server-side too.
     */
    fun isValidDailyKindForDate(kind: String, date: String): Boolean =
        kind == "challenge" ||
            kind.matches(Regex("task:daily-" + Regex.escape(date) + "-task-[123]"))

    /**
     * The daily XP amount both sides CAN derive (Phase 3 assessment,
     * programme v2): FNV-1a 32-bit over a fixed ASCII string, mapped
     * into the documented ranges. Unlike DailyChallengeEngine's
     * current Kotlin-Random xpReward — whose seeded XorWow sequence
     * (plus the task shuffle draws before the XP draws) Postgres
     * cannot reproduce safely — this formula is a few lines of
     * integer arithmetic in PL/pgSQL, so claim_daily can compute the
     * amount itself and ignore/reject a client-sent value.
     *
     * NOT yet the live amount: DailyChallengeEngine still displays
     * its Random xpReward, and the claim must bank what was
     * displayed. Cutover needs the engine to use this function for
     * xpReward and migration_phase8 to derive the same value in SQL
     * in the same release; until then claims keep sending the
     * engine amount and the server range/step-validates it.
     * Returns null for a kind that is not a real item for [date].
     */
    fun derivedDailyXpAmount(kind: String, date: String): Int? {
        if (!isValidDailyKindForDate(kind, date)) return null
        return if (kind == "challenge") {
            50 + (fnv1a32("duoplay:daily-xp:challenge:$date") % 11L).toInt() * 10
        } else {
            val index = kind.last().digitToInt()
            50 + (fnv1a32("duoplay:daily-xp:task:$index:$date") % 6L).toInt() * 10
        }
    }

    /** FNV-1a 32-bit of [text] (ASCII), returned unsigned in a Long. */
    private fun fnv1a32(text: String): Long {
        var hash = 2166136261L
        for (ch in text) {
            hash = hash xor ch.code.toLong()
            hash = (hash * 16777619L) and 0xFFFFFFFFL
        }
        return hash
    }

    /** True when [xp] is an amount award_match_xp can pay (10/20/40). */
    fun isValidMatchXp(xp: Int): Boolean =
        xp == XP_MATCH_LOSS || xp == XP_MATCH_DRAW || xp == XP_MATCH_WIN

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
