package com.akshat.staffregister.ui.security

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.akshat.staffregister.ui.common.LedgerAlertDialog
import com.akshat.staffregister.ui.common.TextButton
import com.akshat.staffregister.ui.common.rememberContainer

/** Asks the owner to prove it is them before something important (carrying over to the register). */
class OwnerCheck internal constructor(private val start: (title: String, subtitle: String, onConfirmed: () -> Unit) -> Unit) {
    fun ask(title: String, subtitle: String, onConfirmed: () -> Unit) = start(title, subtitle, onConfirmed)
}

/**
 * Fingerprint or face first, with the phone's own screen lock as the way in when a finger is wet or
 * none is saved. A phone with no screen lock at all uses the app's PIN, and with neither the owner
 * is asked to set one up: [OwnerCheck.ask] never runs its action without a check.
 */
@Composable
fun rememberOwnerCheck(): OwnerCheck {
    val context = LocalContext.current
    val lock = rememberContainer().pinLock
    var message by remember { mutableStateOf<String?>(null) }
    var needsLock by remember { mutableStateOf(false) }
    var pinFor by remember { mutableStateOf<(() -> Unit)?>(null) }
    var asking by remember { mutableStateOf(false) }

    message?.let {
        LedgerAlertDialog(
            onDismissRequest = { message = null },
            title = { Text("Not carried over") },
            text = { Text(it) },
            confirmButton = { TextButton(onClick = { message = null }) { Text("OK") } }
        )
    }
    if (needsLock) {
        LedgerAlertDialog(
            onDismissRequest = { needsLock = false },
            title = { Text("Set up a fingerprint first") },
            text = { Text("This needs your fingerprint, and the phone has no fingerprint or screen lock yet. Add one in the phone's Settings, then come back.") },
            confirmButton = { TextButton(onClick = { needsLock = false; openSecuritySettings(context) }) { Text("Open Settings") } },
            dismissButton = { TextButton(onClick = { needsLock = false }) { Text("Cancel") } }
        )
    }
    pinFor?.let { action ->
        ConfirmPinDialog(
            lock = lock,
            title = "Confirm it is you",
            intro = "Enter the app's PIN.",
            confirmLabel = "Confirm",
            onDismiss = { pinFor = null },
            onRight = { pinFor = null; action() }
        )
    }

    return remember(context, lock) {
        OwnerCheck { title, subtitle, onConfirmed ->
            when {
                asking -> Unit // a second tap while the prompt is opening
                Biometrics.canConfirmOwner(context) -> {
                    asking = true
                    // The phone's screen lock may open as a screen of its own.
                    context.expectReturn()
                    Biometrics.confirmOwner(
                        context, title, subtitle,
                        onSuccess = { asking = false; onConfirmed() },
                        onFailure = { asking = false; message = it }
                    )
                }
                lock.hasPin.value -> pinFor = onConfirmed
                else -> needsLock = true
            }
        }
    }
}

private fun openSecuritySettings(context: Context) {
    context.expectReturn()
    runCatching { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
