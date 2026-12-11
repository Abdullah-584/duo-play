package com.duoplay.app.data.repository

import com.duoplay.app.core.util.DailyChallengeEngine
import com.duoplay.app.domain.model.DailyChallenge
import com.duoplay.app.domain.model.DailyTask
import com.duoplay.app.domain.repository.DailyRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Offline-first daily content. Challenges and tasks come from
 * [DailyChallengeEngine] (deterministic per date, so both players see the
 * same content) and progress is kept in memory, overlaid on the engine
 * output. Progress resets with the app process in offline mode; the
 * Supabase daily_challenges table exists for a future synced version.
 */
@Singleton
class LocalDailyRepository @Inject constructor() : DailyRepository {

    private val progressById = mutableMapOf<String, Int>()

    override suspend fun todayChallenge(date: String): DailyChallenge {
        val base = DailyChallengeEngine.challengeFor(date)
        val progress = progressById[base.id] ?: 0
        return base.copy(progress = progress, isDone = progress >= base.targetCount)
    }

    override suspend fun todayTasks(date: String): List<DailyTask> {
        return DailyChallengeEngine.tasksFor(date).map { base ->
            val progress = progressById[base.id] ?: 0
            base.copy(progress = progress, isDone = progress >= base.targetCount)
        }
    }

    override suspend fun updateProgress(id: String, progress: Int): Result<Unit> {
        progressById[id] = progress.coerceAtLeast(0)
        return Result.success(Unit)
    }
}
