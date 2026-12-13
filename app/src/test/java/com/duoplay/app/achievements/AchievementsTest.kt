package com.duoplay.app.achievements

import com.duoplay.app.domain.model.Achievements
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for the 24 achievements (v1.19, Fix 4).
 *
 * Every achievement is evaluated by the pure [Achievements.evaluate]
 * from [Achievements.Stats] — the same stats StatsViewModel assembles
 * from recorded match data, the streak, hearts transactions and the
 * treats/dares lists. Each test pins locked/unlocked state and the
 * progress text at the boundaries, so a rule that claims progress
 * the stats do not support fails here.
 *
 * Progress text is always "X of Y" with X capped at Y (never
 * "12 of 10"); a single-event achievement reads "0 of 1" locked and
 * "1 of 1" unlocked.
 */
class AchievementsTest {

    private fun byId(stats: Achievements.Stats): Map<String, Achievements.Achievement> =
        Achievements.evaluate(stats).associateBy { it.id }

    private fun check(
        map: Map<String, Achievements.Achievement>,
        id: String,
        achieved: Boolean,
        progressText: String,
    ) {
        val achievement = map.getValue(id)
        if (achieved) assertTrue("$id should be unlocked", achievement.achieved)
        else assertFalse("$id should be locked", achievement.achieved)
        assertEquals("$id progress", progressText, achievement.progressText)
    }

    // -- Shape: exactly 24, unique ids, in table order ----------------------

    @Test
    fun exactlyTwentyFourUniqueIdsInTableOrder() {
        val list = Achievements.evaluate(Achievements.Stats())
        assertEquals(24, list.size)
        assertEquals(24, list.map { it.id }.toSet().size)
        assertEquals(
            listOf(
                "first_game", "games_10", "games_50", "games_100",
                "first_win", "wins_10", "wins_25", "wins_one_5",
                "draw_1", "draw_5",
                "quiz_3", "quiz_10",
                "tried_8", "tried_all", "evenly_matched",
                "streak_5", "streak_14", "streak_30",
                "hearts_100", "hearts_500",
                "tasks_10", "challenge_5",
                "treat_1", "dare_1",
            ),
            list.map { it.id },
        )
        assertEquals(Achievements.COUNT, list.size)
    }

    @Test
    fun allLockedAtZeroStatsWithZeroProgress() {
        val map = byId(Achievements.Stats())
        assertTrue(map.values.none { it.achieved })
        check(map, "first_game", false, "0 of 1")
        check(map, "games_10", false, "0 of 10")
        check(map, "games_100", false, "0 of 100")
        check(map, "first_win", false, "0 of 1")
        check(map, "wins_25", false, "0 of 25")
        check(map, "draw_5", false, "0 of 5")
        check(map, "quiz_10", false, "0 of 10")
        check(map, "tried_all", false, "0 of 16")
        check(map, "evenly_matched", false, "0 of 10")
        check(map, "streak_30", false, "0 of 30")
        check(map, "hearts_500", false, "0 of 500")
        check(map, "tasks_10", false, "0 of 10")
        check(map, "challenge_5", false, "0 of 5")
        check(map, "treat_1", false, "0 of 1")
        check(map, "dare_1", false, "0 of 1")
    }

    @Test
    fun allUnlockedAtMaxStats() {
        val map = byId(
            Achievements.Stats(
                totalGames = 200,
                winsOne = 100,
                winsTwo = 100,
                draws = 20,
                quizWins = 50,
                distinctGames = 16,
                longestStreakDays = 60,
                heartsEarned = 2000,
                dailyTasksClaimed = 100,
                dailyChallengesClaimed = 50,
                treatsCompleted = 5,
                daresCompleted = 5,
            ),
        )
        assertTrue(map.values.all { it.achieved })
    }

    // -- Kept names ----------------------------------------------------------

    @Test
    fun keptMilestoneAndReferenceNames() {
        val map = byId(Achievements.Stats())
        assertEquals("First Win", map.getValue("first_win").title)
        assertEquals("5 Day Streak", map.getValue("streak_5").title)
        assertEquals("14 Day Streak", map.getValue("streak_14").title)
        assertEquals("Draw Master", map.getValue("draw_5").title)
        assertEquals("5 Wins by One Player", map.getValue("wins_one_5").title)
        assertEquals("Quiz Champions", map.getValue("quiz_3").title)
        assertEquals("Tried Every Game", map.getValue("tried_all").title)
        assertEquals("Evenly Matched", map.getValue("evenly_matched").title)
    }

    // -- Games played --------------------------------------------------------

    @Test
    fun firstGameUnlocksAtOneAndCapsProgress() {
        check(byId(Achievements.Stats(totalGames = 1)), "first_game", true, "1 of 1")
        // Progress never reads past the target.
        check(byId(Achievements.Stats(totalGames = 7)), "first_game", true, "1 of 1")
    }

    @Test
    fun gamesPlayedBoundaries() {
        check(byId(Achievements.Stats(totalGames = 9)), "games_10", false, "9 of 10")
        check(byId(Achievements.Stats(totalGames = 10)), "games_10", true, "10 of 10")
        check(byId(Achievements.Stats(totalGames = 49)), "games_50", false, "49 of 50")
        check(byId(Achievements.Stats(totalGames = 50)), "games_50", true, "50 of 50")
        check(byId(Achievements.Stats(totalGames = 99)), "games_100", false, "99 of 100")
        check(byId(Achievements.Stats(totalGames = 100)), "games_100", true, "100 of 100")
    }

    // -- Wins ----------------------------------------------------------------

    @Test
    fun totalWinsCombineBothPlayers() {
        // 6 + 4 = 10 total wins unlocks wins_10 even though neither
        // player has 10 alone; wins_25 stays locked at 10 of 25.
        val map = byId(Achievements.Stats(totalGames = 12, winsOne = 6, winsTwo = 4))
        check(map, "first_win", true, "1 of 1")
        check(map, "wins_10", true, "10 of 10")
        check(map, "wins_25", false, "10 of 25")
        check(map, "wins_one_5", true, "5 of 5")
    }

    @Test
    fun winsTwentyFiveBoundary() {
        check(
            byId(Achievements.Stats(totalGames = 30, winsOne = 12, winsTwo = 12)),
            "wins_25",
            false,
            "24 of 25",
        )
        check(
            byId(Achievements.Stats(totalGames = 30, winsOne = 13, winsTwo = 12)),
            "wins_25",
            true,
            "25 of 25",
        )
    }

    @Test
    fun fiveWinsByOnePlayerUsesTheMaxNotTheTotal() {
        // 4 + 4 = 8 total wins, but no single player has 5 yet.
        val map = byId(Achievements.Stats(totalGames = 10, winsOne = 4, winsTwo = 4))
        check(map, "wins_one_5", false, "4 of 5")
        check(map, "first_win", true, "1 of 1")
        val unlocked = byId(Achievements.Stats(totalGames = 10, winsOne = 5, winsTwo = 4))
        check(unlocked, "wins_one_5", true, "5 of 5")
        // Player two reaching 5 counts too.
        val partner = byId(Achievements.Stats(totalGames = 10, winsOne = 1, winsTwo = 5))
        check(partner, "wins_one_5", true, "5 of 5")
    }

    // -- Draws ---------------------------------------------------------------

    @Test
    fun drawBoundaries() {
        check(byId(Achievements.Stats(draws = 1)), "draw_1", true, "1 of 1")
        check(byId(Achievements.Stats(draws = 4)), "draw_5", false, "4 of 5")
        check(byId(Achievements.Stats(draws = 5)), "draw_5", true, "5 of 5")
    }

    // -- Per-game ------------------------------------------------------------

    @Test
    fun quizBoundaries() {
        check(byId(Achievements.Stats(quizWins = 2)), "quiz_3", false, "2 of 3")
        check(byId(Achievements.Stats(quizWins = 3)), "quiz_3", true, "3 of 3")
        check(byId(Achievements.Stats(quizWins = 9)), "quiz_10", false, "9 of 10")
        check(byId(Achievements.Stats(quizWins = 10)), "quiz_10", true, "10 of 10")
    }

    @Test
    fun distinctGamesBoundaries() {
        check(byId(Achievements.Stats(distinctGames = 7)), "tried_8", false, "7 of 8")
        check(byId(Achievements.Stats(distinctGames = 8)), "tried_8", true, "8 of 8")
        check(byId(Achievements.Stats(distinctGames = 15)), "tried_all", false, "15 of 16")
        check(byId(Achievements.Stats(distinctGames = 16)), "tried_all", true, "16 of 16")
    }

    @Test
    fun evenlyMatchedNeedsTenGamesAndThreeWinsEach() {
        // 9 games is not enough even with wins split 5/4.
        check(
            byId(Achievements.Stats(totalGames = 9, winsOne = 5, winsTwo = 4)),
            "evenly_matched",
            false,
            "9 of 10",
        )
        // 10 games but only 2 wins for player two.
        check(
            byId(Achievements.Stats(totalGames = 10, winsOne = 5, winsTwo = 2)),
            "evenly_matched",
            false,
            "10 of 10",
        )
        // 10 games, 3 wins each: unlocked.
        check(
            byId(Achievements.Stats(totalGames = 10, winsOne = 3, winsTwo = 3)),
            "evenly_matched",
            true,
            "10 of 10",
        )
        // More games with the split kept: still unlocked.
        check(
            byId(Achievements.Stats(totalGames = 12, winsOne = 4, winsTwo = 3)),
            "evenly_matched",
            true,
            "10 of 10",
        )
    }

    // -- Streak (longest, never regresses) -----------------------------------

    @Test
    fun streakBoundaries() {
        check(byId(Achievements.Stats(longestStreakDays = 4)), "streak_5", false, "4 of 5")
        check(byId(Achievements.Stats(longestStreakDays = 5)), "streak_5", true, "5 of 5")
        check(byId(Achievements.Stats(longestStreakDays = 13)), "streak_14", false, "13 of 14")
        check(byId(Achievements.Stats(longestStreakDays = 14)), "streak_14", true, "14 of 14")
        check(byId(Achievements.Stats(longestStreakDays = 29)), "streak_30", false, "29 of 30")
        check(byId(Achievements.Stats(longestStreakDays = 30)), "streak_30", true, "30 of 30")
    }

    // -- Hearts --------------------------------------------------------------

    @Test
    fun heartsEarnedBoundaries() {
        check(byId(Achievements.Stats(heartsEarned = 99)), "hearts_100", false, "99 of 100")
        check(byId(Achievements.Stats(heartsEarned = 100)), "hearts_100", true, "100 of 100")
        check(byId(Achievements.Stats(heartsEarned = 499)), "hearts_500", false, "499 of 500")
        check(byId(Achievements.Stats(heartsEarned = 500)), "hearts_500", true, "500 of 500")
    }

    // -- Daily claims --------------------------------------------------------

    @Test
    fun dailyClaimBoundaries() {
        check(byId(Achievements.Stats(dailyTasksClaimed = 9)), "tasks_10", false, "9 of 10")
        check(byId(Achievements.Stats(dailyTasksClaimed = 10)), "tasks_10", true, "10 of 10")
        check(
            byId(Achievements.Stats(dailyChallengesClaimed = 4)),
            "challenge_5",
            false,
            "4 of 5",
        )
        check(
            byId(Achievements.Stats(dailyChallengesClaimed = 5)),
            "challenge_5",
            true,
            "5 of 5",
        )
    }

    // -- Treats / dares ------------------------------------------------------

    @Test
    fun treatAndDareCompletion() {
        check(byId(Achievements.Stats(treatsCompleted = 1)), "treat_1", true, "1 of 1")
        check(byId(Achievements.Stats(treatsCompleted = 3)), "treat_1", true, "1 of 1")
        check(byId(Achievements.Stats(daresCompleted = 1)), "dare_1", true, "1 of 1")
        check(byId(Achievements.Stats(daresCompleted = 0)), "dare_1", false, "0 of 1")
    }

    // -- Defensive: negative inputs never unlock or show negative progress ---

    @Test
    fun negativeInputsClampToZeroProgress() {
        val map = byId(
            Achievements.Stats(
                totalGames = -5,
                winsOne = -2,
                draws = -1,
                longestStreakDays = -3,
                heartsEarned = -10,
            ),
        )
        assertTrue(map.values.none { it.achieved })
        check(map, "first_game", false, "0 of 1")
        check(map, "draw_1", false, "0 of 1")
        check(map, "streak_5", false, "0 of 5")
        check(map, "hearts_100", false, "0 of 100")
    }
}
