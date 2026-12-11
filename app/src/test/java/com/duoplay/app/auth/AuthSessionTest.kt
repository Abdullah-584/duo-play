package com.duoplay.app.auth

import com.duoplay.app.domain.model.AuthSessionState
import com.duoplay.app.domain.model.EmailConfirmationRequired
import com.duoplay.app.domain.model.Profile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for the auth session model: the Loading / SignedIn /
 * SignedOut distinction routing depends on, and the typed
 * sign-up-confirmation failure the UI must tell apart from a real
 * error. Pure JVM, no Android imports.
 */
class AuthSessionTest {

    private val profile = Profile(
        id = "user-1",
        displayName = "Alex",
        avatarInitials = "AL",
    )

    @Test
    fun sessionStates_areDistinct() {
        val loading: AuthSessionState = AuthSessionState.Loading
        val signedOut: AuthSessionState = AuthSessionState.SignedOut
        val signedIn: AuthSessionState = AuthSessionState.SignedIn(profile)
        assertFalse(loading == signedOut)
        assertFalse(signedOut == signedIn)
        assertFalse(loading == signedIn)
        assertEquals(profile, (signedIn as AuthSessionState.SignedIn).profile)
    }

    @Test
    fun confirmationRequired_carriesTheEmail() {
        val failure = Result.failure<Profile>(EmailConfirmationRequired("you@example.com"))
        val error = failure.exceptionOrNull()
        assertTrue(error is EmailConfirmationRequired)
        assertEquals("you@example.com", (error as EmailConfirmationRequired).email)
        assertTrue(error.message!!.contains("confirm"))
    }

    @Test
    fun confirmationRequired_isDistinguishableFromARealFailure() {
        val confirmation = Result.failure<Profile>(EmailConfirmationRequired("you@example.com"))
        val realError = Result.failure<Profile>(IllegalStateException("Sign-in succeeded but no user session was returned."))
        assertTrue(confirmation.exceptionOrNull() is EmailConfirmationRequired)
        assertFalse(realError.exceptionOrNull() is EmailConfirmationRequired)
    }

    @Test
    fun loading_isNotSignedOut() {
        // The whole point of the Loading state: a null profile must not
        // be read as "signed out" while the session is still loading.
        // Routing treats Loading as "no destination yet", never as auth.
        val state: AuthSessionState = AuthSessionState.Loading
        assertFalse(state is AuthSessionState.SignedOut)
        assertFalse(state is AuthSessionState.SignedIn)
    }
}
