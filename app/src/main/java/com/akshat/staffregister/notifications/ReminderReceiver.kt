package com.akshat.staffregister.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.akshat.staffregister.StaffApp
import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.domain.BackupReminderLogic
import com.akshat.staffregister.domain.ReminderDecision
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import com.akshat.staffregister.domain.CarryOverReminderLogic

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val kind = ReminderScheduler.kindFrom(intent) ?: return
        val app = context.applicationContext as StaffApp
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                // Chain the next day's alarm first, so a failure below never stops future reminders.
                ReminderScheduler.scheduleAll(app)

                val container = app.container
                val settings = container.reminderSettings
                if (!settings.state.value.isEnabled(kind)) return@launch

                when (kind) {
                    ReminderKind.FIRST, ReminderKind.SECOND -> {
                        val today = Dates.today()
                        val dao = container.database.attendanceDao()
                        val unmarked = if (kind == ReminderKind.FIRST) dao.countUnmarkedFirstHalf(today)
                        else dao.countUnmarkedSecondHalf(today)
                        val alreadySent = settings.lastNotifiedDate(kind) == today
                        if (ReminderDecision.shouldNotify(unmarked, alreadySent)) {
                            Notifications.postReminder(app, kind)
                            settings.markNotified(kind, today)
                        }
                    }
                    ReminderKind.BACKUP -> {
                        val now = System.currentTimeMillis()
                        val backup = container.backupSettings
                        // A Drive backup counts too, so the reminder only comes when Drive is off or failing.
                        val drive = container.driveSettings
                        val lastBackup = maxOf(backup.lastBackupAt.value, if (drive.enabled) drive.lastSuccessAt else 0L)
                        val hasData = container.database.backupDao().employeeCount() > 0 ||
                            container.database.registerDao().allParties().isNotEmpty() ||
                            container.database.backupDao().itemCount() > 0 ||
                            container.database.backupDao().billCount() > 0
                        if (BackupReminderLogic.shouldRemind(now, lastBackup, backup.baselineAt, settings.lastBackupReminderAt, hasData)) {
                            Notifications.postBackupReminder(app, BackupReminderLogic.calendarDaysSince(now, lastBackup))
                            settings.lastBackupReminderAt = now
                        }
                    }
                    ReminderKind.CARRY_OVER -> remindToCarryOver(app)
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        /** Sends the carry-over reminder if entries are waiting and it has not come today. */
        suspend fun remindToCarryOver(app: StaffApp) {
            val settings = app.container.reminderSettings
            val today = Dates.today()
            val waiting = app.container.database.registerDao().waitingCount()
            val alreadySent = settings.lastNotifiedDate(ReminderKind.CARRY_OVER) == today
            if (CarryOverReminderLogic.shouldRemind(waiting, alreadySent) && Notifications.postCarryOver(app, waiting)) {
                settings.markNotified(ReminderKind.CARRY_OVER, today)
            }
        }
    }
}
