package com.duoplay.app.data.repository

import com.duoplay.app.core.util.InviteCodeGenerator
import com.duoplay.app.data.local.PreferencesStore
import com.duoplay.app.domain.model.Pair
import com.duoplay.app.domain.repository.PairingRepository
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/**
 * Offline-first pairing. Works with no Supabase keys.
 *
 * Flow on one device (demo / local play): [createInviteCode] generates a
 * code and stores it in [PreferencesStore]; [joinWithCode] accepts that
 * same code on the same device and creates the [Pair]. Joining a code that
 * was not created on this device fails, because without a server there is
 * nowhere else to look it up. On two real devices pairing requires the
 * Supabase implementation (see [SupabasePairingRepository]).
 */
@Singleton
class LocalPairingRepository @Inject constructor(
    private val prefs: PreferencesStore,
) : PairingRepository {

    private var cachedPair: Pair? = null

    override suspend fun myPair(): Pair? {
        cachedPair?.let { return it }
        val pairId = prefs.getPairId() ?: return null
        val profileId = prefs.getProfileId()
        return Pair(
            id = pairId,
            playerOneId = profileId ?: "player-one",
            playerTwoId = "player-two",
            inviteCode = prefs.getInviteCode() ?: "",
            createdAtEpochMs = 0L,
            streakDays = 0,
            lastPlayedDate = prefs.getLastPlayedDate(),
        ).also { cachedPair = it }
    }

    override suspend fun createInviteCode(): Result<String> {
        val code = generateInviteCode()
        prefs.setInviteCode(code)
        return Result.success(code)
    }

    override suspend fun joinWithCode(code: String): Result<Pair> {
        val normalized = code.trim().uppercase()
        if (normalized.isEmpty()) {
            return Result.failure(IllegalArgumentException("Enter an invite code."))
        }
        val stored = prefs.getInviteCode()
        if (stored == null) {
            return Result.failure(
                IllegalStateException("No invite code has been created on this device yet."),
            )
        }
        if (normalized != stored) {
            return Result.failure(
                IllegalArgumentException("Invite code not found on this device. Check the code and try again."),
            )
        }
        val pair = Pair(
            id = prefs.getPairId() ?: UUID.randomUUID().toString(),
            playerOneId = prefs.getProfileId() ?: "player-one",
            playerTwoId = "player-two",
            inviteCode = stored,
            createdAtEpochMs = System.currentTimeMillis(),
            streakDays = 0,
            lastPlayedDate = prefs.getLastPlayedDate(),
        )
        prefs.setPairId(pair.id)
        cachedPair = pair
        return Result.success(pair)
    }

    override suspend fun unpair(): Result<Unit> {
        cachedPair = null
        prefs.clearPairing()
        return Result.success(Unit)
    }

    override fun generateInviteCode(random: Random): String =
        InviteCodeGenerator.generate(random)
}
