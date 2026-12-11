package com.duoplay.app.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * One live move in an online match, stored in the public.moves table.
 *
 * [moveJson] is the game-specific payload as a JSON string, for example
 * `{"cell":4}` for Tic Tac Toe. Each game defines its own payload shape
 * (see the engine's moveToJson / moveFromJson helpers); the transport
 * never interprets it. [sequence] orders moves within a match starting
 * at 0; [OnlineMatchSync] enforces that order on the receiving side.
 * [playerId] is the profile id of the player who made the move.
 */
@Serializable
data class LiveMove(
    @SerialName("id")
    val id: String,
    @SerialName("match_id")
    val matchId: String,
    @SerialName("pair_id")
    val pairId: String,
    @SerialName("player_id")
    val playerId: String,
    @SerialName("move_json")
    val moveJson: String,
    @SerialName("sequence")
    val sequence: Int,
    @SerialName("created_at_epoch_ms")
    val createdAtEpochMs: Long = 0L,
)
