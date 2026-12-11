package com.duoplay.app.auth

import com.duoplay.app.core.util.AuthRouting
import com.duoplay.app.domain.model.AuthSessionState
import com.duoplay.app.domain.model.Profile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Unit tests for the launch routing decision: which start destination
 * the app picks once the saved session has finished loading. Pure JVM,
 * no Android imports. The route strings here must match the route
 * names in DuoPlayRoute ("auth", "home", "onboarding").
 */
class AuthRoutingTest {

    private val signedInProfile = Profile(
        id = "user-1",
        displayName = "Alex",
        avatarInitials = "AL",
    )

    @Test
    fun loadingSession_hasNoDestinationYet() {
        assertNull(AuthRouting.resolveStartDestination(AuthSessionState.Loading, true))
        assertNull(AuthRouting.resolveStartDestination(AuthSessionState.Loading, false))
        assertNull(AuthRouting.resolveStartDestination(AuthSessionState.Loading, null))
    }

    @Test
    fun onboardingFlagNotReadYet_hasNoDestinationYet() {
        assertNull(
            AuthRouting.resolveStartDestination(AuthSessionState.SignedOut, null),
        )
        assertNull(
            AuthRouting.resolveStartDestination(AuthSessionState.SignedIn(signedInProfile), null),
        )
    }

    @Test
    fun signedOut_goesToAuth_regardlessOfOnboarding() {
        assertEquals("auth", AuthRouting.resolveStartDestination(AuthSessionState.SignedOut, true))
        assertEquals("auth", AuthRouting.resolveStartDestination(AuthSessionState.SignedOut, false))
    }

    @Test
    fun signedIn_withOnboardingDone_goesHome() {
        assertEquals(
            "home",
            AuthRouting.resolveStartDestination(AuthSessionState.SignedIn(signedInProfile), true),
        )
    }

    @Test
    fun signedIn_withoutOnboardingDone_goesToOnboarding() {
        assertEquals(
            "onboarding",
            AuthRouting.resolveStartDestination(AuthSessionState.SignedIn(signedInProfile), false),
        )
    }
}
