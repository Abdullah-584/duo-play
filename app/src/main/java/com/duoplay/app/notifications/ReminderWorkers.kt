package com.duoplay.app.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.duoplay.app.MainActivity

/**
 * Reminder notifications (Phase 5). WorkManager does the scheduling
 * (see [ReminderScheduler]); these workers only show the
 * notification. Both notifications open the app — there is no
 * partner push: reminders are local to this device only, and nothing
 * in the app promises otherwise.
 *
 * The channel is created here, right before posting, so a worker can
 * never post into a missing channel.
 */
internal const val REMINDER_CHANNEL_ID = "duoplay_reminders"
internal const val KEY_NOTE_ID = "note_id"
internal const val KEY_NOTE_TITLE = "note_title"
internal const val KEY_NOTE_BODY = "note_body"

fun ensureReminderChannel(context: Context) {
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    if (manager.getNotificationChannel(REMINDER_CHANNEL_ID) == null) {
        manager.createNotificationChannel(
            NotificationChannel(
                REMINDER_CHANNEL_ID,
                "Reminders",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Note reminders and the daily play reminder."
            },
        )
    }
}

private fun openAppIntent(context: Context): PendingIntent {
    val intent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
    }
    return PendingIntent.getActivity(
        context,
        0,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

private fun postNotification(context: Context, id: Int, title: String, text: String) {
    ensureReminderChannel(context)
    val notification = NotificationCompat.Builder(context, REMINDER_CHANNEL_ID)
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle(title)
        .setContentText(text)
        .setContentIntent(openAppIntent(context))
        .setAutoCancel(true)
        .build()
    (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
        .notify(id, notification)
}

/** Shows one note's reminder. Input data carries the note id, title and body. */
class NoteReminderWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val noteId = inputData.getString(KEY_NOTE_ID).orEmpty()
        val title = inputData.getString(KEY_NOTE_TITLE)?.takeIf { it.isNotBlank() }
            ?: "Note reminder"
        val body = inputData.getString(KEY_NOTE_BODY).orEmpty()
        postNotification(
            applicationContext,
            // One notification id per note so two reminders do not overwrite each other.
            noteId.hashCode(),
            title,
            body.ifBlank { "You set a reminder for this note." },
        )
        return Result.success()
    }
}

/** Shows the daily 8pm play reminder. No input data. */
class DailyReminderWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        postNotification(
            applicationContext,
            DAILY_NOTIFICATION_ID,
            "Time to play together",
            "Your daily games and streak are waiting.",
        )
        return Result.success()
    }

    companion object {
        const val DAILY_NOTIFICATION_ID = 1002
    }
}
