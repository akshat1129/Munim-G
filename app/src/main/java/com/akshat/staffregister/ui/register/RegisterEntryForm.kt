package com.akshat.staffregister.ui.register

import com.akshat.staffregister.ui.common.DialogButtons
import com.akshat.staffregister.ui.common.awaitDialogsOpen
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Search
import com.akshat.staffregister.ui.common.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.akshat.staffregister.ui.common.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import com.akshat.staffregister.ui.common.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.core.formatInr
import com.akshat.staffregister.core.paiseToInput
import com.akshat.staffregister.core.parseRupeesToPaise
import com.akshat.staffregister.data.local.RegisterEntryEntity
import com.akshat.staffregister.data.repository.EntryDraft
import com.akshat.staffregister.data.repository.PartyDraft
import com.akshat.staffregister.domain.Clearing
import com.akshat.staffregister.domain.ClearingLine
import com.akshat.staffregister.domain.PartyPickerLogic
import com.akshat.staffregister.domain.PaymentPreview
import com.akshat.staffregister.domain.PartySummary
import com.akshat.staffregister.domain.RegisterBalances
import com.akshat.staffregister.domain.RegisterRules
import com.akshat.staffregister.domain.model.PartyType
import com.akshat.staffregister.domain.model.RegisterBook
import com.akshat.staffregister.domain.model.RegisterEntryType
import com.akshat.staffregister.ui.common.GrowInDialog
import com.akshat.staffregister.ui.common.WorkDatePickerDialog
import kotlinx.coroutines.delay
import kotlin.math.abs
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.Saver

/** Who an entry is for: a saved party, or a name typed just for a deal settled the same day. */
private sealed interface EntryWho {
    data class Party(val id: String) : EntryWho
    data class OneOff(val name: String) : EntryWho
}

/** Keeps who was chosen when the screen is rebuilt; "" stands for no one chosen. */
private val EntryWhoSaver = Saver<EntryWho?, String>(
    save = { who ->
        when (who) {
            is EntryWho.Party -> "P" + who.id
            is EntryWho.OneOff -> "O" + who.name
            null -> ""
        }
    },
    restore = { saved ->
        when (saved.firstOrNull()) {
            'P' -> EntryWho.Party(saved.drop(1))
            'O' -> EntryWho.OneOff(saved.drop(1))
            else -> null
        }
    }
)

/** Room for "Purchase on credit" on a narrow phone: it wraps to two lines rather than being cut. */
private val KindPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)

private fun RegisterEntryType.isMoney() =
    this == RegisterEntryType.PAYMENT_RECEIVED || this == RegisterEntryType.PAYMENT_MADE

/** Shorter words for the two one-off choices, which have no party type to explain them. */
private fun RegisterEntryType.oneOffLabel() = if (this == RegisterEntryType.CREDIT_SALE) "Sale" else "Purchase"

/**
 * The fast entry form (scope 6.2): find the party, tap the kind, type the amount, save. Used by the
 * daily page (any party, or a one-off name) and by a party's account ([fixedPartyId]).
 * Opening balances and set-offs are not edited here.
 *
 * [onCreateParty] adds a party from inside the form ("+ New party") and reports its id.
 * [onSubmit]'s second value is true for "Save & add another": the form then keeps its date and
 * clears the rest for the next entry. Its third is a discount to save with a payment (0 = none).
 * [loadLines] gives a party's entries for the payment preview (which bills a payment clears).
 */
@Composable
fun RegisterEntryForm(
    title: String,
    parties: List<PartySummary>,
    recentIds: List<String>,
    initialDate: String,
    rememberedMoney: Boolean,
    origin: Offset? = null,
    fixedPartyId: String? = null,
    initialType: RegisterEntryType? = null,
    editing: RegisterEntryEntity? = null,
    allowAddAnother: Boolean = false,
    onRememberChoice: (Boolean) -> Unit,
    onCreateParty: (PartyDraft, OpeningBalance?, String?, (String?) -> Unit) -> Unit,
    onDelete: (() -> Unit)? = null,
    loadLines: suspend (String) -> List<ClearingLine> = { emptyList() },
    onDismiss: () -> Unit,
    onSubmit: (EntryDraft, Boolean, Long) -> Unit
) {
    val startWho: EntryWho? = when {
        editing?.partyId != null -> EntryWho.Party(editing.partyId)
        editing?.oneOffName != null -> EntryWho.OneOff(editing.oneOffName)
        fixedPartyId != null -> EntryWho.Party(fixedPartyId)
        else -> null
    }
    // What was chosen and typed survives the screen being rebuilt (dark mode, font size, the app sent
    // to the background and closed by Android): saveable, not just remembered (Phase S2).
    var who by rememberSaveable(stateSaver = EntryWhoSaver) { mutableStateOf(startWho) }
    var query by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf(editing?.type ?: initialType) }
    var amount by rememberSaveable { mutableStateOf(editing?.let { paiseToInput(abs(it.signedAmountPaise)) } ?: "") }
    var date by rememberSaveable { mutableStateOf(editing?.entryDate ?: initialDate) }
    var note by rememberSaveable { mutableStateOf(editing?.note ?: "") }
    var settled by rememberSaveable { mutableStateOf(editing?.settledToday ?: false) }
    var amountError by remember { mutableStateOf<String?>(null) }
    var formError by remember { mutableStateOf<String?>(null) }
    var showPicker by remember { mutableStateOf(false) }
    var newPartyName by rememberSaveable { mutableStateOf<String?>(null) }
    var savedCount by rememberSaveable { mutableStateOf(0) }
    var letGo by rememberSaveable { mutableStateOf(false) }
    var lines by remember { mutableStateOf<List<ClearingLine>>(emptyList()) }
    val searchFocus = remember { FocusRequester() }
    val amountFocus = remember { FocusRequester() }

    val party: PartySummary? = (who as? EntryWho.Party)?.let { w -> parties.firstOrNull { it.id == w.id } }
    val oneOff = who as? EntryWho.OneOff

    // The kind buttons fit whoever is chosen; the remembered "money or goods" choice picks the first one.
    val choices: List<RegisterEntryType> = when {
        party != null -> RegisterRules.entryTypesFor(party.type)
        oneOff != null -> RegisterRules.oneOffTypes
        else -> emptyList()
    }
    val current: RegisterEntryType? = type?.takeIf { it in choices } ?: when {
        party != null -> RegisterRules.typeFor(party.type, rememberedMoney)
        oneOff != null -> RegisterEntryType.CREDIT_SALE
        else -> null
    }
    val canSettle = current?.canBeSettledToday == true
    // An entry already settled keeps its mark here, whatever its kind; the Daily Panna takes it off.
    val keepsSettled = editing?.settledToday == true && current?.canSettle == true
    val settledNow = oneOff != null || keepsSettled || (settled && canSettle)
    val paise = parseRupeesToPaise(amount)?.takeIf { it > 0 }

    // The payment preview (scope 6.2, 7.3): which bills this payment clears, and a small remainder to let go.
    LaunchedEffect(party?.id, savedCount) { lines = party?.let { loadLines(it.id) } ?: emptyList() }
    val preview: PaymentPreview? =
        if (party != null && paise != null && current?.isMoney() == true && lines.isNotEmpty()) Clearing.preview(lines, paise, date, editing?.id) else null
    val discount = if (editing == null && letGo) preview?.discountOfferPaise ?: 0L else 0L

    LaunchedEffect(who) {
        // A short wait lets a closing "New party" dialog hand the window back before the keypad opens.
        delay(150)
        awaitDialogsOpen() // and lets the form finish growing open
        runCatching { if (who == null) searchFocus.requestFocus() else amountFocus.requestFocus() }
    }

    fun clearForNext() {
        who = if (fixedPartyId != null) EntryWho.Party(fixedPartyId) else null
        query = ""
        amount = ""
        note = ""
        settled = false
        letGo = false
        amountError = null
        formError = null
    }

    fun submit(addAnother: Boolean) {
        val t = current
        if (paise == null) {
            amountError = "Enter an amount above 0, e.g. 500"
            return
        }
        if (t == null) {
            formError = "Choose a party first"
            return
        }
        val error = RegisterRules.draftError(
            party?.type, oneOff?.name, t, paise, date, Dates.today(), settledNow, alreadySettled = keepsSettled
        )
        if (error != null) {
            formError = error
            return
        }
        if (t.isMoney() != rememberedMoney) onRememberChoice(t.isMoney())
        onSubmit(
            EntryDraft(party?.id, oneOff?.name, t, date, paise, settledNow, note.ifBlank { null }),
            addAnother,
            if (t.isMoney()) discount else 0L
        )
        if (addAnother) {
            savedCount++
            clearForNext()
        }
    }

    GrowInDialog(origin = origin, onDismiss = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth().widthIn(max = 560.dp)
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp)) {
                Text(title, style = MaterialTheme.typography.headlineSmall)
                if (savedCount > 0) {
                    Text(
                        if (savedCount == 1) "1 entry saved" else "$savedCount entries saved",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(Modifier.height(12.dp))

                // ----- who -----
                val chosen = who
                if (chosen == null) {
                    PartySearch(
                        query = query,
                        onQuery = { query = it; formError = null },
                        parties = parties,
                        recentIds = recentIds,
                        focus = searchFocus,
                        onPick = { who = EntryWho.Party(it.id); type = null },
                        onNewParty = { newPartyName = query.trim() },
                        onOneOff = { who = EntryWho.OneOff(query.trim().replace(Regex("\\s+"), " ")); type = null }
                    )
                } else {
                    ChosenWho(
                        name = party?.name ?: oneOff?.name ?: "…",
                        details = when {
                            party != null -> listOfNotNull(party.type.label(), party.book.label(), party.phone).joinToString(" · ")
                            else -> "Not saved as a party · settled today"
                        },
                        canChange = fixedPartyId == null,
                        onChange = { who = null; query = "" }
                    )
                }

                // ----- kind, amount, settled, date, note -----
                if (chosen != null && current != null) {
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        choices.forEach { t ->
                            val label = if (oneOff != null) t.oneOffLabel() else t.label()
                            if (t == current) {
                                Button(
                                    onClick = { type = t },
                                    shape = RoundedCornerShape(24.dp),
                                    contentPadding = KindPadding,
                                    modifier = Modifier.weight(1f).heightIn(min = 56.dp)
                                ) { Text(label, maxLines = 2, textAlign = TextAlign.Center) }
                            } else {
                                OutlinedButton(
                                    onClick = { type = t },
                                    shape = RoundedCornerShape(24.dp),
                                    contentPadding = KindPadding,
                                    modifier = Modifier.weight(1f).heightIn(min = 56.dp)
                                ) { Text(label, maxLines = 2, textAlign = TextAlign.Center) }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = amount,
                        onValueChange = { amount = it; amountError = null },
                        label = { Text("Amount (₹)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        isError = amountError != null,
                        supportingText = {
                            val err = amountError
                            when {
                                err != null -> Text(err)
                                paise != null && party != null -> Text(previewSentence(party, current, paise + discount, settledNow, editing))
                                paise != null && oneOff != null -> Text("Kept on the Daily Panna only.")
                            }
                        },
                        modifier = Modifier.fillMaxWidth().focusRequester(amountFocus)
                    )
                    preview?.let { pv ->
                        paymentPreviewText(pv)?.let {
                            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(bottom = 4.dp))
                        }
                        if (editing == null && pv.discountOfferPaise > 0) {
                            Row(
                                Modifier.fillMaxWidth().clickable { letGo = !letGo }.padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = letGo, onCheckedChange = { letGo = it })
                                Column(Modifier.weight(1f)) {
                                    Text("Let ${formatInr(pv.discountOfferPaise)} go as discount", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "Saved with the payment; the ${pv.partlyDate?.let { Dates.dayMonth(it) } ?: ""} bill then shows as cleared.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    if (editing != null && oneOff == null) {
                        // The menu on the Daily Panna settles an entry, so a payment for it is never left behind.
                        if (keepsSettled) {
                            Text(
                                "Settled: not in the register. To take the mark off, choose Not settled in its menu on the Daily Panna.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else if (canSettle) {
                        Row(
                            Modifier.fillMaxWidth().clickable(enabled = oneOff == null) { settled = !settled }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Settled today", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    if (oneOff != null) "A name that is not saved is always settled the same day."
                                    else "Paid at once: struck off on the Daily Panna, and never goes to the register.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Switch(checked = settledNow, onCheckedChange = { settled = it }, enabled = oneOff == null)
                        }
                    }
                    OutlinedButton(onClick = { showPicker = true }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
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
                }

                formError?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
                }

                // ----- buttons -----
                Spacer(Modifier.height(16.dp))
                if (chosen != null) {
                    Button(onClick = { submit(false) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(if (editing == null) "Save" else "Update")
                    }
                    if (allowAddAnother && editing == null) {
                        OutlinedButton(onClick = { submit(true) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                            Text("Save & add another")
                        }
                    }
                }
                DialogButtons(
                    Modifier.fillMaxWidth().padding(top = 4.dp),
                    leading = { if (onDelete != null) TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) } }
                ) {
                    TextButton(onClick = onDismiss) { Text(if (savedCount > 0) "Done" else "Cancel") }
                }
            }
        }
    }

    if (showPicker) {
        WorkDatePickerDialog(initial = date, onPick = { date = it }, onDismiss = { showPicker = false })
    }

    newPartyName?.let { name ->
        PartyFormDialog(
            title = "New party",
            confirmLabel = "Add",
            existing = parties,
            initial = PartyDraft(name, PartyType.CUSTOMER, RegisterBook.MAIN, null, null),
            onDismiss = { newPartyName = null },
            onConfirm = { draft, opening, linkTo ->
                newPartyName = null
                onCreateParty(draft, opening, linkTo) { id -> if (id != null) { who = EntryWho.Party(id); type = null } }
            }
        )
    }
}

/** "Sharma Stores will owe the shop ₹22,000"; a settled entry is not added, so the balance is shown without it. */
private fun previewSentence(
    party: PartySummary,
    type: RegisterEntryType,
    paise: Long,
    settled: Boolean,
    editing: RegisterEntryEntity?
): String {
    // Entries still waiting on the Daily Panna count too: this is what will be owed once all is carried over.
    // When editing, the entry's old effect is taken out first.
    val old = editing?.takeIf { it.partyId == party.id && !it.settledToday }?.signedAmountPaise ?: 0L
    val base = party.expectedPaise - old
    if (settled) return "Not added to the balance. " + balanceSentence(party.name, party.type, base, future = true)
    return balanceSentence(party.name, party.type, RegisterBalances.projected(base, type, paise), future = true)
}

@Composable
private fun PartySearch(
    query: String,
    onQuery: (String) -> Unit,
    parties: List<PartySummary>,
    recentIds: List<String>,
    focus: FocusRequester,
    onPick: (PartySummary) -> Unit,
    onNewParty: () -> Unit,
    onOneOff: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val suggestions = PartyPickerLogic.suggestions(parties, recentIds, query, limit = 6)
    OutlinedTextField(
        value = query,
        onValueChange = onQuery,
        label = { Text("Party") },
        placeholder = { Text("Search name or phone", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
        modifier = Modifier.fillMaxWidth().focusRequester(focus)
    )
    if (query.isBlank() && suggestions.isNotEmpty()) {
        Text("Recent", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
    }
    suggestions.forEach { p ->
        Row(
            Modifier.fillMaxWidth().clickable { onPick(p) }.padding(vertical = 10.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(p.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(p.type.label(), if (p.book == RegisterBook.LOCAL) "Local" else null, p.phone).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
            }
            if (p.expectedPaise != 0L) {
                Text(
                    "${formatInr(abs(p.expectedPaise))} ${RegisterBalances.meaning(p.type, p.expectedPaise).label().lowercase()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
            }
        }
    }
    val typed = query.trim()
    if (typed.isNotEmpty()) {
        if (suggestions.isEmpty()) {
            Text("No saved party matches.", color = cs.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
        }
        TextButton(onClick = onNewParty, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.PersonAdd, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("New party \"$typed\"", modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        TextButton(onClick = onOneOff, modifier = Modifier.fillMaxWidth()) {
            Text("Just for today: \"$typed\", settled at once", modifier = Modifier.fillMaxWidth(), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    } else if (suggestions.isEmpty()) {
        Text(
            "Type a name to find a party, add a new one, or write a deal settled at once.",
            style = MaterialTheme.typography.bodySmall,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp)
        )
    }
}

@Composable
private fun ChosenWho(name: String, details: String, canChange: Boolean, onChange: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.large,
        color = cs.surfaceContainer,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(details, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
            if (canChange) TextButton(onClick = onChange) { Text("Change") }
        }
    }
}
