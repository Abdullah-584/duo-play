package com.duoplay.app.sync

import com.duoplay.app.data.repository.LocalLiveMatchRepository
import com.duoplay.app.domain.engine.OnlineMatchRecorder
import com.duoplay.app.domain.engine.ScoreboardEngine
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameStats
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.HeadToHeadStats
import com.duoplay.app.domain.model.LiveMove
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.Pair
import com.duoplay.app.domain.repository.MatchRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the online one-row-per-game fix at the logic level: the
 * decision helper ([OnlineMatchRecorder]) plus an in-memory
 * [MatchRepository] with the same upsert semantics as
 * LocalMatchRepository (replace the row with the same id, insert when
 * absent), driven through the same create-then-update flow the app
 * uses. The Room and Supabase repositories cannot compile standalone,
 * so their update paths are covered by the shared contract tested here
 * and need the first Gradle build on a PC.
 */
class OnlineMatchRecordTest {

    private val pair = Pair(
        id = "pair-1",
        playerOneId = "player-one",
        playerTwoId = "player-two",
        inviteCode = "ABC-123",
    )

    /**
     * In-memory MatchRepository mirroring LocalMatchRepository: both
     * recordMatch and updateMatchResult replace the row with the same
     * id, or append when there is none.
     */
    private class FakeMatchRepository : MatchRepository {
        val rows = mutableListOf<MatchRecord>()

        override suspend fun recordMatch(record: MatchRecord): Result<Unit> {
            upsert(record)
            return Result.success(Unit)
        }

        override suspend fun updateMatchResult(record: MatchRecord): Result<Unit> {
            upsert(record)
            return Result.success(Unit)
        }

        private fun upsert(record: MatchRecord) {
            rows.removeAll { it.id == record.id }
            rows.add(record)
        }

        override suspend fun recentMatches(pairId: String, limit: Int): Result<List<MatchRecord>> =
            Result.success(
                rows.filter { it.pairId == pairId }
                    .sortedByDescending { it.playedAtEpochMs }
                    .take(limit),
            )

        override suspend fun headToHead(pairId: String): Result<HeadToHeadStats> {
            val mine = rows.filter { it.pairId == pairId }
            return Result.success(HeadToHeadStats(
                winsOne = mine.count { it.winnerId == "player-one" },
                winsTwo = mine.count { it.winnerId == "player-two" },
                draws = mine.count { it.winnerId == null },
                totalGames = mine.size,
            ))
        }

        override suspend fun perGameStats(pairId: String): Result<Map<GameType, GameStats>> {
            val result = mutableMapOf<GameType, GameStats>()
            for (record in rows.filter { it.pairId == pairId }) {
                val current = result[record.gameType] ?: GameStats()
                result[record.gameType] = when (record.winnerId) {
                    "player-one" -> current.copy(winsOne = current.winsOne + 1)
                    "player-two" -> current.copy(winsTwo = current.winsTwo + 1)
                    else -> current.copy(draws = current.draws + 1)
                }
            }
            return Result.success(result)
        }
    }

    private fun startRecord(matchId: String) = MatchRecord(
        id = matchId,
        pairId = "pair-1",
        gameType = GameType.TIC_TAC_TOE,
        winnerId = null,
        scoreOne = 0,
        scoreTwo = 0,
        playedAtEpochMs = 1000L,
        mode = GameMode.ONLINE,
    )

    private fun finishedRecord(winnerId: String?, scoreOne: Int = 1, scoreTwo: Int = 0) =
        MatchRecord(
            id = "fresh-random-id",
            pairId = "pair-1",
            gameType = GameType.TIC_TAC_TOE,
            winnerId = winnerId,
            scoreOne = scoreOne,
            scoreTwo = scoreTwo,
            playedAtEpochMs = 2000L,
            mode = GameMode.ONLINE,
        )

    /** Runs the app's online flow: create the start row, then record the result. */
    private suspend fun playOnlineGame(
        matches: FakeMatchRepository,
        matchId: String,
        winnerId: String?,
        scoreOne: Int = 1,
        scoreTwo: Int = 0,
    ) {
        matches.recordMatch(startRecord(matchId))
        val finished = finishedRecord(winnerId, scoreOne, scoreTwo)
        val plan = OnlineMatchRecorder.planResult(finished, GameMode.ONLINE, matchId)
        assertTrue(plan.updateExisting)
        matches.updateMatchResult(plan.record)
    }

    @Test
    fun onlineGameWritesOneRow() = runBlocking {
        val matches = FakeMatchRepository()
        playOnlineGame(matches, "match-1", "player-one", 3, 1)
        assertEquals(1, matches.rows.size)
        val row = matches.rows.single()
        assertEquals("match-1", row.id)
        assertEquals("player-one", row.winnerId)
        assertEquals(3, row.scoreOne)
        assertEquals(1, row.scoreTwo)
        assertEquals(2000L, row.playedAtEpochMs)
        assertEquals(GameMode.ONLINE, row.mode)
    }

    @Test
    fun onlineWinCountsNoExtraDraw() = runBlocking {
        val matches = FakeMatchRepository()
        playOnlineGame(matches, "match-1", "player-one", 3, 1)
        val score = ScoreboardEngine.playerScore(matches.rows, pair, "player-one")
        assertEquals(1, score.wins)
        assertEquals(0, score.draws)
        assertEquals(0, score.losses)
        assertEquals(1, score.totalGames)
        assertEquals(1, matches.headToHead("pair-1").getOrThrow().totalGames)
        assertEquals(0, matches.headToHead("pair-1").getOrThrow().draws)
    }

    @Test
    fun onlineDrawCountsExactlyOneDraw() = runBlocking {
        val matches = FakeMatchRepository()
        playOnlineGame(matches, "match-1", null, 2, 2)
        val score = ScoreboardEngine.playerScore(matches.rows, pair, "player-one")
        assertEquals(1, score.draws)
        assertEquals(1, score.totalGames)
        assertEquals(1, matches.headToHead("pair-1").getOrThrow().draws)
    }

    @Test
    fun rematchCreatesOneRowPerGame() = runBlocking {
        val matches = FakeMatchRepository()
        playOnlineGame(matches, "match-1", "player-one", 3, 1)
        playOnlineGame(matches, "match-2", "player-two", 1, 3)
        assertEquals(2, matches.rows.size)
        assertEquals(listOf("match-1", "match-2"), matches.rows.map { it.id }.sorted())
        assertEquals("player-one", matches.rows.first { it.id == "match-1" }.winnerId)
        assertEquals("player-two", matches.rows.first { it.id == "match-2" }.winnerId)
        val headToHead = matches.headToHead("pair-1").getOrThrow()
        assertEquals(2, headToHead.totalGames)
        assertEquals(0, headToHead.draws)
        assertEquals(1, headToHead.winsOne)
        assertEquals(1, headToHead.winsTwo)
    }

    @Test
    fun updateResultTwiceKeepsOneRow() = runBlocking {
        val matches = FakeMatchRepository()
        playOnlineGame(matches, "match-1", "player-one", 3, 1)
        val finished = finishedRecord("player-one", 3, 1)
        val plan = OnlineMatchRecorder.planResult(finished, GameMode.ONLINE, "match-1")
        matches.updateMatchResult(plan.record)
        assertEquals(1, matches.rows.size)
    }

    @Test
    fun updateWithoutStartRowInsertsResult() = runBlocking {
        val matches = FakeMatchRepository()
        val finished = finishedRecord("player-two", 0, 2)
        val plan = OnlineMatchRecorder.planResult(finished, GameMode.ONLINE, "match-9")
        assertTrue(plan.updateExisting)
        assertEquals("match-9", plan.record.id)
        matches.updateMatchResult(plan.record)
        assertEquals(1, matches.rows.size)
        assertEquals("player-two", matches.rows.single().winnerId)
    }

    @Test
    fun onlineGameWithoutStartFallsBackToInsert() = runBlocking {
        val matches = FakeMatchRepository()
        val finished = finishedRecord("player-one", 2, 0)
        val plan = OnlineMatchRecorder.planResult(finished, GameMode.ONLINE, null)
        assertFalse(plan.updateExisting)
        assertEquals("fresh-random-id", plan.record.id)
        matches.recordMatch(plan.record)
        assertEquals(1, matches.rows.size)
        assertEquals("player-one", matches.rows.single().winnerId)
    }

    @Test
    fun localModeInsertsFreshRowEvenWithOnlineMatchId() = runBlocking {
        val matches = FakeMatchRepository()
        val finished = finishedRecord("player-one", 2, 0).copy(mode = GameMode.LOCAL)
        val plan = OnlineMatchRecorder.planResult(finished, GameMode.LOCAL, "match-1")
        assertFalse(plan.updateExisting)
        assertEquals("fresh-random-id", plan.record.id)
        matches.recordMatch(plan.record)
        assertEquals(1, matches.rows.size)
    }

    @Test
    fun botModeInsertsFreshRow() = runBlocking {
        val matches = FakeMatchRepository()
        val finished = finishedRecord("player-one", 2, 0).copy(mode = GameMode.BOT)
        val plan = OnlineMatchRecorder.planResult(finished, GameMode.BOT, null)
        assertFalse(plan.updateExisting)
        matches.recordMatch(plan.record)
        assertEquals(1, matches.rows.size)
        assertEquals(GameMode.BOT, matches.rows.single().mode)
    }

    @Test
    fun localAndBotGamesInsertOneRowEach() = runBlocking {
        val matches = FakeMatchRepository()
        matches.recordMatch(finishedRecord("player-one", 2, 0).copy(id = "local-1", mode = GameMode.LOCAL))
        matches.recordMatch(finishedRecord(null, 1, 1).copy(id = "bot-1", mode = GameMode.BOT))
        assertEquals(2, matches.rows.size)
        assertEquals(1, matches.headToHead("pair-1").getOrThrow().draws)
        assertEquals(1, matches.headToHead("pair-1").getOrThrow().winsOne)
    }

    @Test
    fun planKeepsFinishedFieldsAndReplacesOnlyId() {
        val finished = finishedRecord("player-two", 1, 4)
        val plan = OnlineMatchRecorder.planResult(finished, GameMode.ONLINE, "match-7")
        assertTrue(plan.updateExisting)
        assertEquals("match-7", plan.record.id)
        assertEquals("player-two", plan.record.winnerId)
        assertEquals(1, plan.record.scoreOne)
        assertEquals(4, plan.record.scoreTwo)
        assertEquals(2000L, plan.record.playedAtEpochMs)
        assertEquals("pair-1", plan.record.pairId)
        assertEquals(GameType.TIC_TAC_TOE, plan.record.gameType)
        assertEquals(GameMode.ONLINE, plan.record.mode)
    }

    @Test
    fun createOnlineMatchIsIdempotent() = runBlocking {
        val live = LocalLiveMatchRepository()
        assertTrue(live.createOnlineMatch(startRecord("m1")).isSuccess)
        assertTrue(live.createOnlineMatch(startRecord("m1")).isSuccess)
        assertTrue(
            live.sendMove(
                LiveMove(
                    id = "move-a",
                    matchId = "m1",
                    pairId = "pair-1",
                    playerId = "player-one",
                    moveJson = """{"cell":0}""",
                    sequence = 0,
                    createdAtEpochMs = 1000L,
                ),
            ).isSuccess,
        )
        assertTrue(live.createOnlineMatch(startRecord("m1")).isSuccess)
        assertEquals(1, live.movesFor("m1").size)
    }

    @Test
    fun createOnlineMatchTwiceKeepsMatchesSeparate() = runBlocking {
        val live = LocalLiveMatchRepository()
        live.createOnlineMatch(startRecord("m1"))
        live.createOnlineMatch(startRecord("m1"))
        live.createOnlineMatch(startRecord("m2"))
        val moveForM1 = LiveMove("a", "m1", "pair-1", "player-one", """{"cell":0}""", 0, 1000L)
        val moveForM2 = LiveMove("b", "m2", "pair-1", "player-two", """{"cell":1}""", 0, 1000L)
        live.sendMove(moveForM1)
        live.sendMove(moveForM2)
        assertEquals(listOf(moveForM1), live.movesFor("m1"))
        assertEquals(listOf(moveForM2), live.movesFor("m2"))
    }
}
