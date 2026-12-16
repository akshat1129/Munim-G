package com.akshat.staffregister.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.akshat.staffregister.StaffApp
import com.akshat.staffregister.domain.CarryOverReminderLogic
import java.time.LocalTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Alarms are cleared by a reboot and can drift after clock changes, so schedule them again. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED" ->
                ReminderScheduler.scheduleAll(context)
        }
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) catchUpCarryOver(context)
    }

    /** The phone was off at the carry-over reminder's time: send it now rather than skip the day. */
    private fun catchUpCarryOver(context: Context) {
        val app = context.applicationContext as StaffApp
        val config = app.container.reminderSettings.state.value
        val now = LocalTime.now()
        if (!config.carryOverEnabled || !CarryOverReminderLogic.timePassed(now.hour * 60 + now.minute, config.carryOverMinutes)) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                ReminderReceiver.remindToCarryOver(app)
            } finally {
                pending.finish()
            }
        }
    }
}
