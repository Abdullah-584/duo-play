package com.duoplay.app.core.util

import com.duoplay.app.domain.model.ChatMessage
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Decoding one `public.messages` row from a Realtime payload
 * (Phase 2 item 6/11: incremental realtime instead of re-selecting
 * the table on every insert). Pure Kotlin over
 * kotlinx-serialization-json, so it is unit-tested standalone.
 *
 * The payload record is the raw row: `id`, `pair_id`, `sender_id`,
 * `text`, `reaction`, `sent_at_epoch_ms`. Two fields need care:
 * - `sender_id` is nullable in the schema (`on delete set null`), so
 *   a message whose sender deleted their account arrives with a null
 *   sender; it decodes to an empty sender id (shown as the partner's
 *   side, never as "mine") instead of failing the whole decode.
 * - `sent_at_epoch_ms` is a bigint; PostgREST/Realtime may deliver it
 *   as a JSON number or a JSON string depending on the path, so both
 *   are accepted.
 *
 * Returns null when a required field (id, pair, text, sent time) is
 * missing or malformed — the caller treats that as a decode failure
 * and backfills from the table instead of dropping the message.
 */
object ChatMessageJson {

    fun decodeRecord(record: JsonObject): ChatMessage? {
        val id = record.stringField("id")?.takeIf { it.isNotBlank() } ?: return null
        val pairId = record.stringField("pair_id")?.takeIf { it.isNotBlank() } ?: return null
        val text = record.stringField("text") ?: return null
        val sentAt = record.longField("sent_at_epoch_ms") ?: return null
        return ChatMessage(
            id = id,
            pairId = pairId,
            senderId = record.stringField("sender_id").orEmpty(),
            text = text,
            reaction = record.stringField("reaction"),
            sentAtEpochMs = sentAt,
        )
    }

    private fun JsonObject.stringField(name: String): String? =
        (this[name] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.longField(name: String): Long? {
        val primitive = this[name] as? JsonPrimitive ?: return null
        return primitive.longOrNull ?: primitive.contentOrNull?.toLongOrNull()
    }

    /**
     * True when a send failure is really "this id is already stored":
     * the retry of an ambiguous send (the first attempt landed but
     * the response was lost) hits the messages primary key. That is
     * success, not an error — the message is on the server exactly
     * once. Matches the Postgres unique-violation SQLSTATE (23505)
     * and the PostgREST wording, case-insensitively.
     */
    fun isDuplicateKeyError(error: Throwable?): Boolean {
        val message = error?.message?.lowercase() ?: return false
        return "23505" in message ||
            "duplicate key" in message ||
            "messages_pkey" in message
    }
}
