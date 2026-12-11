package com.duoplay.app.sync

import com.duoplay.app.domain.engine.OnlinePlayerSlots
import com.duoplay.app.domain.engine.OnlineSetup
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * Slot derivation and strict turn order for online matches (Phase 2
 * workstream 4). Regression coverage for the joiner bug: the old
 * GameViewModel used "the partner relative to me" for odd sequences,
 * which made the joiner's own moves at odd sequences reject as
 * WRONG_PLAYER even though the turn indicator said it was their turn.
 */
class OnlinePlayerSlotsTest {

    private val oneId = "player-one-uuid"
    private val twoId = "player-two-uuid"

    @Test
    fun `inviter is slot ONE and joiner is slot TWO`() {
        assertEquals(PlayerId.ONE, OnlinePlayerSlots.slotForPlayer(oneId, oneId, twoId))
        assertEquals(PlayerId.TWO, OnlinePlayerSlots.slotForPlayer(twoId, oneId, twoId))
    }

    @Test
    fun `unknown id is never slot ONE`() {
        assertEquals(PlayerId.TWO, OnlinePlayerSlots.slotForPlayer("someone-else", oneId, twoId))
    }

    @Test
    fun `otherPlayerId flips both ways`() {
        assertEquals(twoId, OnlinePlayerSlots.otherPlayerId(oneId, oneId, twoId))
        assertEquals(oneId, OnlinePlayerSlots.otherPlayerId(twoId, oneId, twoId))
    }

    @Test
    fun `strict turns alternate from the starting player`() {
        val other = OnlinePlayerSlots.otherPlayerId(oneId, oneId, twoId)
        assertEquals(oneId, OnlinePlayerSlots.expectedPlayerForSequence(0, oneId, other))
        assertEquals(twoId, OnlinePlayerSlots.expectedPlayerForSequence(1, oneId, other))
        assertEquals(oneId, OnlinePlayerSlots.expectedPlayerForSequence(2, oneId, other))
        assertEquals(twoId, OnlinePlayerSlots.expectedPlayerForSequence(7, oneId, other))
    }

    /**
     * The joiner-bug regression: both phones must agree on who moves
     * for every sequence. Each phone derives the non-starting player
     * from the STARTING player (ONE), never from itself: the old code
     * used "my partner" for odd sequences, which on the joiner's phone
     * is ONE — the wrong answer, and the reason the joiner's own moves
     * at odd sequences rejected as WRONG_PLAYER.
     */
    @Test
    fun `both phones agree on every sequence`() {
        // Inviter's phone: my id is player one.
        val inviterSlot = OnlinePlayerSlots.slotForPlayer(oneId, oneId, twoId)
        // Joiner's phone: my id is player two.
        val joinerSlot = OnlinePlayerSlots.slotForPlayer(twoId, oneId, twoId)
        assertEquals(PlayerId.ONE, inviterSlot)
        assertEquals(PlayerId.TWO, joinerSlot)
        // Both phones derive the non-starting player from the starting
        // player (ONE) — exactly what GameViewModel does — so both get TWO.
        val nonStartingOnInviter = OnlinePlayerSlots.otherPlayerId(oneId, oneId, twoId)
        val nonStartingOnJoiner = OnlinePlayerSlots.otherPlayerId(oneId, oneId, twoId)
        assertEquals(twoId, nonStartingOnInviter)
        assertEquals(twoId, nonStartingOnJoiner)
        for (sequence in 0..9) {
            val fromInviter = OnlinePlayerSlots.expectedPlayerForSequence(
                sequence, oneId, nonStartingOnInviter,
            )
            val fromJoiner = OnlinePlayerSlots.expectedPlayerForSequence(
                sequence, oneId, nonStartingOnJoiner,
            )
            assertEquals("sequence $sequence", fromInviter, fromJoiner)
            assertEquals(
                "sequence $sequence",
                if (sequence % 2 == 0) oneId else twoId,
                fromInviter,
            )
        }
        // The old derivation, for contrast: "my partner" on the
        // joiner's phone is ONE, which would have made sequence 1
        // expect ONE — the bug.
        val joinersPartner = OnlinePlayerSlots.otherPlayerId(twoId, oneId, twoId)
        assertEquals(oneId, joinersPartner)
        assertNotEquals(
            twoId,
            OnlinePlayerSlots.expectedPlayerForSequence(1, oneId, joinersPartner),
        )
    }

    @Test
    fun `joiner own move at odd sequence is expected`() {
        // The exact failing case: the joiner (TWO) moves at sequence 1.
        val expected = OnlinePlayerSlots.expectedPlayerForSequence(
            1, oneId, OnlinePlayerSlots.otherPlayerId(oneId, oneId, twoId),
        )
        assertEquals(twoId, expected)
    }

    @Test
    fun `same match id gives the same seed on two devices`() {
        val matchId = "550e8400-e29b-41d4-a716-446655440000"
        val seedOnPhoneA = OnlineSetup.seedForMatch(matchId)
        val seedOnPhoneB = OnlineSetup.seedForMatch(matchId)
        assertEquals(seedOnPhoneA, seedOnPhoneB)
    }

    @Test
    fun `different match ids give different seeds`() {
        val seedA = OnlineSetup.seedForMatch("match-a")
        val seedB = OnlineSetup.seedForMatch("match-b")
        assertNotEquals(seedA, seedB)
    }
}
