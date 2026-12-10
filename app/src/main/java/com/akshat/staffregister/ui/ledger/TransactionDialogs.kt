package com.akshat.staffregister.ui.ledger

import com.akshat.staffregister.ui.common.LedgerAlertDialog
import com.akshat.staffregister.ui.common.DialogButtons
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Surface
import androidx.compose.ui.geometry.Offset
import com.akshat.staffregister.ui.common.GrowInDialog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material3.ExperimentalMaterial3Api
import com.akshat.staffregister.ui.common.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import com.akshat.staffregister.ui.common.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import com.akshat.staffregister.ui.common.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.core.parseRupeesToPaise
import com.akshat.staffregister.domain.model.LedgerType
import com.akshat.staffregister.ui.common.WorkDatePickerDialog
import androidx.compose.runtime.saveable.rememberSaveable

/**
 * Add / edit a payment or advance. Amount is always entered as a positive number. The form grows
 * out of [origin] (the Add Transaction button) when it opens.
 */
@Composable
fun TransactionFormDialog(
    title: String,
    confirmLabel: String,
    origin: Offset? = null,
    initialType: LedgerType = LedgerType.WAGE_PAYMENT,
    initialDate: String = Dates.today(),
    initialAmount: String = "",
    initialNote: String = "",
    onDismiss: () -> Unit,
    onSubmit: (type: LedgerType, date: String, amountPaise: Long, note: String?) -> Unit
) {
    // Saveable, so typed text survives the screen being rebuilt (Phase S2).
    var amount by rememberSaveable { mutableStateOf(initialAmount) }
    var date by rememberSaveable { mutableStateOf(initialDate) }
    var type by rememberSaveable { mutableStateOf(initialType) }
    var note by rememberSaveable { mutableStateOf(initialNote) }
    var amountError by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }

    GrowInDialog(origin = origin, onDismiss = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth().widthIn(max = 560.dp)
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp)) {
                Text(title, style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it; amountError = false },
                    label = { Text("Amount (₹)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = amountError,
                    supportingText = { if (amountError) Text("Enter an amount above 0, e.g. 500") }
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { showPicker = true }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.CalendarMonth, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(Dates.display(date))
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = type == LedgerType.WAGE_PAYMENT,
                        onClick = { type = LedgerType.WAGE_PAYMENT },
                        label = { Text("Wage payment") }
                    )
                    FilterChip(
                        selected = type == LedgerType.ADVANCE,
                        onClick = { type = LedgerType.ADVANCE },
                        label = { Text("Advance") }
                    )
                }
                Text(
                    "Both reduce the balance the same way.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp)
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note (optional)") },
                    placeholder = { Text("e.g. part payment, cash request", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true
                )
                DialogButtons(Modifier.fillMaxWidth().padding(top = 16.dp)) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    TextButton(onClick = {
                        val paise = parseRupeesToPaise(amount)
                        if (paise == null || paise <= 0) {
                            amountError = true
                        } else {
                            onSubmit(type, date, paise, note.ifBlank { null })
                        }
                    }) { Text(confirmLabel) }
                }
            }
        }
    }

    if (showPicker) {
        WorkDatePickerDialog(initial = date, onPick = { date = it }, onDismiss = { showPicker = false })
    }
}

@Composable
fun NegativeBalanceDialog(text: String, onGoBack: () -> Unit, onConfirm: () -> Unit) {
    LedgerAlertDialog(
        onDismissRequest = onGoBack,
        title = { Text("Balance will go negative") },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Record anyway") } },
        dismissButton = { TextButton(onClick = onGoBack) { Text("Go back") } }
    )
}

@Composable
fun DeleteTransactionDialog(text: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    LedgerAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete this entry?") },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Delete") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionActionSheet(summary: String, onEdit: () -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp)) {
            Text(summary, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            SheetOption("Edit", onEdit)
            SheetOption("Delete", onDelete)
        }
    }
}

@Composable
private fun SheetOption(label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
