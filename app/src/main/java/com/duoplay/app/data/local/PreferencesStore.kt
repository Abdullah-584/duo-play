package com.duoplay.app.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.duoplay.app.core.util.CleanupScope
import com.duoplay.app.core.util.LocalDataCleanup
import com.duoplay.app.domain.engine.HeartsEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.duoPlayDataStore: DataStore<Preferences> by preferencesDataStore(name = "duoplay_prefs")

/**
 * Local preferences (DataStore). Theme mode values: "system", "light", "dark".
 *
 * Two groups of state live here. The settings group (theme, notifications,
 * haptics, 8pm reminder, onboarding, display-name override) is used
 * by the settings/home view models. The data-layer group (profile id/name,
 * pair id, invite code, local partner id/name, last played date, coins/xp,
 * streak counters) is
 * used by the local repositories so offline play survives app restarts.
 *
 * Plain constructor on purpose: di/AppModule.kt provides this class with a
 * @Provides method, so it must NOT also carry an @Inject constructor (that
 * would be a duplicate Hilt binding and the app would not compile).
 */
class PreferencesStore(private val context: Context) {
    private val dataStore: DataStore<Preferences> = context.duoPlayDataStore

    /**
     * The preferences stream with read failures contained (Phase 3
     * item 5): a corrupt/unreadable DataStore file surfaces as empty
     * preferences (every setting reads as its default) instead of
     * crashing every collector — theme, settings, session routing.
     * Non-IO failures still propagate.
     */
    private val safeData: Flow<Preferences> = dataStore.data.catch { e ->
        if (e is IOException) {
            emit(androidx.datastore.preferences.core.emptyPreferences())
        } else {
            throw e
        }
    }

    // v1.18 redesign (UX Pilot, spec §1): the reference is dark
    // everywhere, so the default theme mode is "dark" (was "system").
    // The Light / Dark / System setting itself is unchanged.
    val themeMode: Flow<String> = safeData.map { it[Keys.THEME_MODE] ?: "dark" }
    val notificationsEnabled: Flow<Boolean> = safeData.map { it[Keys.NOTIFICATIONS] ?: true }
    val hapticsEnabled: Flow<Boolean> = safeData.map { it[Keys.HAPTICS] ?: true }
    val reminder8pm: Flow<Boolean> = safeData.map { it[Keys.REMINDER_8PM] ?: false }
    val onboardingDone: Flow<Boolean> = safeData.map { it[Keys.ONBOARDING_DONE] ?: false }
    val displayNameOverride: Flow<String?> = safeData.map { it[Keys.DISPLAY_NAME] }

    // Data-layer flows (local repositories).
    val profileIdFlow: Flow<String?> = safeData.map { it[Keys.PROFILE_ID] }
    val profileNameFlow: Flow<String?> = safeData.map { it[Keys.PROFILE_NAME] }
    val pairIdFlow: Flow<String?> = safeData.map { it[Keys.PAIR_ID] }
    val inviteCodeFlow: Flow<String?> = safeData.map { it[Keys.INVITE_CODE] }
    val lastPlayedDateFlow: Flow<String?> = safeData.map { it[Keys.LAST_PLAYED_DATE] }
    val coinsFlow: Flow<Int> = safeData.map { it[Keys.COINS] ?: 0 }
    val xpFlow: Flow<Int> = safeData.map { it[Keys.XP] ?: 0 }

    // Hearts economy flows (local/offline balance, themes and daily claims).
    val heartsBalanceFlow: Flow<Int> = safeData.map { it[Keys.HEARTS_BALANCE] ?: 0 }
    val ownedThemesFlow: Flow<Set<String>> = safeData.map { parseThemeSet(it[Keys.OWNED_THEMES]) }
    val equippedThemeIdFlow: Flow<String> = safeData.map { it[Keys.EQUIPPED_THEME_ID] ?: "midnight_navy" }

    suspend fun themeModeNow(): String = themeMode.first()
    suspend fun onboardingDoneNow(): Boolean = onboardingDone.first()

    /** Theme value ("dark", "light" or "system"); alias of [themeModeNow]. */
    suspend fun getTheme(): String = themeModeNow()

    suspend fun getProfileId(): String? = safeData.first()[Keys.PROFILE_ID]
    suspend fun getProfileName(): String? = safeData.first()[Keys.PROFILE_NAME]
    suspend fun getPairId(): String? = safeData.first()[Keys.PAIR_ID]
    suspend fun getInviteCode(): String? = safeData.first()[Keys.INVITE_CODE]
    suspend fun getPartnerId(): String? = safeData.first()[Keys.PARTNER_ID]
    suspend fun getPartnerName(): String? = safeData.first()[Keys.PARTNER_NAME]
    suspend fun getLastPlayedDate(): String? = safeData.first()[Keys.LAST_PLAYED_DATE]
    suspend fun getCoins(): Int = safeData.first()[Keys.COINS] ?: 0
    suspend fun getXp(): Int = safeData.first()[Keys.XP] ?: 0
    suspend fun getStreakCurrentDays(): Int = safeData.first()[Keys.STREAK_CURRENT_DAYS] ?: 0
    suspend fun getStreakLongestDays(): Int = safeData.first()[Keys.STREAK_LONGEST_DAYS] ?: 0
    /**
     * Streak length as of the last played date (Phase 4): follows the
     * live streak while it is alive, and keeps the old length after
     * the streak breaks, so a paid restore can bring it back.
     */
    suspend fun getLastStreakDays(): Int = safeData.first()[Keys.STREAK_LAST_STREAK_DAYS] ?: 0
    /** Epoch ms when the local pair was archived by unpair (Phase 4), null when the pair is active. */
    suspend fun getPairArchivedAtEpochMs(): Long? = safeData.first()[Keys.PAIR_ARCHIVED_AT_EPOCH_MS]

    // Hearts economy (stored as plain values; theme/claim sets are comma-separated).
    suspend fun getHeartsBalance(): Int = safeData.first()[Keys.HEARTS_BALANCE] ?: 0

    /**
     * Per-profile hearts balances ("profileId=balance,..."). A profile with
     * no entry falls back to the legacy single [HEARTS_BALANCE] value so
     * hearts earned before per-profile balances existed are not lost.
     */
    suspend fun getHeartsBalanceFor(profileId: String): Int {
        val prefs = safeData.first()
        val map = HeartsEngine.parseBalances(prefs[Keys.HEARTS_BALANCES].orEmpty())
        return map[profileId] ?: (prefs[Keys.HEARTS_BALANCE] ?: 0)
    }

    suspend fun setHeartsBalanceFor(profileId: String, value: Int) {
        dataStore.edit { prefs ->
            val map = HeartsEngine.parseBalances(prefs[Keys.HEARTS_BALANCES].orEmpty())
                .toMutableMap()
            map[profileId] = value.coerceAtLeast(0)
            prefs[Keys.HEARTS_BALANCES] = HeartsEngine.serializeBalances(map)
        }
    }
    suspend fun getOwnedThemes(): Set<String> = parseThemeSet(safeData.first()[Keys.OWNED_THEMES])
    suspend fun getEquippedThemeId(): String = safeData.first()[Keys.EQUIPPED_THEME_ID] ?: "midnight_navy"
    suspend fun getClaimedDaily(): Set<String> = parseCsvSet(safeData.first()[Keys.CLAIMED_DAILY])

    /** Restores used in [monthKey] ("yyyy-MM"). 0 when nothing is stored for that month. */
    suspend fun getRestoresForMonth(monthKey: String): Int {
        val stored = safeData.first()[Keys.RESTORES_BY_MONTH] ?: return 0
        val parts = stored.split(":")
        return if (parts.size == 2 && parts[0] == monthKey) parts[1].toIntOrNull() ?: 0 else 0
    }

    /**
     * Epoch ms of the newest chat message the user has had open for
     * [pairId] (v1.19 Fix 1: drives the Home bell dot — see
     * [com.duoplay.app.core.util.ChatUnread]). 0 when Chat was never
     * opened for this pair, which honestly means every partner
     * message is unread. Stored per pair as "pairId=epochMs,..."
     * (same shape as the per-profile hearts balances).
     */
    suspend fun getChatLastRead(pairId: String): Long {
        val map = parseLongMap(safeData.first()[Keys.CHAT_LAST_READ_BY_PAIR])
        return map[pairId] ?: 0L
    }

    suspend fun setThemeMode(mode: String) {
        dataStore.edit { it[Keys.THEME_MODE] = mode }
    }

    /** Sets the theme ("dark", "light" or "system"); alias of [setThemeMode]. */
    suspend fun setTheme(theme: String) {
        require(theme in setOf("dark", "light", "system")) { "Unknown theme: $theme" }
        setThemeMode(theme)
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.NOTIFICATIONS] = enabled }
    }

    suspend fun setHapticsEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.HAPTICS] = enabled }
    }

    suspend fun setReminder8pm(enabled: Boolean) {
        dataStore.edit { it[Keys.REMINDER_8PM] = enabled }
    }

    suspend fun setOnboardingDone(done: Boolean) {
        dataStore.edit { it[Keys.ONBOARDING_DONE] = done }
    }

    suspend fun setDisplayNameOverride(name: String) {
        dataStore.edit { it[Keys.DISPLAY_NAME] = name }
    }

    suspend fun setProfile(id: String, displayName: String) {
        dataStore.edit { prefs ->
            prefs[Keys.PROFILE_ID] = id
            prefs[Keys.PROFILE_NAME] = displayName
        }
    }

    suspend fun clearProfile() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.PROFILE_ID)
            prefs.remove(Keys.PROFILE_NAME)
        }
    }

    suspend fun setPairId(pairId: String?) {
        dataStore.edit { prefs ->
            if (pairId == null) prefs.remove(Keys.PAIR_ID) else prefs[Keys.PAIR_ID] = pairId
        }
    }

    suspend fun setInviteCode(code: String?) {
        dataStore.edit { prefs ->
            if (code == null) prefs.remove(Keys.INVITE_CODE) else prefs[Keys.INVITE_CODE] = code
        }
    }

    /**
     * Stores the local second player added by name (see
     * LocalPairingRepository.addLocalPartner): a stable generated uuid
     * plus the display name. Never the literal "player-two".
     */
    suspend fun setPartner(id: String, displayName: String) {
        dataStore.edit { prefs ->
            prefs[Keys.PARTNER_ID] = id
            prefs[Keys.PARTNER_NAME] = displayName
        }
    }

    suspend fun clearPartner() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.PARTNER_ID)
            prefs.remove(Keys.PARTNER_NAME)
        }
    }

    suspend fun setLastPlayedDate(date: String?) {
        dataStore.edit { prefs ->
            if (date == null) prefs.remove(Keys.LAST_PLAYED_DATE) else prefs[Keys.LAST_PLAYED_DATE] = date
        }
    }

    suspend fun setCoins(coins: Int) {
        dataStore.edit { prefs -> prefs[Keys.COINS] = coins }
    }

    suspend fun setXp(xp: Int) {
        dataStore.edit { prefs -> prefs[Keys.XP] = xp }
    }

    suspend fun setStreak(currentDays: Int, longestDays: Int) {
        dataStore.edit { prefs ->
            prefs[Keys.STREAK_CURRENT_DAYS] = currentDays
            prefs[Keys.STREAK_LONGEST_DAYS] = longestDays
        }
    }

    suspend fun setLastStreakDays(days: Int) {
        dataStore.edit { prefs -> prefs[Keys.STREAK_LAST_STREAK_DAYS] = days.coerceAtLeast(0) }
    }

    suspend fun setPairArchivedAtEpochMs(epochMs: Long?) {
        dataStore.edit { prefs ->
            if (epochMs == null) prefs.remove(Keys.PAIR_ARCHIVED_AT_EPOCH_MS)
            else prefs[Keys.PAIR_ARCHIVED_AT_EPOCH_MS] = epochMs
        }
    }

    suspend fun setHeartsBalance(v: Int) {
        dataStore.edit { prefs -> prefs[Keys.HEARTS_BALANCE] = v }
    }

    suspend fun setOwnedThemes(ids: Set<String>) {
        dataStore.edit { prefs -> prefs[Keys.OWNED_THEMES] = ids.joinToString(",") }
    }

    suspend fun setEquippedThemeId(id: String) {
        dataStore.edit { prefs -> prefs[Keys.EQUIPPED_THEME_ID] = id }
    }

    suspend fun setClaimedDaily(ids: Set<String>) {
        dataStore.edit { prefs -> prefs[Keys.CLAIMED_DAILY] = ids.joinToString(",") }
    }

    suspend fun setRestoresForMonth(monthKey: String, count: Int) {
        dataStore.edit { prefs -> prefs[Keys.RESTORES_BY_MONTH] = "$monthKey:$count" }
    }

    /**
     * Advances the chat-read watermark for [pairId] to [epochMs].
     * Only ever moves forward: a smaller value is ignored, so a
     * message once read can never become unread again.
     */
    suspend fun setChatLastRead(pairId: String, epochMs: Long) {
        dataStore.edit { prefs ->
            val map = parseLongMap(prefs[Keys.CHAT_LAST_READ_BY_PAIR]).toMutableMap()
            val current = map[pairId] ?: 0L
            if (epochMs > current) {
                map[pairId] = epochMs
                prefs[Keys.CHAT_LAST_READ_BY_PAIR] = serializeLongMap(map)
            }
        }
    }

    /** Clears pairing state (pair id + invite code + local partner) without touching the profile. */
    suspend fun clearPairing() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.PAIR_ID)
            prefs.remove(Keys.INVITE_CODE)
            prefs.remove(Keys.PARTNER_ID)
            prefs.remove(Keys.PARTNER_NAME)
        }
    }

    /** Clears every stored preference. */
    suspend fun clearAll() {
        dataStore.edit { prefs -> prefs.clear() }
    }

    /**
     * Removes the chat last-read watermark entry for [pairId] only
     * (Phase 3 item 4, unpair): the archived pair's messages stay
     * readable, but its unread bookkeeping does not carry over.
     * Other pairs' entries are untouched.
     */
    suspend fun clearChatLastRead(pairId: String) {
        dataStore.edit { prefs ->
            val map = parseLongMap(prefs[Keys.CHAT_LAST_READ_BY_PAIR]).toMutableMap()
            if (map.remove(pairId) != null) {
                if (map.isEmpty()) {
                    prefs.remove(Keys.CHAT_LAST_READ_BY_PAIR)
                } else {
                    prefs[Keys.CHAT_LAST_READ_BY_PAIR] = serializeLongMap(map)
                }
            }
        }
    }

    /**
     * Sign-out cleanup (Phase 3 item 4): removes every user- and
     * pair-scoped preference in the [CleanupScope.SIGN_OUT] plan —
     * profile, pair, partner, invite code, display-name override,
     * hearts, owned/equipped themes, claims, streak, coins/XP and
     * chat watermarks — so nothing from the previous user shows for
     * the next account on this phone. Device preferences (theme
     * mode, notifications, haptics, 8pm reminder, onboarding-done)
     * survive; see [LocalDataCleanup].
     */
    suspend fun clearForSignOut() {
        val names = LocalDataCleanup.planFor(CleanupScope.SIGN_OUT).prefsKeysToClear
        dataStore.edit { prefs ->
            for (key in Keys.all) {
                if (key.name in names) {
                    @Suppress("UNCHECKED_CAST")
                    prefs.remove(key as Preferences.Key<Any>)
                }
            }
        }
    }

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val NOTIFICATIONS = booleanPreferencesKey("notifications")
        val HAPTICS = booleanPreferencesKey("haptics")
        val REMINDER_8PM = booleanPreferencesKey("reminder_8pm")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val DISPLAY_NAME = stringPreferencesKey("display_name_override")
        val PROFILE_ID = stringPreferencesKey("profile_id")
        val PROFILE_NAME = stringPreferencesKey("profile_name")
        val PAIR_ID = stringPreferencesKey("pair_id")
        val INVITE_CODE = stringPreferencesKey("invite_code")
        val PARTNER_ID = stringPreferencesKey("partner_id")
        val PARTNER_NAME = stringPreferencesKey("partner_name")
        val LAST_PLAYED_DATE = stringPreferencesKey("last_played_date")
        val COINS = intPreferencesKey("coins")
        val XP = intPreferencesKey("xp")
        val STREAK_CURRENT_DAYS = intPreferencesKey("streak_current_days")
        val STREAK_LONGEST_DAYS = intPreferencesKey("streak_longest_days")
        val STREAK_LAST_STREAK_DAYS = intPreferencesKey("streak_last_streak_days")
        val PAIR_ARCHIVED_AT_EPOCH_MS = longPreferencesKey("pair_archived_at_epoch_ms")
        val HEARTS_BALANCE = intPreferencesKey("hearts_balance")
        val HEARTS_BALANCES = stringPreferencesKey("hearts_balances")
        val OWNED_THEMES = stringPreferencesKey("owned_themes")
        val EQUIPPED_THEME_ID = stringPreferencesKey("equipped_theme_id")
        val CLAIMED_DAILY = stringPreferencesKey("claimed_daily")
        val RESTORES_BY_MONTH = stringPreferencesKey("restores_by_month")
        val CHAT_LAST_READ_BY_PAIR = stringPreferencesKey("chat_last_read_by_pair")

        /** Every key above, for plan-driven cleanup ([clearForSignOut]). */
        val all: List<Preferences.Key<*>> = listOf(
            THEME_MODE, NOTIFICATIONS, HAPTICS, REMINDER_8PM, ONBOARDING_DONE,
            DISPLAY_NAME, PROFILE_ID, PROFILE_NAME, PAIR_ID, INVITE_CODE,
            PARTNER_ID, PARTNER_NAME, LAST_PLAYED_DATE, COINS, XP,
            STREAK_CURRENT_DAYS, STREAK_LONGEST_DAYS, STREAK_LAST_STREAK_DAYS,
            PAIR_ARCHIVED_AT_EPOCH_MS, HEARTS_BALANCE, HEARTS_BALANCES,
            OWNED_THEMES, EQUIPPED_THEME_ID, CLAIMED_DAILY, RESTORES_BY_MONTH,
            CHAT_LAST_READ_BY_PAIR,
        )
    }

    /**
     * Owned theme ids from a comma-separated string. The free
     * "midnight_navy" theme is owned by default when nothing is stored yet.
     */
    private fun parseThemeSet(raw: String?): Set<String> =
        if (raw.isNullOrBlank()) {
            setOf("midnight_navy")
        } else {
            raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        }

    private fun parseCsvSet(raw: String?): Set<String> =
        if (raw.isNullOrBlank()) {
            emptySet()
        } else {
            raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        }

    /**
     * A "key=value,..." map with long values (chat last-read per
     * pair). Malformed entries are skipped, never crash the read.
     */
    private fun parseLongMap(raw: String?): Map<String, Long> {
        if (raw.isNullOrBlank()) return emptyMap()
        val map = mutableMapOf<String, Long>()
        raw.split(",").forEach { part ->
            val kv = part.split("=", limit = 2)
            if (kv.size == 2) {
                kv[1].toLongOrNull()?.let { map[kv[0]] = it }
            }
        }
        return map
    }

    private fun serializeLongMap(map: Map<String, Long>): String =
        map.entries.joinToString(",") { "${it.key}=${it.value}" }
}
