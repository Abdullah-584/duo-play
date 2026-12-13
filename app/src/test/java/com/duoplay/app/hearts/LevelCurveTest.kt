package com.duoplay.app.hearts

import com.duoplay.app.domain.engine.EconomyServerRules
import com.duoplay.app.domain.engine.LevelCurve
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.Pair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for the v1.19 level curve (Fix 2) and the XP amounts it banks.
 *
 * The curve is ONE formula, implemented identically in Kotlin
 * ([LevelCurve]) and SQL (`xp_threshold_for_level` / `level_for_xp`
 * in supabase/migration_phase6.sql): XP needed to REACH level L
 * (cumulative) = 25 * (L-1) * (L+2). These tests pin the boundary
 * values on this side; supabase/tests_phase6.sql pins them on the
 * SQL side, so a drift in either place fails a test.
 */
class LevelCurveTest {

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

    // -- Thresholds: 25 * (L-1) * (L+2) --------------------------------------

    @Test
    fun thresholdsLevelsOneToTen() {
        assertEquals(0, LevelCurve.xpToReachLevel(1))
        assertEquals(100, LevelCurve.xpToReachLevel(2))
        assertEquals(250, LevelCurve.xpToReachLevel(3))
        assertEquals(450, LevelCurve.xpToReachLevel(4))
        assertEquals(700, LevelCurve.xpToReachLevel(5))
        assertEquals(1000, LevelCurve.xpToReachLevel(6))
        assertEquals(1350, LevelCurve.xpToReachLevel(7))
        assertEquals(1750, LevelCurve.xpToReachLevel(8))
        assertEquals(2200, LevelCurve.xpToReachLevel(9))
        assertEquals(2700, LevelCurve.xpToReachLevel(10))
    }

    @Test
    fun formulaContinuesPastTen() {
        assertEquals(3250, LevelCurve.xpToReachLevel(11))
        assertEquals(10450, LevelCurve.xpToReachLevel(20))
        assertEquals(25 * 49 * 52, LevelCurve.xpToReachLevel(50))
    }

    @Test
    fun levelOneOrBelowNeedsZero() {
        assertEquals(0, LevelCurve.xpToReachLevel(0))
        assertEquals(0, LevelCurve.xpToReachLevel(-3))
    }

    // -- levelForXp boundaries ------------------------------------------------

    @Test
    fun levelOneBelowFirstThreshold() {
        assertEquals(1, LevelCurve.levelForXp(0))
        assertEquals(1, LevelCurve.levelForXp(99))
        assertEquals(1, LevelCurve.levelForXp(-50))
    }

    @Test
    fun levelTwoAtExactlyOneHundred() {
        assertEquals(2, LevelCurve.levelForXp(100))
        assertEquals(2, LevelCurve.levelForXp(249))
    }

    @Test
    fun levelBoundariesAreExact() {
        assertEquals(3, LevelCurve.levelForXp(250))
        assertEquals(4, LevelCurve.levelForXp(450))
        assertEquals(5, LevelCurve.levelForXp(700))
        assertEquals(6, LevelCurve.levelForXp(1000))
        assertEquals(7, LevelCurve.levelForXp(1350))
        assertEquals(8, LevelCurve.levelForXp(1750))
        assertEquals(9, LevelCurve.levelForXp(2200))
        assertEquals(10, LevelCurve.levelForXp(2700))
    }

    @Test
    fun justBelowABoundaryStaysOnTheLowerLevel() {
        assertEquals(2, LevelCurve.levelForXp(249))
        assertEquals(9, LevelCurve.levelForXp(2699))
        assertEquals(10, LevelCurve.levelForXp(3249))
        assertEquals(11, LevelCurve.levelForXp(3250))
    }

    @Test
    fun levelForLargeXpFollowsTheFormula() {
        assertEquals(20, LevelCurve.levelForXp(10450))
        assertEquals(19, LevelCurve.levelForXp(10449))
        assertEquals(50, LevelCurve.levelForXp(25 * 49 * 52))
    }

    // -- Progress inside a level ----------------------------------------------

    @Test
    fun progressInsideLevel() {
        assertEquals(0, LevelCurve.xpIntoLevel(0))
        assertEquals(0, LevelCurve.xpIntoLevel(100))
        assertEquals(50, LevelCurve.xpIntoLevel(150))
        assertEquals(149, LevelCurve.xpIntoLevel(249))
        assertEquals(0, LevelCurve.xpIntoLevel(250))
        assertEquals(200, LevelCurve.xpIntoLevel(450 + 200))
    }

    @Test
    fun xpToNextLevel() {
        assertEquals(100, LevelCurve.xpToNextLevel(0))
        assertEquals(1, LevelCurve.xpToNextLevel(99))
        assertEquals(150, LevelCurve.xpToNextLevel(100))
        assertEquals(1, LevelCurve.xpToNextLevel(2699))
        assertEquals(550, LevelCurve.xpToNextLevel(2700))
    }

    @Test
    fun progressFraction() {
        assertEquals(0f, LevelCurve.progressFraction(0), 0.001f)
        assertEquals(0.5f, LevelCurve.progressFraction(50), 0.001f)
        assertEquals(0f, LevelCurve.progressFraction(100), 0.001f)
        assertEquals(0.5f, LevelCurve.progressFraction(175), 0.001f)
        assertEquals(0f, LevelCurve.progressFraction(250), 0.001f)
    }

    // -- Per-match XP amounts (server: award_match_xp) ------------------------

    @Test
    fun matchWinPaysFortyXp() {
        assertEquals(40, EconomyServerRules.matchXpAmount(record("p1"), "p1", pair))
        assertEquals("xp_match_win", EconomyServerRules.matchXpReason(record("p1"), "p1", pair))
    }

    @Test
    fun matchLossPaysTenXp() {
        assertEquals(10, EconomyServerRules.matchXpAmount(record("p1"), "p2", pair))
        assertEquals("xp_match_loss", EconomyServerRules.matchXpReason(record("p1"), "p2", pair))
    }

    @Test
    fun matchDrawPaysTwentyXpToBoth() {
        assertEquals(20, EconomyServerRules.matchXpAmount(record(null), "p1", pair))
        assertEquals(20, EconomyServerRules.matchXpAmount(record(null), "p2", pair))
        assertEquals("xp_match_draw", EconomyServerRules.matchXpReason(record(null), "p1", pair))
    }

    @Test
    fun botWinPaysTwentyXp() {
        val botRecord = record("p1", GameMode.BOT)
        assertEquals(20, EconomyServerRules.matchXpAmount(botRecord, "p1", pair))
        assertEquals("xp_bot_win", EconomyServerRules.matchXpReason(botRecord, "p1", pair))
        // Losing to the bot still pays the loss amount.
        assertEquals(10, EconomyServerRules.matchXpAmount(record("p2", GameMode.BOT), "p1", pair))
    }

    // -- Daily XP validation (server: claim_daily 4-arg overload) ------------

    @Test
    fun challengeXpRangeIsFiftyToOneFiftyStepTen() {
        assertTrue(EconomyServerRules.isValidDailyXp("challenge", 50))
        assertTrue(EconomyServerRules.isValidDailyXp("challenge", 100))
        assertTrue(EconomyServerRules.isValidDailyXp("challenge", 150))
        assertFalse(EconomyServerRules.isValidDailyXp("challenge", 40))
        assertFalse(EconomyServerRules.isValidDailyXp("challenge", 160))
        assertFalse(EconomyServerRules.isValidDailyXp("challenge", 55))
        assertFalse(EconomyServerRules.isValidDailyXp("challenge", 0))
    }

    @Test
    fun taskXpRangeIsFiftyToOneHundredStepTen() {
        assertTrue(EconomyServerRules.isValidDailyXp("task:abc", 50))
        assertTrue(EconomyServerRules.isValidDailyXp("task:abc", 100))
        assertFalse(EconomyServerRules.isValidDailyXp("task:abc", 110))
        assertFalse(EconomyServerRules.isValidDailyXp("task:abc", 150))
        assertFalse(EconomyServerRules.isValidDailyXp("task:abc", 55))
        assertFalse(EconomyServerRules.isValidDailyXp("task:abc", 40))
    }

    @Test
    fun dailyXpRejectsUnknownKinds() {
        assertFalse(EconomyServerRules.isValidDailyXp("bogus", 100))
        assertFalse(EconomyServerRules.isValidDailyXp("task:", 100))
        assertFalse(EconomyServerRules.isValidDailyXp("", 100))
    }

    @Test
    fun dailyXpReasons() {
        assertEquals(
            "xp_daily_challenge:2026-12-12",
            EconomyServerRules.dailyXpReason("challenge", "2026-12-12"),
        )
        assertEquals(
            "xp_daily_task:task-1:2026-12-12",
            EconomyServerRules.dailyXpReason("task:task-1", "2026-12-12"),
        )
        assertEquals(null, EconomyServerRules.dailyXpReason("bogus", "2026-12-12"))
    }

    // -- Milestone XP (server: award_milestone) -------------------------------

    @Test
    fun milestoneXpAmounts() {
        assertEquals(50, EconomyServerRules.milestoneXpAmount(7))
        assertEquals(100, EconomyServerRules.milestoneXpAmount(30))
        assertEquals(null, EconomyServerRules.milestoneXpAmount(14))
        assertEquals("xp_streak_7:2026-12-12", EconomyServerRules.milestoneXpReason(7, "2026-12-12"))
        assertEquals("xp_streak_30:2026-12-12", EconomyServerRules.milestoneXpReason(30, "2026-12-12"))
        assertEquals(null, EconomyServerRules.milestoneXpReason(14, "2026-12-12"))
    }
}
