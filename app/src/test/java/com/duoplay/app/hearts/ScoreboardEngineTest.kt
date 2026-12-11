package com.duoplay.app.hearts

import com.duoplay.app.domain.engine.ScoreboardEngine
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.Pair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScoreboardEngineTest {

    private val pair = Pair(id = "pair1", playerOneId = "p1", playerTwoId = "p2", inviteCode = "CODE")
    private val dayMs = 24L * 60L * 60L * 1000L

    private fun record(id: String, winnerId: String?, playedAt: Long = 1000L, mode: GameMode = GameMode.LOCAL): MatchRecord =
        MatchRecord(
            id = id,
            pairId = "pair1",
            gameType = GameType.TIC_TAC_TOE,
            winnerId = winnerId,
            playedAtEpochMs = playedAt,
            mode = mode,
        )

    private fun sampleRecords(): List<MatchRecord> = listOf(
        record("m1", "p1"),
        record("m2", "p1"),
        record("m3", "p2"),
        record("m4", null),
        record("m5", "p1"),
    )

    @Test
    fun playerScoreCountsWinsLossesDraws() {
        val score = ScoreboardEngine.playerScore(sampleRecords(), pair, "p1")
        assertEquals(3, score.wins)
        assertEquals(1, score.losses)
        assertEquals(1, score.draws)
        assertEquals(5, score.totalGames)
    }

    @Test
    fun playerScoreForSecondPlayer() {
        val score = ScoreboardEngine.playerScore(sampleRecords(), pair, "p2")
        assertEquals(1, score.wins)
        assertEquals(3, score.losses)
        assertEquals(1, score.draws)
        assertEquals(5, score.totalGames)
    }

    @Test
    fun playerScoreCountsSlotWinnersInLocalDemoPlay() {
        val records = listOf(record("m1", "ONE"), record("m2", "TWO"), record("m3", null))
        val score = ScoreboardEngine.playerScore(records, pair, "p1")
        assertEquals(1, score.wins)
        assertEquals(1, score.losses)
        assertEquals(1, score.draws)
    }

    @Test
    fun winRateIsWinsOverTotalGames() {
        val score = ScoreboardEngine.playerScore(sampleRecords(), pair, "p1")
        assertEquals(0.6f, score.winRate, 0.001f)
    }

    @Test
    fun winRateIsZeroWithNoGames() {
        val score = ScoreboardEngine.playerScore(emptyList(), pair, "p1")
        assertEquals(0, score.totalGames)
        assertEquals(0f, score.winRate, 0.001f)
        assertEquals(0, score.wins)
        assertEquals(0, score.losses)
        assertEquals(0, score.draws)
    }

    @Test
    fun heartsEarnedComesFromMapAndDefaultsToZero() {
        val score = ScoreboardEngine.playerScore(
            sampleRecords(), pair, "p1", mapOf("p1" to 42, "p2" to 17),
        )
        assertEquals(42, score.heartsEarned)
        val missing = ScoreboardEngine.playerScore(sampleRecords(), pair, "p1")
        assertEquals(0, missing.heartsEarned)
    }

    @Test
    fun leaderIsPlayerWithMostWins() {
        assertEquals("p1", ScoreboardEngine.leaderId(sampleRecords(), pair))
    }

    @Test
    fun leaderIsNullOnTie() {
        val records = listOf(record("m1", "p1"), record("m2", "p2"))
        assertNull(ScoreboardEngine.leaderId(records, pair))
    }

    @Test
    fun leaderIsNullWithNoGames() {
        assertNull(ScoreboardEngine.leaderId(emptyList(), pair))
    }

    @Test
    fun leaderFallsBackToSlotsWithoutPair() {
        val records = listOf(record("m1", "ONE"), record("m2", "ONE"), record("m3", "TWO"))
        assertEquals("ONE", ScoreboardEngine.leaderId(records, null))
    }

    @Test
    fun inPeriodFiltersByDays() {
        val now = 10L * dayMs
        val records = listOf(
            record("m1", "p1", playedAt = now),
            record("m2", "p1", playedAt = now - 6L * dayMs),
            record("m3", "p1", playedAt = now - 7L * dayMs),
            record("m4", "p1", playedAt = now - 8L * dayMs),
            record("m5", "p1", playedAt = now - 30L * dayMs),
        )
        val weekly = ScoreboardEngine.inPeriod(records, now, 7)
        assertEquals(listOf("m1", "m2", "m3"), weekly.map { it.id })
        val daily = ScoreboardEngine.inPeriod(records, now, 1)
        assertEquals(listOf("m1"), daily.map { it.id })
    }

    @Test
    fun heartsForRecordDelegatesToHeartsEngine() {
        assertEquals(10, ScoreboardEngine.heartsForRecord(record("m1", "p1"), "p1", pair))
        assertEquals(3, ScoreboardEngine.heartsForRecord(record("m2", null), "p1", pair))
        assertEquals(1, ScoreboardEngine.heartsForRecord(record("m3", "p2"), "p1", pair))
        assertEquals(5, ScoreboardEngine.heartsForRecord(record("m4", "p1", mode = GameMode.BOT), "p1", pair))
    }

    @Test
    fun heartsTotalsMatchMatchOutcomes() {
        val records = sampleRecords()
        val heartsP1 = records.sumOf { ScoreboardEngine.heartsForRecord(it, "p1", pair) }
        val heartsP2 = records.sumOf { ScoreboardEngine.heartsForRecord(it, "p2", pair) }
        assertEquals(10 + 10 + 1 + 3 + 10, heartsP1)
        assertEquals(1 + 1 + 10 + 3 + 1, heartsP2)
    }
}
