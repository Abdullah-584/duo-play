package com.duoplay.app.sync

import com.duoplay.app.data.repository.LocalLiveMatchRepository
import com.duoplay.app.domain.engine.OnlineMatchRecorder
import com.duoplay.app.domain.engine.OnlineSetup
import com.duoplay.app.domain.engine.ScoreboardEngine
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.LiveMove
import com.duoplay.app.domain.model.MATCH_STATUS_ABANDONED
import com.duoplay.app.domain.model.MATCH_STATUS_ACTIVE
import com.duoplay.app.domain.model.MATCH_STATUS_FINISHED
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.Pair
import com.duoplay.app.domain.model.headToHeadFrom
import com.duoplay.app.domain.model.perGameStatsFrom
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 2, workstream 3 — server pairing + shared online match, at the
 * level this VM can run: the [LocalLiveMatchRepository] mirrors the
 * server functions' contract (one active match per pair+game, same id
 * returned until it is ended), and the pure stats helpers count only
 * finished matches. The Supabase repositories cannot compile
 * standalone, so their rpc paths (join_pair, get_or_create_active_match,
 * end_match) need the first Gradle build on a PC plus the two-phone
 * manual checks in the README.
 */
class ServerMatchFlowTest {

    private val pair = Pair(
        id = "pair-1",
        playerOneId = "player-one",
        playerTwoId = "player-two",
        inviteCode = "ABC-123",
    )

    private fun record(matchId: String, gameType: GameType = GameType.TIC_TAC_TOE, pairId: String = "pair-1") =
        MatchRecord(
            id = matchId,
            pairId = pairId,
            gameType = gameType,
            playedAtEpochMs = 1000L,
            mode = GameMode.ONLINE,
        )

    private fun finishedRecord(
        id: String,
        winnerId: String?,
        status: String = MATCH_STATUS_FINISHED,
        gameType: GameType = GameType.TIC_TAC_TOE,
        scoreOne: Int = 1,
        scoreTwo: Int = 0,
    ) = MatchRecord(
        id = id,
        pairId = "pair-1",
        gameType = gameType,
        winnerId = winnerId,
        scoreOne = scoreOne,
        scoreTwo = scoreTwo,
        playedAtEpochMs = 2000L,
        mode = GameMode.ONLINE,
        status = status,
    )

    @Test
    fun createReturnsSameIdForSamePairAndGame() = runBlocking {
        val live = LocalLiveMatchRepository()
        // The two phones each pass their own client-generated template
        // id; the server (and the local mirror) ignores it and returns
        // the one active match id for the pair+game.
        val first = live.createOnlineMatch(record("client-uuid-phone-a")).getOrThrow().matchId
        val second = live.createOnlineMatch(record("client-uuid-phone-b")).getOrThrow().matchId
        assertEquals(first, second)
    }

    @Test
    fun createReturnsDifferentIdsForDifferentGames() = runBlocking {
        val live = LocalLiveMatchRepository()
        val ticTacToe = live.createOnlineMatch(record("m1", GameType.TIC_TAC_TOE)).getOrThrow().matchId
        val connectFour = live.createOnlineMatch(record("m2", GameType.CONNECT_FOUR)).getOrThrow().matchId
        assertNotEquals(ticTacToe, connectFour)
    }

    @Test
    fun createReturnsDifferentIdsForDifferentPairs() = runBlocking {
        val live = LocalLiveMatchRepository()
        val pairOne = live.createOnlineMatch(record("m1", pairId = "pair-1")).getOrThrow().matchId
        val pairTwo = live.createOnlineMatch(record("m2", pairId = "pair-2")).getOrThrow().matchId
        assertNotEquals(pairOne, pairTwo)
    }

    @Test
    fun endThenCreateReturnsNewId() = runBlocking {
        val live = LocalLiveMatchRepository()
        val first = live.createOnlineMatch(record("m1")).getOrThrow().matchId
        assertTrue(live.endOnlineMatch(first).isSuccess)
        val second = live.createOnlineMatch(record("m2")).getOrThrow().matchId
        assertNotEquals(first, second)
    }

    @Test
    fun endUnknownIdSucceeds() = runBlocking {
        val live = LocalLiveMatchRepository()
        assertTrue(live.endOnlineMatch("no-such-match").isSuccess)
    }

    /**
     * The rematch order GameViewModel uses: end the old match BEFORE
     * creating the new one, so the new create cannot rejoin the old
     * active match. The old match's moves stay readable for replay.
     */
    @Test
    fun rematchFlowEndsOldBeforeNew() = runBlocking {
        val live = LocalLiveMatchRepository()
        val oldId = live.createOnlineMatch(record("m1")).getOrThrow().matchId
        live.sendMove(
            LiveMove("move-a", oldId, "pair-1", "player-one", """{"cell":0}""", 0, 1000L),
        )
        assertTrue(live.endOnlineMatch(oldId).isSuccess)
        val newId = live.createOnlineMatch(record("m2")).getOrThrow().matchId
        assertNotEquals(oldId, newId)
        assertEquals(1, live.movesFor(oldId).size)
        assertTrue(live.movesFor(newId).isEmpty())
        // And the new match is the active one from here on.
        assertEquals(newId, live.createOnlineMatch(record("m3")).getOrThrow().matchId)
    }

    /**
     * Both phones derive the setup seed from the SAME server match id,
     * so they build the same board / question order. The seed is a
     * pure function of the id: the same id always gives the same seed.
     */
    @Test
    fun serverIdDrivesSeedDeterministically() = runBlocking {
        val live = LocalLiveMatchRepository()
        val id = live.createOnlineMatch(record("m1")).getOrThrow().matchId
        assertEquals(id, live.createOnlineMatch(record("m2")).getOrThrow().matchId)
        assertEquals(OnlineSetup.seedForMatch(id), OnlineSetup.seedForMatch(id))
        assertNotEquals(OnlineSetup.seedForMatch(id), OnlineSetup.seedForMatch("another-match-id"))
    }

    @Test
    fun movesUseReturnedServerId() = runBlocking {
        val live = LocalLiveMatchRepository()
        val serverId = live.createOnlineMatch(record("client-template-id")).getOrThrow().matchId
        assertNotEquals("client-template-id", serverId)
        live.sendMove(
            LiveMove("move-a", serverId, "pair-1", "player-one", """{"cell":0}""", 0, 1000L),
        )
        assertEquals(1, live.movesFor(serverId).size)
        assertTrue(live.movesFor("client-template-id").isEmpty())
    }

    @Test
    fun statsExcludeActiveAndAbandonedMatches() {
        val records = listOf(
            // Finished win for player one — the only row that counts.
            finishedRecord("f1", "player-one"),
            // Active start row: no result yet (null winner, 0-0).
            finishedRecord("a1", null, MATCH_STATUS_ACTIVE, scoreOne = 0, scoreTwo = 0),
            // Abandoned row that carries a winner anyway — still out.
            finishedRecord("b1", "player-one", MATCH_STATUS_ABANDONED),
            // Finished draw.
            finishedRecord("f2", null, MATCH_STATUS_FINISHED, scoreOne = 1, scoreTwo = 1),
        )
        val headToHead = headToHeadFrom(records, pair)
        assertEquals(2, headToHead.totalGames)
        assertEquals(1, headToHead.winsOne)
        assertEquals(0, headToHead.winsTwo)
        assertEquals(1, headToHead.draws)

        val perGame = perGameStatsFrom(records, pair)
        val ticTacToe = perGame.getValue(GameType.TIC_TAC_TOE)
        assertEquals(1, ticTacToe.winsOne)
        assertEquals(0, ticTacToe.winsTwo)
        assertEquals(1, ticTacToe.draws)
    }

    @Test
    fun scoreboardExcludesActiveAndAbandonedMatches() {
        val records = listOf(
            finishedRecord("f1", "player-one"),
            finishedRecord("a1", "player-two", MATCH_STATUS_ACTIVE),
            finishedRecord("b1", "player-two", MATCH_STATUS_ABANDONED),
        )
        val score = ScoreboardEngine.playerScore(records, pair, "player-one")
        assertEquals(1, score.wins)
        assertEquals(0, score.losses)
        assertEquals(0, score.draws)
        assertEquals(1, score.totalGames)
        assertEquals("player-one", ScoreboardEngine.leaderId(records, pair))
    }

    @Test
    fun matchRecordDefaultsToFinished() {
        // Records built without a status (every existing test and every
        // LOCAL/BOT insert) keep counting in stats.
        val record = MatchRecord(
            id = "m1",
            pairId = "pair-1",
            gameType = GameType.TIC_TAC_TOE,
            winnerId = "player-one",
            playedAtEpochMs = 1000L,
        )
        assertEquals(MATCH_STATUS_FINISHED, record.status)
        assertEquals(1, headToHeadFrom(listOf(record), pair).totalGames)
    }

    @Test
    fun onlineResultStillUpdatesTheStartRow() = runBlocking {
        // The one-row-per-game plan is unchanged by the server id: the
        // finished record takes the start row's (server) id.
        val live = LocalLiveMatchRepository()
        val serverId = live.createOnlineMatch(record("template")).getOrThrow().matchId
        val finished = finishedRecord("fresh-client-id", "player-one")
        val plan = OnlineMatchRecorder.planResult(finished, GameMode.ONLINE, serverId)
        assertTrue(plan.updateExisting)
        assertEquals(serverId, plan.record.id)
        assertNotNull(plan.record)
    }
}
