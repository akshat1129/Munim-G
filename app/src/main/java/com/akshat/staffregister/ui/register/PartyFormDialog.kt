package com.akshat.staffregister.ui.register

import com.akshat.staffregister.ui.common.DialogButtons
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Checkbox
import com.akshat.staffregister.ui.common.FilterChip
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.core.parseRupeesToPaise
import com.akshat.staffregister.data.repository.PartyDraft
import com.akshat.staffregister.domain.PartySummary
import com.akshat.staffregister.domain.RegisterRules
import com.akshat.staffregister.domain.model.PartyType
import com.akshat.staffregister.domain.model.RegisterBook
import com.akshat.staffregister.ui.common.GrowInDialog
import com.akshat.staffregister.ui.common.WorkDatePickerDialog

/** What the Add party form returns besides the details: an optional opening balance. */
data class OpeningBalance(val amountPaise: Long, val outstanding: Boolean, val date: String)

/**
 * Add or edit a customer or supplier. The opening balance is only asked when adding (later it is
 * an entry in the party's history, edited there). A same-name warning never blocks saving.
 * When adding, a party of the other type with the same name may be linked as the same person
 * (owner decision 20): [onConfirm]'s third value is that party's id, or null.
 */
@Composable
fun PartyFormDialog(
    title: String,
    confirmLabel: String,
    existing: List<PartySummary>,
    origin: Offset? = null,
    editingId: String? = null,
    initial: PartyDraft = PartyDraft("", PartyType.CUSTOMER, RegisterBook.MAIN, null, null),
    canChangeType: Boolean = true,
    askOpeningBalance: Boolean = true,
    onDismiss: () -> Unit,
    onConfirm: (PartyDraft, OpeningBalance?, String?) -> Unit
) {
    var name by rememberSaveable { mutableStateOf(initial.name) }
    var type by rememberSaveable { mutableStateOf(initial.type) }
    var book by rememberSaveable { mutableStateOf(initial.book) }
    var phone by rememberSaveable { mutableStateOf(initial.phone ?: "") }
    var note by rememberSaveable { mutableStateOf(initial.note ?: "") }
    var opening by rememberSaveable { mutableStateOf("") }
    var outstanding by rememberSaveable { mutableStateOf(true) }
    var openingDate by rememberSaveable { mutableStateOf(Dates.today()) }
    var nameError by remember { mutableStateOf(false) }
    var openingError by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }

    val sameName = RegisterRules.sameName(name, existing, excludeId = editingId)
    // Adding only: the same name on the other side (customer vs supplier), not yet linked to anyone.
    val linkable = if (editingId != null) null else
        sameName.firstOrNull { it.type != type && it.linkedPartyId == null && !it.isArchived }
    var linkChosen by rememberSaveable { mutableStateOf(false) }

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
                    value = name,
                    onValueChange = { name = it; nameError = false },
                    label = { Text("Name") },
                    singleLine = true,
                    isError = nameError,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    supportingText = {
                        when {
                            nameError -> Text("Name is required")
                            linkable != null -> Text(
                                "A ${linkable.type.label().lowercase()} with this name is in the ${linkable.book.label()}.",
                                color = MaterialTheme.colorScheme.tertiary
                            )
                            sameName.isNotEmpty() -> {
                                val other = sameName.first()
                                Text(
                                    "A ${other.type.label().lowercase()} with this name is already in the " +
                                        "${other.book.label()}. You can still save; the phone or note tells them apart.",
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                if (linkable != null) {
                    Row(
                        Modifier.fillMaxWidth().clickable { linkChosen = !linkChosen },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = linkChosen, onCheckedChange = { linkChosen = it })
                        Text(
                            "Same person: link with that ${linkable.type.label().lowercase()}, so each account shows the other " +
                                "side and the two can be set off.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }

                Text("Type", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PartyType.entries.forEach { t ->
                        FilterChip(
                            selected = type == t,
                            enabled = canChangeType,
                            onClick = { type = t },
                            label = { Text(t.label()) }
                        )
                    }
                }
                if (!canChangeType) {
                    Text(
                        "The type cannot change once entries are recorded.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Text("Book", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = book == RegisterBook.MAIN, onClick = { book = RegisterBook.MAIN }, label = { Text("Main") })
                    FilterChip(selected = book == RegisterBook.LOCAL, onClick = { book = RegisterBook.LOCAL }, label = { Text("Local") })
                }
                if (editingId != null && book != initial.book) {
                    Text(
                        "The party and its whole history move to the ${book.label()}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Phone (optional)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note (optional)") },
                    placeholder = { Text("e.g. brother of …, near the bus stand", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (askOpeningBalance) {
                    HorizontalDivider(Modifier.padding(vertical = 16.dp))
                    Text("Opening balance (optional)", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "What is already outstanding in the paper register.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = opening,
                        onValueChange = { opening = it; openingError = false },
                        label = { Text("Amount (₹)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        isError = openingError,
                        supportingText = { if (openingError) Text("Enter an amount above 0, or leave it empty") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (opening.isNotBlank()) {
                        val (owed, advance) = openingDirectionLabels(type)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = outstanding, onClick = { outstanding = true }, label = { Text(owed) })
                            FilterChip(selected = !outstanding, onClick = { outstanding = false }, label = { Text(advance) })
                        }
                        OutlinedButton(onClick = { showPicker = true }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                            Icon(Icons.Default.CalendarMonth, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("As of ${Dates.display(openingDate)}")
                        }
                    }
                }

                DialogButtons(Modifier.fillMaxWidth().padding(top = 16.dp)) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    TextButton(onClick = {
                        nameError = name.isBlank()
                        val openingText = opening.trim()
                        val openingPaise = if (openingText.isEmpty()) null else parseRupeesToPaise(openingText)
                        openingError = askOpeningBalance && openingText.isNotEmpty() && (openingPaise == null || openingPaise <= 0)
                        if (!nameError && !openingError) {
                            onConfirm(
                                PartyDraft(name, type, book, phone.ifBlank { null }, note.ifBlank { null }),
                                openingPaise?.takeIf { askOpeningBalance }?.let { OpeningBalance(it, outstanding, openingDate) },
                                linkable?.id?.takeIf { linkChosen }
                            )
                        }
                    }) { Text(confirmLabel) }
                }
            }
        }
    }

    if (showPicker) {
        WorkDatePickerDialog(initial = openingDate, onPick = { openingDate = it }, onDismiss = { showPicker = false })
    }
}
