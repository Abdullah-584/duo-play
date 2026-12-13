package com.duoplay.app.hearts

import com.duoplay.app.domain.engine.ScoreboardEngine
import com.duoplay.app.domain.model.Achievements
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.Pair
import com.duoplay.app.domain.model.headToHeadFrom
import com.duoplay.app.domain.model.perGameStatsFrom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 3 (programme v2) item 3: bot games against head-to-head
 * stats and the wins achievements. There is no "5 wins in a row"
 * achievement — wins_one_5 is 5 TOTAL wins by one player
 * (Achievement.kt deliberately excludes win streaks). These tests
 * pin the designed behaviour end to end (records -> headToHeadFrom
 * -> Achievements.Stats -> evaluate, the StatsViewModel path):
 *
 * - the BOT winning (slot-two winner in BOT mode) credits nobody:
 *   no partner win, no leader, no wins achievement progress;
 * - the HUMAN beating the bot counts as a player-one win in
 *   head-to-head, per-game stats, the leader and the wins
 *   achievements (the Phase 4 design pinned by
 *   MatchRecordStatsBotTest.humanWinVsBotCountsForTheHuman).
 */
class BotStatsAchievementsPhase3Test {

    private val pair = Pair(id = "pair1", playerOneId = "p1", playerTwoId = "p2", inviteCode = "CODE")

    private fun record(
        id: String,
        winnerId: String?,
        mode: GameMode = GameMode.BOT,
        gameType: GameType = GameType.TIC_TAC_TOE,
    ): MatchRecord = MatchRecord(
        id = id,
        pairId = "pair1",
        gameType = gameType,
        winnerId = winnerId,
        playedAtEpochMs = 1000L,
        mode = mode,
    )

    private fun achievementsFor(records: List<MatchRecord>): Map<String, Achievements.Achievement> {
        val headToHead = headToHeadFrom(records, pair)
        val perGame = perGameStatsFrom(records, pair)
        val quizWins = (perGame[GameType.QUIZ_DUEL]?.winsOne ?: 0) +
            (perGame[GameType.QUIZ_DUEL]?.winsTwo ?: 0)
        return Achievements.evaluate(
            Achievements.Stats(
                totalGames = headToHead.totalGames,
                winsOne = headToHead.winsOne,
                winsTwo = headToHead.winsTwo,
                draws = headToHead.draws,
                quizWins = quizWins,
                distinctGames = perGame.keys.size,
            ),
        ).associateBy { it.id }
    }

    @Test
    fun fiveBotWinsGivePartnerNoWinsLeaderOrAchievement() {
        val records = (1..5).map { record("b$it", "p2") }
        val stats = headToHeadFrom(records, pair)
        assertEquals(0, stats.winsOne)
        assertEquals(0, stats.winsTwo)
        assertEquals(0, stats.draws)
        assertEquals(5, stats.totalGames)
        assertNull(stats.leaderId)
        assertNull(ScoreboardEngine.leaderId(records, pair))
        val achievements = achievementsFor(records)
        assertFalse(achievements.getValue("first_win").achieved)
        assertFalse(achievements.getValue("wins_one_5").achieved)
        assertEquals("0 of 5", achievements.getValue("wins_one_5").progressText)
        // The games themselves still count as games played together.
        assertTrue(achievements.getValue("first_game").achieved)
    }

    @Test
    fun fiveHumanWinsVsBotUnlockWinsOne5ByDesign() {
        val records = (1..5).map { record("h$it", "p1") }
        val stats = headToHeadFrom(records, pair)
        assertEquals(5, stats.winsOne)
        assertEquals(0, stats.winsTwo)
        assertEquals("p1", stats.leaderId)
        val achievements = achievementsFor(records)
        assertTrue(achievements.getValue("first_win").achieved)
        assertTrue(achievements.getValue("wins_one_5").achieved)
        assertEquals("5 of 5", achievements.getValue("wins_one_5").progressText)
    }

    @Test
    fun botWinsDoNotBreakOrBuildATotalWinsCount() {
        // wins_one_5 is a total, not a streak: interleaved bot wins
        // neither reset nor add to the human's win total.
        val records = listOf(
            record("m1", "p1"),
            record("m2", "p2"), // bot wins
            record("m3", "p1"),
            record("m4", "p2"), // bot wins
            record("m5", "p1"),
            record("m6", "p1"),
            record("m7", "p1"),
        )
        val achievements = achievementsFor(records)
        assertTrue(achievements.getValue("wins_one_5").achieved)
        val stats = headToHeadFrom(records, pair)
        assertEquals(5, stats.winsOne)
        assertEquals(0, stats.winsTwo)
        assertEquals(7, stats.totalGames)
    }

    @Test
    fun botQuizWinsDoNotFeedQuizAchievementsButHumanQuizWinsDo() {
        val botQuiz = (1..3).map { record("q$it", "p2", gameType = GameType.QUIZ_DUEL) }
        assertFalse(achievementsFor(botQuiz).getValue("quiz_3").achieved)
        val humanQuiz = (1..3).map { record("q$it", "p1", gameType = GameType.QUIZ_DUEL) }
        assertTrue(achievementsFor(humanQuiz).getValue("quiz_3").achieved)
    }

    @Test
    fun partnerScoreIgnoresBotGamesEntirely() {
        val records = listOf(
            record("m1", "p1"),
            record("m2", "p2"),
            record("m3", null),
        )
        val partner = ScoreboardEngine.playerScore(records, pair, "p2")
        assertEquals(0, partner.wins)
        assertEquals(0, partner.losses)
        assertEquals(0, partner.draws)
        assertEquals(0, partner.totalGames)
        val human = ScoreboardEngine.playerScore(records, pair, "p1")
        assertEquals(1, human.wins)
        assertEquals(1, human.losses)
        assertEquals(1, human.draws)
        assertEquals(3, human.totalGames)
    }
}
