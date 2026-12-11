package com.duoplay.app.domain.model

/**
 * The state of the saved auth session, as seen by the UI.
 *
 * This exists because a nullable [Profile] cannot tell "still loading the
 * saved session" apart from "signed out": both look like null. Routing
 * must wait for [Loading] to finish before choosing the start
 * destination, otherwise a signed-in user flashes through the auth
 * screen on every cold start.
 */
sealed interface AuthSessionState {
    /** The saved session has not finished loading yet. */
    data object Loading : AuthSessionState

    /** A session was restored (or just created by sign-in / sign-up). */
    data class SignedIn(val profile: Profile) : AuthSessionState

    /** No session exists: the user has never signed in, or signed out. */
    data object SignedOut : AuthSessionState
}

/**
 * Thrown (as a [Result] failure) by
 * [com.duoplay.app.domain.repository.AuthRepository.signUpWithEmail] when
 * the account was created but Supabase has not issued a session yet
 * because the email address still needs confirming ("Confirm email" is
 * on for the project). This is NOT an error: the UI must show a
 * "check your email" state with a resend button instead of an error
 * toast. Carries the address so the resend can be offered without
 * asking the user to type it again.
 */
class EmailConfirmationRequired(val email: String) :
    Exception("Account created. Check your email to confirm it, then sign in.")
