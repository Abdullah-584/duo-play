package com.duoplay.app.sync

import com.duoplay.app.data.repository.LocalLiveMatchRepository
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.LiveMove
import com.duoplay.app.domain.model.MatchRecord
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 2 semantics of the local live-match repository: resume info,
 * start-new, idempotent finish, range reads, presence, invite. */
class LocalLiveMatchPhase2Test {

    private fun record() = MatchRecord(
        id = "template",
        pairId = "pair-1",
        gameType = GameType.TIC_TAC_TOE,
        playedAtEpochMs = 1_000L,
        mode = GameMode.ONLINE,
    )

    private fun move(id: String, matchId: String, sequence: Int, playerId: String = "player-one") =
        LiveMove(id, matchId, "pair-1", playerId, """{"cell":$sequence}""", sequence, 1_000L + sequence)

    @Test
    fun freshCreateIsNotResumedThenRejoinResumesWithMoveCount() = runBlocking {
        val repo = LocalLiveMatchRepository()
        val fresh = repo.createOnlineMatch(record()).getOrThrow()
        assertFalse(fresh.resumed)
        assertEquals(0, fresh.moveCount)
        repo.sendMove(move("a", fresh.matchId, 0))
        repo.sendMove(move("b", fresh.matchId, 1, "player-two"))
        val rejoined = repo.createOnlineMatch(record()).getOrThrow()
        assertEquals(fresh.matchId, rejoined.matchId)
        assertTrue(rejoined.resumed)
        assertEquals(2, rejoined.moveCount)
    }

    @Test
    fun startNewAbandonsCurrentAndCreatesFresh() = runBlocking {
        val repo = LocalLiveMatchRepository()
        val first = repo.createOnlineMatch(record()).getOrThrow()
        repo.sendMove(move("a", first.matchId, 0))
        val fresh = repo.startNewOnlineMatch(record()).getOrThrow()
        assertNotEquals(first.matchId, fresh.matchId)
        assertFalse(fresh.resumed)
        assertEquals(0, fresh.moveCount)
        assertTrue(repo.movesFor(fresh.matchId).isEmpty())
        // The abandoned match keeps its moves for replay.
        assertEquals(1, repo.movesFor(first.matchId).size)
        // And create now rejoins the fresh one.
        assertEquals(fresh.matchId, repo.createOnlineMatch(record()).getOrThrow().matchId)
    }

    @Test
    fun finishIsIdempotentFirstResultWins() = runBlocking {
        val repo = LocalLiveMatchRepository()
        val info = repo.createOnlineMatch(record()).getOrThrow()
        repo.sendMove(move("a", info.matchId, 0))
        val first = repo.finishOnlineMatch(info.matchId, "player-one", 3, 1).getOrThrow()
        assertEquals("finished", first.status)
        assertFalse(first.alreadyFinished)
        // Second phone, different local scores: stored result returned.
        val second = repo.finishOnlineMatch(info.matchId, "player-two", 0, 9).getOrThrow()
        assertTrue(second.alreadyFinished)
        assertEquals("player-one", second.winnerId)
        assertEquals(3, second.scoreOne)
        assertEquals(1, second.scoreTwo)
        // After finish, create starts a fresh match (rematch).
        val rematch = repo.createOnlineMatch(record()).getOrThrow()
        assertNotEquals(info.matchId, rematch.matchId)
        assertFalse(rematch.resumed)
    }

    @Test
    fun finishAbandonedWithMovesStillRecords() = runBlocking {
        val repo = LocalLiveMatchRepository()
        val info = repo.createOnlineMatch(record()).getOrThrow()
        repo.sendMove(move("a", info.matchId, 0))
        repo.endOnlineMatch(info.matchId)
        val finish = repo.finishOnlineMatch(info.matchId, "player-one", 2, 0).getOrThrow()
        assertEquals("finished", finish.status)
        assertFalse(finish.alreadyFinished)
    }

    @Test
    fun finishAbandonedWithoutMovesRecordsNothing() = runBlocking {
        val repo = LocalLiveMatchRepository()
        val info = repo.createOnlineMatch(record()).getOrThrow()
        repo.endOnlineMatch(info.matchId)
        val finish = repo.finishOnlineMatch(info.matchId, "player-one", 2, 0).getOrThrow()
        assertEquals("abandoned", finish.status)
        assertTrue(finish.alreadyFinished)
        assertNull(finish.winnerId)
    }

    @Test
    fun movesSinceReturnsOnlyTheRange() = runBlocking {
        val repo = LocalLiveMatchRepository()
        val info = repo.createOnlineMatch(record()).getOrThrow()
        repo.sendMove(move("a", info.matchId, 0))
        repo.sendMove(move("b", info.matchId, 1, "player-two"))
        repo.sendMove(move("c", info.matchId, 2))
        assertEquals(
            listOf("b", "c"),
            repo.movesSince(info.matchId, 0).getOrThrow().map { it.id },
        )
        assertEquals(3, repo.movesSince(info.matchId, -1).getOrThrow().size)
        assertTrue(repo.movesSince(info.matchId, 2).getOrThrow().isEmpty())
    }

    @Test
    fun duplicateSendIsSuccessAndStoredOnce() = runBlocking {
        val repo = LocalLiveMatchRepository()
        val info = repo.createOnlineMatch(record()).getOrThrow()
        assertTrue(repo.sendMove(move("a", info.matchId, 0)).isSuccess)
        assertTrue(repo.sendMove(move("a", info.matchId, 0)).isSuccess)
        assertEquals(1, repo.movesFor(info.matchId).size)
    }

    @Test
    fun serverTimeAndPresence() = runBlocking {
        val repo = LocalLiveMatchRepository()
        val before = System.currentTimeMillis()
        val serverMs = repo.serverTimeMs().getOrThrow()
        assertTrue(serverMs in before..System.currentTimeMillis())
        assertTrue(withTimeout(5_000) { repo.observeMatchPresence("m", "player-two").first() })
    }

    @Test
    fun inviteShowsActiveMatchAndClearsOnFinish() = runBlocking {
        val repo = LocalLiveMatchRepository()
        assertNull(repo.observeActiveMatchInvite("pair-1").first())
        val info = repo.createOnlineMatch(record()).getOrThrow()
        val invite = repo.observeActiveMatchInvite("pair-1").first()
        assertEquals(info.matchId, invite?.matchId)
        assertEquals(GameType.TIC_TAC_TOE, invite?.gameType)
        repo.sendMove(move("a", info.matchId, 0))
        repo.finishOnlineMatch(info.matchId, "player-one", 1, 0)
        assertNull(repo.observeActiveMatchInvite("pair-1").first())
    }

    @Test
    fun observeMovesCallsOnSubscribedAfterStoredMoves() = runBlocking {
        withTimeout(5_000) {
            val repo = LocalLiveMatchRepository()
            val info = repo.createOnlineMatch(record()).getOrThrow()
            repo.sendMove(move("a", info.matchId, 0))
            var subscribed = false
            val deferred = async {
                repo.observeMoves(info.matchId, onSubscribed = { subscribed = true })
                    .take(2).toList()
            }
            delay(100)
            assertTrue(subscribed)
            repo.sendMove(move("b", info.matchId, 1, "player-two"))
            assertEquals(listOf("a", "b"), deferred.await().map { it.id })
        }
    }
}
