package com.duoplay.app.core.util

import kotlin.random.Random

/**
 * Generates the 6-character invite codes used for pairing.
 * Pure Kotlin with no Android dependency, so it is unit-testable on a
 * plain JVM. [LocalPairingRepository] delegates its [generateInviteCode]
 * to this generator, so testing this object tests the repository's codes.
 *
 * Charset: A-Z and 2-9, excluding O, 0, I and 1, so a code can never be
 * misread over chat or out loud.
 */
object InviteCodeGenerator {
    /** Allowed characters: A-Z without O and I, plus digits 2-9. */
    const val CHARSET: String = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    /** Invite codes are always this many characters long. */
    const val CODE_LENGTH: Int = 6

    /** Generates one invite code using [random]. */
    fun generate(random: Random = Random.Default): String =
        buildString(CODE_LENGTH) {
            repeat(CODE_LENGTH) {
                append(CHARSET[random.nextInt(CHARSET.length)])
            }
        }
}
