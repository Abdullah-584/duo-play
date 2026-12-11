package com.duoplay.app.domain.engine

import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.MATCH_STATUS_FINISHED
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.Pair

/**
 * Scoreboard summaries for one player of a pair: wins, losses, draws,
 * win rate, hearts earned, and the pair leader. Pure logic, no Android classes.
 *
 * Bot games (Phase 4): in [GameMode.BOT] only the human player (player
 * one) is credited. The bot plays the player-two seat, so a record
 * whose winner is slot TWO is a bot win — it is a loss for the human
 * and never a win for the partner, and it never earns the partner
 * hearts. The partner did not play a bot game at all, so bot records
 * do not count in the partner's totals either.
 */
object ScoreboardEngine {
    data class PlayerScore(
        val wins: Int,
        val losses: Int,
        val draws: Int,
        val totalGames: Int,
        val winRate: Float,
        val heartsEarned: Int,
    )

    /**
     * Summary of [playerId]'s results across [records]. Wins are records
     * the player won (by profile id, or by the "ONE" / "TWO" slot in local
     * demo play); losses are records won by the other player; draws are
     * records with no winner. [heartsByPlayer] maps profile id to total
     * hearts earned, when the caller has it. Only finished matches count:
     * an active or abandoned row has no result, so it would count as a
     * draw (see MATCH_STATUS_FINISHED in MatchRecord.kt).
     *
     * Bot games: only the human (player one) is credited. A bot win
     * (winner slot TWO in a [GameMode.BOT] record) is a loss for the
     * human and is not a win, loss or draw for the partner — the
     * partner did not play — so bot records do not count in the
     * partner's [PlayerScore.totalGames] at all. A human win against
     * the bot is a win for the human; a draw against the bot is a
     * draw for the human.
     */
    fun playerScore(
        records: List<MatchRecord>,
        pair: Pair?,
        playerId: String,
        heartsByPlayer: Map<String, Int> = emptyMap(),
    ): PlayerScore {
        val finished = records.filter { it.status == MATCH_STATUS_FINISHED }
        var wins = 0
        var losses = 0
        var draws = 0
        var counted = 0
        for (record in finished) {
            if (record.mode == GameMode.BOT && playerId != humanId(pair)) {
                // Not the human's game: the partner never played it.
                continue
            }
            counted++
            val winnerId = record.winnerId
            if (winnerId == null) {
                draws++
            } else if (isPlayer(record, playerId, pair)) {
                wins++
            } else if (record.mode == GameMode.BOT) {
                // The human lost to the bot (the only other winner a
                // bot record can have); never the partner's win.
                losses++
            } else if (isOtherPlayer(record, playerId, pair)) {
                losses++
            }
        }
        return PlayerScore(
            wins = wins,
            losses = losses,
            draws = draws,
            totalGames = counted,
            winRate = if (counted == 0) 0f else wins.toFloat() / counted.toFloat(),
            heartsEarned = heartsByPlayer[playerId] ?: 0,
        )
    }

    /**
     * Profile id of the player with the most wins, or null on a tie or when
     * there are no games yet. Falls back to "ONE" / "TWO" when [pair] is null.
     * Only finished matches count (see [playerScore]).
     *
     * Bot games: only the human's wins count. A bot win (winner slot
     * TWO in a [GameMode.BOT] record) counts towards nobody, so a
     * player who only ever "won" as the bot's seat is never the
     * leader.
     */
    fun leaderId(records: List<MatchRecord>, pair: Pair?): String? {
        val finished = records.filter { it.status == MATCH_STATUS_FINISHED }
        if (finished.isEmpty()) return null
        val playerOneId = pair?.playerOneId?.takeIf { it.isNotEmpty() } ?: "ONE"
        val playerTwoId = pair?.playerTwoId?.takeIf { it.isNotEmpty() } ?: "TWO"
        val winsOne = finished.count { isWinFor(it, playerOneId, pair) }
        val winsTwo = finished.count { isWinFor(it, playerTwoId, pair) }
        return when {
            winsOne > winsTwo -> playerOneId
            winsTwo > winsOne -> playerTwoId
            else -> null
        }
    }

    /** Records played within the last [days] days, ending at [nowEpochMs]. */
    fun inPeriod(records: List<MatchRecord>, nowEpochMs: Long, days: Int): List<MatchRecord> {
        val cutoff = nowEpochMs - days.toLong() * 24L * 60L * 60L * 1000L
        return records.filter { it.playedAtEpochMs >= cutoff }
    }

    /**
     * Hearts earned by [playerId] for one finished match. Bot games:
     * only the human earns hearts — the partner earns 0 for a bot
     * record even when the record names slot TWO as the winner,
     * because the winner was the bot, not the partner. (The live
     * award path already only awards the human in BOT mode; this
     * keeps the summary honest for any caller.)
     */
    fun heartsForRecord(record: MatchRecord, playerId: String, pair: Pair?): Int {
        if (record.mode == GameMode.BOT && playerId != humanId(pair)) return 0
        return HeartsEngine.heartsForMatch(record, playerId, pair)
    }

    /**
     * The human player of a bot game: player one of the pair, or the
     * "ONE" slot in local demo play where no profile ids exist.
     */
    private fun humanId(pair: Pair?): String =
        pair?.playerOneId?.takeIf { it.isNotEmpty() } ?: "ONE"

    /**
     * True when [record] counts as a win for [playerId]. In BOT mode
     * a slot-TWO win is the bot's win and counts for nobody — not
     * even the partner whose seat the bot played.
     */
    private fun isWinFor(record: MatchRecord, playerId: String, pair: Pair?): Boolean {
        if (!isPlayer(record, playerId, pair)) return false
        if (record.mode == GameMode.BOT && playerId != humanId(pair)) return false
        return true
    }

    private fun isPlayer(record: MatchRecord, playerId: String, pair: Pair?): Boolean {
        val winnerId = record.winnerId ?: return false
        if (winnerId == playerId) return true
        if (pair != null) {
            if (winnerId == "ONE" && playerId == pair.playerOneId) return true
            if (winnerId == "TWO" && pair.playerTwoId.isNotEmpty() && playerId == pair.playerTwoId) return true
        }
        return false
    }

    private fun isOtherPlayer(record: MatchRecord, playerId: String, pair: Pair?): Boolean {
        val winnerId = record.winnerId ?: return false
        val otherId = otherPlayerId(playerId, pair) ?: return winnerId != playerId
        return isPlayer(record, otherId, pair)
    }

    private fun otherPlayerId(playerId: String, pair: Pair?): String? {
        if (pair == null) return null
        return when (playerId) {
            pair.playerOneId -> pair.playerTwoId.takeIf { it.isNotEmpty() }
            pair.playerTwoId -> pair.playerOneId.takeIf { it.isNotEmpty() }
            "ONE" -> "TWO"
            "TWO" -> "ONE"
            else -> null
        }
    }
}
