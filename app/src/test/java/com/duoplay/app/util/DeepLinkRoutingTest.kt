package com.duoplay.app.util

import com.duoplay.app.core.util.DeepLinkRoute
import com.duoplay.app.core.util.DeepLinkRouting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Deep-link routing (Phase 5): a duoplay://join/CODE link goes
 * straight to joining when signed in, and to sign-in-first (code
 * preserved) when signed out. Non-join links are ignored.
 */
class DeepLinkRoutingTest {

    @Test
    fun `signed-in join link routes to Join with uppercased code`() {
        assertEquals(
            DeepLinkRoute.Join("ABC123"),
            DeepLinkRouting.route("duoplay://join/abc123", signedIn = true),
        )
    }

    @Test
    fun `signed-out join link routes to SignInThenJoin with the code preserved`() {
        assertEquals(
            DeepLinkRoute.SignInThenJoin("ABC123"),
            DeepLinkRouting.route("duoplay://join/ABC123", signedIn = false),
        )
    }

    @Test
    fun `signed-out link keeps the code for after sign-in, not a different destination`() {
        val route = DeepLinkRouting.route("duoplay://join/xyz789", signedIn = false)
        assertTrue(route is DeepLinkRoute.SignInThenJoin)
        assertEquals("XYZ789", (route as DeepLinkRoute.SignInThenJoin).code)
    }

    @Test
    fun `wrong scheme is ignored`() {
        assertEquals(
            DeepLinkRoute.Ignore,
            DeepLinkRouting.route("https://join/ABC123", signedIn = true),
        )
    }

    @Test
    fun `wrong host is ignored`() {
        assertEquals(
            DeepLinkRoute.Ignore,
            DeepLinkRouting.route("duoplay://home/ABC123", signedIn = true),
        )
    }

    @Test
    fun `join link without a code is ignored`() {
        assertEquals(
            DeepLinkRoute.Ignore,
            DeepLinkRouting.route("duoplay://join/", signedIn = true),
        )
    }

    @Test
    fun `null link is ignored`() {
        assertEquals(
            DeepLinkRoute.Ignore,
            DeepLinkRouting.route(null, signedIn = true),
        )
    }

    @Test
    fun `malformed code still routes to Join so the pairing screen can show the real error`() {
        // Length validation lives in PairingViewModel.joinWithCode;
        // routing must not silently drop a link it cannot validate.
        assertEquals(
            DeepLinkRoute.Join("AB"),
            DeepLinkRouting.route("duoplay://join/AB", signedIn = true),
        )
    }
}
