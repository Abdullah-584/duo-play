package com.duoplay.app.domain.engine

import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.Pair

/**
 * Scoreboard summaries for one player of a pair: wins, losses, draws,
 * win rate, hearts earned, and the pair leader. Pure logic, no Android classes.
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
     * hearts earned, when the caller has it.
     */
    fun playerScore(
        records: List<MatchRecord>,
        pair: Pair?,
        playerId: String,
        heartsByPlayer: Map<String, Int> = emptyMap(),
    ): PlayerScore {
        var wins = 0
        var losses = 0
        var draws = 0
        for (record in records) {
            val winnerId = record.winnerId
            if (winnerId == null) {
                draws++
            } else if (isPlayer(record, playerId, pair)) {
                wins++
            } else if (isOtherPlayer(record, playerId, pair)) {
                losses++
            }
        }
        val totalGames = records.size
        return PlayerScore(
            wins = wins,
            losses = losses,
            draws = draws,
            totalGames = totalGames,
            winRate = if (totalGames == 0) 0f else wins.toFloat() / totalGames.toFloat(),
            heartsEarned = heartsByPlayer[playerId] ?: 0,
        )
    }

    /**
     * Profile id of the player with the most wins, or null on a tie or when
     * there are no games yet. Falls back to "ONE" / "TWO" when [pair] is null.
     */
    fun leaderId(records: List<MatchRecord>, pair: Pair?): String? {
        if (records.isEmpty()) return null
        val playerOneId = pair?.playerOneId?.takeIf { it.isNotEmpty() } ?: "ONE"
        val playerTwoId = pair?.playerTwoId?.takeIf { it.isNotEmpty() } ?: "TWO"
        val winsOne = records.count { isPlayer(it, playerOneId, pair) }
        val winsTwo = records.count { isPlayer(it, playerTwoId, pair) }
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

    /** Hearts earned by [playerId] for one finished match. */
    fun heartsForRecord(record: MatchRecord, playerId: String, pair: Pair?): Int =
        HeartsEngine.heartsForMatch(record, playerId, pair)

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
