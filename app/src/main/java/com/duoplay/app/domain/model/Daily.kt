package com.duoplay.app.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The one daily challenge for a given date. Deterministic per date: see
 * DailyChallengeEngine. [progress] counts towards [targetCount]; [isDone]
 * is true once progress reaches the target. [gameType] is null for
 * challenges that accept any game.
 */
@Serializable
data class DailyChallenge(
    @SerialName("id")
    val id: String,
    @SerialName("date")
    val date: String,
    @SerialName("title")
    val title: String,
    @SerialName("description")
    val description: String,
    @SerialName("game_type")
    @Serializable(with = GameTypeAsIdSerializer::class)
    val gameType: GameType? = null,
    @SerialName("target_count")
    val targetCount: Int,
    @SerialName("progress")
    val progress: Int = 0,
    @SerialName("xp_reward")
    val xpReward: Int,
    @SerialName("is_done")
    val isDone: Boolean = false,
)

/**
 * One of the three daily tasks for a given date. Same shape as
 * [DailyChallenge] plus [taskType], a stable machine-readable key such as
 * "play_games", "win_games" or "send_message" used to match play events to
 * tasks when updating progress.
 */
@Serializable
data class DailyTask(
    @SerialName("id")
    val id: String,
    @SerialName("date")
    val date: String,
    @SerialName("title")
    val title: String,
    @SerialName("description")
    val description: String,
    @SerialName("game_type")
    @Serializable(with = GameTypeAsIdSerializer::class)
    val gameType: GameType? = null,
    @SerialName("target_count")
    val targetCount: Int,
    @SerialName("progress")
    val progress: Int = 0,
    @SerialName("xp_reward")
    val xpReward: Int,
    @SerialName("is_done")
    val isDone: Boolean = false,
    @SerialName("task_type")
    val taskType: String,
)
