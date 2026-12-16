package com.akshat.staffregister.notifications

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** New kinds go at the end: each one's alarm is known by its place in this list. */
enum class ReminderKind { FIRST, SECOND, BACKUP, CARRY_OVER }

data class ReminderConfig(
    val enabled: Boolean,        // attendance reminders (first and second half)
    val firstMinutes: Int,
    val secondMinutes: Int,
    val backupEnabled: Boolean,  // weekly "back up your records" reminder, always at BACKUP_MINUTES
    val carryOverEnabled: Boolean,  // entries still waiting on the Daily Panna
    val carryOverMinutes: Int
) {
    fun minutesFor(kind: ReminderKind): Int = when (kind) {
        ReminderKind.FIRST -> firstMinutes
        ReminderKind.SECOND -> secondMinutes
        ReminderKind.BACKUP -> BACKUP_MINUTES
        ReminderKind.CARRY_OVER -> carryOverMinutes
    }

    fun isEnabled(kind: ReminderKind): Boolean = when (kind) {
        ReminderKind.FIRST, ReminderKind.SECOND -> enabled
        ReminderKind.BACKUP -> backupEnabled
        ReminderKind.CARRY_OVER -> carryOverEnabled
    }

    companion object {
        const val DEFAULT_FIRST = 17 * 60        // 5:00 PM
        const val DEFAULT_SECOND = 21 * 60 + 30  // 9:30 PM
        const val DEFAULT_CARRY_OVER = 21 * 60   // 9:00 PM
        /** The backup reminder's fixed time, 8:30 PM (Phase S3: the owner no longer picks it). */
        const val BACKUP_MINUTES = 20 * 60 + 30
    }
}

/** Reminder times and "already reminded" state, persisted so reboots don't repeat reminders. */
class ReminderSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("reminders", Context.MODE_PRIVATE)
        // The backup reminder time chosen before Phase S3 is no longer used.
        .also { p -> if (p.contains("backup_minutes")) p.edit().remove("backup_minutes").commit() }
    private val _state = MutableStateFlow(read())
    val state: StateFlow<ReminderConfig> = _state.asStateFlow()

    private fun read() = ReminderConfig(
        enabled = prefs.getBoolean("enabled", true),
        firstMinutes = prefs.getInt("first_minutes", ReminderConfig.DEFAULT_FIRST),
        secondMinutes = prefs.getInt("second_minutes", ReminderConfig.DEFAULT_SECOND),
        backupEnabled = prefs.getBoolean("backup_enabled", true),
        carryOverEnabled = prefs.getBoolean("carry_over_enabled", true),
        carryOverMinutes = prefs.getInt("carry_over_minutes", ReminderConfig.DEFAULT_CARRY_OVER)
    )

    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("enabled", enabled).commit()
        _state.value = read()
    }

    fun setBackupEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("backup_enabled", enabled).commit()
        _state.value = read()
    }

    fun setCarryOverEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("carry_over_enabled", enabled).commit()
        _state.value = read()
    }

    /**
     * Sets a reminder's time. The backup reminder's time is fixed. The carry-over reminder may come
     * again today when its new time is still ahead, even if it already came at the old one.
     */
    fun setTime(kind: ReminderKind, minutesOfDay: Int) {
        val key = when (kind) {
            ReminderKind.FIRST -> "first_minutes"
            ReminderKind.SECOND -> "second_minutes"
            ReminderKind.CARRY_OVER -> "carry_over_minutes"
            ReminderKind.BACKUP -> return
        }
        val edit = prefs.edit().putInt(key, minutesOfDay)
        if (kind == ReminderKind.CARRY_OVER) edit.remove("last_${kind.name}")
        edit.commit()
        _state.value = read()
    }

    fun lastNotifiedDate(kind: ReminderKind): String? = prefs.getString("last_${kind.name}", null)

    fun markNotified(kind: ReminderKind, date: String) {
        prefs.edit().putString("last_${kind.name}", date).commit()
    }

    var lastBackupReminderAt: Long
        get() = prefs.getLong("last_backup_reminder_at", 0L)
        set(value) { prefs.edit().putLong("last_backup_reminder_at", value).commit() }

    var permissionPrompted: Boolean
        get() = prefs.getBoolean("permission_prompted", false)
        set(value) { prefs.edit().putBoolean("permission_prompted", value).commit() }
}

/** e.g. 1050 -> "5:30 PM" */
fun formatMinutes(minutesOfDay: Int): String =
    LocalTime.of(minutesOfDay / 60, minutesOfDay % 60)
        .format(DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()))
