package com.duoplay.app.data.remote

import com.duoplay.app.BuildConfig

/**
 * Reads the Supabase project URL and anon key from BuildConfig. Those
 * values come from local.properties (supabase.url / supabase.anonKey) and
 * are never committed to source control. See supabase/SETUP.md.
 *
 * No real keys appear anywhere in this file or in the codebase.
 */
object SupabaseConfig {
    /** Project URL, for example https://xyzcompany.supabase.co. Blank when unset. */
    val url: String get() = BuildConfig.SUPABASE_URL

    /** Public anon key for the project. Blank when unset. */
    val anonKey: String get() = BuildConfig.SUPABASE_ANON_KEY

    /**
     * True only when both values are present and the URL is a real https
     * Supabase URL. The app runs fully offline (local repositories) when
     * this is false.
     */
    fun isConfigured(): Boolean =
        url.isNotBlank() && anonKey.isNotBlank() && url.startsWith("https://")
}
