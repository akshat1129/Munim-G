package com.akshat.staffregister.ui.settings

import com.akshat.staffregister.ui.common.LedgerAlertDialog
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import com.akshat.staffregister.ui.common.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.akshat.staffregister.notifications.notificationsAllowed
import com.akshat.staffregister.ui.common.rememberContainer

/** One-time explanation before Android's notification permission dialog (Android 13+). */
@Composable
fun NotificationPermissionPrompt() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    val settings = rememberContainer().reminderSettings
    var show by remember { mutableStateOf(!settings.permissionPrompted && !notificationsAllowed(context)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    if (show) {
        LedgerAlertDialog(
            onDismissRequest = { settings.permissionPrompted = true; show = false },
            title = { Text("Allow reminders?") },
            text = {
                Text("The app can remind you when attendance for a half-day is still unmarked, and when the Daily Panna is still to be carried over. Android needs your permission to show these notifications. You can change the reminder times in Settings.")
            },
            confirmButton = {
                TextButton(onClick = {
                    settings.permissionPrompted = true
                    show = false
                    launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }) { Text("Allow") }
            },
            dismissButton = {
                TextButton(onClick = { settings.permissionPrompted = true; show = false }) { Text("Not now") }
            }
        )
    }
}
