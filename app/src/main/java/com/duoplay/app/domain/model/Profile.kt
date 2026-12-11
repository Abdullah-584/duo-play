package com.duoplay.app.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A DuoPlay player profile. The [id] matches the Supabase auth user id when
 * the user is signed in, or a locally generated uuid in offline mode.
 */
@Serializable
data class Profile(
    @SerialName("id")
    val id: String,
    @SerialName("display_name")
    val displayName: String,
    @SerialName("avatar_initials")
    val avatarInitials: String,
    @SerialName("level")
    val level: Int = 1,
    @SerialName("xp")
    val xp: Int = 0,
    @SerialName("coins")
    val coins: Int = 0,
    @SerialName("hearts_balance")
    val heartsBalance: Int = 0,
    @SerialName("created_at_epoch_ms")
    val createdAtEpochMs: Long = 0L,
) {
    companion object {
        /** Two-letter initials derived from a display name, for the avatar circle. */
        fun initialsFor(displayName: String): String {
            val parts = displayName.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (parts.isEmpty()) return "DU"
            if (parts.size == 1) return parts[0].take(2).uppercase()
            return "${parts[0].first()}${parts[1].first()}".uppercase()
        }
    }
}
