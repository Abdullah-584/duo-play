package com.duoplay.app.offline

import com.duoplay.app.core.util.LocalPairFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for the offline local-pair factory (Phase 2, offline
 * mode). Pure JVM, no Android imports. The factory is the pure part
 * of LocalPairingRepository.addLocalPartner (persistence in
 * PreferencesStore stays in the repository, which needs DataStore and
 * cannot compile standalone); testing the factory tests the shape of
 * every local pair: two distinct real ids and two names, never the old
 * "player-two" literal.
 */
class LocalPairFactoryTest {

    @Test
    fun pair_hasTwoDistinctRealIds() {
        val pair = LocalPairFactory.createPair(
            profileId = "profile-uuid",
            partnerDisplayName = "Ayesha",
            existingPairId = null,
            partnerId = "partner-uuid",
        )
        assertEquals("profile-uuid", pair.playerOneId)
        assertEquals("partner-uuid", pair.playerTwoId)
        assertNotEquals(pair.playerOneId, pair.playerTwoId)
    }

    @Test
    fun pair_carriesBothNames() {
        val pair = LocalPairFactory.createPair(
            profileId = "profile-uuid",
            partnerDisplayName = "Ayesha",
            existingPairId = null,
            partnerId = "partner-uuid",
        )
        assertEquals("Ayesha", pair.playerTwoDisplayName)
    }

    @Test
    fun pair_hasNoInviteCode() {
        val pair = LocalPairFactory.createPair(
            profileId = "profile-uuid",
            partnerDisplayName = "Ayesha",
            existingPairId = null,
            partnerId = "partner-uuid",
        )
        assertEquals("", pair.inviteCode)
    }

    @Test
    fun pair_reusesExistingPairId() {
        val pair = LocalPairFactory.createPair(
            profileId = "profile-uuid",
            partnerDisplayName = "Ayesha",
            existingPairId = "existing-pair-id",
            partnerId = "partner-uuid",
        )
        assertEquals("existing-pair-id", pair.id)
    }

    @Test
    fun pair_mintsNewPairIdWhenNoneStored() {
        val first = LocalPairFactory.createPair(
            profileId = "profile-uuid",
            partnerDisplayName = "Ayesha",
            existingPairId = null,
        )
        val second = LocalPairFactory.createPair(
            profileId = "profile-uuid",
            partnerDisplayName = "Ayesha",
            existingPairId = null,
        )
        assertTrue(first.id.isNotBlank())
        assertNotEquals(first.id, second.id)
    }

    @Test
    fun partnerIds_areGeneratedUuids() {
        val first = LocalPairFactory.createPair(
            profileId = "profile-uuid",
            partnerDisplayName = "Ayesha",
            existingPairId = null,
        )
        val second = LocalPairFactory.createPair(
            profileId = "profile-uuid",
            partnerDisplayName = "Ayesha",
            existingPairId = null,
        )
        assertNotEquals(first.playerTwoId, second.playerTwoId)
        assertNotEquals("player-two", first.playerTwoId)
        assertNotEquals("player-two", second.playerTwoId)
    }

    @Test
    fun alreadyPaired_checkFailsWhenPartnerStored() {
        val result = LocalPairFactory.checkNotAlreadyPaired("partner-uuid")
        assertTrue(result.isFailure)
    }

    @Test
    fun alreadyPaired_checkPassesWhenNoPartnerStored() {
        assertTrue(LocalPairFactory.checkNotAlreadyPaired(null).isSuccess)
        assertTrue(LocalPairFactory.checkNotAlreadyPaired("").isSuccess)
    }
}
