package com.duoplay.app.domain.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * The shared setup for one online match, decoded from a setup envelope.
 * [seed] is the deterministic seed both devices derive from the match id;
 * engines that shuffle or deal (Memory Match, Bingo, Quiz Duel, Word Duel,
 * Hangman) seed their random source with it so both devices build the
 * same board, card or question order. [extraJson] holds any extra setup
 * fields as a JSON object string (for example `{"boardSize":5}`), or null
 * when the envelope carried none.
 */
data class SetupEnvelope(
    val seed: Long,
    val extraJson: String? = null,
)

/**
 * Deterministic setup for online matches. Pure Kotlin, no Android or
 * Supabase imports, so it compiles standalone.
 *
 * Both devices must derive the same seed from the same match id. The
 * seed is the FNV-1a 64-bit hash of the match id's UTF-8 bytes — a fixed
 * algorithm with no platform dependence. It is deliberately not
 * [String.hashCode] (which is stable on the JVM but is not a contract
 * other platforms keep) and not [kotlin.random.Random] (which is not
 * deterministic across devices). A match id is unique per match, so two
 * different matches get different seeds; a rematch uses a fresh match id
 * and therefore a fresh seed.
 *
 * The setup envelope is a JSON object with exactly two required fields,
 * `type` (always `"setup"`) and `seed` (a JSON number), plus any extra
 * fields the game needs, passed through as JSON:
 * `{"type":"setup","seed":123456789,"boardSize":5}`. The first move of a
 * match (sequence 0) may carry this envelope as its moveJson, or the
 * screen may send it as a dedicated setup move before play starts; the
 * transport never interprets it.
 */
object OnlineSetup {

    /** FNV-1a 64-bit offset basis. */
    private const val FNV_OFFSET_BASIS: Long = -3750763034362895579L // 0xcbf29ce484222325

    /** FNV-1a 64-bit prime. */
    private const val FNV_PRIME: Long = 1099511628211L // 0x100000001b3

    /**
     * Derives the deterministic seed for [matchId]. The same match id
     * always gives the same seed on every device; different match ids
     * give different seeds in practice (FNV-1a collisions are possible
     * in theory, as with any 64-bit hash, but are not expected for the
     * short ids used here).
     */
    fun seedForMatch(matchId: String): Long {
        var hash = FNV_OFFSET_BASIS
        for (byte in matchId.toByteArray(Charsets.UTF_8)) {
            hash = hash xor (byte.toLong() and 0xFFL)
            hash *= FNV_PRIME
        }
        return hash
    }

    /**
     * Builds a setup envelope for [seed]. [extraJson] is a JSON object
     * string of extra fields to merge in (for example
     * `{"boardSize":5}`); malformed extra JSON is ignored, and extra
     * fields named `type` or `seed` never override the envelope's own
     * values.
     */
    fun buildSetupJson(seed: Long, extraJson: String? = null): String {
        val fields = mutableMapOf<String, kotlinx.serialization.json.JsonElement>(
            "type" to JsonPrimitive("setup"),
            "seed" to JsonPrimitive(seed),
        )
        if (extraJson != null) {
            runCatching {
                Json.parseToJsonElement(extraJson).jsonObject
            }.getOrNull()?.let { extra ->
                for ((key, value) in extra) {
                    if (key != "type" && key != "seed") fields[key] = value
                }
            }
        }
        return JsonObject(fields).toString()
    }

    /**
     * Builds a setup envelope for the match id, deriving the seed with
     * [seedForMatch]. Convenience for the common case where the screen
     * only has the match id.
     */
    fun buildSetupJsonForMatch(matchId: String, extraJson: String? = null): String =
        buildSetupJson(seedForMatch(matchId), extraJson)

    /**
     * Decodes a setup envelope produced by [buildSetupJson]. Returns null
     * for malformed JSON, a non-object payload, a missing or non-"setup"
     * type, or a missing or non-numeric seed, so a corrupt payload can
     * never crash a game. Any fields other than `type` and `seed` are
     * returned untouched in [SetupEnvelope.extraJson] as a JSON object
     * string, or null when there are none.
     */
    fun parseSetupJson(json: String): SetupEnvelope? {
        val obj = runCatching {
            Json.parseToJsonElement(json).jsonObject
        }.getOrNull() ?: return null
        val typeElement = obj["type"]?.jsonPrimitive
        val type = if (typeElement?.isString == true) typeElement.content else null
        if (type != "setup") return null
        val seed = obj["seed"]?.jsonPrimitive?.longOrNull ?: return null
        val extra = obj.filterKeys { it != "type" && it != "seed" }
        val extraJson = if (extra.isEmpty()) null else JsonObject(extra).toString()
        return SetupEnvelope(seed = seed, extraJson = extraJson)
    }
}
