package com.duoplay.app.util

import com.duoplay.app.core.util.DailyChallengeEngine
import com.duoplay.app.domain.engine.EconomyServerRules
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Economy cutover (Phase 3, programme v2): the daily XP the engine
 * displays — and the claim path sends as p_xp — is the deterministic
 * FNV-derived amount migration_phase8 enforces server-side, not the
 * old Kotlin-Random draw Postgres cannot reproduce.
 */
class DailyXpCutoverTest {

    @Test
    fun challengeXpRewardIsTheDerivedAmount() {
        // Pinned vector (also pinned in EconomyClaimsPhase3Test).
        assertEquals(150, DailyChallengeEngine.challengeFor("2026-12-13").xpReward)
        assertEquals(80, DailyChallengeEngine.challengeFor("2026-12-14").xpReward)
        for (day in 1..28) {
            val date = "2027-02-" + day.toString().padStart(2, '0')
            assertEquals(
                EconomyServerRules.derivedDailyXpAmount("challenge", date),
                DailyChallengeEngine.challengeFor(date).xpReward,
            )
        }
    }

    @Test
    fun taskXpRewardsAreTheDerivedAmounts() {
        // Pinned vectors for 2026-12-13: tasks 50 / 100 / 90.
        assertEquals(
            listOf(50, 100, 90),
            DailyChallengeEngine.tasksFor("2026-12-13").map { it.xpReward },
        )
        for (day in 1..28) {
            val date = "2027-02-" + day.toString().padStart(2, '0')
            DailyChallengeEngine.tasksFor(date).forEachIndexed { index, task ->
                assertEquals(
                    EconomyServerRules.derivedDailyXpAmount(
                        "task:daily-$date-task-${index + 1}",
                        date,
                    ),
                    task.xpReward,
                )
                assertEquals("daily-$date-task-${index + 1}", task.id)
            }
        }
    }
}
