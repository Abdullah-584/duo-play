package com.duoplay.app.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A pair of two players. Created when one player shares an invite code and
 * the other joins with it. [playerTwoId] is an empty string until the second
 * player joins; the Supabase row stores null for it until then.
 *
 * [playerTwoDisplayName] is the second player's display name, set only by
 * the offline "add partner by name" flow (see LocalPairingRepository): the
 * Supabase pairs table has no such column, so online pairs leave it null
 * and the UI falls back to the "Player Two" label. It is a display value
 * only — never an id, and never sent to Supabase (the Supabase
 * implementation maps its own PairRow, not this class).
 */
@Serializable
data class Pair(
    @SerialName("id")
    val id: String,
    @SerialName("player_one_id")
    val playerOneId: String,
    @SerialName("player_two_id")
    val playerTwoId: String = "",
    @SerialName("player_two_display_name")
    val playerTwoDisplayName: String? = null,
    @SerialName("invite_code")
    val inviteCode: String,
    @SerialName("created_at_epoch_ms")
    val createdAtEpochMs: Long = 0L,
    @SerialName("streak_days")
    val streakDays: Int = 0,
    @SerialName("last_played_date")
    val lastPlayedDate: String? = null,
    /**
     * Epoch ms when the pair was archived by unpair (Phase 4), null
     * while the pair is active. An archived pair counts as unpaired
     * for new games, but its matches, messages and notes stay
     * readable — unpair archives instead of deleting.
     */
    @SerialName("archived_at_epoch_ms")
    val archivedAtEpochMs: Long? = null,
)
