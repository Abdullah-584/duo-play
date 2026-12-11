package com.duoplay.app.hearts

import com.duoplay.app.domain.engine.ScoreboardEngine
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.Pair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Bot wins must never be credited to the partner (Phase 4, item 3).
 * In BOT mode the bot plays the player-two seat, so a record whose
 * winner is slot TWO is a bot win: a loss for the human, and nothing
 * for the partner — no win, no loss, no draw, no hearts, and no
 * contribution to the partner's totals or to the pair leader.
 */
class ScoreboardBotWinsTest {

    private val pair = Pair(id = "pair1", playerOneId = "p1", playerTwoId = "p2", inviteCode = "CODE")

    private fun record(id: String, winnerId: String?, mode: GameMode = GameMode.BOT): MatchRecord =
        MatchRecord(
            id = id,
            pairId = "pair1",
            gameType = GameType.TIC_TAC_TOE,
            winnerId = winnerId,
            playedAtEpochMs = 1000L,
            mode = mode,
        )

    @Test
    fun botWinIsLossForHumanNotWinForPartner() {
        val records = listOf(record("m1", "p2"))
        val human = ScoreboardEngine.playerScore(records, pair, "p1")
        assertEquals(0, human.wins)
        assertEquals(1, human.losses)
        assertEquals(0, human.draws)
        assertEquals(1, human.totalGames)
        val partner = ScoreboardEngine.playerScore(records, pair, "p2")
        assertEquals(0, partner.wins)
        assertEquals(0, partner.losses)
        assertEquals(0, partner.draws)
        assertEquals(0, partner.totalGames)
    }

    @Test
    fun humanWinAgainstBotCountsForHumanOnly() {
        val records = listOf(record("m1", "p1"))
        val human = ScoreboardEngine.playerScore(records, pair, "p1")
        assertEquals(1, human.wins)
        assertEquals(1, human.totalGames)
        assertEquals(1.0f, human.winRate, 0.001f)
        val partner = ScoreboardEngine.playerScore(records, pair, "p2")
        assertEquals(0, partner.wins)
        assertEquals(0, partner.totalGames)
        assertEquals(0f, partner.winRate, 0.001f)
    }

    @Test
    fun drawAgainstBotCountsForHumanOnly() {
        val records = listOf(record("m1", null))
        val human = ScoreboardEngine.playerScore(records, pair, "p1")
        assertEquals(1, human.draws)
        assertEquals(1, human.totalGames)
        val partner = ScoreboardEngine.playerScore(records, pair, "p2")
        assertEquals(0, partner.draws)
        assertEquals(0, partner.totalGames)
    }

    @Test
    fun localWinsStillCountForBothPlayersAlongsideBotGames() {
        val records = listOf(
            record("m1", "p2", GameMode.LOCAL),
            record("m2", "p2", GameMode.BOT),
            record("m3", "p1", GameMode.BOT),
        )
        val human = ScoreboardEngine.playerScore(records, pair, "p1")
        assertEquals(1, human.wins)
        assertEquals(2, human.losses)
        assertEquals(3, human.totalGames)
        val partner = ScoreboardEngine.playerScore(records, pair, "p2")
        assertEquals(1, partner.wins)
        assertEquals(0, partner.losses)
        assertEquals(1, partner.totalGames)
    }

    @Test
    fun botWinsNeverMakePartnerLeader() {
        assertNull(ScoreboardEngine.leaderId(listOf(record("m1", "p2"), record("m2", "p2")), pair))
        assertEquals("p1", ScoreboardEngine.leaderId(listOf(record("m1", "p1"), record("m2", "p2")), pair))
        assertEquals("p2", ScoreboardEngine.leaderId(listOf(record("m1", "p2", GameMode.LOCAL)), pair))
    }

    @Test
    fun botWinEarnsPartnerNoHearts() {
        val botWin = record("m1", "p2")
        assertEquals(1, ScoreboardEngine.heartsForRecord(botWin, "p1", pair))
        assertEquals(0, ScoreboardEngine.heartsForRecord(botWin, "p2", pair))
        val humanWin = record("m2", "p1")
        assertEquals(5, ScoreboardEngine.heartsForRecord(humanWin, "p1", pair))
        assertEquals(0, ScoreboardEngine.heartsForRecord(humanWin, "p2", pair))
        val draw = record("m3", null)
        assertEquals(3, ScoreboardEngine.heartsForRecord(draw, "p1", pair))
        assertEquals(0, ScoreboardEngine.heartsForRecord(draw, "p2", pair))
    }

    @Test
    fun botWinWithSlotLabelsInLocalDemoPlay() {
        val records = listOf(record("m1", "TWO"))
        val human = ScoreboardEngine.playerScore(records, null, "ONE")
        assertEquals(0, human.wins)
        assertEquals(1, human.losses)
        assertEquals(1, human.totalGames)
        val botSeat = ScoreboardEngine.playerScore(records, null, "TWO")
        assertEquals(0, botSeat.wins)
        assertEquals(0, botSeat.totalGames)
        assertNull(ScoreboardEngine.leaderId(records, null))
        assertEquals(0, ScoreboardEngine.heartsForRecord(records[0], "TWO", null))
    }

    @Test
    fun onlineWinsStillCountForBothPlayers() {
        val records = listOf(record("m1", "p2", GameMode.ONLINE))
        val human = ScoreboardEngine.playerScore(records, pair, "p1")
        assertEquals(1, human.losses)
        assertEquals(1, human.totalGames)
        val partner = ScoreboardEngine.playerScore(records, pair, "p2")
        assertEquals(1, partner.wins)
        assertEquals(1, partner.totalGames)
    }
}
