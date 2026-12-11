package com.duoplay.app.core.util

import com.duoplay.app.domain.model.AuthSessionState

/**
 * Pure-Kotlin start-destination decision for app launch.
 *
 * The returned strings are the route names declared in
 * `DuoPlayRoute` ("auth", "home", "onboarding"); this file keeps them
 * as literals on purpose so the decision stays standalone-testable
 * without pulling in Navigation Compose. If a route name changes in
 * `DuoPlayRoute`, update the literal here too.
 *
 * Returns null while the decision cannot be made yet (session still
 * loading, or the stored onboarding flag not read yet); the caller
 * shows a loading screen until a non-null destination comes back.
 */
object AuthRouting {

    fun resolveStartDestination(
        session: AuthSessionState,
        onboardingDone: Boolean?,
    ): String? {
        if (session is AuthSessionState.Loading || onboardingDone == null) return null
        return when (session) {
            AuthSessionState.Loading -> null // Unreachable: handled above.
            AuthSessionState.SignedOut -> "auth"
            is AuthSessionState.SignedIn -> if (onboardingDone) "home" else "onboarding"
        }
    }
}
