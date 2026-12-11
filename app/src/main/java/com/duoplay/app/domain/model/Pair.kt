package com.duoplay.app.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A pair of two players. Created when one player shares an invite code and
 * the other joins with it. [playerTwoId] is an empty string until the second
 * player joins; the Supabase row stores null for it until then.
 */
@Serializable
data class Pair(
    @SerialName("id")
    val id: String,
    @SerialName("player_one_id")
    val playerOneId: String,
    @SerialName("player_two_id")
    val playerTwoId: String = "",
    @SerialName("invite_code")
    val inviteCode: String,
    @SerialName("created_at_epoch_ms")
    val createdAtEpochMs: Long = 0L,
    @SerialName("streak_days")
    val streakDays: Int = 0,
    @SerialName("last_played_date")
    val lastPlayedDate: String? = null,
)
