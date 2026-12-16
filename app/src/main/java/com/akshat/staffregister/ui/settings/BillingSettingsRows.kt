package com.akshat.staffregister.ui.settings

import com.akshat.staffregister.ui.common.LedgerAlertDialog
import androidx.compose.ui.text.style.TextOverflow
import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import com.akshat.staffregister.ui.common.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.akshat.staffregister.data.billing.ChosenPrinter
import com.akshat.staffregister.domain.BillImageNames
import com.akshat.staffregister.domain.BillOutputText
import com.akshat.staffregister.domain.PaperWidth
import com.akshat.staffregister.domain.ShopDetails
import com.akshat.staffregister.print.PairedPrinters
import com.akshat.staffregister.ui.common.rememberContainer
import kotlinx.coroutines.launch
import com.akshat.staffregister.ui.security.expectReturn

/** "Shop details" (scope 4.2): name, address, phone and footer, printed on every bill. */
@Composable
fun ShopDetailsRows() {
    val settings = rememberContainer().billingSettings
    val config by settings.state.collectAsStateWithLifecycle()
    var editing by rememberSaveable { mutableStateOf(false) }
    val shop = config.shop

    ListItem(
        modifier = Modifier.fillMaxWidth().clickable { editing = true },
        headlineContent = { Text(shop.name.ifBlank { "Shop name not set" }) },
        supportingContent = {
            val lines = listOf(shop.address, shop.phone).filter { it.isNotBlank() }
            Text(if (shop.isEmpty) "Printed at the top of every bill" else lines.joinToString("\n").ifEmpty { "No address or phone" })
        }
    )
    ListItem(
        modifier = Modifier.fillMaxWidth().clickable { editing = true },
        headlineContent = { Text("Bill footer") },
        supportingContent = { Text(shop.footer.ifBlank { "None" }) }
    )

    if (editing) {
        var name by rememberSaveable { mutableStateOf(shop.name) }
        var address by rememberSaveable { mutableStateOf(shop.address) }
        var phone by rememberSaveable { mutableStateOf(shop.phone) }
        var footer by rememberSaveable { mutableStateOf(shop.footer) }
        LedgerAlertDialog(
            onDismissRequest = { editing = false },
            title = { Text("Shop details") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Printed on every bill. Leave a line empty to leave it off.", style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(
                        value = name, onValueChange = { name = it.take(ShopDetails.MAX_NAME) }, singleLine = true,
                        label = { Text("Shop name") },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words)
                    )
                    OutlinedTextField(
                        value = address, onValueChange = { address = it.take(ShopDetails.MAX_LINE) },
                        label = { Text("Address") }, maxLines = 3,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words)
                    )
                    OutlinedTextField(
                        value = phone, onValueChange = { phone = it.take(ShopDetails.MAX_PHONE) }, singleLine = true,
                        label = { Text("Phone") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone)
                    )
                    OutlinedTextField(
                        value = footer, onValueChange = { footer = it.take(ShopDetails.MAX_LINE) }, singleLine = true,
                        label = { Text("Bill footer") }, placeholder = { Text("Thank you, visit again", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { settings.setShop(ShopDetails(name, address, phone, footer)); editing = false }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel") } }
        )
    }
}

/** "Printer" (scope 4.2 and 10.1): the paired Bluetooth printer, paper width and a test print. */
@Composable
fun PrinterRows() {
    val context = LocalContext.current
    val container = rememberContainer()
    val settings = container.billingSettings
    val output = container.billOutput
    val config by settings.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var picking by remember { mutableStateOf(false) }
    var choosingPaper by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testStatus by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }

    // Asked when the printer row is first tapped; if refused, the list explains and offers app settings.
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        refresh++
        picking = true
    }

    ListItem(
        modifier = Modifier.fillMaxWidth().clickable {
            if (output.printer.hasPermission() || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) picking = true
            else permission.launch(Manifest.permission.BLUETOOTH_CONNECT)
        },
        headlineContent = { Text("Printer") },
        supportingContent = { Text(config.printer?.name ?: "None chosen. Bills are saved without printing.") }
    )
    ListItem(
        modifier = Modifier.fillMaxWidth().clickable { choosingPaper = true },
        headlineContent = { Text("Paper width") },
        supportingContent = { Text(paperLabel(config.paper)) }
    )
    ListItem(
        modifier = Modifier.fillMaxWidth().clickable(enabled = config.printer != null && !testing) {
            testing = true
            testStatus = "Printing…"
            scope.launch {
                testStatus = BillOutputText.testPrint(output.testPrint())
                testing = false
            }
        },
        headlineContent = { Text("Test print") },
        supportingContent = {
            Text(testStatus ?: if (config.printer == null) "Choose a printer first" else "Prints a short page to check the printer")
        }
    )

    if (picking) {
        val found = remember(refresh) { output.printer.paired() }
        PrinterPickerDialog(
            found = found,
            current = config.printer,
            onChoose = { settings.setPrinter(it); testStatus = null; picking = false },
            onOpenBluetooth = { openBluetoothSettings(context) },
            onOpenAppSettings = { openAppSettings(context) },
            onDismiss = { picking = false }
        )
    }

    if (choosingPaper) {
        LedgerAlertDialog(
            onDismissRequest = { choosingPaper = false },
            title = { Text("Paper width") },
            text = {
                Column {
                    PaperWidth.entries.forEach { paper ->
                        RadioRow(paperLabel(paper), selected = config.paper == paper) {
                            settings.setPaper(paper); choosingPaper = false
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choosingPaper = false }) { Text("Close") } }
        )
    }
}

private fun paperLabel(paper: PaperWidth) = "${paper.mm} mm (${paper.columns} characters a line)"

@Composable
private fun PrinterPickerDialog(
    found: PairedPrinters,
    current: ChosenPrinter?,
    onChoose: (ChosenPrinter?) -> Unit,
    onOpenBluetooth: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    LedgerAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose the printer") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                when (found) {
                    PairedPrinters.NoBluetooth -> Text("This phone has no Bluetooth, so it cannot print.")
                    PairedPrinters.BluetoothOff -> Text("Bluetooth is off. Turn it on, then choose the printer.")
                    PairedPrinters.NoPermission -> Text("Allow Nearby devices for this app so it can find the paired printer.")
                    is PairedPrinters.Found -> {
                        if (found.printers.isEmpty()) {
                            Text(
                                "No paired devices. Turn the printer on and pair it in the phone's Bluetooth settings " +
                                    "(its PIN is often 0000 or 1234), then come back here."
                            )
                        } else {
                            Text(
                                "Paired devices. The printer is paired once in the phone's Bluetooth settings.",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                            found.printers.forEach { p ->
                                RadioRow(p.name, selected = current?.address == p.address) { onChoose(p) }
                            }
                            if (current != null) {
                                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                                RadioRow("No printer", selected = false) { onChoose(null) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (found == PairedPrinters.NoPermission) TextButton(onClick = onOpenAppSettings) { Text("App settings") }
            else if (found != PairedPrinters.NoBluetooth) TextButton(onClick = onOpenBluetooth) { Text("Bluetooth settings") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

/** "Bill images" (scope 4.2 and 10.3): automatic saving in the gallery, and the folder's name. */
@Composable
fun BillImageRows() {
    val context = LocalContext.current
    val container = rememberContainer()
    val settings = container.billingSettings
    val gallery = container.billOutput.gallery
    val config by settings.state.collectAsStateWithLifecycle()
    var editingFolder by rememberSaveable { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }
    val needsPermission = remember(refresh) { gallery.needsPermission() }

    // Android 8 and 9 only. Refused a second time, Android stops asking: app settings is the way then.
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val askedBefore = settings.state.value.storageAsked
        settings.markStorageAsked()
        refresh++
        if (!granted && askedBefore) openAppSettings(context)
    }

    ListItem(
        headlineContent = { Text("Save every bill in the gallery") },
        supportingContent = { Text("Pictures/${config.folder}, a folder for each day") },
        trailingContent = {
            Switch(
                checked = config.saveImages,
                onCheckedChange = {
                    settings.setSaveImages(it)
                    if (it && gallery.needsPermission()) permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                }
            )
        }
    )
    ListItem(
        modifier = Modifier.fillMaxWidth().clickable { editingFolder = true },
        headlineContent = { Text("Folder name") },
        supportingContent = { Text(config.folder) }
    )
    if (config.saveImages && needsPermission) {
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        ListItem(
            headlineContent = { Text("Storage permission is off") },
            supportingContent = { Text("Allow it so bill images can be saved in the gallery") },
            trailingContent = {
                TextButton(onClick = { permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) }) { Text("Allow") }
            }
        )
    }

    if (editingFolder) {
        var text by rememberSaveable { mutableStateOf(config.folder) }
        LedgerAlertDialog(
            onDismissRequest = { editingFolder = false },
            title = { Text("Folder name") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it.take(BillImageNames.MAX_FOLDER) },
                        singleLine = true,
                        label = { Text("Folder in Pictures") },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words)
                    )
                    Text(
                        "New bills go to Pictures/${BillImageNames.folder(text)}. Images saved before stay where they are.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { settings.setFolder(text); editingFolder = false }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editingFolder = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, onClick = onClick, role = Role.RadioButton).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

private fun openBluetoothSettings(context: Context) {
    context.expectReturn()
    runCatching { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

private fun openAppSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.expectReturn()
    runCatching { context.startActivity(intent) }
}
