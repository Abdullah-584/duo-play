package com.duoplay.app.core.util

/**
 * Which local-data cleanup an account event needs (Phase 3 item 4).
 *
 * The rule behind every plan: nothing from a previous user may show
 * after an account switch on the same phone, while preferences that
 * belong to the DEVICE (not to a user or a pair) survive a sign-out.
 *
 * - [SIGN_OUT]: every user- and pair-scoped preference is cleared
 *   (profile, pair, partner, invite code, display-name override,
 *   hearts balances, owned/equipped themes, daily claims, streak
 *   counters, coins/XP, chat last-read watermarks), the Room cache
 *   is wiped, note reminders are cancelled (their notification text
 *   carries the note title/body), and any pending invite deep link
 *   is dropped so it cannot auto-join the next account. Device
 *   preferences survive: theme mode (light/dark/system),
 *   notifications, haptics, the 8pm reminder toggle — and with it
 *   the daily reminder work, whose text is generic — and the
 *   onboarding-done flag, so the next account on this phone is not
 *   sent through onboarding again (Home still shows the pairing
 *   prompt when unpaired).
 * - [ACCOUNT_DELETION]: everything, device preferences included, so
 *   the next launch is a fresh install. The daily reminder work is
 *   cancelled too.
 * - [UNPAIR]: the pair is ARCHIVED, never deleted (Phase 4 design:
 *   matches, notes and chat history stay readable under the archived
 *   pair id, and offline the Room rows are the only copy). Only the
 *   pair-scoped live state is cleared: that pair's chat last-read
 *   watermark entry and its note reminders. The user's own profile,
 *   theme, hearts and history are kept.
 */
enum class CleanupScope {
    SIGN_OUT,
    ACCOUNT_DELETION,
    UNPAIR,
}

/**
 * The concrete cleanup for one [CleanupScope]. [prefsKeysToClear]
 * holds DataStore preference key NAMES (the strings passed to
 * `stringPreferencesKey` etc. in PreferencesStore); the store maps
 * them back to its typed keys, so this plan stays pure Kotlin and
 * standalone-testable. A key name listed here that the store does
 * not know is ignored by the store — the tests pin the exact sets
 * so a renamed key cannot silently drop out of the cleanup.
 */
data class LocalDataCleanupPlan(
    val prefsKeysToClear: Set<String>,
    /** Wipe every Room table (the offline cache / local-only data). */
    val clearRoomCache: Boolean,
    /** Cancel note reminders (notification text carries note title/body). */
    val cancelNoteReminders: Boolean,
    /** Cancel the daily 8pm reminder work as well. */
    val cancelDailyReminder: Boolean,
    /** Drop a pending `duoplay://join/CODE` invite code. */
    val clearPendingDeepLink: Boolean,
    /**
     * Bump the local-data epoch so in-memory repository caches
     * (local notes/chat/pair) drop what they hold for the previous
     * user instead of serving it to the next one.
     */
    val bumpLocalDataEpoch: Boolean,
)

object LocalDataCleanup {

    /** Preferences that belong to the device, kept across a sign-out. */
    val DEVICE_PREF_KEYS: Set<String> = setOf(
        "theme_mode",
        "notifications",
        "haptics",
        "reminder_8pm",
        "onboarding_done",
    )

    /** Every preference key PreferencesStore defines. */
    val ALL_PREF_KEYS: Set<String> = DEVICE_PREF_KEYS + setOf(
        "display_name_override",
        "profile_id",
        "profile_name",
        "pair_id",
        "invite_code",
        "partner_id",
        "partner_name",
        "last_played_date",
        "coins",
        "xp",
        "streak_current_days",
        "streak_longest_days",
        "streak_last_streak_days",
        "pair_archived_at_epoch_ms",
        "hearts_balance",
        "hearts_balances",
        "owned_themes",
        "equipped_theme_id",
        "claimed_daily",
        "restores_by_month",
        "chat_last_read_by_pair",
    )

    fun planFor(scope: CleanupScope): LocalDataCleanupPlan = when (scope) {
        CleanupScope.SIGN_OUT -> LocalDataCleanupPlan(
            prefsKeysToClear = ALL_PREF_KEYS - DEVICE_PREF_KEYS,
            clearRoomCache = true,
            cancelNoteReminders = true,
            // The 8pm toggle is a device preference and survives, so
            // its (generic-text) daily work survives with it.
            cancelDailyReminder = false,
            clearPendingDeepLink = true,
            bumpLocalDataEpoch = true,
        )
        CleanupScope.ACCOUNT_DELETION -> LocalDataCleanupPlan(
            prefsKeysToClear = ALL_PREF_KEYS,
            clearRoomCache = true,
            cancelNoteReminders = true,
            cancelDailyReminder = true,
            clearPendingDeepLink = true,
            bumpLocalDataEpoch = true,
        )
        CleanupScope.UNPAIR -> LocalDataCleanupPlan(
            // No whole preference is cleared: the chat watermark is
            // removed per pair entry (PreferencesStore
            // .clearChatLastRead), and the archived pair's history
            // stays readable by design.
            prefsKeysToClear = emptySet(),
            clearRoomCache = false,
            cancelNoteReminders = true,
            cancelDailyReminder = false,
            clearPendingDeepLink = false,
            bumpLocalDataEpoch = false,
        )
    }
}
