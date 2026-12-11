package com.duoplay.app.presentation.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.duoplay.app.core.util.HapticSignal
import com.duoplay.app.core.util.HapticsPolicy
import kotlinx.coroutines.flow.StateFlow

/**
 * One shared, settings-gated haptics helper (Phase 5). Every game
 * screen gets its haptics through [rememberGatedHaptics], so no game
 * can bypass the Haptics setting: when it is off, no call here
 * vibrates anywhere (see [HapticsPolicy.shouldPerform]).
 *
 * Feedback types: TAP is a light key tap, PLACE keeps the LongPress
 * feel the six board games already had, FLIP is a short tick, WIN is
 * the strongest confirmation buzz.
 *
 * Reduced motion: Android has no system reduced-motion setting that
 * gates vibration — the accessibility "Remove animations" option
 * affects window/transition animations, not haptics — so the app's
 * Haptics setting is the control for feedback. Reduced-motion
 * animation easing is Phase 6 visual-design scope.
 */
class GatedHaptics internal constructor(
    private val hapticFeedback: HapticFeedback,
    private val enabled: () -> Boolean,
) {
    fun perform(signal: HapticSignal) {
        if (!HapticsPolicy.shouldPerform(enabled(), signal)) return
        hapticFeedback.performHapticFeedback(feedbackType(signal))
    }

    fun tap() = perform(HapticSignal.TAP)
    fun place() = perform(HapticSignal.PLACE)
    fun flip() = perform(HapticSignal.FLIP)
    fun win() = perform(HapticSignal.WIN)

    private fun feedbackType(signal: HapticSignal): HapticFeedbackType = when (signal) {
        HapticSignal.TAP -> HapticFeedbackType.VirtualKey
        HapticSignal.PLACE -> HapticFeedbackType.LongPress
        HapticSignal.FLIP -> HapticFeedbackType.TextHandleMove
        HapticSignal.WIN -> HapticFeedbackType.GestureThresholdActivate
    }
}

/**
 * Remembers a [GatedHaptics] bound to the Haptics setting flow.
 * Callers pass the setting from their view model
 * ([com.duoplay.app.presentation.viewmodel.GameViewModel.hapticsEnabled]
 * for game screens); the helper re-reads it, so toggling the setting
 * takes effect without restarting the game.
 */
@Composable
fun rememberGatedHaptics(hapticsEnabled: StateFlow<Boolean>): GatedHaptics {
    val hapticFeedback = LocalHapticFeedback.current
    val enabled by hapticsEnabled.collectAsState()
    return remember(hapticFeedback, enabled) { GatedHaptics(hapticFeedback) { enabled } }
}
