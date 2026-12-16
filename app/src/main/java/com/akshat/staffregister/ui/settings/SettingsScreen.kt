package com.akshat.staffregister.ui.settings

import com.akshat.staffregister.ui.common.LedgerAlertDialog
import com.akshat.staffregister.ui.common.DialogButtons
import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import com.akshat.staffregister.ui.common.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import com.akshat.staffregister.ui.common.TextButton
import androidx.compose.material3.TimePicker
import com.akshat.staffregister.ui.common.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import com.akshat.staffregister.ui.security.SecuritySettingsRows
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.akshat.staffregister.notifications.ReminderKind
import com.akshat.staffregister.notifications.ReminderScheduler
import com.akshat.staffregister.notifications.canScheduleExact
import com.akshat.staffregister.notifications.formatMinutes
import com.akshat.staffregister.notifications.notificationsAllowed
import com.akshat.staffregister.ui.common.SimpleFactory
import com.akshat.staffregister.ui.common.rememberContainer
import com.akshat.staffregister.ui.ledger.LedgerViewModel
import com.akshat.staffregister.ui.theme.ThemeMode
import com.akshat.staffregister.ui.security.expectReturn

private fun ThemeMode.label(): String = when (this) {
    ThemeMode.SYSTEM -> "System default"
    ThemeMode.LIGHT -> "Light"
    ThemeMode.DARK -> "Dark"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenInactive: () -> Unit) {
    val context = LocalContext.current
    val container = rememberContainer()
    val settings = container.reminderSettings
    val config by settings.state.collectAsStateWithLifecycle()
    val themeMode by container.themeSettings.mode.collectAsStateWithLifecycle()

    // Inactive employees who are still owed money (or still hold an advance) must not be forgotten.
    val ledgerVm: LedgerViewModel = viewModel(factory = SimpleFactory { LedgerViewModel(container) })
    val ledgerState by ledgerVm.uiState.collectAsStateWithLifecycle()
    val unsettled = ledgerState.inactive.count { it.balancePaise != 0L }

    // Permission states can change in system settings, so re-check whenever the screen resumes.
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        ReminderScheduler.scheduleAll(context)
        refresh++
    }
    val notificationsOn = remember(refresh) { notificationsAllowed(context) }
    val exactOn = remember(refresh) { canScheduleExact(context) }
    val anyReminderOn = config.enabled || config.backupEnabled || config.carryOverEnabled

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        refresh++
        if (!granted) openNotificationSettings(context)
    }
    var pickerFor by remember { mutableStateOf<ReminderKind?>(null) }
    var showTheme by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings", style = MaterialTheme.typography.headlineSmall) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)
        ) {
            SettingsSection("Appearance") {
                ListItem(
                    modifier = Modifier.fillMaxWidth().clickable { showTheme = true },
                    headlineContent = { Text("Theme") },
                    supportingContent = { Text(themeMode.label()) }
                )
                GreetingNameRow()
            }

            SettingsSection("Employees") {
                ListItem(
                    modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenInactive),
                    headlineContent = { Text("Inactive employees") },
                    supportingContent = {
                        Column {
                            Text("People who stopped working. Their history is kept.")
                            if (unsettled > 0) {
                                Text(
                                    if (unsettled == 1) "1 with an unsettled balance" else "$unsettled with unsettled balances",
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    },
                    trailingContent = {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    }
                )
            }

            SettingsSection("Shop details") {
                ShopDetailsRows()
            }

            SettingsSection("Printer") {
                PrinterRows()
            }

            SettingsSection("Bill images") {
                BillImageRows()
            }

            SettingsSection("Reminders") {
                ListItem(
                    headlineContent = { Text("Attendance reminders") },
                    supportingContent = { Text("Only sent when someone's attendance is still unmarked") },
                    trailingContent = {
                        Switch(
                            checked = config.enabled,
                            onCheckedChange = {
                                settings.setEnabled(it)
                                ReminderScheduler.scheduleAll(context)
                            }
                        )
                    }
                )
                ListItem(
                    modifier = Modifier.fillMaxWidth().clickable(enabled = config.enabled) { pickerFor = ReminderKind.FIRST },
                    headlineContent = { Text("First half reminder") },
                    supportingContent = { Text(formatMinutes(config.firstMinutes)) }
                )
                ListItem(
                    modifier = Modifier.fillMaxWidth().clickable(enabled = config.enabled) { pickerFor = ReminderKind.SECOND },
                    headlineContent = { Text("Second half reminder") },
                    supportingContent = { Text(formatMinutes(config.secondMinutes)) }
                )
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                ListItem(
                    headlineContent = { Text("Carry-over reminder") },
                    supportingContent = { Text("Only sent when entries are still waiting on the Daily Panna") },
                    trailingContent = {
                        Switch(
                            checked = config.carryOverEnabled,
                            onCheckedChange = {
                                settings.setCarryOverEnabled(it)
                                ReminderScheduler.scheduleAll(context)
                            }
                        )
                    }
                )
                ListItem(
                    modifier = Modifier.fillMaxWidth().clickable(enabled = config.carryOverEnabled) { pickerFor = ReminderKind.CARRY_OVER },
                    headlineContent = { Text("Carry-over reminder time") },
                    supportingContent = { Text(formatMinutes(config.carryOverMinutes)) }
                )
                if (anyReminderOn && !notificationsOn) {
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    ListItem(
                        headlineContent = { Text("Notifications are off") },
                        supportingContent = { Text("Allow notifications so reminders can appear") },
                        trailingContent = {
                            TextButton(onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    openNotificationSettings(context)
                                }
                            }) { Text("Allow") }
                        }
                    )
                }
                if (anyReminderOn && !exactOn) {
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    ListItem(
                        headlineContent = { Text("Reminders may be a few minutes late") },
                        supportingContent = { Text("Allow exact alarms for on-time reminders") },
                        trailingContent = {
                            TextButton(onClick = { openExactAlarmSettings(context) }) { Text("Allow") }
                        }
                    )
                }
            }

            SettingsSection("Security") {
                SecuritySettingsRows()
            }

            SettingsSection("Backup") {
                BackupSection()
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                ListItem(
                    headlineContent = { Text("Weekly backup reminder") },
                    supportingContent = { Text("At 8:30 PM, if there has been no backup for 7 days") },
                    trailingContent = {
                        Switch(
                            checked = config.backupEnabled,
                            onCheckedChange = {
                                settings.setBackupEnabled(it)
                                ReminderScheduler.scheduleAll(context)
                            }
                        )
                    }
                )
            }
        }
    }

    if (showTheme) {
        LedgerAlertDialog(
            onDismissRequest = { showTheme = false },
            title = { Text("Theme") },
            text = {
                Column {
                    ThemeMode.entries.forEach { mode ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = themeMode == mode,
                                    onClick = { container.themeSettings.set(mode); showTheme = false },
                                    role = Role.RadioButton
                                )
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = themeMode == mode, onClick = null)
                            Spacer(Modifier.width(12.dp))
                            Text(mode.label(), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showTheme = false }) { Text("Close") } }
        )
    }

    pickerFor?.let { kind ->
        ReminderTimeDialog(
            title = when (kind) {
                ReminderKind.FIRST -> "First half reminder"
                ReminderKind.CARRY_OVER -> "Carry-over reminder"
                else -> "Second half reminder"
            },
            initialMinutes = config.minutesFor(kind),
            onDismiss = { pickerFor = null },
            onConfirm = { minutes ->
                settings.setTime(kind, minutes)
                ReminderScheduler.scheduleAll(context)
                pickerFor = null
            }
        )
    }
}

/** A titled group of settings drawn as one rounded card. */
@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    Text(
        title.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = cs.onSurfaceVariant,
        modifier = Modifier.padding(start = 28.dp, top = 20.dp, bottom = 6.dp)
    )
    // List rows paint themselves with the "surface" colour, so inside the card it becomes the card colour.
    MaterialTheme(
        colorScheme = cs.copy(surface = cs.surfaceContainer),
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = cs.surfaceContainer,
            border = BorderStroke(1.dp, cs.outlineVariant),
            modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth()
        ) {
            Column(content = content)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReminderTimeDialog(
    title: String,
    initialMinutes: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    val state = rememberTimePickerState(
        initialHour = initialMinutes / 60,
        initialMinute = initialMinutes % 60,
        is24Hour = false
    )
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 6.dp,
            modifier = Modifier.padding(horizontal = 16.dp)
        ) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 16.dp))
                TimePicker(state = state)
                DialogButtons(Modifier.fillMaxWidth()) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    TextButton(onClick = { onConfirm(state.hour * 60 + state.minute) }) { Text("OK") }
                }
            }
        }
    }
}

private fun openNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.expectReturn()
    runCatching { context.startActivity(intent) }
}

private fun openExactAlarmSettings(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.expectReturn()
    runCatching { context.startActivity(intent) }
}
