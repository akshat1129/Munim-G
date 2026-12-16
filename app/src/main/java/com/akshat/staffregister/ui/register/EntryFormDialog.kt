package com.akshat.staffregister.ui.register

import com.akshat.staffregister.ui.common.DialogButtons
import com.akshat.staffregister.ui.common.awaitDialogsOpen
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import com.akshat.staffregister.ui.common.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.akshat.staffregister.ui.common.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.akshat.staffregister.ui.common.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.core.parseRupeesToPaise
import com.akshat.staffregister.domain.RegisterRules
import com.akshat.staffregister.domain.model.PartyType
import com.akshat.staffregister.domain.model.RegisterEntryType
import com.akshat.staffregister.ui.common.GrowInDialog
import com.akshat.staffregister.ui.common.WorkDatePickerDialog

/** What the entry form returns. The amount is always positive; the sign comes from the type. */
data class EntryInput(
    val type: RegisterEntryType,
    val date: String,
    val amountPaise: Long,
    val note: String?,
    val outstanding: Boolean
)

/**
 * Add or edit one register entry for a known party. Shows, as you type, what the balance will be
 * afterwards ("… will have an advance of ₹X"). Nothing is ever blocked because of a balance.
 *
 * [baseBalancePaise] is the party's balance without this entry (when editing, the old amount is
 * already taken out by the caller).
 */
@Composable
fun EntryFormDialog(
    title: String,
    confirmLabel: String,
    partyName: String,
    partyType: PartyType,
    baseBalancePaise: Long,
    origin: Offset? = null,
    initialType: RegisterEntryType = RegisterRules.entryTypesFor(partyType).first(),
    initialDate: String = Dates.today(),
    initialAmount: String = "",
    initialNote: String = "",
    initialOutstanding: Boolean = true,
    onDismiss: () -> Unit,
    onSubmit: (EntryInput) -> Unit
) {
    var type by rememberSaveable { mutableStateOf(initialType) }
    var date by rememberSaveable { mutableStateOf(initialDate) }
    var amount by rememberSaveable { mutableStateOf(initialAmount) }
    var note by rememberSaveable { mutableStateOf(initialNote) }
    var outstanding by rememberSaveable { mutableStateOf(initialOutstanding) }
    var amountError by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }

    // An opening balance stays an opening balance; everyday entries offer the party's two types.
    val choices = if (initialType == RegisterEntryType.OPENING_BALANCE) emptyList() else RegisterRules.entryTypesFor(partyType)
    val paise = parseRupeesToPaise(amount)?.takeIf { it > 0 }

    LaunchedEffect(Unit) { awaitDialogsOpen(); runCatching { focus.requestFocus() } }

    GrowInDialog(origin = origin, onDismiss = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth().widthIn(max = 560.dp)
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp)) {
                Text(title, style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(12.dp))
                if (choices.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        choices.forEach { t ->
                            FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t.label()) })
                        }
                    }
                } else {
                    val (owed, advance) = openingDirectionLabels(partyType)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = outstanding, onClick = { outstanding = true }, label = { Text(owed) })
                        FilterChip(selected = !outstanding, onClick = { outstanding = false }, label = { Text(advance) })
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it; amountError = false },
                    label = { Text("Amount (₹)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = amountError,
                    supportingText = {
                        when {
                            amountError -> Text("Enter an amount above 0, e.g. 500")
                            paise != null -> {
                                val signed = RegisterRules.signedAmount(type, paise, outstanding)
                                Text(balanceSentence(partyName, partyType, baseBalancePaise + signed, future = true))
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().focusRequester(focus)
                )
                OutlinedButton(onClick = { showPicker = true }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.CalendarMonth, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(Dates.display(date))
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                DialogButtons(Modifier.fillMaxWidth().padding(top = 16.dp)) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    TextButton(onClick = {
                        if (paise == null) amountError = true
                        else onSubmit(EntryInput(type, date, paise, note.ifBlank { null }, outstanding))
                    }) { Text(confirmLabel) }
                }
            }
        }
    }

    if (showPicker) {
        WorkDatePickerDialog(initial = date, onPick = { date = it }, onDismiss = { showPicker = false })
    }
}
