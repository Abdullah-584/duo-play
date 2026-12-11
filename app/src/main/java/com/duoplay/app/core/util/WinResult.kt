package com.duoplay.app.core.util

import com.duoplay.app.domain.engine.HeartsEngine
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.PlayerId

/**
 * The outcome of a finished game, from the full-screen result's point
 * of view (Phase 6, Workstream C). Pure Kotlin, no Android imports, so
 * the standalone unit-test suite can assert the mapping.
 *
 * The result screen is the same full screen for every outcome — a win,
 * a draw and a loss all get a proper result state, not just wins. Only
 * a human win gets the trophy and the one short confetti burst; a draw
 * and a bot win are calm states with the hearts the result actually
 * earned (see [HeartsEngine]).
 */
enum class WinOutcome {
    PLAYER_ONE_WIN,
    PLAYER_TWO_WIN,
    BOT_WIN,
    DRAW,
}

data class WinResultUiState(
    val outcome: WinOutcome,
    /** Winner's display name, or "It's a draw" when [outcome] is [WinOutcome.DRAW]. */
    val headlineName: String,
    /** Accent word after the name ("wins!"), empty for a draw. */
    val headlineAccent: String,
    /** The winning slot, null for a draw. A bot win reports [PlayerId.TWO]: the bot plays seat two. */
    val winner: PlayerId?,
    /** True for a human win only: the one short confetti burst. */
    val showConfetti: Boolean,
    /** Trophy shown for a human win; draws and losses get a plain result state. */
    val showTrophy: Boolean,
    /** Hearts the result is worth: the winner's reward, or each player's share on a draw. */
    val heartsEarned: Int,
    /** Explains the hearts line under the reward card. */
    val heartsNote: String,
)

/**
 * Maps a finished game to its result-screen state.
 *
 * [winner] is the winning slot (null for a draw), [mode] the game mode,
 * [nameOne]/[nameTwo] the display names. In [GameMode.BOT] the bot
 * plays seat two, so a seat-two win is the bot's win: the headline says
 * "Bot wins" (never the partner's name) and the human still earned
 * [HeartsEngine.LOSS] for playing.
 */
fun mapWinResult(
    winner: PlayerId?,
    mode: GameMode,
    nameOne: String,
    nameTwo: String,
): WinResultUiState = when {
    winner == null -> WinResultUiState(
        outcome = WinOutcome.DRAW,
        headlineName = "It's a draw",
        headlineAccent = "",
        winner = null,
        showConfetti = false,
        showTrophy = false,
        heartsEarned = HeartsEngine.DRAW,
        heartsNote = "A draw earns hearts for both of you",
    )
    winner == PlayerId.ONE -> WinResultUiState(
        outcome = WinOutcome.PLAYER_ONE_WIN,
        headlineName = nameOne,
        headlineAccent = "wins!",
        winner = PlayerId.ONE,
        showConfetti = true,
        showTrophy = true,
        heartsEarned = if (mode == GameMode.BOT) HeartsEngine.WIN_VS_BOT else HeartsEngine.WIN_VS_PARTNER,
        heartsNote = "Winner's reward — spend them in the shop",
    )
    mode == GameMode.BOT -> WinResultUiState(
        outcome = WinOutcome.BOT_WIN,
        headlineName = "Bot",
        headlineAccent = "wins!",
        winner = PlayerId.TWO,
        showConfetti = false,
        showTrophy = false,
        heartsEarned = HeartsEngine.LOSS,
        heartsNote = "A heart for playing — rematch to win more",
    )
    else -> WinResultUiState(
        outcome = WinOutcome.PLAYER_TWO_WIN,
        headlineName = nameTwo,
        headlineAccent = "wins!",
        winner = PlayerId.TWO,
        showConfetti = true,
        showTrophy = true,
        heartsEarned = HeartsEngine.WIN_VS_PARTNER,
        heartsNote = "Winner's reward — spend them in the shop",
    )
}
