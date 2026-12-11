package com.duoplay.app.core.util

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Holds one pending invite code from a `duoplay://join/CODE` deep
 * link until the navigation layer can act on it (Phase 5).
 *
 * The code is stored, not the navigation itself, because the right
 * destination depends on state the link handler does not know: a
 * signed-out user must sign in (and finish onboarding) first, while
 * a signed-in user goes straight to joining. The navigation layer
 * ([com.duoplay.app.presentation.navigation.DuoPlayNavHost]) reads
 * [code], decides, and clears it with [take] — a code is only ever
 * acted on once, so a link can never double-join after rotation or
 * process death.
 */
@Singleton
class PendingDeepLink @Inject constructor() {
    private val _code = MutableStateFlow<String?>(null)
    val code: StateFlow<String?> = _code.asStateFlow()

    /** Stores the code from [uri] when it is a join link; ignores anything else. */
    fun setFromUri(uri: String?) {
        val code = uri?.let { JoinDeepLink.parseJoinCode(it) } ?: return
        _code.value = code
    }

    /** The pending code without clearing it, or null when there is none. */
    fun peek(): String? = _code.value

    /** Takes the pending code, clearing it so it is acted on exactly once. */
    fun take(): String? {
        val code = _code.value
        _code.value = null
        return code
    }

    fun clear() {
        _code.value = null
    }
}
