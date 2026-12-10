package com.akshat.staffregister.ui.settings

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import com.akshat.staffregister.AppContainer
import com.akshat.staffregister.StaffApp
import com.akshat.staffregister.domain.BackupReminderLogic
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import com.akshat.staffregister.ui.security.expectReturn

/**
 * Creates a backup file and opens the share sheet (Drive, WhatsApp, email...). It counts as a
 * backup only once an app is picked in the share sheet (Phase S2): backing out of the sheet leaves
 * "Last backup" and the weekly reminder as they were.
 */
suspend fun createAndShareBackup(context: Context, container: AppContainer) {
    val file = container.backupRepository.exportToFile(File(context.cacheDir, "backups"))
    shareFile(context, file, madeAt = System.currentTimeMillis())
}

private fun shareFile(context: Context, file: File, madeAt: Long) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "application/json"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, file.name)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    // Android tells BackupSharedReceiver which app was picked; nothing is sent if the sheet is closed.
    // Mutable, because Android adds the picked app to it; it only ever reaches the app's own receiver.
    val picked = Intent(context, BackupSharedReceiver::class.java).putExtra(BackupSharedReceiver.EXTRA_MADE_AT, madeAt)
    val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
    val callback = PendingIntent.getBroadcast(context, 0, picked, PendingIntent.FLAG_UPDATE_CURRENT or mutable)
    context.expectReturn() // the app lock lets the owner come back from the share (Phase S3)
    context.startActivity(
        Intent.createChooser(send, "Save or send backup", callback.intentSender).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}

/** Hears which app the backup file was handed to, and only then counts it as a backup (Phase S2). */
class BackupSharedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val madeAt = intent.getLongExtra(EXTRA_MADE_AT, 0L).takeIf { it > 0 } ?: System.currentTimeMillis()
        (context.applicationContext as StaffApp).container.backupSettings.markBackup(madeAt)
    }

    companion object {
        const val EXTRA_MADE_AT = "made_at"
    }
}

fun formatDateTime(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.getDefault()))

/** "never", "today", "yesterday" or "N days ago", counted in calendar days (Phase S2). */
fun backupStatusLabel(lastBackupAt: Long, now: Long = System.currentTimeMillis()): String {
    val days = BackupReminderLogic.calendarDaysSince(now, lastBackupAt) ?: return "never"
    return when {
        days <= 0 -> "today"
        days == 1L -> "yesterday"
        else -> "$days days ago"
    }
}
