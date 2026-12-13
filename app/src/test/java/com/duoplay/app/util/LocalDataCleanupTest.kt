package com.duoplay.app.util

import com.duoplay.app.core.util.CleanupScope
import com.duoplay.app.core.util.LocalDataCleanup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Local-data cleanup plans (Phase 3 item 4): sign-out and account
 * deletion must leave nothing of the previous user behind, unpair
 * must keep the archived pair's history (Phase 4 design).
 */
class LocalDataCleanupTest {

    @Test
    fun `sign-out clears every user and pair preference`() {
        val plan = LocalDataCleanup.planFor(CleanupScope.SIGN_OUT)
        val mustClear = setOf(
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
        assertEquals(mustClear, plan.prefsKeysToClear)
    }

    @Test
    fun `sign-out keeps only device preferences`() {
        val plan = LocalDataCleanup.planFor(CleanupScope.SIGN_OUT)
        for (key in LocalDataCleanup.DEVICE_PREF_KEYS) {
            assertFalse("$key is a device preference and must survive sign-out", key in plan.prefsKeysToClear)
        }
        assertEquals(
            LocalDataCleanup.ALL_PREF_KEYS - LocalDataCleanup.DEVICE_PREF_KEYS,
            plan.prefsKeysToClear,
        )
    }

    @Test
    fun `sign-out wipes room, note reminders and pending invite`() {
        val plan = LocalDataCleanup.planFor(CleanupScope.SIGN_OUT)
        assertTrue(plan.clearRoomCache)
        assertTrue(plan.cancelNoteReminders)
        assertTrue(plan.clearPendingDeepLink)
        assertTrue(plan.bumpLocalDataEpoch)
        // The 8pm toggle survives as a device preference, so its
        // generic daily reminder work survives with it.
        assertFalse(plan.cancelDailyReminder)
    }

    @Test
    fun `account deletion clears everything including device preferences`() {
        val plan = LocalDataCleanup.planFor(CleanupScope.ACCOUNT_DELETION)
        assertEquals(LocalDataCleanup.ALL_PREF_KEYS, plan.prefsKeysToClear)
        assertTrue(plan.clearRoomCache)
        assertTrue(plan.cancelNoteReminders)
        assertTrue(plan.cancelDailyReminder)
        assertTrue(plan.clearPendingDeepLink)
        assertTrue(plan.bumpLocalDataEpoch)
    }

    @Test
    fun `unpair keeps history, profile and theme`() {
        val plan = LocalDataCleanup.planFor(CleanupScope.UNPAIR)
        // The archived pair's history stays readable by design: no
        // Room wipe and no whole-preference clear. Only the pair's
        // chat watermark entry (removed per pair) and its note
        // reminders are pair-scoped live state.
        assertTrue(plan.prefsKeysToClear.isEmpty())
        assertFalse(plan.clearRoomCache)
        assertTrue(plan.cancelNoteReminders)
        assertFalse(plan.cancelDailyReminder)
        assertFalse(plan.clearPendingDeepLink)
        assertFalse(plan.bumpLocalDataEpoch)
    }

    @Test
    fun `every known preference key is classified`() {
        // 26 keys in PreferencesStore: 5 device + 21 user/pair. If a
        // key is added to the store, this count must move with it so
        // the new key is classified instead of leaking by default.
        assertEquals(26, LocalDataCleanup.ALL_PREF_KEYS.size)
        assertEquals(5, LocalDataCleanup.DEVICE_PREF_KEYS.size)
        assertTrue(LocalDataCleanup.ALL_PREF_KEYS.containsAll(LocalDataCleanup.DEVICE_PREF_KEYS))
    }
}
