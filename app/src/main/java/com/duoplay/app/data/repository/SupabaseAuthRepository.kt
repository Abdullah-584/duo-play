package com.duoplay.app.data.repository

import com.duoplay.app.data.remote.SupabaseClientProvider
import com.duoplay.app.data.remote.SupabaseConfig
import com.duoplay.app.domain.model.Profile
import com.duoplay.app.domain.repository.AuthRepository
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.providers.builtin.IDToken
import io.github.jan.supabase.postgrest.from
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Supabase auth, backed by Auth and the public.profiles table.
 *
 * Used only when [SupabaseConfig.isConfigured] is true (see [AppModule]).
 * When Supabase is unconfigured every method fails gracefully with
 * [Result.failure] (or returns null from [currentProfile]) instead of
 * crashing or throwing an uncaught exception.
 */
@Singleton
class SupabaseAuthRepository @Inject constructor() : AuthRepository {

    private fun client(): SupabaseClient? = SupabaseClientProvider.getClient()

    private fun notConfigured(): IllegalStateException =
        IllegalStateException("Supabase is not configured. Add supabase.url and supabase.anonKey to local.properties.")

    override suspend fun currentProfile(): Profile? {
        val supabase = client() ?: return null
        val userId = supabase.auth.currentUserOrNull()?.id ?: return null
        return runCatching {
            supabase.from("profiles").select {
                filter { eq("id", userId) }
            }.decodeSingleOrNull<Profile>()
        }.getOrNull()
    }

    override suspend fun signInWithEmail(email: String, password: String): Result<Profile> =
        runCatching {
            val supabase = client() ?: throw notConfigured()
            supabase.auth.signInWith(Email) {
                this.email = email
                this.password = password
            }
            val userId = supabase.auth.currentUserOrNull()?.id
                ?: throw IllegalStateException("Sign-in succeeded but no user session was returned.")
            fetchOrCreateProfile(supabase, userId, email.substringBefore("@"))
        }

    override suspend fun signUpWithEmail(email: String, password: String, displayName: String): Result<Profile> =
        runCatching {
            val supabase = client() ?: throw notConfigured()
            supabase.auth.signUpWith(Email) {
                this.email = email
                this.password = password
                data = buildJsonObject { put("display_name", displayName) }
            }
            val userId = supabase.auth.currentUserOrNull()?.id
                ?: throw IllegalStateException(
                    "Account created. Check your email to confirm it, then sign in.",
                )
            fetchOrCreateProfile(supabase, userId, displayName)
        }

    override suspend fun signInWithGoogle(idToken: String): Result<Profile> =
        runCatching {
            val supabase = client() ?: throw notConfigured()
            supabase.auth.signInWith(IDToken) {
                this.idToken = idToken
                provider = Google
            }
            val user = supabase.auth.currentUserOrNull()
                ?: throw IllegalStateException("Google sign-in succeeded but no user session was returned.")
            val displayName = user.email?.substringBefore("@") ?: "Player"
            fetchOrCreateProfile(supabase, user.id, displayName)
        }

    override suspend fun signOut() {
        runCatching { client()?.auth?.signOut() }
    }

    override fun isConfigured(): Boolean = SupabaseConfig.isConfigured()

    /**
     * Returns the profile row for [userId], inserting one first when the
     * user has just signed up and has no row yet.
     */
    private suspend fun fetchOrCreateProfile(
        supabase: SupabaseClient,
        userId: String,
        displayName: String,
    ): Profile {
        val existing = supabase.from("profiles").select {
            filter { eq("id", userId) }
        }.decodeSingleOrNull<Profile>()
        if (existing != null) return existing
        val profile = Profile(
            id = userId,
            displayName = displayName,
            avatarInitials = Profile.initialsFor(displayName),
            level = 1,
            xp = 0,
            coins = 0,
            createdAtEpochMs = System.currentTimeMillis(),
        )
        supabase.from("profiles").insert(profile)
        return profile
    }
}
