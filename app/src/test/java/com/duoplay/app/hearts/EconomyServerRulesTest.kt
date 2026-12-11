package com.duoplay.app.hearts

import com.duoplay.app.domain.engine.EconomyServerRules
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.Pair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for the client-side mirror of the server economy rules
 * (supabase/migration_phase3.sql). The server is the authority and
 * computes every amount from the stored rows, but the client builds
 * the request (which milestone, which daily kind) from these rules —
 * and these tests pin the amounts and reasons so a drift in either
 * place (Kotlin engine or SQL function) is caught here.
 *
 * Documented server amounts: match win vs partner 10, win vs bot 5,
 * draw 3, loss 1; daily challenge 15, daily task 5; streak 7-day 25,
 * 30-day 100.
 */
class EconomyServerRulesTest {

    private val pair = Pair(id = "pair1", playerOneId = "p1", playerTwoId = "p2", inviteCode = "CODE")

    private fun record(winnerId: String?, mode: GameMode = GameMode.ONLINE): MatchRecord =
        MatchRecord(
            id = "m1",
            pairId = "pair1",
            gameType = GameType.TIC_TAC_TOE,
            winnerId = winnerId,
            playedAtEpochMs = 1000L,
            mode = mode,
        )

    // -- Match awards -------------------------------------------------------

    @Test
    fun winVsPartnerPaysTen() {
        assertEquals(10, EconomyServerRules.matchAwardAmount(record("p1"), "p1", pair))
        assertEquals("match_win", EconomyServerRules.matchAwardReason(record("p1"), "p1", pair))
    }

    @Test
    fun lossVsPartnerPaysOne() {
        assertEquals(1, EconomyServerRules.matchAwardAmount(record("p1"), "p2", pair))
        assertEquals("match_loss", EconomyServerRules.matchAwardReason(record("p1"), "p2", pair))
    }

    @Test
    fun drawPaysThreeToBoth() {
        assertEquals(3, EconomyServerRules.matchAwardAmount(record(null), "p1", pair))
        assertEquals(3, EconomyServerRules.matchAwardAmount(record(null), "p2", pair))
        assertEquals("match_draw", EconomyServerRules.matchAwardReason(record(null), "p1", pair))
    }

    @Test
    fun winVsBotPaysFive() {
        val botRecord = record("p1", GameMode.BOT)
        assertEquals(5, EconomyServerRules.matchAwardAmount(botRecord, "p1", pair))
        assertEquals("bot_win", EconomyServerRules.matchAwardReason(botRecord, "p1", pair))
    }

    // -- Daily claims -------------------------------------------------------

    @Test
    fun challengeKindPaysFifteen() {
        assertTrue(EconomyServerRules.isValidDailyKind("challenge"))
        assertEquals(15, EconomyServerRules.dailyAmount("challenge"))
        assertEquals(
            "daily_challenge:2026-12-11",
            EconomyServerRules.dailyReason("challenge", "2026-12-11"),
        )
    }

    @Test
    fun taskKindPaysFive() {
        assertTrue(EconomyServerRules.isValidDailyKind("task:win-3-games"))
        assertEquals(5, EconomyServerRules.dailyAmount("task:win-3-games"))
        assertEquals(
            "daily_task:win-3-games:2026-12-11",
            EconomyServerRules.dailyReason("task:win-3-games", "2026-12-11"),
        )
    }

    @Test
    fun invalidDailyKindIsRejected() {
        assertFalse(EconomyServerRules.isValidDailyKind("weekly"))
        assertFalse(EconomyServerRules.isValidDailyKind("task:"))
        assertFalse(EconomyServerRules.isValidDailyKind("task:has space"))
        assertFalse(EconomyServerRules.isValidDailyKind(""))
        assertNull(EconomyServerRules.dailyAmount("weekly"))
        assertNull(EconomyServerRules.dailyReason("weekly", "2026-12-11"))
        assertNull(EconomyServerRules.dailyReason("task:", "2026-12-11"))
    }

    // -- Streak milestones --------------------------------------------------

    @Test
    fun sevenDayMilestonePaysTwentyFive() {
        assertTrue(EconomyServerRules.isValidMilestoneDays(7))
        assertEquals(25, EconomyServerRules.milestoneAmount(7))
        assertEquals("streak_7:2026-12-11", EconomyServerRules.milestoneReason(7, "2026-12-11"))
    }

    @Test
    fun thirtyDayMilestonePaysOneHundred() {
        assertTrue(EconomyServerRules.isValidMilestoneDays(30))
        assertEquals(100, EconomyServerRules.milestoneAmount(30))
        assertEquals("streak_30:2026-12-11", EconomyServerRules.milestoneReason(30, "2026-12-11"))
    }

    @Test
    fun otherMilestoneDaysAreRejected() {
        assertFalse(EconomyServerRules.isValidMilestoneDays(1))
        assertFalse(EconomyServerRules.isValidMilestoneDays(14))
        assertFalse(EconomyServerRules.isValidMilestoneDays(0))
        assertNull(EconomyServerRules.milestoneAmount(14))
        assertNull(EconomyServerRules.milestoneReason(14, "2026-12-11"))
    }
}
