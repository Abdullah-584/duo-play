package com.duoplay.app.domain.engine

import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.Pair
import com.duoplay.app.domain.model.REASON_BOT_WIN
import com.duoplay.app.domain.model.REASON_MATCH_DRAW
import com.duoplay.app.domain.model.REASON_MATCH_LOSS
import com.duoplay.app.domain.model.REASON_MATCH_WIN

/**
 * Hearts economy rules: what a match is worth, what can be spent, and
 * streak milestone bonuses. Pure logic, no Android classes.
 */
object HeartsEngine {
    const val WIN_VS_PARTNER = 10
    const val DRAW = 3
    const val LOSS = 1
    const val WIN_VS_BOT = 5
    const val DAILY_CHALLENGE = 15
    const val DAILY_TASK = 5
    const val STREAK_7_BONUS = 25
    const val STREAK_30_BONUS = 100

    /** True when [cost] is non-negative and [balance] covers it. */
    fun canSpend(balance: Int, cost: Int): Boolean = cost >= 0 && balance >= cost

    /**
     * Per-profile balances, stored as one string ("profileId=balance,...").
     * Pure so it is unit-testable; [PreferencesStore] uses it for the local
     * offline balance map. Malformed entries are skipped, never crash.
     */
    fun parseBalances(raw: String): Map<String, Int> {
        if (raw.isBlank()) return emptyMap()
        val result = mutableMapOf<String, Int>()
        for (entry in raw.split(",")) {
            val parts = entry.split("=", limit = 2)
            if (parts.size != 2) continue
            val id = parts[0].trim()
            val value = parts[1].trim().toIntOrNull() ?: continue
            if (id.isNotEmpty()) result[id] = value.coerceAtLeast(0)
        }
        return result
    }

    fun serializeBalances(balances: Map<String, Int>): String =
        balances.entries.sortedBy { it.key }
            .joinToString(",") { (id, value) -> "$id=${value.coerceAtLeast(0)}" }

    /**
     * Spends [cost] hearts from [balance]. Fails with
     * [IllegalArgumentException] ("Not enough hearts.") when the balance
     * cannot cover the cost. A successful spend never goes negative.
     */
    fun applySpend(balance: Int, cost: Int): Result<Int> =
        if (!canSpend(balance, cost)) {
            Result.failure(IllegalArgumentException("Not enough hearts."))
        } else {
            Result.success(balance - cost)
        }

    /** Adds earned hearts to [balance]; the result never goes below zero. */
    fun applyEarn(balance: Int, amount: Int): Int = (balance + amount).coerceAtLeast(0)

    /** Milestone bonus for reaching a streak length: 25 at 7 days, 100 at 30 days. */
    fun milestoneBonus(newStreakDays: Int): Int = when (newStreakDays) {
        7 -> STREAK_7_BONUS
        30 -> STREAK_30_BONUS
        else -> 0
    }

    /**
     * Hearts earned by [playerId] for one finished match. The winner earns
     * [WIN_VS_BOT] against the bot and [WIN_VS_PARTNER] against their
     * partner; a draw earns [DRAW] for both; a loss still earns [LOSS].
     * A player who is neither the winner nor a member of the pair earns
     * [LOSS] when the record has a winner and [DRAW] for a draw.
     * In [GameMode.BOT] only the human (player one) earns anything: the
     * bot plays the player-two seat, so the partner earns 0 from a bot
     * game however it ends (Phase 4 item 3). The live award call sites
     * already restrict BOT awards to the human; this is the second layer,
     * so a direct caller cannot credit the partner for a bot win.
     */
    fun heartsForMatch(record: MatchRecord, playerId: String, pair: Pair?): Int {
        if (record.mode == GameMode.BOT && playerId != humanId(pair)) return 0
        if (record.winnerId == null) return DRAW
        if (!isWinner(record, playerId, pair)) return LOSS
        return if (record.mode == GameMode.BOT) WIN_VS_BOT else WIN_VS_PARTNER
    }

    /** Reason code for [playerId]'s hearts from one finished match. */
    fun reasonForMatch(record: MatchRecord, playerId: String, pair: Pair?): String {
        if (record.winnerId == null) return REASON_MATCH_DRAW
        if (!isWinner(record, playerId, pair)) return REASON_MATCH_LOSS
        return if (record.mode == GameMode.BOT) REASON_BOT_WIN else REASON_MATCH_WIN
    }

    /**
     * True when [playerId] is the winner of [record]. [MatchRecord.winnerId]
     * holds a profile id, or "ONE" / "TWO" in local demo play, so a player
     * matches either directly or through their slot in [pair]. In
     * [GameMode.BOT] the bot plays the player-two seat, so a winner that
     * resolves to slot two is the bot, not the partner, and is a win for
     * nobody (Phase 4 item 3).
     */
    private fun isWinner(record: MatchRecord, playerId: String, pair: Pair?): Boolean {
        val winnerId = record.winnerId ?: return false
        if (record.mode == GameMode.BOT) {
            val slotTwo = pair?.playerTwoId?.takeIf { it.isNotEmpty() } ?: "TWO"
            if (winnerId == "TWO" || winnerId == slotTwo) return false
        }
        if (winnerId == playerId) return true
        if (pair != null) {
            if (winnerId == "ONE" && playerId == pair.playerOneId) return true
            if (winnerId == "TWO" && pair.playerTwoId.isNotEmpty() && playerId == pair.playerTwoId) return true
        }
        return false
    }

    /** The human player of a pair: player one, or slot "ONE" in demo play. */
    private fun humanId(pair: Pair?): String =
        pair?.playerOneId?.takeIf { it.isNotEmpty() } ?: "ONE"
}
