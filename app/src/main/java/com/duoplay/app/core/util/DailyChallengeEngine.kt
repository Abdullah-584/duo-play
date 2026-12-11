package com.duoplay.app.core.util

import com.duoplay.app.domain.model.DailyChallenge
import com.duoplay.app.domain.model.DailyTask
import com.duoplay.app.domain.model.GameType
import kotlin.math.abs
import kotlin.random.Random

/**
 * Deterministic daily content. The challenge and the three tasks for a
 * date depend only on that date string (yyyy-MM-dd), so every device
 * computes the same challenge for the same day and the content is stable
 * across app restarts. Seeding uses the date string's hash with
 * [Random], which is deterministic for a fixed seed.
 */
object DailyChallengeEngine {

    private data class ChallengeTemplate(
        val title: String,
        val description: String,
        val gameType: GameType?,
        val targetCount: Int,
    )

    private val CHALLENGES: List<ChallengeTemplate> = listOf(
        ChallengeTemplate(
            title = "Win 2 Tic Tac Toe games",
            description = "Beat your partner twice at Tic Tac Toe today.",
            gameType = GameType.TIC_TAC_TOE,
            targetCount = 2,
        ),
        ChallengeTemplate(
            title = "Score 1500 in Quiz Duel",
            description = "Fast correct answers score more. Reach 1500 points in Quiz Duel.",
            gameType = GameType.QUIZ_DUEL,
            targetCount = 1500,
        ),
        ChallengeTemplate(
            title = "Play 3 games together",
            description = "Play any three games with your partner today.",
            gameType = null,
            targetCount = 3,
        ),
        ChallengeTemplate(
            title = "Win a Connect Four game",
            description = "Drop discs and connect four before your partner does.",
            gameType = GameType.CONNECT_FOUR,
            targetCount = 1,
        ),
        ChallengeTemplate(
            title = "Match 8 pairs in Memory Match",
            description = "Find all eight pairs on the same shuffled board.",
            gameType = GameType.MEMORY_MATCH,
            targetCount = 8,
        ),
        ChallengeTemplate(
            title = "Win 2 Rock Paper Scissors rounds",
            description = "Best of 5. Win two rounds against your partner.",
            gameType = GameType.ROCK_PAPER_SCISSORS,
            targetCount = 2,
        ),
        ChallengeTemplate(
            title = "Win 3 Word Duel rounds",
            description = "Out-word your partner across three Word Duel rounds.",
            gameType = GameType.WORD_DUEL,
            targetCount = 3,
        ),
        ChallengeTemplate(
            title = "Claim 5 boxes in Dots and Boxes",
            description = "Draw lines and claim five boxes for yourself.",
            gameType = GameType.DOTS_AND_BOXES,
            targetCount = 5,
        ),
    )

    private data class TaskTemplate(
        val title: String,
        val description: String,
        val gameType: GameType?,
        val targetCount: Int,
        val taskType: String,
    )

    private val TASKS: List<TaskTemplate> = listOf(
        TaskTemplate(
            title = "Play 3 games",
            description = "Play any three games with your partner.",
            gameType = null,
            targetCount = 3,
            taskType = "play_games",
        ),
        TaskTemplate(
            title = "Win 1 game",
            description = "Win any game against your partner.",
            gameType = null,
            targetCount = 1,
            taskType = "win_games",
        ),
        TaskTemplate(
            title = "Send a chat message",
            description = "Say something to your partner in chat.",
            gameType = null,
            targetCount = 1,
            taskType = "send_message",
        ),
        TaskTemplate(
            title = "Score 1000 in Quiz Duel",
            description = "Reach 1000 points in a Quiz Duel game.",
            gameType = GameType.QUIZ_DUEL,
            targetCount = 1000,
            taskType = "score_points",
        ),
        TaskTemplate(
            title = "Add a shared note",
            description = "Write a note for the two of you.",
            gameType = null,
            targetCount = 1,
            taskType = "add_note",
        ),
        TaskTemplate(
            title = "Win a Tic Tac Toe game",
            description = "Beat your partner once at Tic Tac Toe.",
            gameType = GameType.TIC_TAC_TOE,
            targetCount = 1,
            taskType = "win_game_type",
        ),
        TaskTemplate(
            title = "Play a Memory Match game",
            description = "Finish one game of Memory Match together.",
            gameType = GameType.MEMORY_MATCH,
            targetCount = 1,
            taskType = "play_game_type",
        ),
        TaskTemplate(
            title = "Keep the streak alive",
            description = "Play at least one game today to keep the streak going.",
            gameType = null,
            targetCount = 1,
            taskType = "streak",
        ),
    )

    /** The daily challenge for [date] (yyyy-MM-dd). XP reward is 50-150. */
    fun challengeFor(date: String): DailyChallenge {
        val random = Random(seedFor(date))
        val template = CHALLENGES[random.nextInt(CHALLENGES.size)]
        val xpReward = 50 + random.nextInt(11) * 10
        return DailyChallenge(
            id = "daily-$date",
            date = date,
            title = template.title,
            description = template.description,
            gameType = template.gameType,
            targetCount = template.targetCount,
            progress = 0,
            xpReward = xpReward,
            isDone = false,
        )
    }

    /** Exactly three daily tasks for [date] (yyyy-MM-dd). XP reward is 50-100 each. */
    fun tasksFor(date: String): List<DailyTask> {
        val random = Random(seedFor(date) + 1L)
        val picked = TASKS.shuffled(random).take(3)
        return picked.mapIndexed { index, template ->
            DailyTask(
                id = "daily-$date-task-${index + 1}",
                date = date,
                title = template.title,
                description = template.description,
                gameType = template.gameType,
                targetCount = template.targetCount,
                progress = 0,
                xpReward = 50 + random.nextInt(6) * 10,
                isDone = false,
                taskType = template.taskType,
            )
        }
    }

    private fun seedFor(date: String): Long = abs(date.hashCode().toLong())
}
