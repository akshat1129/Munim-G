package com.akshat.staffregister.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.akshat.staffregister.core.parseRupeesToPaise

/** Shared by Add Employee and Edit details. wagePaise is null when the wage field is left blank. */
@Composable
fun EmployeeFormDialog(
    title: String,
    confirmLabel: String,
    initialName: String = "",
    initialWage: String = "",
    initialNotes: String = "",
    onDismiss: () -> Unit,
    onConfirm: (name: String, wagePaise: Long?, notes: String?) -> Unit
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    var wage by rememberSaveable { mutableStateOf(initialWage) }
    var notes by rememberSaveable { mutableStateOf(initialNotes) }
    var nameError by remember { mutableStateOf(false) }
    var wageError by remember { mutableStateOf(false) }

    LedgerAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; nameError = false },
                    label = { Text("Name") },
                    singleLine = true,
                    isError = nameError,
                    supportingText = { if (nameError) Text("Name is required") }
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = wage,
                    onValueChange = { wage = it; wageError = false },
                    label = { Text("Daily wage (₹)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = wageError,
                    supportingText = {
                        Text(if (wageError) "Enter an amount above 0, e.g. 500" else "Can be set later; wages start once it is set")
                    }
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Note (optional)") },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val trimmed = name.trim()
                val wageText = wage.trim()
                val paise = if (wageText.isEmpty()) null else parseRupeesToPaise(wageText)
                nameError = trimmed.isEmpty()
                wageError = wageText.isNotEmpty() && (paise == null || paise <= 0)
                if (!nameError && !wageError) onConfirm(trimmed, paise, notes.ifBlank { null })
            }) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
