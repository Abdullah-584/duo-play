package com.duoplay.app.notifications

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.duoplay.app.core.util.ReminderScheduling
import com.duoplay.app.data.local.PreferencesStore
import com.duoplay.app.domain.model.Note
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Schedules and cancels reminders with WorkManager (Phase 5).
 *
 * - One note = one unique one-time work, named by
 *   [ReminderScheduling.noteReminderWorkName]. Saving a note with a
 *   future reminder (re)enqueues it; saving without a reminder, or
 *   deleting the note, cancels it. Editing a note re-enqueues with
 *   the new time (REPLACE), so a changed reminder never fires twice
 *   and a removed reminder never fires at all.
 * - The daily 8pm reminder is one unique periodic work (24h) whose
 *   first run is the next 8pm local time.
 * - Nothing is scheduled while the Notifications setting is off; the
 *   caller ([com.duoplay.app.presentation.viewmodel.SettingsViewModel])
 *   cancels all work when that setting is turned off. WorkManager
 *   itself cannot know about the system POST_NOTIFICATIONS permission:
 *   the UI requests it before the user turns reminders on (see
 *   `presentation/components/NotificationPermission.kt`); a scheduled
 *   reminder simply does not display until the permission is granted.
 */
@Singleton
class ReminderScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesStore: PreferencesStore,
) {
    private fun workManager(): WorkManager = WorkManager.getInstance(context)

    /**
     * Schedules a note's reminder after a successful save, or cancels
     * it when the note has no (future) reminder. Safe to call on
     * every save: REPLACE makes re-scheduling idempotent.
     */
    suspend fun syncNoteReminder(note: Note) {
        val now = System.currentTimeMillis()
        if (!notificationsAllowed() ||
            !ReminderScheduling.shouldScheduleNoteReminder(note.reminderEpochMs, now)
        ) {
            cancelNoteReminder(note.id)
            return
        }
        val request = OneTimeWorkRequestBuilder<NoteReminderWorker>()
            .setInitialDelay(
                ReminderScheduling.delayUntilMs(note.reminderEpochMs!!, now),
                TimeUnit.MILLISECONDS,
            )
            .setInputData(
                workDataOf(
                    KEY_NOTE_ID to note.id,
                    KEY_NOTE_TITLE to note.title,
                    KEY_NOTE_BODY to note.body,
                ),
            )
            .addTag(TAG_NOTE_REMINDERS)
            .build()
        workManager().enqueueUniqueWork(
            ReminderScheduling.noteReminderWorkName(note.id),
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    /** Cancels one note's reminder (note deleted, or its reminder removed). */
    fun cancelNoteReminder(noteId: String) {
        workManager().cancelUniqueWork(ReminderScheduling.noteReminderWorkName(noteId))
    }

    /** Schedules the daily 8pm reminder (periodic, first run next 8pm local). */
    suspend fun scheduleDailyReminder() {
        if (!notificationsAllowed()) return
        val request = PeriodicWorkRequestBuilder<DailyReminderWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(
                ReminderScheduling.dailyReminderInitialDelayMs(System.currentTimeMillis()),
                TimeUnit.MILLISECONDS,
            )
            .addTag(TAG_DAILY_REMINDER)
            .build()
        workManager().enqueueUniquePeriodicWork(
            ReminderScheduling.DAILY_REMINDER_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    /** Cancels the daily 8pm reminder. */
    fun cancelDailyReminder() {
        workManager().cancelUniqueWork(ReminderScheduling.DAILY_REMINDER_WORK_NAME)
    }

    /**
     * Cancels every note reminder, keeping the daily reminder
     * (Phase 3 item 4): note-reminder notifications carry the note
     * title/body, so they are user/pair data and must not fire
     * after sign-out or unpair.
     */
    fun cancelNoteReminders() {
        workManager().cancelAllWorkByTag(TAG_NOTE_REMINDERS)
    }

    /** Cancels every reminder (note reminders + daily) — used when notifications are turned off. */
    fun cancelAllReminders() {
        cancelNoteReminders()
        cancelDailyReminder()
    }

    private suspend fun notificationsAllowed(): Boolean =
        preferencesStore.notificationsEnabled.first()

    companion object {
        const val TAG_NOTE_REMINDERS = "duoplay-note-reminders"
        const val TAG_DAILY_REMINDER = "duoplay-daily-reminder"
    }
}
