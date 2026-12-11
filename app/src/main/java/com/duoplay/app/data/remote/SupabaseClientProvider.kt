package com.duoplay.app.data.remote

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.storage.Storage

/**
 * Builds the Supabase client used by the Supabase repositories.
 *
 * Two modes:
 * - Configured: [SupabaseConfig.isConfigured] is true (a real URL and anon
 *   key were supplied through local.properties). A single shared client is
 *   built once with the Postgrest, Auth, Realtime and Storage plugins and
 *   returned by [getClient].
 * - Unconfigured: no URL / anon key is set (the normal case on a fresh
 *   checkout). [getClient] returns null, the Supabase repositories fail
 *   gracefully with [Result.failure] instead of crashing, and the app uses
 *   the local (offline) repository implementations instead. See [AppModule].
 *
 * This file only uses Android-free Supabase APIs; it does not touch any
 * Android class, so no Context is needed to build the client.
 */
object SupabaseClientProvider {
    private var cachedClient: SupabaseClient? = null

    /**
     * The shared Supabase client when configured, or null when
     * [SupabaseConfig.isConfigured] is false. Callers must handle null
     * (the Supabase repositories turn it into a failed Result).
     */
    fun getClient(): SupabaseClient? {
        if (!SupabaseConfig.isConfigured()) return null
        val existing = cachedClient
        if (existing != null) return existing
        val client = createSupabaseClient(
            supabaseUrl = SupabaseConfig.url,
            supabaseKey = SupabaseConfig.anonKey,
        ) {
            install(Auth)
            install(Postgrest)
            install(Realtime)
            install(Storage)
        }
        cachedClient = client
        return client
    }

    /** Drops the cached client (used in tests and after sign-out if needed). */
    fun clear() {
        cachedClient = null
    }
}
