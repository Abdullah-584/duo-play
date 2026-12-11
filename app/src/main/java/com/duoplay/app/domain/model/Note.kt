package com.duoplay.app.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** One item of a checklist note. */
@Serializable
data class ChecklistItem(
    @SerialName("text")
    val text: String,
    @SerialName("done")
    val done: Boolean = false,
)

/**
 * A shared note between the two players of a pair. When [isChecklist] is
 * true the body is secondary and [checklistItems] carries the content.
 * [reminderEpochMs] is null when no reminder is set.
 */
@Serializable
data class Note(
    @SerialName("id")
    val id: String,
    @SerialName("pair_id")
    val pairId: String,
    @SerialName("author_id")
    val authorId: String,
    @SerialName("title")
    val title: String = "",
    @SerialName("body")
    val body: String = "",
    @SerialName("is_pinned")
    val isPinned: Boolean = false,
    @SerialName("is_checklist")
    val isChecklist: Boolean = false,
    @SerialName("checklist_items")
    val checklistItems: List<ChecklistItem> = emptyList(),
    @SerialName("reminder_epoch_ms")
    val reminderEpochMs: Long? = null,
    @SerialName("created_at_epoch_ms")
    val createdAtEpochMs: Long = 0L,
    @SerialName("updated_at_epoch_ms")
    val updatedAtEpochMs: Long = 0L,
)
