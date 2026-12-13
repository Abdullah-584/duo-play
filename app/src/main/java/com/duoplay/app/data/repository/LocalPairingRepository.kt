package com.duoplay.app.data.repository

import com.duoplay.app.core.util.AuthValidation
import com.duoplay.app.core.util.LocalPairFactory
import com.duoplay.app.data.local.LocalDataEpoch
import com.duoplay.app.data.local.PreferencesStore
import com.duoplay.app.domain.model.Pair
import com.duoplay.app.domain.repository.PairingRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Offline-first pairing. Works with no Supabase keys.
 *
 * The offline flow is "add your partner by name": both players share
 * this phone, so [addLocalPartner] creates the [Pair] with the
 * signed-in profile as player one and a stable generated uuid (plus
 * the typed display name) as player two, stored in [PreferencesStore].
 * There is no invite code in offline mode any more — the old flow
 * (create a code on this device, type it back on the same device)
 * proved nothing and faked a second player with the literal
 * "player-two" id. [createInviteCode] and [joinWithCode] therefore
 * fail offline and tell the caller to add the partner by name
 * instead; the invite-code flow lives only in
 * [SupabasePairingRepository], where a code really reaches a second
 * device.
 *
 * A pair created here keeps its id when a partner is added later
 * (a pair id stored by the old flow is reused), and unpairing does NOT
 * clear the pair: it marks the pair archived (see [unpair]) so the
 * pair id stays stored and the shared match/note/chat history for
 * that pair id keeps loading. Pairing again after an unpair mints a
 * fresh pair id, so the new partner starts with fresh history while
 * the archived pair's history stays under its own id.
 */
@Singleton
class LocalPairingRepository @Inject constructor(
    private val prefs: PreferencesStore,
) : PairingRepository {

    private var cachedPair: Pair? = null

    /** Epoch the cached pair belongs to; a bump drops the cache. */
    private var cachedEpoch: Long = LocalDataEpoch.generation

    override suspend fun myPair(): Pair? {
        // Sign-out/deletion wiped preferences and bumped the epoch:
        // the cached pair is the previous user's and must not be
        // served to the next account (Phase 3 item 4).
        if (cachedEpoch != LocalDataEpoch.generation) {
            cachedPair = null
            cachedEpoch = LocalDataEpoch.generation
        }
        cachedPair?.let { return it }
        val pairId = prefs.getPairId() ?: return null
        return Pair(
            id = pairId,
            playerOneId = prefs.getProfileId().orEmpty(),
            playerTwoId = prefs.getPartnerId().orEmpty(),
            playerTwoDisplayName = prefs.getPartnerName(),
            inviteCode = prefs.getInviteCode().orEmpty(),
            createdAtEpochMs = 0L,
            streakDays = 0,
            lastPlayedDate = prefs.getLastPlayedDate(),
            // An archived pair is still returned (with the flag set):
            // callers that need a LIVE pair check archivedAtEpochMs,
            // while history screens load by this pair id.
            archivedAtEpochMs = prefs.getPairArchivedAtEpochMs(),
        ).also { cachedPair = it }
    }

    override suspend fun createInviteCode(): Result<String> =
        Result.failure(
            IllegalStateException(
                "Invite codes need Supabase. On this phone, add your partner by name instead.",
            ),
        )

    override suspend fun joinWithCode(code: String): Result<Pair> =
        Result.failure(
            IllegalStateException(
                "Invite codes need Supabase. On this phone, add your partner by name instead.",
            ),
        )

    override suspend fun addLocalPartner(displayName: String): Result<Pair> {
        AuthValidation.displayNameError(displayName)?.let {
            return Result.failure(IllegalArgumentException(it))
        }
        val profileId = prefs.getProfileId()
            ?: return Result.failure(
                IllegalStateException("Set up your profile first, then add your partner."),
            )
        // A live pairing blocks adding a second partner, but an
        // ARCHIVED pairing does not: the user unpaired, so they may
        // pair again. Re-pairing mints a fresh pair id (the archived
        // pair keeps its id and its history stays under it).
        val archivedAt = prefs.getPairArchivedAtEpochMs()
        if (archivedAt == null) {
            LocalPairFactory.checkNotAlreadyPaired(prefs.getPartnerId())
                .onFailure { return Result.failure(it) }
        }
        val pair = LocalPairFactory.createPair(
            profileId = profileId,
            partnerDisplayName = displayName.trim(),
            existingPairId = if (archivedAt == null) prefs.getPairId() else null,
        ).copy(lastPlayedDate = prefs.getLastPlayedDate())
        prefs.setPartner(pair.playerTwoId, pair.playerTwoDisplayName.orEmpty())
        prefs.setPairId(pair.id)
        prefs.setPairArchivedAtEpochMs(null)
        // A leftover code from the old flow is meaningless now that
        // the partner is named; drop it so Home never shows a stale code.
        prefs.setInviteCode(null)
        cachedPair = pair
        return Result.success(pair)
    }

    /**
     * Archives the local pair instead of deleting it: the pair id and
     * the partner stay stored, and [myPair] keeps returning the pair
     * with [Pair.archivedAtEpochMs] set, so matches, notes and chat
     * for that pair id keep loading. The pair only stops counting as
     * paired for new games (every "is paired" check requires the flag
     * to be null). Nothing is deleted, so there is no history to lose.
     */
    override suspend fun unpair(): Result<Unit> {
        val archivedAt = System.currentTimeMillis()
        prefs.setPairArchivedAtEpochMs(archivedAt)
        cachedPair = cachedPair?.copy(archivedAtEpochMs = archivedAt)
        return Result.success(Unit)
    }

    /**
     * No live updates offline: the partner is added on this same phone,
     * so the ViewModel already knows from the addLocalPartner result.
     * Emits the stored pair once, so the ViewModel's subscription still
     * gets the current value.
     */
    override fun observeMyPair(): Flow<Pair?> = flow {
        emit(myPair())
    }

    /**
     * Offline there is no remote partner to be online: both players
     * share this phone, so presence is meaningless and the honest
     * value is always false. Emits false once, like [observeMyPair].
     */
    override fun observePartnerOnline(pairId: String): Flow<Boolean> = flow {
        emit(false)
    }

    override fun generateInviteCode(random: kotlin.random.Random): String =
        com.duoplay.app.core.util.InviteCodeGenerator.generate(random)
}
