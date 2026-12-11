package com.duoplay.app.core.util

/**
 * Guards against placeholder / local ids leaking into Supabase calls.
 *
 * The Supabase tables use uuid foreign keys (`pairs.id`,
 * `profiles.id`), so a placeholder string such as "local" or
 * "player_one" is a foreign-key failure at best and corrupt data at
 * worst. Every Supabase repository checks its id arguments with this
 * object before touching the network: write methods fail with
 * [Result.failure], read methods return an empty result.
 *
 * The rejected set is exactly the placeholders this codebase can
 * produce: the "local" pair bucket used by the offline repositories,
 * the old "player_one" / "player_two" (and hyphenated) stand-ins
 * for player ids, and the "ONE" / "TWO" slot labels used in local
 * demo play. Matching is case-insensitive. Real ids are always
 * uuids (generated client-side with [java.util.UUID] or read back
 * from Supabase uuid columns). Blank ids are rejected too: an empty
 * pair or profile id is never a real id.
 *
 * Pure Kotlin (no Android imports) so the rules are covered by the
 * standalone unit tests.
 */
object SupabaseIdGuard {

    /**
     * Placeholders, lowercase: the comparison lowercases the input
     * too, so "LOCAL", "Player_One" and "ONE" are rejected exactly
     * like their lowercase forms — a placeholder with different
     * casing is still not a real id. Real ids are always uuids
     * (lowercase hex), so lowercasing can never turn a real id into
     * a placeholder.
     */
    private val PLACEHOLDERS = setOf(
        "local",
        "player_one",
        "player_two",
        "player-one",
        "player-two",
        // Local slot labels: "ONE" / "TWO" name a seat in local demo
        // play, never a profile or pair id. They are rejected here as
        // well as by requireRealWinnerId, so a slot label can never
        // leak into a Supabase call as a pair, profile, sender or
        // author id either.
        "one",
        "two",
    )

    /** True when [id] is null, blank, or one of the known placeholders (any casing). */
    fun isPlaceholder(id: String?): Boolean {
        if (id == null) return true
        val trimmed = id.trim()
        return trimmed.isEmpty() || trimmed.lowercase() in PLACEHOLDERS
    }

    /**
     * [Result.success] when [id] is a real id, [Result.failure] with a
     * clear message otherwise. Callers inside a `runCatching` block use
     * `.getOrThrow()` so the failure becomes the method's failure.
     */
    fun requireReal(id: String?, what: String): Result<Unit> =
        if (isPlaceholder(id)) {
            Result.failure(
                IllegalArgumentException(
                    "$what is not a real id (got ${id?.takeIf { it.isNotBlank() } ?: "<blank>"}). " +
                        "Pair or sign in first instead of sending a placeholder to Supabase.",
                ),
            )
        } else {
            Result.success(Unit)
        }

    /**
     * Winner ids must be real profile ids server-side: the local
     * "ONE" / "TWO" slot labels (the documented local-demo
     * convention in [com.duoplay.app.domain.model.MatchRecord]) are
     * never valid in the `matches.winner_id` uuid column. A null
     * winner (a draw) is always allowed.
     */
    fun requireRealWinnerId(winnerId: String?): Result<Unit> =
        if (winnerId == null) {
            Result.success(Unit)
        } else if (winnerId == "ONE" || winnerId == "TWO") {
            Result.failure(
                IllegalArgumentException(
                    "winnerId \"$winnerId\" is a local slot label, not a real profile id. " +
                        "Pair or sign in first instead of sending a placeholder to Supabase.",
                ),
            )
        } else {
            requireReal(winnerId, "winnerId")
        }
}
