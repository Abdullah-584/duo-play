package com.duoplay.app.core.util

/**
 * Routing decision for a `duoplay://join/CODE` deep link (Phase 5).
 * Pure Kotlin, no Android imports, so it is unit-testable.
 *
 * The code is NOT validated here — [JoinDeepLink.parseJoinCode]
 * returns whatever one path segment the link carries, uppercased.
 * Length/validity stays in
 * [com.duoplay.app.presentation.viewmodel.PairingViewModel.joinWithCode],
 * so a malformed link still reaches the pairing screen and shows a
 * real error ("Enter the 6 character invite code." / the server's
 * error for a used or expired code) instead of being silently dropped.
 */
sealed interface DeepLinkRoute {
    /** Signed in already: go straight to the pairing screen and join this code. */
    data class Join(val code: String) : DeepLinkRoute

    /** Signed out: sign in first; the code is kept and the join runs after sign-in. */
    data class SignInThenJoin(val code: String) : DeepLinkRoute

    /** Not a join link (or no usable code): ignore the link entirely. */
    data object Ignore : DeepLinkRoute
}

object DeepLinkRouting {

    /**
     * Decides what a link means. [uri] is the raw link string (may be
     * null when the app was not opened from a link); [signedIn] is
     * whether a session already exists.
     */
    fun route(uri: String?, signedIn: Boolean): DeepLinkRoute {
        val code = uri?.let { JoinDeepLink.parseJoinCode(it) } ?: return DeepLinkRoute.Ignore
        return if (signedIn) DeepLinkRoute.Join(code) else DeepLinkRoute.SignInThenJoin(code)
    }
}
