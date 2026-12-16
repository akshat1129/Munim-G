package com.akshat.staffregister.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.akshat.staffregister.StaffApp
import com.akshat.staffregister.domain.ReminderTimes
import java.time.ZonedDateTime

/**
 * Schedules one daily alarm per reminder kind (first half, second half, backup check, carry over). Each alarm
 * is one-shot: the receiver schedules the next day's alarm every time it fires. Scheduling is
 * idempotent, so it is safe to call often.
 */
object ReminderScheduler {
    private const val EXTRA_KIND = "reminder_kind"

    fun scheduleAll(context: Context) {
        val app = context.applicationContext
        val config = (app as StaffApp).container.reminderSettings.state.value
        ReminderKind.entries.forEach { kind ->
            if (config.isEnabled(kind)) schedule(app, kind, config.minutesFor(kind)) else cancel(app, kind)
        }
    }

    private fun schedule(context: Context, kind: ReminderKind, minutesOfDay: Int) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val triggerAt = ReminderTimes.nextTrigger(ZonedDateTime.now(), minutesOfDay).toInstant().toEpochMilli()
        val pending = pendingIntent(context, kind)
        if (canScheduleExact(context)) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
                return
            } catch (e: SecurityException) {
                // Permission was revoked meanwhile: fall back to the inexact alarm below.
            }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
    }

    private fun cancel(context: Context, kind: ReminderKind) {
        context.getSystemService(AlarmManager::class.java).cancel(pendingIntent(context, kind))
    }

    private fun pendingIntent(context: Context, kind: ReminderKind): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).putExtra(EXTRA_KIND, kind.name)
        return PendingIntent.getBroadcast(
            context, kind.ordinal, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun kindFrom(intent: Intent): ReminderKind? =
        intent.getStringExtra(EXTRA_KIND)?.let { name -> ReminderKind.entries.firstOrNull { it.name == name } }
}

fun canScheduleExact(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
