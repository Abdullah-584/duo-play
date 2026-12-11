package com.duoplay.app.core.util

import com.duoplay.app.domain.model.Pair
import java.util.UUID

/**
 * Pure construction of the offline local pair for the "add your
 * partner by name" flow (see [com.duoplay.app.data.repository.LocalPairingRepository]).
 *
 * Kept in `core/util` (no Android imports) so the shape of a local
 * pair — two distinct real ids and two names, never the old
 * "player-two" literal — is covered by the standalone unit tests.
 * Persistence (PreferencesStore) stays in the repository.
 */
object LocalPairFactory {

    /**
     * Builds the [Pair] for a partner added by name on this phone.
     * [profileId] is the signed-in profile (player one); the partner
     * gets a fresh stable uuid as [Pair.playerTwoId] and
     * [displayName] as [Pair.playerTwoDisplayName]. Reuses
     * [existingPairId] when one is already stored (for example a pair
     * id left over from the old invite-code flow), otherwise mints a
     * new pair id. [partnerId] is injectable so tests can assert the
     * two player ids are distinct without depending on randomness.
     */
    fun createPair(
        profileId: String,
        partnerDisplayName: String,
        existingPairId: String?,
        partnerId: String = UUID.randomUUID().toString(),
        createdAtEpochMs: Long = System.currentTimeMillis(),
    ): Pair = Pair(
        id = existingPairId ?: UUID.randomUUID().toString(),
        playerOneId = profileId,
        playerTwoId = partnerId,
        playerTwoDisplayName = partnerDisplayName,
        inviteCode = "",
        createdAtEpochMs = createdAtEpochMs,
        streakDays = 0,
        lastPlayedDate = null,
    )

    /**
     * Fails when a local partner is already stored: adding a second
     * partner would orphan the first partner's hearts and match
     * history, so the user must unpair first. Succeeds when no
     * partner is stored yet.
     */
    fun checkNotAlreadyPaired(existingPartnerId: String?): Result<Unit> =
        if (existingPartnerId.isNullOrBlank()) {
            Result.success(Unit)
        } else {
            Result.failure(
                IllegalStateException(
                    "Already paired. Unpair first to add a different partner.",
                ),
            )
        }
}
