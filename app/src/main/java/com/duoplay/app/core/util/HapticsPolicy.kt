package com.duoplay.app.core.util

/**
 * Pure haptics policy (Phase 5). The haptics setting is the single
 * switch: when it is off, no game performs haptic feedback anywhere.
 * [HapticSignal] names the game event; the Android mapping from a
 * signal to a [androidx.compose.ui.hapticfeedback.HapticFeedbackType]
 * lives in `presentation/components/Haptics.kt`, which consults this
 * policy before performing anything.
 *
 * Reduced motion: Android has no system-wide reduced-motion setting
 * equivalent to iOS, so there is nothing to consult here — the app
 * setting is the control, and haptics are never used as the only
 * signal for a game event (every tap also changes the board).
 */
enum class HapticSignal {
    /** A light tap: choosing a card, answering, guessing. */
    TAP,

    /** Placing a piece on a board. */
    PLACE,

    /** Flipping a card. */
    FLIP,

    /** A game was won. */
    WIN,
}

object HapticsPolicy {

    /** True when a haptic of [signal] should be performed. Off means off everywhere. */
    fun shouldPerform(hapticsEnabled: Boolean, signal: HapticSignal): Boolean = hapticsEnabled
}
