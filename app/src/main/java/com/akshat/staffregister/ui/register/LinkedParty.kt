package com.akshat.staffregister.ui.register

import com.akshat.staffregister.ui.common.LedgerAlertDialog
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PersonAdd
import com.akshat.staffregister.ui.common.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.akshat.staffregister.ui.common.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.akshat.staffregister.ui.common.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.core.paiseToInput
import com.akshat.staffregister.core.parseRupeesToPaise
import com.akshat.staffregister.domain.LinkRules
import com.akshat.staffregister.domain.PartySummary
import com.akshat.staffregister.domain.model.PartyType
import com.akshat.staffregister.ui.common.WorkDatePickerDialog

// A person who is both customer and supplier: two linked parties (owner decision 20, scope 5.6).

/** The two sides of a linked person, customer side first, whichever account is open. */
data class LinkedSides(val customer: PartySummary, val supplier: PartySummary) {
    val net: Long get() = LinkRules.net(customer.balancePaise, supplier.balancePaise)

    companion object {
        fun of(a: PartySummary, b: PartySummary) = if (a.type == PartyType.CUSTOMER) LinkedSides(a, b) else LinkedSides(b, a)
    }
}

/** On a party's account: the other side's balance, the overall figure, and Set off. */
@Composable
fun LinkedCard(sides: LinkedSides, other: PartySummary, onOpenOther: () -> Unit, onSetOff: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.large,
        color = cs.surfaceContainer,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp)) {
            Row(Modifier.clickable(onClick = onOpenOther), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Link, contentDescription = null, tint = cs.primary)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("Also a ${other.type.label().lowercase()}", style = MaterialTheme.typography.titleSmall)
                    Text("${other.name} · ${other.book.label()}", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Open ${other.name}'s ${other.type.label().lowercase()} account")
            }
            Spacer(Modifier.height(8.dp))
            Text(customerSideSentence(sides.customer.name, sides.customer.balancePaise), style = MaterialTheme.typography.bodyMedium)
            Text(supplierSideSentence(sides.supplier.name, sides.supplier.balancePaise), style = MaterialTheme.typography.bodyMedium)
            Text(overallSentence(sides.net), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
            FilledTonalButton(onClick = onSetOff, modifier = Modifier.padding(top = 8.dp).heightIn(min = 44.dp)) {
                Text("Set off")
            }
        }
    }
}

/**
 * Set off (or edit a set-off): one amount comes off both sides at once. The smaller balance is
 * suggested; more is allowed, with the usual advance wording. [editingPaise] is the set-off being
 * edited (its effect is added back before the preview), or null for a new one.
 */
@Composable
fun SetOffDialog(
    sides: LinkedSides,
    editingPaise: Long? = null,
    initialDate: String = Dates.today(),
    initialNote: String = "",
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onSubmit: (amountPaise: Long, date: String, note: String?) -> Unit
) {
    val back = editingPaise ?: 0L
    val customerBase = sides.customer.balancePaise + back
    val supplierBase = sides.supplier.balancePaise + back
    val suggested = LinkRules.suggestedSetOff(customerBase, supplierBase)
    var amount by rememberSaveable { mutableStateOf(paiseToInput(editingPaise ?: suggested).takeIf { (editingPaise ?: suggested) > 0 } ?: "") }
    var date by rememberSaveable { mutableStateOf(initialDate) }
    var note by rememberSaveable { mutableStateOf(initialNote) }
    var error by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }
    val paise = parseRupeesToPaise(amount)?.takeIf { it > 0 }

    LedgerAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editingPaise == null) "Set off" else "Edit set-off") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "One amount comes off both sides: what ${sides.customer.name} owes the shop, and what the shop owes " +
                        "${sides.supplier.name}. No cash changes hands, so the Daily Panna totals do not change.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it; error = false },
                    label = { Text("Amount (₹)") },
                    singleLine = true,
                    isError = error,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    supportingText = {
                        when {
                            error -> Text("Enter an amount above 0")
                            paise != null -> Column {
                                Text("After: " + customerSideSentence(sides.customer.name, customerBase - paise))
                                Text(supplierSideSentence(sides.supplier.name, supplierBase - paise))
                            }
                            suggested == 0L -> Text("Both sides need money outstanding for a set-off to be suggested.")
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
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
                if (onDelete != null) {
                    TextButton(onClick = onDelete, modifier = Modifier.padding(top = 4.dp)) {
                        Text("Delete this set-off", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (paise == null) error = true else onSubmit(paise, date, note.ifBlank { null })
            }) { Text(if (editingPaise == null) "Set off" else "Update") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )

    if (showPicker) {
        WorkDatePickerDialog(initial = date, onPick = { date = it }, onDismiss = { showPicker = false })
    }
}

/** Link [party] to an existing party of the other type, or add that side as a new party. */
@Composable
fun LinkPartyDialog(
    party: PartySummary,
    candidates: List<PartySummary>,
    onPick: (PartySummary) -> Unit,
    onAddNew: () -> Unit,
    onDismiss: () -> Unit
) {
    val otherType = if (party.type == PartyType.CUSTOMER) "supplier" else "customer"
    LedgerAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${party.name} is also a $otherType") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Each side keeps its own balance. Both accounts then show the other side and the overall figure, " +
                        "and the two can be set off against each other.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onAddNew, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.PersonAdd, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Add \"${party.name}\" as a new $otherType", modifier = Modifier.weight(1f))
                }
                if (candidates.isNotEmpty()) {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Text("Or link an existing $otherType:", style = MaterialTheme.typography.labelLarge)
                    candidates.forEach { c ->
                        Column(Modifier.fillMaxWidth().clickable { onPick(c) }.padding(vertical = 10.dp)) {
                            Text(c.name, fontWeight = FontWeight.Medium)
                            Text(
                                listOfNotNull(c.book.label(), c.phone).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
