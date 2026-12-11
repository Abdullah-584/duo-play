package com.duoplay.app.util

import com.duoplay.app.core.util.DailyChallengeEngine
import com.duoplay.app.core.util.DailyChallengeEngine.DailyGameEvent
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for the game-finish -> daily progress wiring (Phase 4 item 6). */
class DailyProgressTest {

    private fun event(
        gameType: GameType = GameType.TIC_TAC_TOE,
        winner: PlayerId? = PlayerId.ONE,
        scoreOne: Int = 0,
        scoreTwo: Int = 0,
    ) = DailyGameEvent(gameType, winner, scoreOne, scoreTwo)

    @Test
    fun playChallenge_countsEveryFinishedGame() {
        val challenge = DailyChallengeEngine.challengeFor("2026-12-11")
            .copy(title = "Play 3 games together", gameType = null, targetCount = 3)
        val first = DailyChallengeEngine.progressForChallenge(challenge, event(winner = null))
        assertEquals(1, first)
        val second = DailyChallengeEngine.progressForChallenge(
            challenge.copy(progress = 1), event(GameType.QUIZ_DUEL, winner = PlayerId.TWO),
        )
        assertEquals(2, second)
    }

    @Test
    fun playChallenge_capsAtTarget() {
        val challenge = DailyChallengeEngine.challengeFor("2026-12-11")
            .copy(title = "Play 3 games together", gameType = null, targetCount = 3, progress = 3)
        assertEquals(3, DailyChallengeEngine.progressForChallenge(challenge, event()))
    }

    @Test
    fun winChallenge_countsOnlyWinsInThatGame() {
        val challenge = DailyChallengeEngine.challengeFor("2026-12-11")
            .copy(
                title = "Win 2 Tic Tac Toe games",
                gameType = GameType.TIC_TAC_TOE,
                targetCount = 2,
            )
        assertEquals(1, DailyChallengeEngine.progressForChallenge(challenge, event()))
        // A draw in the same game does not count.
        assertEquals(0, DailyChallengeEngine.progressForChallenge(challenge, event(winner = null)))
        // A win in a different game does not count.
        assertEquals(
            0,
            DailyChallengeEngine.progressForChallenge(challenge, event(GameType.CONNECT_FOUR)),
        )
    }

    @Test
    fun scoreChallenge_usesBestSingleGameScore() {
        val challenge = DailyChallengeEngine.challengeFor("2026-12-11")
            .copy(
                title = "Score 1500 in Quiz Duel",
                gameType = GameType.QUIZ_DUEL,
                targetCount = 1500,
            )
        val quiz = event(GameType.QUIZ_DUEL, winner = PlayerId.ONE, scoreOne = 900, scoreTwo = 1200)
        assertEquals(1200, DailyChallengeEngine.progressForChallenge(challenge, quiz))
        // A lower later score never lowers progress.
        val lower = event(GameType.QUIZ_DUEL, winner = PlayerId.TWO, scoreOne = 400, scoreTwo = 500)
        assertEquals(
            1200,
            DailyChallengeEngine.progressForChallenge(challenge.copy(progress = 1200), lower),
        )
        // A higher score raises it, capped at the target.
        val higher = event(GameType.QUIZ_DUEL, winner = PlayerId.ONE, scoreOne = 1800, scoreTwo = 100)
        assertEquals(1500, DailyChallengeEngine.progressForChallenge(challenge, higher))
    }

    @Test
    fun matchChallenge_usesBestPairsScore() {
        val challenge = DailyChallengeEngine.challengeFor("2026-12-11")
            .copy(
                title = "Match 8 pairs in Memory Match",
                gameType = GameType.MEMORY_MATCH,
                targetCount = 8,
            )
        val game = event(GameType.MEMORY_MATCH, winner = PlayerId.ONE, scoreOne = 5, scoreTwo = 3)
        assertEquals(5, DailyChallengeEngine.progressForChallenge(challenge, game))
    }

    @Test
    fun applyGameFinished_updatesTasksByType() {
        val date = "2026-12-11"
        val challenge = DailyChallengeEngine.challengeFor(date)
            .copy(title = "Play 3 games together", gameType = null, targetCount = 3)
        val tasks = DailyChallengeEngine.tasksFor(date).mapIndexed { index, task ->
            when (index) {
                0 -> task.copy(taskType = "play_games", targetCount = 3)
                1 -> task.copy(taskType = "win_games", targetCount = 1)
                else -> task.copy(
                    taskType = "win_game_type",
                    gameType = GameType.TIC_TAC_TOE,
                    targetCount = 1,
                )
            }
        }
        val update = DailyChallengeEngine.applyGameFinished(
            challenge, tasks, event(GameType.TIC_TAC_TOE, winner = PlayerId.ONE),
        )
        assertEquals(1, update.challenge.progress)
        assertEquals(1, update.tasks[0].progress)
        assertEquals(1, update.tasks[1].progress)
        assertTrue(update.tasks[1].isDone)
        assertEquals(1, update.tasks[2].progress)
    }

    @Test
    fun applyGameFinished_nonGameTasksNeverMove() {
        val date = "2026-12-11"
        val challenge = DailyChallengeEngine.challengeFor(date)
            .copy(title = "Play 3 games together", gameType = null, targetCount = 3)
        val tasks = DailyChallengeEngine.tasksFor(date).mapIndexed { index, task ->
            when (index) {
                0 -> task.copy(taskType = "send_message", targetCount = 1)
                1 -> task.copy(taskType = "add_note", targetCount = 1)
                else -> task.copy(taskType = "streak", targetCount = 1)
            }
        }
        val update = DailyChallengeEngine.applyGameFinished(challenge, tasks, event())
        assertTrue(update.tasks.all { it.progress == 0 })
    }

    @Test
    fun applyGameFinished_scoreTaskUsesBestScoreInItsGame() {
        val date = "2026-12-11"
        val challenge = DailyChallengeEngine.challengeFor(date)
            .copy(title = "Play 3 games together", gameType = null, targetCount = 3)
        val tasks = DailyChallengeEngine.tasksFor(date).mapIndexed { index, task ->
            when (index) {
                0 -> task.copy(
                    taskType = "score_points",
                    gameType = GameType.QUIZ_DUEL,
                    targetCount = 1000,
                )
                1 -> task.copy(taskType = "play_game_type", gameType = GameType.QUIZ_DUEL, targetCount = 1)
                else -> task.copy(taskType = "play_games", targetCount = 3)
            }
        }
        val quiz = event(GameType.QUIZ_DUEL, winner = PlayerId.ONE, scoreOne = 700, scoreTwo = 1100)
        val update = DailyChallengeEngine.applyGameFinished(challenge, tasks, quiz)
        assertEquals(1000, update.tasks[0].progress)
        assertTrue(update.tasks[0].isDone)
        assertEquals(1, update.tasks[1].progress)
        assertEquals(1, update.tasks[2].progress)
    }

    @Test
    fun applyGameFinished_xpEarnedOnlyForNewlyCompletedItems() {
        val date = "2026-12-11"
        val challenge = DailyChallengeEngine.challengeFor(date)
            .copy(title = "Play 3 games together", gameType = null, targetCount = 1, xpReward = 100)
        val tasks = DailyChallengeEngine.tasksFor(date).mapIndexed { index, task ->
            when (index) {
                0 -> task.copy(taskType = "win_games", targetCount = 1, xpReward = 50)
                1 -> task.copy(taskType = "play_games", targetCount = 5, xpReward = 60)
                else -> task.copy(taskType = "send_message", targetCount = 1, xpReward = 70)
            }
        }
        val update = DailyChallengeEngine.applyGameFinished(challenge, tasks, event())
        // Challenge (100) + win_games task (50) completed; the rest did not.
        assertEquals(150, update.xpEarned)
        assertTrue(update.challenge.isDone)
        assertFalse(update.tasks[1].isDone)
        // Replaying the same completion earns nothing twice.
        val again = DailyChallengeEngine.applyGameFinished(
            update.challenge, update.tasks, event(),
        )
        assertEquals(0, again.xpEarned)
    }
}
