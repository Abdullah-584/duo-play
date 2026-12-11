package com.duoplay.app.domain.engine

import com.duoplay.app.domain.model.PlayerId

/**
 * Player-slot and turn-order derivation for online matches. Pure Kotlin,
 * no Android or Supabase imports, so it is unit-tested with standalone
 * kotlinc + JUnit.
 *
 * The one rule everything else depends on: the inviter (pair.playerOneId)
 * is slot ONE and the joiner (pair.playerTwoId) is slot TWO, on BOTH
 * devices, derived from the pair — never from local state and never from
 * "I am player one". A phone that rejoins a match mid-game derives the
 * same slot again from the same pair, and a game started from either
 * phone assigns the same slots, because the pair is the same on both
 * sides.
 *
 * Strict games alternate turns by sequence parity from the starting
 * player (always slot ONE): even sequences belong to the starting
 * player, odd sequences to the other player. The "other player" here is
 * the other player relative to the STARTING player, not relative to
 * this device — that distinction is the whole point of
 * [expectedPlayerForSequence]. The previous GameViewModel code used
 * "the partner relative to me" for odd sequences, which is correct on
 * the inviter's phone (my partner is TWO) but wrong on the joiner's
 * phone (my partner is ONE): the joiner's own moves at odd sequences
 * were rejected as WRONG_PLAYER, so the joiner could never move in a
 * strict game (Tic Tac Toe, Connect Four, Gomoku) even though the turn
 * indicator — which is driven by last-move parity, not by this
 * function — correctly said it was their turn. Fixed here by deriving
 * the odd-sequence player from the starting player.
 */
object OnlinePlayerSlots {

    /**
     * This device's slot in the match: ONE when [myId] is the pair's
     * player one, TWO otherwise (including an id that matches neither
     * — a device that is not player one cannot be player one).
     */
    fun slotForPlayer(myId: String, playerOneId: String, playerTwoId: String): PlayerId =
        if (myId == playerOneId) PlayerId.ONE else PlayerId.TWO

    /** The player who is not [playerId]: the other slot of the pair. */
    fun otherPlayerId(playerId: String, playerOneId: String, playerTwoId: String): String =
        if (playerId == playerOneId) playerTwoId else playerOneId

    /**
     * The player whose turn it is for [sequence] in a strict game:
     * even sequences belong to [startingPlayerId], odd sequences to
     * [otherPlayerId] (the player who does not start). Both devices
     * must pass the same starting/other ids, so both agree on every
     * sequence — the caller's device is irrelevant.
     */
    fun expectedPlayerForSequence(
        sequence: Int,
        startingPlayerId: String,
        otherPlayerId: String,
    ): String =
        if (sequence % 2 == 0) startingPlayerId else otherPlayerId
}
