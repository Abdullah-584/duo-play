package com.duoplay.app.hearts

import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MATCH_STATUS_FINISHED
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.Pair
import com.duoplay.app.domain.model.headToHeadFrom
import com.duoplay.app.domain.model.perGameStatsFrom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Phase 4 item 3: the Stats path ([headToHeadFrom] / [perGameStatsFrom],
 * used by StatsViewModel/StatsScreen) must not count bot wins as partner
 * wins. In BOT mode the bot plays the player-two seat, so a record whose
 * winner resolves to slot two is a human loss: it counts in total games
 * but credits neither player and is not a draw.
 */
class MatchRecordStatsBotTest {

    private val pair = Pair(id = "pair1", playerOneId = "p1", playerTwoId = "p2", inviteCode = "CODE")

    private fun record(
        winnerId: String?,
        mode: GameMode = GameMode.LOCAL,
        gameType: GameType = GameType.TIC_TAC_TOE,
    ): MatchRecord = MatchRecord(
        id = "m-${winnerId}-${mode}-${gameType.id}",
        pairId = "pair1",
        gameType = gameType,
        winnerId = winnerId,
        playedAtEpochMs = 1000L,
        mode = mode,
        status = MATCH_STATUS_FINISHED,
    )

    @Test
    fun botWinIsNotAPartnerWin() {
        val stats = headToHeadFrom(listOf(record("p2", GameMode.BOT)), pair)
        assertEquals(0, stats.winsOne)
        assertEquals(0, stats.winsTwo)
        assertEquals(0, stats.draws)
        assertEquals(1, stats.totalGames)
        assertNull(stats.leaderId)
    }

    @Test
    fun botWinBySlotLabelIsNotAPartnerWin() {
        // Local demo play records the bot win as "TWO" with no pair row.
        val stats = headToHeadFrom(listOf(record("TWO", GameMode.BOT)), null)
        assertEquals(0, stats.winsTwo)
        assertEquals(0, stats.draws)
        assertEquals(1, stats.totalGames)
    }

    @Test
    fun humanWinVsBotCountsForTheHuman() {
        val stats = headToHeadFrom(listOf(record("p1", GameMode.BOT)), pair)
        assertEquals(1, stats.winsOne)
        assertEquals(0, stats.winsTwo)
        assertEquals(1, stats.totalGames)
        assertEquals("p1", stats.leaderId)
    }

    @Test
    fun drawVsBotIsADraw() {
        val stats = headToHeadFrom(listOf(record(null, GameMode.BOT)), pair)
        assertEquals(1, stats.draws)
        assertEquals(1, stats.totalGames)
    }

    @Test
    fun mixedBotAndPartnerGames() {
        val records = listOf(
            record("p2", GameMode.BOT), // bot win: nobody
            record("p1", GameMode.BOT), // human win vs bot
            record("p2", GameMode.LOCAL), // partner win
            record("p1", GameMode.LOCAL), // human win
            record(null, GameMode.LOCAL), // draw
        )
        val stats = headToHeadFrom(records, pair)
        assertEquals(2, stats.winsOne)
        assertEquals(1, stats.winsTwo)
        assertEquals(1, stats.draws)
        assertEquals(5, stats.totalGames)
        assertEquals("p1", stats.leaderId)
    }

    @Test
    fun botWinsNeverMakeThePartnerLeader() {
        val records = listOf(
            record("p2", GameMode.BOT),
            record("p2", GameMode.BOT),
            record("p2", GameMode.BOT),
        )
        val stats = headToHeadFrom(records, pair)
        assertEquals(0, stats.winsTwo)
        assertNull(stats.leaderId)
    }

    @Test
    fun perGameStatsIgnoreBotWinsForThePartner() {
        val records = listOf(
            record("p2", GameMode.BOT, GameType.TIC_TAC_TOE),
            record("p1", GameMode.BOT, GameType.TIC_TAC_TOE),
        )
        val perGame = perGameStatsFrom(records, pair)
        val ticTacToe = perGame[GameType.TIC_TAC_TOE]!!
        assertEquals(1, ticTacToe.winsOne)
        assertEquals(0, ticTacToe.winsTwo)
        assertEquals(0, ticTacToe.draws)
    }

    @Test
    fun localPartnerWinStillCounts() {
        // Regression guard: the BOT fix must not change LOCAL/ONLINE play.
        val stats = headToHeadFrom(listOf(record("p2", GameMode.LOCAL)), pair)
        assertEquals(1, stats.winsTwo)
        assertEquals("p2", stats.leaderId)
    }
}
