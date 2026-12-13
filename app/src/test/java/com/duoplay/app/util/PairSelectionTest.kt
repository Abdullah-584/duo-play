package com.duoplay.app.util

import com.duoplay.app.core.util.PairSelection
import com.duoplay.app.domain.model.Pair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * "My pair" selection when the user belongs to more than one pair
 * row (Phase 3 item 5): unpair archives instead of deleting, so a
 * re-paired user has an archived row AND a live row. The live one
 * must win; with no live pair the latest archived one is the
 * history pair.
 */
class PairSelectionTest {

    private fun pair(
        id: String,
        createdAt: Long,
        archivedAt: Long? = null,
    ) = Pair(
        id = id,
        playerOneId = "me",
        playerTwoId = "partner-$id",
        inviteCode = "CODE$id",
        createdAtEpochMs = createdAt,
        archivedAtEpochMs = archivedAt,
    )

    @Test
    fun `no rows means no pair`() {
        assertNull(PairSelection.chooseMyPair(emptyList()))
    }

    @Test
    fun `single live pair is chosen`() {
        val live = pair("a", createdAt = 100)
        assertEquals(live, PairSelection.chooseMyPair(listOf(live)))
    }

    @Test
    fun `single archived pair is chosen for history`() {
        val archived = pair("a", createdAt = 100, archivedAt = 200)
        assertEquals(archived, PairSelection.chooseMyPair(listOf(archived)))
    }

    @Test
    fun `live pair wins over an older archived pair`() {
        val archived = pair("old", createdAt = 100, archivedAt = 200)
        val live = pair("new", createdAt = 300)
        assertEquals(live, PairSelection.chooseMyPair(listOf(archived, live)))
        assertEquals(live, PairSelection.chooseMyPair(listOf(live, archived)))
    }

    @Test
    fun `live pair wins even when the archived row is newer`() {
        // Clock skew / backfilled rows must not resurrect an archived
        // pair over the live one.
        val live = pair("live", createdAt = 100)
        val archived = pair("archived", createdAt = 999, archivedAt = 1000)
        assertEquals(live, PairSelection.chooseMyPair(listOf(archived, live)))
    }

    @Test
    fun `latest archived pair wins when none is live`() {
        val older = pair("older", createdAt = 100, archivedAt = 200)
        val newer = pair("newer", createdAt = 300, archivedAt = 400)
        assertEquals(newer, PairSelection.chooseMyPair(listOf(older, newer)))
        assertEquals(newer, PairSelection.chooseMyPair(listOf(newer, older)))
    }

    @Test
    fun `latest live pair wins if data somehow has two`() {
        val older = pair("older", createdAt = 100)
        val newer = pair("newer", createdAt = 300)
        assertEquals(newer, PairSelection.chooseMyPair(listOf(older, newer)))
    }
}
