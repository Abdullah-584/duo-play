package com.duoplay.app.sync

import com.duoplay.app.data.repository.LocalLiveMatchRepository
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.LiveMove
import com.duoplay.app.domain.model.MatchRecord
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalLiveMatchRepositoryTest {

    private fun record(matchId: String) = MatchRecord(
        id = matchId,
        pairId = "pair-1",
        gameType = GameType.TIC_TAC_TOE,
        playedAtEpochMs = 1000L,
        mode = GameMode.ONLINE,
    )

    private fun move(id: String, matchId: String, sequence: Int, playerId: String) = LiveMove(
        id = id,
        matchId = matchId,
        pairId = "pair-1",
        playerId = playerId,
        moveJson = """{"cell":$sequence}""",
        sequence = sequence,
        createdAtEpochMs = 1000L + sequence,
    )

    @Test
    fun createSendAndReadBack() = runBlocking {
        val repo = LocalLiveMatchRepository()
        assertTrue(repo.createOnlineMatch(record("m1")).isSuccess)
        assertTrue(repo.sendMove(move("a", "m1", 0, "p1")).isSuccess)
        assertEquals(listOf(move("a", "m1", 0, "p1")), repo.movesFor("m1"))
    }

    @Test
    fun movesReturnedOldestSequenceFirst() = runBlocking {
        val repo = LocalLiveMatchRepository()
        repo.createOnlineMatch(record("m1"))
        repo.sendMove(move("c", "m1", 2, "p1"))
        repo.sendMove(move("a", "m1", 0, "p1"))
        repo.sendMove(move("b", "m1", 1, "p2"))
        assertEquals(
            listOf(
                move("a", "m1", 0, "p1"),
                move("b", "m1", 1, "p2"),
                move("c", "m1", 2, "p1"),
            ),
            repo.movesFor("m1"),
        )
    }

    @Test
    fun duplicateSendStoredOnce() = runBlocking {
        val repo = LocalLiveMatchRepository()
        repo.createOnlineMatch(record("m1"))
        repo.sendMove(move("a", "m1", 0, "p1"))
        repo.sendMove(move("a", "m1", 0, "p1"))
        assertEquals(1, repo.movesFor("m1").size)
    }

    @Test
    fun unknownMatchHasNoMoves() = runBlocking {
        val repo = LocalLiveMatchRepository()
        assertTrue(repo.movesFor("no-such-match").isEmpty())
    }

    @Test
    fun observeEmitsStoredThenLiveMoves() = runBlocking {
        withTimeout(5_000) {
            val repo = LocalLiveMatchRepository()
            repo.createOnlineMatch(record("m1"))
            repo.sendMove(move("a", "m1", 0, "p1"))
            val deferred = async { repo.observeMoves("m1").take(2).toList() }
            delay(100)
            repo.sendMove(move("b", "m1", 1, "p2"))
            assertEquals(
                listOf(move("a", "m1", 0, "p1"), move("b", "m1", 1, "p2")),
                deferred.await(),
            )
        }
    }

    @Test
    fun endOnlineMatchSucceeds() = runBlocking {
        val repo = LocalLiveMatchRepository()
        repo.createOnlineMatch(record("m1"))
        assertTrue(repo.endOnlineMatch("m1").isSuccess)
        assertTrue(repo.endOnlineMatch("no-such-match").isSuccess)
    }
}
