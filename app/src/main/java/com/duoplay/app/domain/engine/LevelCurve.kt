package com.duoplay.app.domain.engine

/**
 * The ONE level curve for DuoPlay (v1.19, Fix 2).
 *
 * XP needed to REACH level L (cumulative) = `25 * (L - 1) * (L + 2)`.
 * So L2 = 100, L3 = 250, L4 = 450, L5 = 700, L6 = 1000, L7 = 1350,
 * L8 = 1750, L9 = 2200, L10 = 2700, and the formula continues.
 * Progress inside a level = xp − threshold(level); the next level is
 * reached at threshold(level + 1).
 *
 * The server implements the identical formula in
 * supabase/migration_phase6.sql (`xp_threshold_for_level` /
 * `level_for_xp`) and recomputes `profiles.level` from `profiles.xp`
 * in the same transaction as every XP award, so the two can never
 * drift: [LevelCurveTest] pins the boundary values on this side, and
 * supabase/tests_phase6.sql pins them on the SQL side.
 *
 * Pure Kotlin, no Android imports, so the standalone unit-test suite
 * can assert it. Level math uses Long internally: the threshold for
 * very high levels exceeds Int.MAX_VALUE, so [xpToReachLevel] clamps
 * to Int.MAX_VALUE while [levelForXp] compares unclamped Long
 * thresholds and stays exact.
 */
object LevelCurve {

    /** XP needed to reach [level] (cumulative); level 1 needs 0. */
    fun xpToReachLevel(level: Int): Int =
        thresholdLong(level).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    /** The level a player with [xp] total XP is on (1 at 0 XP). */
    fun levelForXp(xp: Int): Int {
        val target = xp.coerceAtLeast(0).toLong()
        // Binary search: threshold grows ~25*L^2, so level 10_000 is
        // far above any XP an Int can hold; the search stays exact
        // because it compares unclamped Long thresholds.
        var low = 1
        var high = 10_000
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (thresholdLong(mid) <= target) low = mid else high = mid - 1
        }
        return low
    }

    /** XP earned inside the current level (0 at the level's start). */
    fun xpIntoLevel(xp: Int): Int {
        val safe = xp.coerceAtLeast(0)
        return safe - xpToReachLevel(levelForXp(safe))
    }

    /** XP still needed to reach the next level. */
    fun xpToNextLevel(xp: Int): Int {
        val safe = xp.coerceAtLeast(0)
        val next = thresholdLong(levelForXp(safe) + 1) - safe
        return next.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    /** Fraction (0..1) of the way through the current level. */
    fun progressFraction(xp: Int): Float {
        val safe = xp.coerceAtLeast(0)
        val level = levelForXp(safe)
        val span = thresholdLong(level + 1) - thresholdLong(level)
        if (span <= 0) return 1f
        return ((safe - thresholdLong(level)).toFloat() / span.toFloat()).coerceIn(0f, 1f)
    }

    /** Unclamped threshold: 25 * (L-1) * (L+2); 0 for L <= 1. */
    private fun thresholdLong(level: Int): Long =
        if (level <= 1) 0L else 25L * (level - 1) * (level + 2)
}
