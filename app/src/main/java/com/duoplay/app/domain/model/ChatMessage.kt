package com.duoplay.app.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * One chat message between the two players of a pair. [reaction] is a short
 * text label from [REACTIONS] (never an emoji), or null when no reaction
 * has been set.
 */
@Serializable
data class ChatMessage(
    @SerialName("id")
    val id: String,
    @SerialName("pair_id")
    val pairId: String,
    @SerialName("sender_id")
    val senderId: String,
    @SerialName("text")
    val text: String,
    @SerialName("reaction")
    val reaction: String? = null,
    @SerialName("sent_at_epoch_ms")
    val sentAtEpochMs: Long = 0L,
) {
    companion object {
        /** The only reaction labels the app offers. */
        val REACTIONS: List<String> = listOf("Love it", "Nice move", "Rematch?", "Good game")
    }
}
