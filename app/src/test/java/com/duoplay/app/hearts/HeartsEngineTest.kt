package com.duoplay.app.hearts

import com.duoplay.app.domain.engine.HeartsEngine
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.Pair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeartsEngineTest {

    private val pair = Pair(id = "pair1", playerOneId = "p1", playerTwoId = "p2", inviteCode = "CODE")

    private fun record(winnerId: String?, mode: GameMode = GameMode.LOCAL): MatchRecord =
        MatchRecord(
            id = "m1",
            pairId = "pair1",
            gameType = GameType.TIC_TAC_TOE,
            winnerId = winnerId,
            playedAtEpochMs = 1000L,
            mode = mode,
        )

    @Test
    fun winVsPartnerEarnsTen() {
        assertEquals(10, HeartsEngine.heartsForMatch(record("p1"), "p1", pair))
        assertEquals("match_win", HeartsEngine.reasonForMatch(record("p1"), "p1", pair))
    }

    @Test
    fun winVsPartnerBySlotEarnsTen() {
        assertEquals(10, HeartsEngine.heartsForMatch(record("ONE"), "p1", pair))
        assertEquals(10, HeartsEngine.heartsForMatch(record("TWO"), "p2", pair))
    }

    @Test
    fun drawEarnsThreeForBoth() {
        assertEquals(3, HeartsEngine.heartsForMatch(record(null), "p1", pair))
        assertEquals(3, HeartsEngine.heartsForMatch(record(null), "p2", pair))
        assertEquals("match_draw", HeartsEngine.reasonForMatch(record(null), "p1", pair))
    }

    @Test
    fun lossEarnsOne() {
        assertEquals(1, HeartsEngine.heartsForMatch(record("p2"), "p1", pair))
        assertEquals("match_loss", HeartsEngine.reasonForMatch(record("p2"), "p1", pair))
    }

    @Test
    fun winVsBotEarnsFive() {
        assertEquals(5, HeartsEngine.heartsForMatch(record("p1", GameMode.BOT), "p1", pair))
        assertEquals("bot_win", HeartsEngine.reasonForMatch(record("p1", GameMode.BOT), "p1", pair))
    }

    @Test
    fun lossVsBotEarnsOne() {
        assertEquals(1, HeartsEngine.heartsForMatch(record("p2", GameMode.BOT), "p1", pair))
        assertEquals("match_loss", HeartsEngine.reasonForMatch(record("p2", GameMode.BOT), "p1", pair))
    }

    @Test
    fun nonMemberEarnsOneOnDecidedMatchAndThreeOnDraw() {
        assertEquals(1, HeartsEngine.heartsForMatch(record("p1"), "stranger", pair))
        assertEquals(3, HeartsEngine.heartsForMatch(record(null), "stranger", pair))
    }

    @Test
    fun canSpendCoversExactBalanceAndRejectsNegativeCost() {
        assertTrue(HeartsEngine.canSpend(50, 50))
        assertTrue(HeartsEngine.canSpend(50, 0))
        assertFalse(HeartsEngine.canSpend(49, 50))
        assertFalse(HeartsEngine.canSpend(50, -1))
    }

    @Test
    fun applySpendSucceedsAndDeducts() {
        val result = HeartsEngine.applySpend(80, 50)
        assertTrue(result.isSuccess)
        assertEquals(30, result.getOrNull())
    }

    @Test
    fun applySpendFailsWhenInsufficient() {
        val result = HeartsEngine.applySpend(10, 50)
        assertTrue(result.isFailure)
        assertEquals("Not enough hearts.", result.exceptionOrNull()?.message)
    }

    @Test
    fun applySpendNeverGoesNegativeOnExactBalance() {
        assertEquals(0, HeartsEngine.applySpend(50, 50).getOrNull())
    }

    @Test
    fun applyEarnAddsAndNeverGoesNegative() {
        assertEquals(15, HeartsEngine.applyEarn(5, 10))
        assertEquals(0, HeartsEngine.applyEarn(5, -10))
        assertEquals(0, HeartsEngine.applyEarn(0, -5))
    }

    @Test
    fun milestoneBonusSevenDays() {
        assertEquals(25, HeartsEngine.milestoneBonus(7))
    }

    @Test
    fun milestoneBonusThirtyDays() {
        assertEquals(100, HeartsEngine.milestoneBonus(30))
    }

    @Test
    fun milestoneBonusZeroOtherwise() {
        assertEquals(0, HeartsEngine.milestoneBonus(1))
        assertEquals(0, HeartsEngine.milestoneBonus(6))
        assertEquals(0, HeartsEngine.milestoneBonus(14))
        assertEquals(0, HeartsEngine.milestoneBonus(29))
        assertEquals(0, HeartsEngine.milestoneBonus(31))
    }

    @Test
    fun constantsMatchSpec() {
        assertEquals(10, HeartsEngine.WIN_VS_PARTNER)
        assertEquals(3, HeartsEngine.DRAW)
        assertEquals(1, HeartsEngine.LOSS)
        assertEquals(5, HeartsEngine.WIN_VS_BOT)
        assertEquals(15, HeartsEngine.DAILY_CHALLENGE)
        assertEquals(5, HeartsEngine.DAILY_TASK)
    }

    @Test
    fun parseBalancesEmpty() {
        assertEquals(emptyMap<String, Int>(), HeartsEngine.parseBalances(""))
        assertEquals(emptyMap<String, Int>(), HeartsEngine.parseBalances("   "))
    }

    @Test
    fun parseBalancesRoundTrip() {
        val map = mapOf("player_one" to 42, "player_two" to 7)
        assertEquals(map, HeartsEngine.parseBalances(HeartsEngine.serializeBalances(map)))
    }

    @Test
    fun parseBalancesSkipsMalformedEntries() {
        val parsed = HeartsEngine.parseBalances("a=10,bad-entry,c=xyz,d=-5,e=3")
        assertEquals(mapOf("a" to 10, "d" to 0, "e" to 3), parsed)
    }

    @Test
    fun serializeBalancesSortsAndFloorsAtZero() {
        assertEquals("a=0,b=5", HeartsEngine.serializeBalances(mapOf("b" to 5, "a" to -2)))
    }
}
