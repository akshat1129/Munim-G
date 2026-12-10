package com.akshat.staffregister.ui.settings

import com.akshat.staffregister.ui.common.LedgerAlertDialog
import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.akshat.staffregister.ui.common.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.akshat.staffregister.data.backup.BackupFormatException
import com.akshat.staffregister.data.backup.BackupSnapshot
import com.akshat.staffregister.data.backup.DriveAuthException
import com.akshat.staffregister.domain.DriveBackupLogic
import com.akshat.staffregister.domain.DriveFile
import com.akshat.staffregister.domain.DriveState
import com.akshat.staffregister.sync.DriveAuth
import com.akshat.staffregister.sync.DriveScheduler
import com.akshat.staffregister.sync.HttpDriveStore
import com.akshat.staffregister.sync.await
import com.akshat.staffregister.ui.common.rememberContainer
import com.google.android.gms.auth.api.identity.Identity
import kotlinx.coroutines.launch
import com.akshat.staffregister.ui.security.expectReturn

/** What Settings says about the Drive backup, in plain words (scope 12.1). */
fun driveStatusText(state: DriveState, lastSuccessAt: Long, error: String?): String {
    val last = if (lastSuccessAt > 0) "Last Drive backup ${formatDateTime(lastSuccessAt)}." else "No Drive backup yet."
    return when (state) {
        DriveState.OFF -> "Off. Sign in once with a Google account and the app backs up every day, and after changes, by itself."
        DriveState.UP_TO_DATE -> "Up to date. $last"
        DriveState.WAITING -> "Waiting for the internet; it will upload by itself. $last"
        DriveState.FAILED -> listOfNotNull(error ?: "The last try failed.", last).joinToString(" ")
        DriveState.NEEDS_SIGN_IN -> "Google needs you to sign in again. $last"
    }
}

/**
 * Settings → Backup → Google Drive: turn on (sign in once), status, Back up now, Restore from Drive,
 * Turn off. A chosen Drive backup goes through the same check and confirmation as a backup file
 * ([onRestoreChosen]).
 */
@Composable
fun DriveBackupRows(busy: Boolean, onBusy: (Boolean) -> Unit, onMessage: (String) -> Unit, onRestoreChosen: (BackupSnapshot) -> Unit) {
    val context = LocalContext.current
    val container = rememberContainer()
    val settings = container.driveSettings
    val scope = rememberCoroutineScope()
    val enabled by settings.enabledFlow.collectAsStateWithLifecycle()
    val state by settings.state.collectAsStateWithLifecycle()
    val lastSuccess by settings.lastSuccessFlow.collectAsStateWithLifecycle()
    val error by settings.error.collectAsStateWithLifecycle()
    var choices by remember { mutableStateOf<List<DriveFile>?>(null) }
    var confirmOff by remember { mutableStateOf(false) }

    fun turnedOn() {
        settings.setEnabled(true)
        DriveScheduler.schedule(context, true)
        DriveScheduler.now(context)
    }

    val signIn = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val token = runCatching { Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(result.data).accessToken }.getOrNull()
            if (token != null) turnedOn() else onMessage("Google did not give access to Drive, so Drive backup is still off.")
        }
    }

    fun connect() {
        scope.launch {
            try {
                val res = Identity.getAuthorizationClient(context).authorize(DriveAuth.request()).await()
                val pending = res.pendingIntent
                if (res.hasResolution() && pending != null) {
                    context.expectReturn()
                    signIn.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                } else {
                    turnedOn()
                }
            } catch (e: Exception) {
                onMessage(
                    "Could not reach Google sign-in (${e.message ?: "unknown error"}). " +
                        "The phone needs Google Play services, and the app's one-time Google setup must be done."
                )
            }
        }
    }

    ListItem(
        headlineContent = { Text("Automatic Google Drive backup") },
        supportingContent = {
            Text(
                driveStatusText(state, lastSuccess, error),
                color = if (state == DriveState.FAILED || state == DriveState.NEEDS_SIGN_IN) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        trailingContent = { if (!enabled) TextButton(onClick = { connect() }) { Text("Turn on") } }
    )
    if (enabled) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, bottom = 4.dp)) {
            if (state == DriveState.NEEDS_SIGN_IN) {
                TextButton(onClick = { connect() }) { Text("Sign in again") }
            } else {
                TextButton(onClick = { DriveScheduler.now(context); settings.setState(DriveState.WAITING) }) {
                    Text(if (state == DriveState.FAILED) "Retry" else "Back up now")
                }
            }
            // Greyed out while a restore or another Drive call runs, so taps never start two at once (Phase S2).
            TextButton(enabled = !busy, onClick = {
                scope.launch {
                    onBusy(true)
                    try {
                        val files = HttpDriveStore { DriveAuth.token(context) }.list()
                        choices = DriveBackupLogic.restoreChoices(files)
                    } catch (e: DriveAuthException) {
                        settings.setState(DriveState.NEEDS_SIGN_IN, e.message)
                        onMessage(e.message ?: "Sign in to Google again.")
                    } catch (e: Exception) {
                        onMessage("Could not reach Google Drive. Check the internet and try again.")
                    } finally {
                        onBusy(false)
                    }
                }
            }) { Text("Restore from Drive") }
            TextButton(onClick = { confirmOff = true }) { Text("Turn off") }
        }
    }
    HorizontalDivider(Modifier.padding(horizontal = 16.dp))

    choices?.let { files ->
        LedgerAlertDialog(
            onDismissRequest = { choices = null },
            title = { Text("Restore from Google Drive") },
            text = {
                if (files.isEmpty()) {
                    Text("There are no backups in Google Drive yet.")
                } else {
                    Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                        Text("One backup per day, newest first. The next step shows what it holds before anything changes.", style = MaterialTheme.typography.bodyMedium)
                        files.forEach { f ->
                            Text(
                                formatDateTime(f.createdAt),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.fillMaxWidth().clickable {
                                    choices = null
                                    scope.launch {
                                        onBusy(true)
                                        try {
                                            val text = HttpDriveStore { DriveAuth.token(context) }.download(f.id)
                                            onRestoreChosen(container.backupRepository.parseAndValidate(text))
                                        } catch (e: BackupFormatException) {
                                            onMessage(e.message ?: "That backup could not be used.")
                                        } catch (e: Exception) {
                                            onMessage("Could not download that backup. Check the internet and try again.")
                                        } finally {
                                            onBusy(false)
                                        }
                                    }
                                }.padding(vertical = 12.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choices = null }) { Text("Close") } }
        )
    }

    if (confirmOff) {
        LedgerAlertDialog(
            onDismissRequest = { confirmOff = false },
            title = { Text("Turn off Drive backup?") },
            text = { Text("Backups already in Google Drive stay there. New ones stop until you turn it on again, and the weekly reminder comes back.") },
            confirmButton = {
                TextButton(onClick = {
                    settings.setEnabled(false)
                    DriveScheduler.schedule(context, false)
                    confirmOff = false
                }) { Text("Turn off") }
            },
            dismissButton = { TextButton(onClick = { confirmOff = false }) { Text("Cancel") } }
        )
    }
}
