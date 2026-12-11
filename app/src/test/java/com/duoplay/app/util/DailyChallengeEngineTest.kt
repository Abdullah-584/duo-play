package com.duoplay.app.util

import com.duoplay.app.core.util.DailyChallengeEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for DailyChallengeEngine. Pure JVM, no Android imports. */
class DailyChallengeEngineTest {

    @Test
    fun sameDate_sameChallenge() {
        val first = DailyChallengeEngine.challengeFor("2026-12-09")
        val second = DailyChallengeEngine.challengeFor("2026-12-09")
        assertEquals(first, second)
    }

    @Test
    fun sameDate_sameTasks() {
        val first = DailyChallengeEngine.tasksFor("2026-12-09")
        val second = DailyChallengeEngine.tasksFor("2026-12-09")
        assertEquals(first, second)
    }

    @Test
    fun differentDates_produceDifferentChallengesAcrossAMonth() {
        val titles = (1..30).map { day ->
            DailyChallengeEngine.challengeFor("2026-12-%02d".format(day)).title
        }.toSet()
        assertTrue("Expected more than one challenge title across 30 days, got $titles", titles.size > 1)
    }

    @Test
    fun differentDates_produceDifferentTaskSetsAcrossAMonth() {
        val taskSets = (1..30).map { day ->
            DailyChallengeEngine.tasksFor("2026-12-%02d".format(day)).map { it.taskType }.toSet()
        }.toSet()
        assertTrue(taskSets.size > 1)
    }

    @Test
    fun tasksFor_returnsExactlyThreeTasks() {
        for (day in 1..10) {
            val tasks = DailyChallengeEngine.tasksFor("2026-12-%02d".format(day))
            assertEquals(3, tasks.size)
        }
    }

    @Test
    fun tasksFor_taskIdsAreUniqueWithinADay() {
        val tasks = DailyChallengeEngine.tasksFor("2026-12-09")
        assertEquals(3, tasks.map { it.id }.toSet().size)
    }

    @Test
    fun tasksFor_taskTypesAreUniqueWithinADay() {
        val tasks = DailyChallengeEngine.tasksFor("2026-12-09")
        assertEquals(3, tasks.map { it.taskType }.toSet().size)
    }

    @Test
    fun challengeXpReward_isBetween50And150() {
        for (day in 1..30) {
            val xp = DailyChallengeEngine.challengeFor("2026-12-%02d".format(day)).xpReward
            assertTrue("xpReward $xp out of range for day $day", xp in 50..150)
        }
    }

    @Test
    fun taskXpReward_isBetween50And100() {
        for (day in 1..30) {
            for (task in DailyChallengeEngine.tasksFor("2026-12-%02d".format(day))) {
                assertTrue("task xpReward ${task.xpReward} out of range", task.xpReward in 50..100)
            }
        }
    }

    @Test
    fun challengeTarget_isPositive() {
        for (day in 1..30) {
            val challenge = DailyChallengeEngine.challengeFor("2026-12-%02d".format(day))
            assertTrue(challenge.targetCount > 0)
        }
    }

    @Test
    fun taskTargets_arePositive() {
        for (task in DailyChallengeEngine.tasksFor("2026-12-09")) {
            assertTrue(task.targetCount > 0)
        }
    }

    @Test
    fun challenge_startsWithZeroProgressAndNotDone() {
        val challenge = DailyChallengeEngine.challengeFor("2026-12-09")
        assertEquals(0, challenge.progress)
        assertFalse(challenge.isDone)
    }

    @Test
    fun tasks_startWithZeroProgressAndNotDone() {
        for (task in DailyChallengeEngine.tasksFor("2026-12-09")) {
            assertEquals(0, task.progress)
            assertFalse(task.isDone)
        }
    }

    @Test
    fun challengeId_containsTheDate() {
        val challenge = DailyChallengeEngine.challengeFor("2026-12-09")
        assertTrue(challenge.id.contains("2026-12-09"))
        assertEquals("2026-12-09", challenge.date)
    }

    @Test
    fun tasks_belongToTheRequestedDate() {
        for (task in DailyChallengeEngine.tasksFor("2026-12-09")) {
            assertEquals("2026-12-09", task.date)
            assertTrue(task.id.contains("2026-12-09"))
        }
    }

    @Test
    fun differentDates_canProduceDifferentChallenge() {
        val a = DailyChallengeEngine.challengeFor("2026-12-09")
        val b = DailyChallengeEngine.challengeFor("2026-12-10")
        assertNotEquals(a.id, b.id)
    }
}
