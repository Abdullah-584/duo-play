package com.duoplay.app.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.duoplay.app.domain.engine.HeartsEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.duoPlayDataStore: DataStore<Preferences> by preferencesDataStore(name = "duoplay_prefs")

/**
 * Local preferences (DataStore). Theme mode values: "system", "light", "dark".
 *
 * Two groups of state live here. The settings group (theme, notifications,
 * sound, haptics, 8pm reminder, onboarding, display-name override) is used
 * by the settings/home view models. The data-layer group (profile id/name,
 * pair id, invite code, last played date, coins/xp, streak counters) is
 * used by the local repositories so offline play survives app restarts.
 *
 * Plain constructor on purpose: di/AppModule.kt provides this class with a
 * @Provides method, so it must NOT also carry an @Inject constructor (that
 * would be a duplicate Hilt binding and the app would not compile).
 */
class PreferencesStore(private val context: Context) {
    private val dataStore: DataStore<Preferences> = context.duoPlayDataStore

    val themeMode: Flow<String> = dataStore.data.map { it[Keys.THEME_MODE] ?: "system" }
    val notificationsEnabled: Flow<Boolean> = dataStore.data.map { it[Keys.NOTIFICATIONS] ?: true }
    val soundEnabled: Flow<Boolean> = dataStore.data.map { it[Keys.SOUND] ?: true }
    val hapticsEnabled: Flow<Boolean> = dataStore.data.map { it[Keys.HAPTICS] ?: true }
    val reminder8pm: Flow<Boolean> = dataStore.data.map { it[Keys.REMINDER_8PM] ?: false }
    val onboardingDone: Flow<Boolean> = dataStore.data.map { it[Keys.ONBOARDING_DONE] ?: false }
    val displayNameOverride: Flow<String?> = dataStore.data.map { it[Keys.DISPLAY_NAME] }

    // Data-layer flows (local repositories).
    val profileIdFlow: Flow<String?> = dataStore.data.map { it[Keys.PROFILE_ID] }
    val profileNameFlow: Flow<String?> = dataStore.data.map { it[Keys.PROFILE_NAME] }
    val pairIdFlow: Flow<String?> = dataStore.data.map { it[Keys.PAIR_ID] }
    val inviteCodeFlow: Flow<String?> = dataStore.data.map { it[Keys.INVITE_CODE] }
    val lastPlayedDateFlow: Flow<String?> = dataStore.data.map { it[Keys.LAST_PLAYED_DATE] }
    val coinsFlow: Flow<Int> = dataStore.data.map { it[Keys.COINS] ?: 0 }
    val xpFlow: Flow<Int> = dataStore.data.map { it[Keys.XP] ?: 0 }

    // Hearts economy flows (local/offline balance, themes and daily claims).
    val heartsBalanceFlow: Flow<Int> = dataStore.data.map { it[Keys.HEARTS_BALANCE] ?: 0 }
    val ownedThemesFlow: Flow<Set<String>> = dataStore.data.map { parseThemeSet(it[Keys.OWNED_THEMES]) }
    val equippedThemeIdFlow: Flow<String> = dataStore.data.map { it[Keys.EQUIPPED_THEME_ID] ?: "midnight_navy" }

    suspend fun themeModeNow(): String = themeMode.first()
    suspend fun onboardingDoneNow(): Boolean = onboardingDone.first()

    /** Theme value ("dark", "light" or "system"); alias of [themeModeNow]. */
    suspend fun getTheme(): String = themeModeNow()

    suspend fun getProfileId(): String? = dataStore.data.first()[Keys.PROFILE_ID]
    suspend fun getProfileName(): String? = dataStore.data.first()[Keys.PROFILE_NAME]
    suspend fun getPairId(): String? = dataStore.data.first()[Keys.PAIR_ID]
    suspend fun getInviteCode(): String? = dataStore.data.first()[Keys.INVITE_CODE]
    suspend fun getLastPlayedDate(): String? = dataStore.data.first()[Keys.LAST_PLAYED_DATE]
    suspend fun getCoins(): Int = dataStore.data.first()[Keys.COINS] ?: 0
    suspend fun getXp(): Int = dataStore.data.first()[Keys.XP] ?: 0
    suspend fun getStreakCurrentDays(): Int = dataStore.data.first()[Keys.STREAK_CURRENT_DAYS] ?: 0
    suspend fun getStreakLongestDays(): Int = dataStore.data.first()[Keys.STREAK_LONGEST_DAYS] ?: 0

    // Hearts economy (stored as plain values; theme/claim sets are comma-separated).
    suspend fun getHeartsBalance(): Int = dataStore.data.first()[Keys.HEARTS_BALANCE] ?: 0

    /**
     * Per-profile hearts balances ("profileId=balance,..."). A profile with
     * no entry falls back to the legacy single [HEARTS_BALANCE] value so
     * hearts earned before per-profile balances existed are not lost.
     */
    suspend fun getHeartsBalanceFor(profileId: String): Int {
        val prefs = dataStore.data.first()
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
    suspend fun getOwnedThemes(): Set<String> = parseThemeSet(dataStore.data.first()[Keys.OWNED_THEMES])
    suspend fun getEquippedThemeId(): String = dataStore.data.first()[Keys.EQUIPPED_THEME_ID] ?: "midnight_navy"
    suspend fun getClaimedDaily(): Set<String> = parseCsvSet(dataStore.data.first()[Keys.CLAIMED_DAILY])

    /** Restores used in [monthKey] ("yyyy-MM"). 0 when nothing is stored for that month. */
    suspend fun getRestoresForMonth(monthKey: String): Int {
        val stored = dataStore.data.first()[Keys.RESTORES_BY_MONTH] ?: return 0
        val parts = stored.split(":")
        return if (parts.size == 2 && parts[0] == monthKey) parts[1].toIntOrNull() ?: 0 else 0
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

    suspend fun setSoundEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.SOUND] = enabled }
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

    /** Clears pairing state (pair id + invite code) without touching the profile. */
    suspend fun clearPairing() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.PAIR_ID)
            prefs.remove(Keys.INVITE_CODE)
        }
    }

    /** Clears every stored preference. */
    suspend fun clearAll() {
        dataStore.edit { prefs -> prefs.clear() }
    }

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val NOTIFICATIONS = booleanPreferencesKey("notifications")
        val SOUND = booleanPreferencesKey("sound")
        val HAPTICS = booleanPreferencesKey("haptics")
        val REMINDER_8PM = booleanPreferencesKey("reminder_8pm")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val DISPLAY_NAME = stringPreferencesKey("display_name_override")
        val PROFILE_ID = stringPreferencesKey("profile_id")
        val PROFILE_NAME = stringPreferencesKey("profile_name")
        val PAIR_ID = stringPreferencesKey("pair_id")
        val INVITE_CODE = stringPreferencesKey("invite_code")
        val LAST_PLAYED_DATE = stringPreferencesKey("last_played_date")
        val COINS = intPreferencesKey("coins")
        val XP = intPreferencesKey("xp")
        val STREAK_CURRENT_DAYS = intPreferencesKey("streak_current_days")
        val STREAK_LONGEST_DAYS = intPreferencesKey("streak_longest_days")
        val HEARTS_BALANCE = intPreferencesKey("hearts_balance")
        val HEARTS_BALANCES = stringPreferencesKey("hearts_balances")
        val OWNED_THEMES = stringPreferencesKey("owned_themes")
        val EQUIPPED_THEME_ID = stringPreferencesKey("equipped_theme_id")
        val CLAIMED_DAILY = stringPreferencesKey("claimed_daily")
        val RESTORES_BY_MONTH = stringPreferencesKey("restores_by_month")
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
}
