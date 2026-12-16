package com.akshat.staffregister.domain

import com.akshat.staffregister.core.Dates
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

object ReminderTimes {
    /** The next moment strictly after [now] that falls on [minutesOfDay] (0..1439). */
    fun nextTrigger(now: ZonedDateTime, minutesOfDay: Int): ZonedDateTime {
        val time = LocalTime.of(minutesOfDay / 60, minutesOfDay % 60)
        val today = now.toLocalDate().atTime(time).atZone(now.zone)
        return if (today.isAfter(now)) today
        else now.toLocalDate().plusDays(1).atTime(time).atZone(now.zone)
    }
}

object ReminderDecision {
    /**
     * Send one reminder only if at least one active employee is still unmarked for the half,
     * and this reminder has not already been sent today. An explicit Absent counts as marked.
     */
    fun shouldNotify(unmarkedCount: Int, alreadyNotifiedToday: Boolean): Boolean =
        unmarkedCount > 0 && !alreadyNotifiedToday
}

object CarryOverReminderLogic {
    /** Once a day, and only while something is waiting on the Daily Panna. */
    fun shouldRemind(waiting: Int, alreadyNotifiedToday: Boolean): Boolean = waiting > 0 && !alreadyNotifiedToday

    /** Whether today's time has already passed, e.g. while the phone was off. */
    fun timePassed(nowMinutes: Int, reminderMinutes: Int): Boolean = nowMinutes >= reminderMinutes

    fun text(waiting: Int): String =
        (if (waiting == 1) "1 entry is" else "$waiting entries are") + " still waiting. Tap to settle or carry over to the register."
}

object BackupReminderLogic {
    private const val HOUR_MS = 3_600_000L
    private const val DAY_MS = 24 * HOUR_MS
    private const val INTERVAL_MS = 7 * DAY_MS
    /** One hour of slack so a weekly reminder doesn't drift a day later each week. */
    private const val REMIND_GAP_MS = INTERVAL_MS - HOUR_MS

    /**
     * Remind only when there is data to lose, the last backup (or, if there never was one, the
     * day this feature first ran) is at least 7 days old, and we haven't already reminded this week.
     */
    fun shouldRemind(
        nowMillis: Long,
        lastBackupAt: Long,
        baselineAt: Long,
        lastRemindedAt: Long,
        hasData: Boolean
    ): Boolean {
        if (!hasData) return false
        val reference = maxOf(lastBackupAt, baselineAt)
        if (nowMillis - reference < REMIND_GAP_MS) return false
        if (lastRemindedAt > 0 && nowMillis - lastRemindedAt < REMIND_GAP_MS) return false
        return true
    }

    /** Whole days since the last backup, or null if there has never been one. */
    fun daysSince(nowMillis: Long, lastBackupAt: Long): Long? =
        if (lastBackupAt <= 0) null else (nowMillis - lastBackupAt) / DAY_MS

    /**
     * Calendar days since the last backup, as the owner counts them (Phase S2): a backup at 11 PM
     * is "yesterday" the next morning. Null if there has never been one.
     */
    fun calendarDaysSince(nowMillis: Long, lastBackupAt: Long, zone: ZoneId = ZoneId.systemDefault()): Long? =
        if (lastBackupAt <= 0) null
        else Dates.daysBetween(Dates.dateOf(lastBackupAt, zone), Dates.dateOf(nowMillis, zone)).coerceAtLeast(0)
}
