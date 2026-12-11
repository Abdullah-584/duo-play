package com.duoplay.app.core.util

import com.duoplay.app.domain.model.Pair
import com.duoplay.app.domain.model.Profile

/**
 * The two display names shown for a pair, in slot order.
 * Defaults are the role labels ("Player One" / "Player Two") used when
 * no real name is known for that slot.
 */
data class PlayerNames(
    val playerOne: String,
    val playerTwo: String,
)

/**
 * Resolves the display names for a pair's two slots from the signed-in
 * profile and the pair, so every screen shows the same names.
 *
 * - Player one is the profile's display name when the signed-in user
 *   is player one (or when there is no pair yet — in local play the
 *   device owner is player one); otherwise the role label.
 * - Player two is the profile's display name when the signed-in user
 *   is player two, else the pair's stored second-player name
 *   ([Pair.playerTwoDisplayName], set by the offline "add partner by
 *   name" flow), else the role label. Online, the partner's name is
 *   not stored on the pair row, so the label is used until a profile
 *   lookup is wired (a later workstream).
 *
 * Pure Kotlin (no Android imports) so the rules are covered by the
 * standalone unit tests.
 */
fun resolvePlayerNames(profile: Profile?, pair: Pair?): PlayerNames {
    val playerOne = when {
        profile != null && (pair == null || profile.id == pair.playerOneId) -> profile.displayName
        else -> "Player One"
    }
    val playerTwo = when {
        profile != null && pair != null && profile.id == pair.playerTwoId -> profile.displayName
        pair?.playerTwoDisplayName?.isNotBlank() == true -> pair.playerTwoDisplayName
        else -> "Player Two"
    }
    return PlayerNames(playerOne = playerOne, playerTwo = playerTwo)
}
