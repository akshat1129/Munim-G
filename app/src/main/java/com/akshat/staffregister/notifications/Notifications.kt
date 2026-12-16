package com.akshat.staffregister.notifications

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.akshat.staffregister.MainActivity
import com.akshat.staffregister.R
import com.akshat.staffregister.domain.CarryOverReminderLogic

object Notifications {
    const val CHANNEL_ID = "attendance_reminders"
    const val BACKUP_CHANNEL_ID = "backup_reminders"
    const val CARRY_OVER_CHANNEL_ID = "carry_over_reminders"
    private const val NOTIFICATION_ID_BASE = 1001
    private const val BACKUP_NOTIFICATION_ID = 1010
    private const val CARRY_OVER_NOTIFICATION_ID = 1020

    fun createChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Attendance reminders", NotificationManager.IMPORTANCE_HIGH)
                .apply { description = "Reminders when attendance is still unmarked" }
        )
        manager.createNotificationChannel(
            NotificationChannel(BACKUP_CHANNEL_ID, "Backup reminders", NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = "A weekly reminder to back up your records" }
        )
        manager.createNotificationChannel(
            NotificationChannel(CARRY_OVER_CHANNEL_ID, "Carry-over reminders", NotificationManager.IMPORTANCE_HIGH)
                .apply { description = "A daily reminder to carry the Daily Panna over to the register" }
        )
    }

    @SuppressLint("MissingPermission") // guarded by areNotificationsEnabled()
    fun postReminder(context: Context, kind: ReminderKind) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return

        val open = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_TODAY, true)
        }
        val tap = PendingIntent.getActivity(
            context, 100 + kind.ordinal, open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = if (kind == ReminderKind.FIRST) "First-half attendance" else "Second-half attendance"
        val text = "Some employee attendance is still unmarked. Tap to complete today's register."
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(tap)
            .build()
        manager.notify(NOTIFICATION_ID_BASE + kind.ordinal, notification)
    }

    @SuppressLint("MissingPermission") // guarded by areNotificationsEnabled()
    fun postBackupReminder(context: Context, daysSinceBackup: Long?) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return

        val open = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_BACKUP, true)
        }
        val tap = PendingIntent.getActivity(
            context, 200, open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val text = if (daysSinceBackup == null) {
            "You haven't backed up your records yet. Tap to save a copy."
        } else {
            "Your last backup was $daysSinceBackup days ago. Tap to save a copy of your records."
        }
        val notification = NotificationCompat.Builder(context, BACKUP_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Time to back up")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(tap)
            .build()
        manager.notify(BACKUP_NOTIFICATION_ID, notification)
    }

    /** [waiting] entries are still on the Daily Panna. Returns false when notifications are off. */
    @SuppressLint("MissingPermission") // guarded by areNotificationsEnabled()
    fun postCarryOver(context: Context, waiting: Int): Boolean {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false

        val open = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_CARRY_OVER, true)
        }
        val tap = PendingIntent.getActivity(
            context, 300, open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val text = CarryOverReminderLogic.text(waiting)
        val notification = NotificationCompat.Builder(context, CARRY_OVER_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Carry over the Daily Panna")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(tap)
            .build()
        manager.notify(CARRY_OVER_NOTIFICATION_ID, notification)
        return true
    }

    /** The entries have been carried over, so the reminder has nothing left to say. */
    fun clearCarryOver(context: Context) = NotificationManagerCompat.from(context).cancel(CARRY_OVER_NOTIFICATION_ID)
}

fun notificationsAllowed(context: Context): Boolean =
    NotificationManagerCompat.from(context).areNotificationsEnabled()
