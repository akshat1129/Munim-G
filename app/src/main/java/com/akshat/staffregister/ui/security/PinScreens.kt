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
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import com.akshat.staffregister.ui.common.FilledTonalButton
import androidx.compose.material3.Icon
import com.akshat.staffregister.ui.common.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.ListItem
import com.akshat.staffregister.ui.common.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

/** Checks a PIN off the main thread (the hash is slow on purpose), counting it towards the pause. */
private suspend fun PinLock.confirmOffMain(pin: String, open: Boolean): Boolean =
    withContext(Dispatchers.Default) { if (open) unlock(pin) else confirm(pin) }

/** The message after a wrong PIN: the pause if one has started, otherwise [wrong]. */
private fun PinLock.wrongText(wrong: String): String = waitMs().let { if (it > 0) PinLogic.waitText(it) else wrong }

/** Opens the phone's fingerprint or face prompt to unlock, when it is turned on and the phone is ready. */
private fun askBiometric(context: Context, lock: PinLock, what: String, onMessage: (String?) -> Unit = {}) {
    if (!lock.biometricOn.value || Biometrics.availability(context) != Biometrics.Availability.READY) return
    Biometrics.prompt(
        context, title = "Unlock $what", subtitle = "Use your fingerprint or face",
        onSuccess = { lock.unlockWithBiometric() },
        onFailure = onMessage
    )
}

@Composable
private fun PinPad(lock: PinLock, what: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var typed by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var waitMs by remember { mutableLongStateOf(lock.waitMs()) }
    var showForgot by remember { mutableStateOf(false) }
    var showNewPin by remember { mutableStateOf(false) }
    val biometricOn by lock.biometricOn.collectAsStateWithLifecycle()
    val biometricReady = biometricOn && rememberBiometricAvailability() == Biometrics.Availability.READY
    val cs = MaterialTheme.colorScheme

    // Counts down a pause after several wrong tries.
    LaunchedEffect(waitMs > 0) {
        while (waitMs > 0) {
            delay(500)
            waitMs = lock.waitMs()
        }
    }

    // With fingerprint or face unlock on, the phone's prompt opens by itself; the PIN pad stays behind it.
    LaunchedEffect(Unit) {
        if (biometricReady) askBiometric(context, lock, what) { message = it }
    }

    // Forgot the PIN: the phone's own screen lock (pattern, PIN or fingerprint) proves it is the owner.
    val confirmDevice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            lock.removePin()
            showNewPin = true
        }
    }

    fun press(d: Char) {
        if (checking || waitMs > 0 || typed.length >= PinLogic.LENGTH) return
        typed += d
        message = null
        if (typed.length == PinLogic.LENGTH) {
            val pin = typed
            checking = true
            scope.launch {
                val ok = lock.confirmOffMain(pin, open = true)
                checking = false
                if (!ok) {
                    waitMs = lock.waitMs()
                    message = if (waitMs > 0) null else "Wrong PIN. Try again."
                    typed = ""
                }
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
                waitMs > 0 -> PinLogic.waitText(waitMs)
                else -> message ?: " "
            },
            color = cs.error,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp).height(48.dp)
        )
        val rows = listOf("123", "456", "789")
        Column(Modifier.widthIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            rows.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { d -> Key(d.toString(), Modifier.weight(1f)) { press(d) } }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(1f).height(64.dp), contentAlignment = Alignment.Center) {
                    if (biometricReady) {
                        IconButton(onClick = { askBiometric(context, lock, what) { message = it } }) {
                            Icon(Icons.Default.Fingerprint, contentDescription = "Unlock with fingerprint or face", tint = cs.primary)
                        }
                    }
                }
                Key("0", Modifier.weight(1f)) { press('0') }
                Box(Modifier.weight(1f).height(64.dp), contentAlignment = Alignment.Center) {
                    IconButton(onClick = { if (!checking) typed = typed.dropLast(1) }) {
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
            onSaved = { showNewPin = false }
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

/**
 * Choose a PIN: typed twice so a slip of the finger does not lock the owner out. With [lock], the
 * current PIN is asked first and counts towards the wrong-try pause (Change PIN). The new PIN is
 * saved off the main thread, then [onSaved] runs.
 */
@Composable
fun SetPinDialog(
    title: String,
    intro: String,
    dismissLabel: String = "Cancel",
    lock: PinLock? = null,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val pinLock = rememberContainer().pinLock
    val scope = rememberCoroutineScope()
    var old by remember { mutableStateOf("") }
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    LedgerAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(intro, style = MaterialTheme.typography.bodyMedium)
                if (lock != null) PinField(old, { old = it; error = null }, "Current PIN")
                PinField(first, { first = it; error = null }, "New PIN (4 digits)")
                PinField(second, { second = it; error = null }, "New PIN again")
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (busy) return@TextButton
                error = when {
                    !PinLogic.isValid(first) -> "The PIN must be 4 digits"
                    first != second -> "The two PINs are different"
                    else -> null
                }
                if (error != null) return@TextButton
                busy = true
                scope.launch {
                    val currentOk = lock == null || lock.confirmOffMain(old, open = false)
                    if (!currentOk) {
                        error = lock!!.wrongText("The current PIN is not right")
                    } else {
                        withContext(Dispatchers.Default) { pinLock.setPin(first) }
                        onSaved()
                    }
                    busy = false
                }
            }) { Text("Save PIN") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismissLabel) } }
    )
}

/** Asks for the current PIN, counted towards the wrong-try pause; [onRight] runs when it is right. */
@Composable
private fun ConfirmPinDialog(
    lock: PinLock,
    title: String,
    intro: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onRight: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    LedgerAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(intro, style = MaterialTheme.typography.bodyMedium)
                PinField(pin, { pin = it; error = null }, "Current PIN", isError = error != null)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (busy) return@TextButton
                busy = true
                scope.launch {
                    if (lock.confirmOffMain(pin, open = false)) onRight()
                    else error = lock.wrongText("The PIN is not right")
                    pin = ""
                    busy = false
                }
            }) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/**
 * Opens the lock from a pop-up (Phase S2): the locked parts of Settings and the employee
 * "Back up now". The PIN, or fingerprint or face when turned on; [onUnlocked] runs once it is open.
 */
@Composable
fun UnlockDialog(what: String, onDismiss: () -> Unit, onUnlocked: () -> Unit) {
    val lock = rememberContainer().pinLock
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val locked by lock.locked.collectAsStateWithLifecycle()
    val biometricOn by lock.biometricOn.collectAsStateWithLifecycle()
    val biometricReady = biometricOn && rememberBiometricAvailability() == Biometrics.Availability.READY
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    // Opened by fingerprint or face (or anywhere else meanwhile): carry on.
    LaunchedEffect(locked) { if (!locked) onUnlocked() }
    LaunchedEffect(Unit) { if (biometricReady) askBiometric(context, lock, what) { error = it } }

    LedgerAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Unlock $what") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Enter the PIN for Register and Billing.", style = MaterialTheme.typography.bodyMedium)
                PinField(pin, { pin = it; error = null }, "PIN", isError = error != null)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (biometricReady) {
                    TextButton(onClick = { askBiometric(context, lock, what) { error = it } }) {
                        Icon(Icons.Default.Fingerprint, contentDescription = null)
                        Text("  Use fingerprint or face")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (busy) return@TextButton
                busy = true
                scope.launch {
                    if (!lock.confirmOffMain(pin, open = true)) error = lock.wrongText("The PIN is not right")
                    pin = ""
                    busy = false
                }
            }) { Text("Unlock") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/**
 * A Settings section that a set PIN protects (Phase S2): shown as usual while the lock is open (or no
 * PIN is set); otherwise one "Locked" row that opens [UnlockDialog].
 */
@Composable
fun ColumnScope.LockedPart(what: String, content: @Composable ColumnScope.() -> Unit) {
    val lock = rememberContainer().pinLock
    val locked by lock.locked.collectAsStateWithLifecycle()
    var asking by remember { mutableStateOf(false) }
    if (!locked) {
        content()
    } else {
        ListItem(
            leadingContent = { Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            headlineContent = { Text("Locked") },
            supportingContent = { Text("Enter the PIN to see or change $what.") },
            trailingContent = { TextButton(onClick = { asking = true }) { Text("Unlock") } }
        )
        if (asking) UnlockDialog(what = "Settings", onDismiss = { asking = false }, onUnlocked = { asking = false })
    }
}

/** Settings → Security: set, change or remove the PIN (scope 12.2), and fingerprint or face unlock (Phase S2). */
@Composable
fun SecuritySettingsRows() {
    val lock = rememberContainer().pinLock
    val context = LocalContext.current
    val hasPin by lock.hasPin.collectAsStateWithLifecycle()
    val biometricOn by lock.biometricOn.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<String?>(null) } // "set", "change", "remove", "biometric"
    var biometricMessage by remember { mutableStateOf<String?>(null) }
    ListItem(
        headlineContent = { Text("PIN for Register and Billing") },
        supportingContent = {
            Text(
                if (hasPin) "On. Asked once per visit, and again after a minute away. Attendance stays open; Backup, Shop details, Printer and Bill images ask for it."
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
        val availability = rememberBiometricAvailability()
        ListItem(
            headlineContent = { Text("Unlock with fingerprint or face") },
            supportingContent = {
                Text(
                    biometricMessage ?: when (availability) {
                        Biometrics.Availability.READY ->
                            if (biometricOn) "On. Any fingerprint or face saved on this phone opens the lock. The PIN still works."
                            else "Off. Any fingerprint or face saved on this phone would open the lock."
                        Biometrics.Availability.NOT_SET_UP -> "Add a fingerprint or face in the phone's Settings first."
                        Biometrics.Availability.NONE -> "This phone has no fingerprint or face unlock the app can use."
                    }
                )
            },
            trailingContent = {
                Switch(
                    checked = biometricOn,
                    enabled = biometricOn || availability == Biometrics.Availability.READY,
                    onCheckedChange = { on ->
                        biometricMessage = null
                        if (on) dialog = "biometric" else lock.setBiometricOn(false)
                    }
                )
            }
        )
    }
    when (dialog) {
        "set" -> SetPinDialog(
            title = "Set a PIN",
            intro = "Register, Billing, and the shop details, printer and backups in Settings will ask for it. If it is forgotten, it can be reset with the phone's own screen lock.",
            onDismiss = { dialog = null },
            onSaved = { dialog = null }
        )
        "change" -> SetPinDialog(
            title = "Change the PIN",
            intro = "Enter the current PIN, then the new one twice.",
            lock = lock,
            onDismiss = { dialog = null },
            onSaved = { dialog = null }
        )
        "remove" -> ConfirmPinDialog(
            lock = lock,
            title = "Remove the PIN?",
            intro = "Register and Billing will open without a PIN. Fingerprint or face unlock is turned off too.",
            confirmLabel = "Remove",
            onDismiss = { dialog = null },
            onRight = { lock.removePin(); dialog = null }
        )
        "biometric" -> ConfirmPinDialog(
            lock = lock,
            title = "Turn on fingerprint or face?",
            intro = "Enter the PIN, then touch the sensor or look at the phone once to check it works.",
            confirmLabel = "Next",
            onDismiss = { dialog = null },
            onRight = {
                dialog = null
                Biometrics.prompt(
                    context, title = "Check fingerprint or face", subtitle = "Munim G will open with it from now on",
                    onSuccess = { lock.setBiometricOn(true) },
                    onFailure = { biometricMessage = it ?: "Not turned on. Try again when ready." }
                )
            }
        )
    }
}
