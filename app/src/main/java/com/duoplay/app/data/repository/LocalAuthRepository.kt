package com.duoplay.app.data.repository

import com.duoplay.app.data.local.PreferencesStore
import com.duoplay.app.data.remote.SupabaseConfig
import com.duoplay.app.domain.model.Profile
import com.duoplay.app.domain.repository.AuthRepository
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Offline-first auth. Works with no Supabase keys: profiles are created
 * locally and persisted in [PreferencesStore] (id + display name + xp/coins).
 * Email sign-in never contacts a server here; it only validates the shape
 * of the input and returns a stable local profile. Google sign-in accepts
 * any non-blank token and creates the same kind of local profile.
 */
@Singleton
class LocalAuthRepository @Inject constructor(
    private val prefs: PreferencesStore,
) : AuthRepository {

    private var cachedProfile: Profile? = null

    override suspend fun currentProfile(): Profile? {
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
        if (!isValidEmail(email)) {
            return Result.failure(IllegalArgumentException("Enter a valid email address."))
        }
        if (password.length < 6) {
            return Result.failure(IllegalArgumentException("Password must be at least 6 characters."))
        }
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
        return Result.success(profile)
    }

    override suspend fun signUpWithEmail(email: String, password: String, displayName: String): Result<Profile> {
        if (!isValidEmail(email)) {
            return Result.failure(IllegalArgumentException("Enter a valid email address."))
        }
        if (password.length < 6) {
            return Result.failure(IllegalArgumentException("Password must be at least 6 characters."))
        }
        if (displayName.isBlank()) {
            return Result.failure(IllegalArgumentException("Enter a display name."))
        }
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
        return Result.success(profile)
    }

    override suspend fun signInWithGoogle(idToken: String): Result<Profile> {
        if (idToken.isBlank()) {
            return Result.failure(IllegalArgumentException("Google sign-in did not return a token."))
        }
        val displayName = prefs.getProfileName() ?: "Player"
        val profile = Profile(
            id = prefs.getProfileId() ?: UUID.randomUUID().toString(),
            displayName = displayName,
            avatarInitials = Profile.initialsFor(displayName),
            level = 1,
            xp = prefs.getXp(),
            coins = prefs.getCoins(),
            createdAtEpochMs = System.currentTimeMillis(),
        )
        prefs.setProfile(profile.id, profile.displayName)
        cachedProfile = profile
        return Result.success(profile)
    }

    override suspend fun signOut() {
        cachedProfile = null
        prefs.clearProfile()
    }

    override fun isConfigured(): Boolean = SupabaseConfig.isConfigured()

    private fun isValidEmail(email: String): Boolean {
        val trimmed = email.trim()
        return trimmed.contains("@") && trimmed.substringAfter("@").contains(".") &&
            trimmed.indexOf("@") > 0
    }
}
