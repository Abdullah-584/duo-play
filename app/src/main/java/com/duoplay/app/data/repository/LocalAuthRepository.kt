package com.duoplay.app.data.repository

import com.duoplay.app.core.util.AuthValidation
import com.duoplay.app.data.local.AppDatabase
import com.duoplay.app.data.local.LocalDataEpoch
import com.duoplay.app.data.local.PreferencesStore
import com.duoplay.app.data.local.clearAllLocalData
import com.duoplay.app.data.remote.SupabaseConfig
import com.duoplay.app.domain.model.AuthSessionState
import com.duoplay.app.domain.model.Profile
import com.duoplay.app.domain.repository.AuthRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Offline-first auth. Works with no Supabase keys: profiles are created
 * locally and persisted in [PreferencesStore] (id + display name + xp/coins).
 * Email sign-in never contacts a server here; it only validates the shape
 * of the input and returns a stable local profile.
 *
 * Password reset and confirmation resend are no-ops here on purpose:
 * there is no server in offline mode, so there is no email to send.
 * They still validate the email shape and report success, so the UI
 * flow is identical in both modes and no error is shown for something
 * that is not a failure. Sign-up never needs confirmation offline, so
 * it always returns a profile directly.
 */
@Singleton
class LocalAuthRepository @Inject constructor(
    private val prefs: PreferencesStore,
    private val db: AppDatabase,
) : AuthRepository {

    private var cachedProfile: Profile? = null

    /** Epoch the cached profile belongs to; a bump drops the cache. */
    private var cachedEpoch: Long = LocalDataEpoch.generation

    /**
     * Later session changes (sign-in, sign-up, sign-out) are published
     * here. The flow below loads the stored profile once per collector
     * and then replays this value, so a collector that subscribes after
     * a sign-in still sees the current session.
     */
    private val sessionUpdates = MutableStateFlow<AuthSessionState?>(null)

    override val sessionState: Flow<AuthSessionState> = flow {
        emit(AuthSessionState.Loading)
        val loaded = loadSessionState()
        sessionUpdates.value = loaded
        emitAll(sessionUpdates.filterNotNull())
    }

    private suspend fun loadSessionState(): AuthSessionState {
        // A failed local read is "signed out" (the user can sign in
        // again), never a crashed collector / endless loading.
        val profile = runCatching { currentProfile() }.getOrNull()
        return if (profile != null) AuthSessionState.SignedIn(profile) else AuthSessionState.SignedOut
    }

    override suspend fun currentProfile(): Profile? {
        if (cachedEpoch != LocalDataEpoch.generation) {
            cachedProfile = null
            cachedEpoch = LocalDataEpoch.generation
        }
        cachedProfile?.let { return it }
        val id = prefs.getProfileId() ?: return null
        val displayName = prefs.getProfileName() ?: return null
        val profile = Profile(
            id = id,
            displayName = displayName,
            avatarInitials = Profile.initialsFor(displayName),
            level = 1,
            xp = prefs.getXp(),
            coins = prefs.getCoins(),
            createdAtEpochMs = System.currentTimeMillis(),
        )
        cachedProfile = profile
        return profile
    }

    override suspend fun signInWithEmail(email: String, password: String): Result<Profile> {
        AuthValidation.emailError(email)?.let { return Result.failure(IllegalArgumentException(it)) }
        AuthValidation.passwordError(password)?.let { return Result.failure(IllegalArgumentException(it)) }
        val existingId = prefs.getProfileId()
        val displayName = prefs.getProfileName()
            ?: email.substringBefore("@").replaceFirstChar { it.uppercaseChar() }
        val profile = Profile(
            id = existingId ?: UUID.randomUUID().toString(),
            displayName = displayName,
            avatarInitials = Profile.initialsFor(displayName),
            level = 1,
            xp = prefs.getXp(),
            coins = prefs.getCoins(),
            createdAtEpochMs = System.currentTimeMillis(),
        )
        prefs.setProfile(profile.id, profile.displayName)
        cachedProfile = profile
        sessionUpdates.value = AuthSessionState.SignedIn(profile)
        return Result.success(profile)
    }

    override suspend fun signUpWithEmail(email: String, password: String, displayName: String): Result<Profile> {
        AuthValidation.emailError(email)?.let { return Result.failure(IllegalArgumentException(it)) }
        AuthValidation.passwordError(password)?.let { return Result.failure(IllegalArgumentException(it)) }
        AuthValidation.displayNameError(displayName)?.let { return Result.failure(IllegalArgumentException(it)) }
        val profile = Profile(
            id = prefs.getProfileId() ?: UUID.randomUUID().toString(),
            displayName = displayName.trim(),
            avatarInitials = Profile.initialsFor(displayName.trim()),
            level = 1,
            xp = prefs.getXp(),
            coins = prefs.getCoins(),
            createdAtEpochMs = System.currentTimeMillis(),
        )
        prefs.setProfile(profile.id, profile.displayName)
        cachedProfile = profile
        sessionUpdates.value = AuthSessionState.SignedIn(profile)
        return Result.success(profile)
    }

    /**
     * Onboarding profile step (offline): creates the local profile
     * when none exists yet, or renames the stored one. The id is
     * never changed — renaming keeps the same profile id, so hearts,
     * matches and streaks stay attached to the same player.
     */
    override suspend fun ensureProfile(displayName: String): Result<Profile> {
        AuthValidation.displayNameError(displayName)?.let { return Result.failure(IllegalArgumentException(it)) }
        val name = displayName.trim()
        val existing = currentProfile()
        val profile = if (existing != null) {
            existing.copy(
                displayName = name,
                avatarInitials = Profile.initialsFor(name),
            )
        } else {
            Profile(
                id = UUID.randomUUID().toString(),
                displayName = name,
                avatarInitials = Profile.initialsFor(name),
                level = 1,
                xp = prefs.getXp(),
                coins = prefs.getCoins(),
                createdAtEpochMs = System.currentTimeMillis(),
            )
        }
        prefs.setProfile(profile.id, profile.displayName)
        cachedProfile = profile
        sessionUpdates.value = AuthSessionState.SignedIn(profile)
        return Result.success(profile)
    }

    override suspend fun resetPassword(email: String): Result<Unit> {
        AuthValidation.emailError(email)?.let { return Result.failure(IllegalArgumentException(it)) }
        // No-op placeholder: no server in offline mode, so no email is
        // sent. Success keeps the UI flow identical to the Supabase
        // mode, where the same call sends a real reset email.
        return Result.success(Unit)
    }

    override suspend fun resendConfirmation(email: String): Result<Unit> {
        AuthValidation.emailError(email)?.let { return Result.failure(IllegalArgumentException(it)) }
        // No-op placeholder, same reason as resetPassword: offline
        // sign-up never needs confirmation, so there is nothing to resend.
        return Result.success(Unit)
    }

    /**
     * Sign-out, offline edition (Phase 3 item 4): the whole
     * user/pair local state goes, not just the profile. Clearing
     * only the profile left the pair, partner name, hearts, streak
     * and chat watermark behind, and the next local sign-in (a new
     * profile id) inherited all of it — including the previous
     * user's notes/chat under the shared "local" bucket. Device
     * preferences survive (see PreferencesStore.clearForSignOut);
     * Room is wiped and the epoch bumped so in-memory repository
     * caches drop the previous user's data too. Note reminders and
     * the pending invite link are cancelled by SettingsViewModel,
     * which owns those collaborators.
     */
    override suspend fun signOut() {
        cachedProfile = null
        prefs.clearForSignOut()
        runCatching { db.clearAllLocalData() }
        sessionUpdates.value = AuthSessionState.SignedOut
    }

    /**
     * Phase 7: permanent account deletion, offline edition. There is
     * no server in offline mode, so deletion means wiping everything
     * this device holds for the account: the stored profile and
     * pairing in DataStore, and every Room table (matches, notes,
     * chat, hearts, treats, dares, restores). Settings/theme are
     * cleared too, so the next launch is a fresh install. There is
     * nothing to delete server-side offline, so this always succeeds.
     */
    override suspend fun deleteAccount(): Result<Unit> = runCatching {
        cachedProfile = null
        // clearAllLocalData runs clearAllTables() on IO: calling it
        // directly from viewModelScope (main thread) throws Room's
        // main-thread guard, so offline deletion always failed.
        db.clearAllLocalData()
        prefs.clearAll()
        sessionUpdates.value = AuthSessionState.SignedOut
    }

    override fun isConfigured(): Boolean = SupabaseConfig.isConfigured()
}
