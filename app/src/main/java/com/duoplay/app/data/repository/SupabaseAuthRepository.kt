package com.duoplay.app.data.repository

import com.duoplay.app.core.util.AuthValidation
import com.duoplay.app.data.remote.SupabaseClientProvider
import com.duoplay.app.data.remote.SupabaseConfig
import com.duoplay.app.domain.model.AuthSessionState
import com.duoplay.app.domain.model.EmailConfirmationRequired
import com.duoplay.app.domain.model.Profile
import com.duoplay.app.domain.repository.AuthRepository
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.OtpType
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.rpc
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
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
 *
 * Email-only auth: there is no Google sign-in (removed in Phase 2).
 *
 * supabase-kt 3.8.0 APIs used here (verified against the 3.8.0 source,
 * `Auth.kt` / `status/SessionStatus.kt` /
 * `user/UserInfo.kt` on the `supabase/supabase-kt` 3.8.0 tag):
 * - `auth.sessionStatus: StateFlow<SessionStatus>` with
 *   `Initializing` / `Authenticated(session)` / `NotAuthenticated` /
 *   `RefreshFailure(cause)`
 * - `suspend fun auth.awaitInitialization()` — returns once the saved
 *   session has been loaded from storage (or failed to), so the first
 *   value after it is a real answer, not "still loading"
 * - `suspend fun auth.resetPasswordForEmail(email, redirectUrl =
 *   defaultRedirectUrl(), captchaToken = null)` — the reset link
 *   redirects back to the app through the platform default (Android
 *   deeplink); the new password itself is set with `updateUser`, which
 *   is deep-link handling and belongs to Phase 5, not this screen
 * - `suspend fun auth.resendEmail(type: OtpType.Email, email,
 *   captchaToken = null, redirectUrl = defaultRedirectUrl())` with
 *   `OtpType.Email.SIGNUP` for the sign-up confirmation email
 * - `auth.currentUserOrNull()` / `auth.currentSessionOrNull()`
 * - `auth.signOut(scope = SignOutScope.LOCAL)` (the default)
 */
@Singleton
class SupabaseAuthRepository @Inject constructor() : AuthRepository {

    private fun client(): SupabaseClient? = SupabaseClientProvider.getClient()

    private fun notConfigured(): IllegalStateException =
        IllegalStateException("Supabase is not configured. Add supabase.url and supabase.anonKey to local.properties.")

    /**
     * Waits for the saved session to finish loading
     * (`Auth.awaitInitialization()`), then mirrors `SessionStatus` as
     * [AuthSessionState]. A restored session fetches (or, if the
     * profiles row is somehow missing, creates) the profile, so
     * [AuthSessionState.SignedIn] always carries a profile. A session
     * whose refresh failed (`SessionStatus.RefreshFailure`) is treated
     * as signed out: the user can sign in again, and if the background
     * refresh later succeeds the status flips back to Authenticated
     * and the stream emits SignedIn.
     */
    override val sessionState: Flow<AuthSessionState> = flow {
        val supabase = client()
        if (supabase == null) {
            emit(AuthSessionState.SignedOut)
            return@flow
        }
        try {
            supabase.auth.awaitInitialization()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Saved-session load failed: signed out, not a crash or
            // an endless loading screen (see the catch below).
            emit(AuthSessionState.SignedOut)
            return@flow
        }
        supabase.auth.sessionStatus.map { status ->
            when (status) {
                is SessionStatus.Authenticated -> {
                    val user = status.session.user
                        ?: return@map AuthSessionState.SignedOut
                    val profile = currentProfile()
                        ?: fetchOrCreateProfile(supabase, user.id, displayNameFor(user))
                    AuthSessionState.SignedIn(profile)
                }
                SessionStatus.Initializing -> AuthSessionState.Loading
                else -> AuthSessionState.SignedOut // NotAuthenticated, RefreshFailure
            }
        }.catch { e ->
            // A profile fetch/create failure inside the map above
            // (network, RLS) must not crash the collectors
            // (MainActivity routing, AuthViewModel) or leave the app
            // on the loading screen forever: report SignedOut so the
            // user lands on the auth screen and can sign in again,
            // which re-runs the profile fetch. Cancellation is not
            // a failure and still propagates.
            if (e is CancellationException) throw e
            emit(AuthSessionState.SignedOut)
        }.collect { emit(it) }
    }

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
                ?: throw EmailConfirmationRequired(email)
            fetchOrCreateProfile(supabase, userId, displayName)
        }

    /**
     * Onboarding profile step (online): creates the profiles row when
     * the signed-in user has none yet, or updates the display name of
     * the existing row. Fails when there is no signed-in user — the
     * profile id is the auth user id, so there is nothing to create
     * without a session. Only the profiles row is updated; the auth
     * user metadata keeps the display name from sign-up.
     */
    override suspend fun ensureProfile(displayName: String): Result<Profile> =
        runCatching {
            if (AuthValidation.displayNameError(displayName) != null) {
                throw IllegalArgumentException("Enter a display name.")
            }
            val name = displayName.trim()
            val supabase = client() ?: throw notConfigured()
            val userId = supabase.auth.currentUserOrNull()?.id
                ?: throw IllegalStateException("Sign in first.")
            val existing = supabase.from("profiles").select {
                filter { eq("id", userId) }
            }.decodeSingleOrNull<Profile>()
            if (existing != null) {
                supabase.from("profiles").update(
                    buildJsonObject { put("display_name", name) },
                ) {
                    filter { eq("id", userId) }
                }
                existing.copy(
                    displayName = name,
                    avatarInitials = Profile.initialsFor(name),
                )
            } else {
                fetchOrCreateProfile(supabase, userId, name)
            }
        }

    override suspend fun resetPassword(email: String): Result<Unit> =
        runCatching {
            if (AuthValidation.emailError(email) != null) {
                throw IllegalArgumentException("Enter a valid email address.")
            }
            val supabase = client() ?: throw notConfigured()
            supabase.auth.resetPasswordForEmail(email.trim())
        }

    override suspend fun resendConfirmation(email: String): Result<Unit> =
        runCatching {
            if (AuthValidation.emailError(email) != null) {
                throw IllegalArgumentException("Enter a valid email address.")
            }
            val supabase = client() ?: throw notConfigured()
            supabase.auth.resendEmail(OtpType.Email.SIGNUP, email.trim())
        }

    /**
     * Signs the Supabase session out and drops the cached client.
     * Local user data (preferences, Room cache, note reminders,
     * pending invite link) is cleared by SettingsViewModel, which
     * owns those collaborators — this repository is constructed
     * without them (see AppModule) and must not grow a second,
     * partial cleanup. The one caller is
     * SettingsViewModel.signOut / deleteAccount.
     */
    override suspend fun signOut() {
        runCatching { client()?.auth?.signOut() }
        // signOut() already clears the stored session; dropping the
        // cached client as well guarantees the next session load starts
        // from storage (now empty) instead of any in-memory state.
        // Other repositories fetch the client fresh via getClient(),
        // so no stale references survive.
        SupabaseClientProvider.clear()
    }

    /**
     * Phase 7: permanent account deletion. The server function
     * `delete_my_account` (supabase/migration_phase5.sql) deletes the
     * caller's rows and then the auth user; it takes no arguments, so
     * a caller can only ever delete their own account — there is no
     * user id to spoof. The rpc call itself needs no result decode:
     * the function returns void. After it succeeds the local session
     * is signed out and the cached client dropped, so a stale session
     * can never be reused.
     */
    override suspend fun deleteAccount(): Result<Unit> = runCatching {
        val supabase = client() ?: throw notConfigured()
        supabase.postgrest.rpc("delete_my_account")
        signOut()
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

    /**
     * Display name for a restored session: the `display_name` stored
     * in user metadata at sign-up, else the email prefix, else
     * "Player". Only used when the profiles row is missing and one
     * has to be created; normally the row already exists.
     */
    private fun displayNameFor(user: UserInfo): String {
        val fromMetadata = runCatching {
            user.userMetadata?.get("display_name")?.jsonPrimitive?.contentOrNull
        }.getOrNull()?.takeIf { it.isNotBlank() }
        if (fromMetadata != null) return fromMetadata
        val fromEmail = user.email?.substringBefore("@")?.takeIf { it.isNotBlank() }
        return fromEmail ?: "Player"
    }
}
