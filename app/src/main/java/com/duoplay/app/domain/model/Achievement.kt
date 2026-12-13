package com.duoplay.app.domain.model

/**
 * DuoPlay achievements (v1.19, Fix 4 of FIXES_UXPILOT_GAPS.md §4).
 *
 * EXACTLY 24 achievements, all unlockable from stats the app already
 * computes — nothing here claims progress the stats do not support:
 *
 * - Matches: [HeadToHeadStats] (total games, wins per player, draws)
 *   and per-game stats (wins per [GameType], distinct games played).
 * - Streak: [StreakInfo.longestDays] — the LONGEST streak, never the
 *   current one, so an unlocked streak achievement can never
 *   re-lock when a streak breaks.
 * - Hearts: [HeartTransaction] rows for BOTH pair members (positive
 *   amounts summed = hearts earned total; rows with reason
 *   [REASON_DAILY_TASK] / [REASON_DAILY_CHALLENGE] counted = daily
 *   tasks / challenges claimed). The transactions query takes a
 *   limit, so the ViewModel asks for [TRANSACTION_HISTORY_LIMIT]
 *   rows per profile — far above any realistic lifetime count for
 *   these thresholds.
 * - Treats / dares: [TreatRequest] rows with status DONE and
 *   [DareRequest] rows with status COMPLETED, for the pair.
 *
 * Names kept from the old 7 milestones / the UX Pilot reference
 * where they fit: First Win, 5 Day Streak, 14 Day Streak,
 * Draw Master, 5 Wins by One Player, Quiz Champions, Tried Every
 * Game, Evenly Matched.
 *
 * THE 24 ACHIEVEMENTS (id, name, rule, progress text):
 *
 * | id             | name                  | rule                                        | progress        |
 * |----------------|-----------------------|---------------------------------------------|-----------------|
 * | first_game     | First Game            | finish 1 match together                     | X of 1          |
 * | games_10       | Warming Up            | finish 10 matches together                  | X of 10         |
 * | games_50       | Seasoned Duo          | finish 50 matches together                  | X of 50         |
 * | games_100      | Century Club          | finish 100 matches together                 | X of 100        |
 * | first_win      | First Win             | 1 win by either player                      | X of 1          |
 * | wins_10        | Double Digits         | 10 wins between both players                | X of 10         |
 * | wins_25        | Unstoppable Duo       | 25 wins between both players                | X of 25         |
 * | wins_one_5     | 5 Wins by One Player  | one player reaches 5 total wins             | X of 5          |
 * | draw_1         | Honours Even          | 1 draw                                      | X of 1          |
 * | draw_5         | Draw Master           | 5 draws                                     | X of 5          |
 * | quiz_3         | Quiz Champions        | 3 Quiz Duel wins between both players       | X of 3          |
 * | quiz_10        | Quiz Masters          | 10 Quiz Duel wins between both players      | X of 10         |
 * | tried_8        | Half the Shelf        | play 8 different games                      | X of 8          |
 * | tried_all      | Tried Every Game      | play all 16 games                           | X of 16         |
 * | evenly_matched | Evenly Matched        | 10+ games with at least 3 wins each         | X of 10 (games) |
 * | streak_5       | 5 Day Streak          | longest streak reaches 5 days               | X of 5          |
 * | streak_14      | 14 Day Streak         | longest streak reaches 14 days              | X of 14         |
 * | streak_30      | 30 Day Streak         | longest streak reaches 30 days              | X of 30         |
 * | hearts_100     | Heart Collector       | 100 hearts earned (both players)            | X of 100        |
 * | hearts_500     | Heart Hoard           | 500 hearts earned (both players)            | X of 500        |
 * | tasks_10       | Task Tackler          | 10 daily tasks claimed (both players)       | X of 10         |
 * | challenge_5    | Daily Challenger      | 5 daily challenges claimed (both players)   | X of 5          |
 * | treat_1        | Sweet Treat           | 1 treat completed                           | X of 1          |
 * | dare_1         | Dare Devil            | 1 dare completed                            | X of 1          |
 *
 * Deliberately NOT achievements (the stats do not support them):
 * bot wins (no lifetime bot-win count exists — only the last 10
 * matches are exposed), win streaks / consecutive wins (no
 * win-sequence data), and anything about XP (no XP is banked yet —
 * that is Fix 2).
 */
object Achievements {

    /** How many hearts-transaction rows to read per profile when totalling earnings. */
    const val TRANSACTION_HISTORY_LIMIT = 5000

    /** The achievement list always has exactly this many entries. */
    const val COUNT = 24

    /**
     * One achievement as shown on Profile / Stats. [progressText] is
     * always "X of Y" (current capped at the target, so it never
     * reads "12 of 10"); a single-event achievement reads "1 of 1"
     * once unlocked and "0 of 1" before that.
     */
    data class Achievement(
        val id: String,
        val title: String,
        val description: String,
        val achieved: Boolean,
        val progressText: String,
    )

    /** Every stat an achievement rule reads. All counts are pair totals. */
    data class Stats(
        val totalGames: Int = 0,
        val winsOne: Int = 0,
        val winsTwo: Int = 0,
        val draws: Int = 0,
        /** Combined Quiz Duel wins (both players). */
        val quizWins: Int = 0,
        /** Number of different games played at least once (max 16). */
        val distinctGames: Int = 0,
        /** Longest streak ever, in days (never regresses). */
        val longestStreakDays: Int = 0,
        /** Hearts earned by both players (positive transactions only). */
        val heartsEarned: Int = 0,
        /** Daily tasks claimed by both players (all time). */
        val dailyTasksClaimed: Int = 0,
        /** Daily challenges claimed by both players (all time). */
        val dailyChallengesClaimed: Int = 0,
        /** Treats with status DONE. */
        val treatsCompleted: Int = 0,
        /** Dares with status COMPLETED. */
        val daresCompleted: Int = 0,
    )

    /**
     * Daily-task claims in a hearts-ledger reason list. Server rows
     * carry "daily_task:<id>:<date>"; offline rows written before
     * Phase 3 (programme v2) carry the bare "daily_task". Counting
     * only the bare reason — as StatsViewModel used to — made the
     * task/challenge achievements permanently 0 in Supabase mode.
     * The all-tasks bonus reason ("daily_all_tasks_bonus[:<date>]")
     * is not a task claim and never counts here.
     */
    fun countDailyTaskClaims(reasons: List<String>): Int =
        reasons.count { it == REASON_DAILY_TASK || it.startsWith("$REASON_DAILY_TASK:") }

    /** Daily-challenge claims; same bare/server reason shapes as [countDailyTaskClaims]. */
    fun countDailyChallengeClaims(reasons: List<String>): Int =
        reasons.count {
            it == REASON_DAILY_CHALLENGE || it.startsWith("$REASON_DAILY_CHALLENGE:")
        }

    private fun progress(current: Int, target: Int): String =
        "${current.coerceIn(0, target)} of $target"

    private fun achievement(
        id: String,
        title: String,
        description: String,
        current: Int,
        target: Int,
    ): Achievement = Achievement(
        id = id,
        title = title,
        description = description,
        achieved = current >= target,
        progressText = progress(current, target),
    )

    /**
     * Evaluates all 24 achievements from [stats]. Pure: no I/O, no
     * Android, no clock — unit-tested at every boundary in
     * AchievementsTest.
     */
    fun evaluate(stats: Stats): List<Achievement> {
        val totalWins = stats.winsOne + stats.winsTwo
        val maxWinsOnePlayer = maxOf(stats.winsOne, stats.winsTwo)
        return listOf(
            achievement(
                id = "first_game",
                title = "First Game",
                description = "Finish your first DuoPlay match together.",
                current = stats.totalGames,
                target = 1,
            ),
            achievement(
                id = "games_10",
                title = "Warming Up",
                description = "Finish 10 matches together.",
                current = stats.totalGames,
                target = 10,
            ),
            achievement(
                id = "games_50",
                title = "Seasoned Duo",
                description = "Finish 50 matches together.",
                current = stats.totalGames,
                target = 50,
            ),
            achievement(
                id = "games_100",
                title = "Century Club",
                description = "Finish 100 matches together.",
                current = stats.totalGames,
                target = 100,
            ),
            achievement(
                id = "first_win",
                title = "First Win",
                description = "Win your first match.",
                current = totalWins,
                target = 1,
            ),
            achievement(
                id = "wins_10",
                title = "Double Digits",
                description = "Win 10 matches between you.",
                current = totalWins,
                target = 10,
            ),
            achievement(
                id = "wins_25",
                title = "Unstoppable Duo",
                description = "Win 25 matches between you.",
                current = totalWins,
                target = 25,
            ),
            achievement(
                id = "wins_one_5",
                title = "5 Wins by One Player",
                description = "One player reaches 5 total wins.",
                current = maxWinsOnePlayer,
                target = 5,
            ),
            achievement(
                id = "draw_1",
                title = "Honours Even",
                description = "Finish a match as a draw.",
                current = stats.draws,
                target = 1,
            ),
            achievement(
                id = "draw_5",
                title = "Draw Master",
                description = "Finish 5 matches as draws.",
                current = stats.draws,
                target = 5,
            ),
            achievement(
                id = "quiz_3",
                title = "Quiz Champions",
                description = "Win 3 Quiz Duel matches between you.",
                current = stats.quizWins,
                target = 3,
            ),
            achievement(
                id = "quiz_10",
                title = "Quiz Masters",
                description = "Win 10 Quiz Duel matches between you.",
                current = stats.quizWins,
                target = 10,
            ),
            achievement(
                id = "tried_8",
                title = "Half the Shelf",
                description = "Play 8 different games at least once.",
                current = stats.distinctGames,
                target = 8,
            ),
            achievement(
                id = "tried_all",
                title = "Tried Every Game",
                description = "Play all 16 games at least once.",
                current = stats.distinctGames,
                target = 16,
            ),
            Achievement(
                id = "evenly_matched",
                title = "Evenly Matched",
                description = "Play 10 games with at least 3 wins each.",
                achieved = stats.totalGames >= 10 &&
                    stats.winsOne >= 3 && stats.winsTwo >= 3,
                // Progress counts the games; the 3-wins-each half is
                // in the description, so the text never over-promises.
                progressText = progress(stats.totalGames, 10),
            ),
            achievement(
                id = "streak_5",
                title = "5 Day Streak",
                description = "Keep a 5 day play streak.",
                current = stats.longestStreakDays,
                target = 5,
            ),
            achievement(
                id = "streak_14",
                title = "14 Day Streak",
                description = "Keep a 14 day play streak.",
                current = stats.longestStreakDays,
                target = 14,
            ),
            achievement(
                id = "streak_30",
                title = "30 Day Streak",
                description = "Keep a 30 day play streak.",
                current = stats.longestStreakDays,
                target = 30,
            ),
            achievement(
                id = "hearts_100",
                title = "Heart Collector",
                description = "Earn 100 hearts between you.",
                current = stats.heartsEarned,
                target = 100,
            ),
            achievement(
                id = "hearts_500",
                title = "Heart Hoard",
                description = "Earn 500 hearts between you.",
                current = stats.heartsEarned,
                target = 500,
            ),
            achievement(
                id = "tasks_10",
                title = "Task Tackler",
                description = "Claim 10 daily tasks between you.",
                current = stats.dailyTasksClaimed,
                target = 10,
            ),
            achievement(
                id = "challenge_5",
                title = "Daily Challenger",
                description = "Claim 5 daily challenges between you.",
                current = stats.dailyChallengesClaimed,
                target = 5,
            ),
            achievement(
                id = "treat_1",
                title = "Sweet Treat",
                description = "Complete a treat for each other.",
                current = stats.treatsCompleted,
                target = 1,
            ),
            achievement(
                id = "dare_1",
                title = "Dare Devil",
                description = "Complete a dare from your partner.",
                current = stats.daresCompleted,
                target = 1,
            ),
        )
    }
}
