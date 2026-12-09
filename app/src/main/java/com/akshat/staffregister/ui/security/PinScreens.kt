package com.akshat.staffregister.ui.security

import com.akshat.staffregister.ui.common.LedgerAlertDialog
import androidx.compose.ui.graphics.Color
import com.akshat.staffregister.ui.common.lateralBody
import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Lock
import com.akshat.staffregister.ui.common.FilledTonalButton
import androidx.compose.material3.Icon
import com.akshat.staffregister.ui.common.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import com.akshat.staffregister.ui.common.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.akshat.staffregister.domain.PinLogic
import com.akshat.staffregister.security.PinLock
import com.akshat.staffregister.ui.common.rememberContainer
import kotlinx.coroutines.delay

/**
 * Shows [content] only when the PIN lock is open (scope 12.2). While locked it shows the PIN pad
 * instead, keeping the bottom bar, so Attendance is always one tap away.
 */
@Composable
fun PinGate(what: String, bottomBar: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    val lock = rememberContainer().pinLock
    val locked by lock.locked.collectAsStateWithLifecycle()
    if (!locked) {
        content()
    } else {
        // As a lateral (Register, Billing) the lock screen slides like any other.
        Scaffold(
            bottomBar = { bottomBar?.invoke() },
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize().lateralBody()) { PinPad(lock, what) }
        }
    }
}

@Composable
private fun PinPad(lock: PinLock, what: String) {
    val context = LocalContext.current
    var typed by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var waitMs by remember { mutableLongStateOf(lock.waitMs()) }
    var showForgot by remember { mutableStateOf(false) }
    var showNewPin by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme

    // Counts down a pause after several wrong tries.
    LaunchedEffect(waitMs > 0) {
        while (waitMs > 0) {
            delay(500)
            waitMs = lock.waitMs()
        }
    }

    // Forgot the PIN: the phone's own screen lock (pattern, PIN or fingerprint) proves it is the owner.
    val confirmDevice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            lock.removePin()
            showNewPin = true
        }
    }

    fun press(d: Char) {
        if (waitMs > 0 || typed.length >= PinLogic.LENGTH) return
        typed += d
        message = null
        if (typed.length == PinLogic.LENGTH) {
            if (!lock.unlock(typed)) {
                waitMs = lock.waitMs()
                message = if (waitMs > 0) null else "Wrong PIN. Try again."
                typed = ""
            }
        }
    }

    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Default.Lock, contentDescription = null, tint = cs.primary, modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(12.dp))
        Text("$what is locked", style = MaterialTheme.typography.headlineSmall)
        Text("Enter the 4-digit PIN", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            repeat(PinLogic.LENGTH) { i ->
                Box(
                    Modifier.size(16.dp).background(
                        if (i < typed.length) cs.primary else cs.outlineVariant, CircleShape
                    )
                )
            }
        }
        Text(
            when {
                waitMs > 0 -> "Too many wrong tries. Wait ${(waitMs + 999) / 1000} seconds."
                else -> message ?: " "
            },
            color = cs.error,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp).height(24.dp)
        )
        Spacer(Modifier.height(8.dp))
        val rows = listOf("123", "456", "789")
        Column(Modifier.widthIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            rows.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { d -> Key(d.toString(), Modifier.weight(1f)) { press(d) } }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Spacer(Modifier.weight(1f))
                Key("0", Modifier.weight(1f)) { press('0') }
                Box(Modifier.weight(1f).height(64.dp), contentAlignment = Alignment.Center) {
                    IconButton(onClick = { typed = typed.dropLast(1) }) {
                        Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "Delete last digit")
                    }
                }
            }
        }
        TextButton(onClick = { showForgot = true }, modifier = Modifier.padding(top = 16.dp)) { Text("Forgot PIN?") }
    }

    if (showForgot) {
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        val secure = keyguard.isDeviceSecure
        LedgerAlertDialog(
            onDismissRequest = { showForgot = false },
            title = { Text("Forgot the PIN?") },
            text = {
                Text(
                    if (secure) "Unlock with the phone's own screen lock (pattern, PIN or fingerprint). The app's PIN is then removed and you can set a new one."
                    else "This phone has no screen lock, so the PIN cannot be reset here. Set a screen lock in the phone's Settings → Security, then come back."
                )
            },
            confirmButton = {
                if (secure) {
                    TextButton(onClick = {
                        showForgot = false
                        @Suppress("DEPRECATION")
                        keyguard.createConfirmDeviceCredentialIntent("Reset the app PIN", "Confirm it is you")?.let { confirmDevice.launch(it) }
                    }) { Text("Use screen lock") }
                } else {
                    TextButton(onClick = { showForgot = false }) { Text("OK") }
                }
            },
            dismissButton = if (secure) { { TextButton(onClick = { showForgot = false }) { Text("Cancel") } } } else null
        )
    }

    if (showNewPin) {
        SetPinDialog(
            title = "Set a new PIN",
            intro = "The old PIN was removed. Choose a new one, or skip to leave the PIN off.",
            dismissLabel = "Skip",
            onDismiss = { showNewPin = false },
            onSet = { lock.setPin(it); showNewPin = false }
        )
    }
}

@Composable
private fun Key(label: String, modifier: Modifier, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = modifier.height(64.dp)) {
        Text(label, style = MaterialTheme.typography.headlineSmall)
    }
}

/** A 4-digit PIN field: digits only, hidden. */
@Composable
fun PinField(value: String, onValue: (String) -> Unit, label: String, isError: Boolean = false) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onValue(v.filter { it.isDigit() }.take(PinLogic.LENGTH)) },
        label = { Text(label) },
        singleLine = true,
        isError = isError,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        modifier = Modifier.fillMaxWidth()
    )
}

/** Choose a PIN: typed twice so a slip of the finger does not lock the owner out. */
@Composable
fun SetPinDialog(
    title: String,
    intro: String,
    dismissLabel: String = "Cancel",
    current: ((String) -> Boolean)? = null,
    onDismiss: () -> Unit,
    onSet: (String) -> Unit
) {
    var old by remember { mutableStateOf("") }
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    LedgerAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(intro, style = MaterialTheme.typography.bodyMedium)
                if (current != null) PinField(old, { old = it; error = null }, "Current PIN")
                PinField(first, { first = it; error = null }, "New PIN (4 digits)")
                PinField(second, { second = it; error = null }, "New PIN again")
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                error = when {
                    current != null && !current(old) -> "The current PIN is not right"
                    !PinLogic.isValid(first) -> "The PIN must be 4 digits"
                    first != second -> "The two PINs are different"
                    else -> null
                }
                if (error == null) onSet(first)
            }) { Text("Save PIN") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismissLabel) } }
    )
}

/** Turn the PIN off: the current PIN is asked first. */
@Composable
fun RemovePinDialog(check: (String) -> Boolean, onDismiss: () -> Unit, onRemove: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    LedgerAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Remove the PIN?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Register and Billing will open without a PIN.", style = MaterialTheme.typography.bodyMedium)
                PinField(pin, { pin = it; error = false }, "Current PIN", isError = error)
                if (error) Text("The PIN is not right", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton(onClick = { if (check(pin)) onRemove() else error = true }) { Text("Remove") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** Settings → Security: set, change or remove the PIN (scope 12.2). */
@Composable
fun SecuritySettingsRows() {
    val lock = rememberContainer().pinLock
    val hasPin by lock.hasPin.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<String?>(null) } // "set", "change", "remove"
    androidx.compose.material3.ListItem(
        headlineContent = { Text("PIN for Register and Billing") },
        supportingContent = {
            Text(
                if (hasPin) "On. Asked once per visit, and again after a minute away. Attendance stays open."
                else "Off. Register and Billing open without a PIN."
            )
        },
        trailingContent = {
            if (!hasPin) TextButton(onClick = { dialog = "set" }) { Text("Set PIN") }
        }
    )
    if (hasPin) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, bottom = 8.dp)) {
            TextButton(onClick = { dialog = "change" }) { Text("Change PIN") }
            TextButton(onClick = { dialog = "remove" }) { Text("Remove PIN", color = MaterialTheme.colorScheme.error) }
        }
    }
    when (dialog) {
        "set" -> SetPinDialog(
            title = "Set a PIN",
            intro = "Register and Billing will ask for it. If it is forgotten, it can be reset with the phone's own screen lock.",
            onDismiss = { dialog = null },
            onSet = { lock.setPin(it); dialog = null }
        )
        "change" -> SetPinDialog(
            title = "Change the PIN",
            intro = "Enter the current PIN, then the new one twice.",
            current = { lock.check(it) },
            onDismiss = { dialog = null },
            onSet = { lock.setPin(it); dialog = null }
        )
        "remove" -> RemovePinDialog(check = { lock.check(it) }, onDismiss = { dialog = null }, onRemove = { lock.removePin(); dialog = null })
    }
}
