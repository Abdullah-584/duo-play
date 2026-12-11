package com.duoplay.app.offline

import com.duoplay.app.core.util.resolvePlayerNames
import com.duoplay.app.domain.model.Pair
import com.duoplay.app.domain.model.Profile
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Unit tests for player-name resolution (Phase 2, offline mode).
 * Pure JVM, no Android imports. The same resolver backs
 * GameViewModel, StatsViewModel and (for the partner name)
 * HomeViewModel, so every screen shows the same names.
 */
class PlayerNamesTest {

    private fun profile(id: String = "profile-1", name: String = "Muhammad") =
        Profile(id = id, displayName = name, avatarInitials = "MU")

    private fun pair(
        oneId: String = "profile-1",
        twoId: String = "",
        twoName: String? = null,
    ) = Pair(
        id = "pair-1",
        playerOneId = oneId,
        playerTwoId = twoId,
        playerTwoDisplayName = twoName,
        inviteCode = "",
    )

    @Test
    fun noPair_profileIsPlayerOne_partnerIsLabel() {
        val names = resolvePlayerNames(profile(), null)
        assertEquals("Muhammad", names.playerOne)
        assertEquals("Player Two", names.playerTwo)
    }

    @Test
    fun localPairWithNamedPartner_showsBothNames() {
        val names = resolvePlayerNames(profile(), pair(twoId = "partner-uuid", twoName = "Ayesha"))
        assertEquals("Muhammad", names.playerOne)
        assertEquals("Ayesha", names.playerTwo)
    }

    @Test
    fun viewerIsPlayerTwo_showsOwnNameAsPlayerTwo() {
        val me = profile(id = "profile-2", name = "Ayesha")
        val names = resolvePlayerNames(me, pair(oneId = "profile-1", twoId = "profile-2"))
        assertEquals("Player One", names.playerOne)
        assertEquals("Ayesha", names.playerTwo)
    }

    @Test
    fun pairWithoutPartnerName_fallsBackToLabel() {
        val names = resolvePlayerNames(profile(), pair(twoId = "partner-uuid", twoName = null))
        assertEquals("Player Two", names.playerTwo)
    }

    @Test
    fun blankPartnerName_fallsBackToLabel() {
        val names = resolvePlayerNames(profile(), pair(twoId = "partner-uuid", twoName = "  "))
        assertEquals("Player Two", names.playerTwo)
    }

    @Test
    fun noProfile_noPair_bothLabels() {
        val names = resolvePlayerNames(null, null)
        assertEquals("Player One", names.playerOne)
        assertEquals("Player Two", names.playerTwo)
    }
}
