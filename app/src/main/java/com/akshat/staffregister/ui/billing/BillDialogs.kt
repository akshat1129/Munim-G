package com.akshat.staffregister.ui.billing

import com.akshat.staffregister.ui.common.DialogButtons
import com.akshat.staffregister.ui.common.MoneyText
import com.akshat.staffregister.ui.common.awaitDialogsOpen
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Search
import com.akshat.staffregister.ui.common.Button
import com.akshat.staffregister.ui.common.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.akshat.staffregister.ui.common.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.akshat.staffregister.core.formatInr
import com.akshat.staffregister.core.paiseToInput
import com.akshat.staffregister.core.parseRupeesToPaise
import com.akshat.staffregister.domain.BillCustomer
import com.akshat.staffregister.domain.BillLabels
import com.akshat.staffregister.domain.BillMath
import com.akshat.staffregister.domain.BillPayment
import com.akshat.staffregister.domain.PartyPickerLogic
import com.akshat.staffregister.domain.PaymentError
import com.akshat.staffregister.domain.PartySummary
import com.akshat.staffregister.domain.model.PaymentMode
import com.akshat.staffregister.domain.model.RegisterBook
import com.akshat.staffregister.ui.common.GrowInDialog
import com.akshat.staffregister.ui.register.label
import androidx.compose.runtime.saveable.rememberSaveable
import com.akshat.staffregister.ui.theme.LocalLedgerColors

/** The shared dialog card. */
@Composable
private fun DialogCard(origin: Offset?, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    GrowInDialog(origin = origin, onDismiss = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth().widthIn(max = 560.dp)
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp)) { content() }
        }
    }
}

/**
 * Who the bill is for (scope 9.1): Walk-in, a saved customer (search), a name typed for this bill
 * only, or a new saved customer (Main or Local register). [forCredit]: the bill is going on credit,
 * so only a saved customer will do.
 */
@Composable
fun CustomerDialog(
    current: BillCustomer,
    customers: List<PartySummary>,
    recentIds: List<String>,
    origin: Offset?,
    onDismiss: () -> Unit,
    onPick: (BillCustomer) -> Unit,
    onAdd: (String, RegisterBook) -> Unit,
    forCredit: Boolean = false
) {
    val cs = MaterialTheme.colorScheme
    var query by rememberSaveable { mutableStateOf((current as? BillCustomer.OneOff)?.name ?: "") }
    var adding by rememberSaveable { mutableStateOf(false) }
    var book by rememberSaveable { mutableStateOf(RegisterBook.MAIN) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { awaitDialogsOpen(); runCatching { focus.requestFocus() } }
    val suggestions = PartyPickerLogic.suggestions(customers, recentIds, query, limit = 6)
    val typed = query.trim().replace(Regex("""\s+"""), " ")
    val sameName = customers.firstOrNull { !it.isArchived && it.name.equals(typed, ignoreCase = true) }

    DialogCard(origin, onDismiss) {
        Text(if (forCredit) "Who is taking credit?" else "Customer", style = MaterialTheme.typography.headlineSmall)
        if (forCredit) {
            Text(
                "Credit goes in a saved customer's account. Choose one, or add a new one.",
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        Spacer(Modifier.height(12.dp))
        if (!forCredit) {
            OutlinedButton(onClick = { onPick(BillCustomer.WalkIn) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.AutoMirrored.Filled.DirectionsWalk, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Walk-in (no name)")
            }
            Spacer(Modifier.height(8.dp))
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it; adding = false },
            label = { Text("Name") },
            placeholder = { Text(if (forCredit) "Search customers or type a new name" else "Search customers or type a name", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                if (typed.isNotEmpty() && !forCredit) onPick(BillCustomer.OneOff(typed))
            }),
            modifier = Modifier.fillMaxWidth().focusRequester(focus)
        )
        if (query.isBlank() && suggestions.isNotEmpty()) {
            Text("Recent", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
        }
        suggestions.forEach { p ->
            Row(
                Modifier.fillMaxWidth().clickable { onPick(BillCustomer.Party(p.id, p.name)) }.padding(vertical = 10.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(p.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull("Customer", if (p.book == RegisterBook.LOCAL) "Local" else null, p.phone).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                }
            }
        }
        if (typed.isNotEmpty() && !forCredit) {
            TextButton(onClick = { onPick(BillCustomer.OneOff(typed)) }, modifier = Modifier.fillMaxWidth()) {
                Text("Just this bill: \"$typed\"", modifier = Modifier.fillMaxWidth(), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (typed.isNotEmpty() && !adding) {
            TextButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.PersonAdd, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Add \"$typed\" as a new customer", modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (typed.isNotEmpty() && adding) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = cs.surfaceContainer,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text("New customer: $typed", style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        "Main register or Local register?",
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
                    )
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        RegisterBook.entries.forEachIndexed { i, b ->
                            SegmentedButton(
                                selected = book == b,
                                onClick = { book = b },
                                shape = SegmentedButtonDefaults.itemShape(i, RegisterBook.entries.size)
                            ) { Text(if (b == RegisterBook.MAIN) "Main" else "Local") }
                        }
                    }
                    if (sameName != null) {
                        Text(
                            "A customer named ${sameName.name} is already saved (in the list above).",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.error,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                    DialogButtons(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        TextButton(onClick = { adding = false }) { Text("Back") }
                        Button(onClick = { onAdd(typed, book) }) { Text("Save customer") }
                    }
                }
            }
        }
        DialogButtons(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    }
}

/** The bill's discount in rupees; 0 or empty removes it. */
@Composable
fun DiscountDialog(currentPaise: Long, subtotalPaise: Long, origin: Offset?, onDismiss: () -> Unit, onSave: (Long) -> Unit) {
    val cs = MaterialTheme.colorScheme
    var text by rememberSaveable { mutableStateOf(if (currentPaise > 0) paiseToInput(currentPaise) else "") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { awaitDialogsOpen(); runCatching { focus.requestFocus() } }
    val paise = if (text.isBlank()) 0L else parseRupeesToPaise(text)
    val error = when {
        paise == null -> "Enter an amount, e.g. 10"
        paise >= subtotalPaise && paise > 0 -> "The discount must be less than ${formatInr(subtotalPaise)}"
        else -> null
    }
    fun save() { if (error == null) onSave(paise!!) }
    DialogCard(origin, onDismiss) {
        Text("Discount", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text("Discount (₹)") },
            singleLine = true,
            isError = error != null && text.isNotBlank(),
            supportingText = { Text(if (text.isNotBlank() && error != null) error else "Taken off the subtotal before rounding.") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
            modifier = Modifier.fillMaxWidth().focusRequester(focus)
        )
        DialogButtons(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            leading = { if (currentPaise > 0) TextButton(onClick = { onSave(0) }) { Text("Remove", color = cs.error) } }
        ) {
            TextButton(onClick = onDismiss) { Text("Cancel") }
            Button(onClick = { save() }, enabled = error == null) { Text("Save") }
        }
    }
}

/** The payment dialog's pages. */
enum class PaymentStep { CHOOSE, CREDIT, PART_PAID }

/**
 * How the bill is paid (scope 9.3). Cash and UPI save it at once, paid in full; for cash the owner may
 * first type the cash given to see the change to return (Phase S3, not saved). Credit and Part paid
 * need a saved customer ([creditParty]; null when the bill has none) and say which register the
 * unpaid part goes to before saving.
 */
@Composable
fun PaymentDialog(
    totalPaise: Long,
    customerLabel: String,
    creditParty: PartySummary?,
    startStep: PaymentStep,
    saving: Boolean,
    origin: Offset?,
    onDismiss: () -> Unit,
    onChooseCustomer: (PaymentStep) -> Unit,
    onPay: (BillPayment) -> Unit,
    /** Which daily page the credit goes on: "today's Daily Panna", or the bill's own day for an edit. */
    dayLabel: String = "today's Daily Panna",
    /** How the bill was paid before an edit, to fill in the part payment (scope 9.5). */
    initial: BillPayment? = null
) {
    val cs = MaterialTheme.colorScheme
    var step by rememberSaveable { mutableStateOf(startStep) }
    var cashGiven by rememberSaveable { mutableStateOf("") }
    DialogCard(origin, onDismiss) {
        when (step) {
            PaymentStep.CHOOSE -> {
                Text("Payment", style = MaterialTheme.typography.headlineSmall)
                Text(customerLabel, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                MoneyText(formatInr(totalPaise), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(12.dp))
                CashGivenField(totalPaise, cashGiven) { cashGiven = it }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { onPay(BillPayment.Full(PaymentMode.CASH)) }, enabled = !saving, modifier = Modifier.weight(1f).height(56.dp)) {
                        Icon(Icons.Default.Payments, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Cash")
                    }
                    FilledTonalButton(onClick = { onPay(BillPayment.Full(PaymentMode.UPI)) }, enabled = !saving, modifier = Modifier.weight(1f).height(56.dp)) {
                        Icon(Icons.Default.QrCode2, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("UPI")
                    }
                }
                Text(
                    "Cash and UPI save the bill as paid in full.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp, bottom = 12.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = { step = PaymentStep.CREDIT }, enabled = !saving, modifier = Modifier.weight(1f).height(52.dp)) {
                        Text("Credit")
                    }
                    OutlinedButton(onClick = { step = PaymentStep.PART_PAID }, enabled = !saving, modifier = Modifier.weight(1f).height(52.dp)) {
                        Text("Part paid")
                    }
                }
                DialogButtons(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    TextButton(onClick = onDismiss) { Text("Back") }
                }
            }
            PaymentStep.CREDIT, PaymentStep.PART_PAID -> {
                val partPaid = step == PaymentStep.PART_PAID
                Text(if (partPaid) "Part paid" else "Credit", style = MaterialTheme.typography.headlineSmall)
                Text("Total ${formatInr(totalPaise)}", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                if (creditParty == null) {
                    Text(BillLabels.paymentError(PaymentError.NEEDS_SAVED_CUSTOMER))
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { onChooseCustomer(step) }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.PersonAdd, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Choose customer")
                    }
                    DialogButtons(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        TextButton(onClick = { step = PaymentStep.CHOOSE }) { Text("Back") }
                    }
                } else if (!partPaid) {
                    CreditDestination(creditParty, totalPaise, dayLabel)
                    // Stacks the buttons, "Save on credit" on top, when they do not fit in one row.
                    DialogButtons(
                        Modifier.fillMaxWidth().padding(top = 16.dp),
                        leading = { TextButton(onClick = { onChooseCustomer(step) }) { Text("Change customer") } }
                    ) {
                        TextButton(onClick = { step = PaymentStep.CHOOSE }) { Text("Back") }
                        Button(onClick = { onPay(BillPayment.Credit) }, enabled = !saving) { Text("Save on credit") }
                    }
                } else {
                    PartPaidForm(
                        totalPaise, creditParty, saving, dayLabel, initial as? BillPayment.PartPaid,
                        onBack = { step = PaymentStep.CHOOSE }, onChangeCustomer = { onChooseCustomer(step) }, onPay = onPay
                    )
                }
            }
        }
    }
}

/**
 * "Cash given" with the change to return under it (Phase S3). Only a help for counting change: it is
 * not saved, and the bill is still saved as paid in full when Cash is pressed.
 */
@Composable
private fun CashGivenField(totalPaise: Long, text: String, onText: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val lc = LocalLedgerColors.current
    val change = BillMath.cashChange(totalPaise, parseRupeesToPaise(text))
    OutlinedTextField(
        value = text,
        onValueChange = { v -> onText(v.filter { it.isDigit() || it == '.' }.take(12)) },
        label = { Text("Cash given (₹)") },
        placeholder = { Text("Optional, to work out change") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        supportingText = {
            when {
                change == null -> Unit
                change >= 0 -> Text(
                    if (change == 0L) "Exact amount, no change" else "Change to return: ${formatInr(change)}",
                    color = lc.moneyIn, fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.bodyLarge
                )
                else -> Text(
                    "${formatInr(-change)} short",
                    color = cs.error, fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.bodyLarge
                )
            }
        },
        modifier = Modifier.fillMaxWidth()
    )
}

/** "On credit: ₹250. Goes on today's Daily Panna, in Ramesh Kumar's account in the Main register." */
@Composable
private fun CreditDestination(party: PartySummary, creditPaise: Long, dayLabel: String) {
    val cs = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.large, color = cs.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, tint = cs.onSecondaryContainer)
            Spacer(Modifier.width(12.dp))
            Column {
                Text("On credit: ${formatInr(creditPaise)}", fontWeight = FontWeight.SemiBold, color = cs.onSecondaryContainer)
                Text(
                    "Goes on $dayLabel, in ${party.name}'s account in the ${party.book.label()}.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSecondaryContainer
                )
            }
        }
    }
}

@Composable
private fun PartPaidForm(
    totalPaise: Long,
    party: PartySummary,
    saving: Boolean,
    dayLabel: String,
    initial: BillPayment.PartPaid?,
    onBack: () -> Unit,
    onChangeCustomer: () -> Unit,
    onPay: (BillPayment) -> Unit
) {
    // Saveable, so typed text survives the screen being rebuilt (Phase S2).
    var text by rememberSaveable { mutableStateOf(initial?.let { paiseToInput(it.paidPaise) } ?: "") }
    var mode by rememberSaveable { mutableStateOf(initial?.mode ?: PaymentMode.CASH) }
    var showError by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { awaitDialogsOpen(); runCatching { focus.requestFocus() } }
    val paid = parseRupeesToPaise(text)
    val payment = BillPayment.PartPaid(paid ?: 0L, mode)
    val error = if (paid == null) PaymentError.PAID_MISSING
    else BillMath.paymentError(BillCustomer.Party(party.id, party.name), payment, totalPaise)
    fun save() { if (error == null) onPay(payment) else showError = true }

    OutlinedTextField(
        value = text,
        onValueChange = { text = it; showError = false },
        label = { Text("Paid now (₹)") },
        singleLine = true,
        isError = showError && error != null,
        supportingText = { if (showError && error != null) Text(BillLabels.paymentError(error)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { save() }),
        modifier = Modifier.fillMaxWidth().focusRequester(focus)
    )
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        PaymentMode.entries.forEachIndexed { i, m ->
            SegmentedButton(
                selected = mode == m,
                onClick = { mode = m },
                shape = SegmentedButtonDefaults.itemShape(i, PaymentMode.entries.size)
            ) { Text(BillLabels.paymentLabel(m)) }
        }
    }
    Spacer(Modifier.height(12.dp))
    val rest = if (paid != null && paid in 1 until totalPaise) totalPaise - paid else totalPaise
    CreditDestination(party, rest, dayLabel)
    Text(
        "The register gets the Credit sale for the full ${formatInr(totalPaise)} and a Payment received for the part paid.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 8.dp)
    )
    DialogButtons(
        Modifier.fillMaxWidth().padding(top = 12.dp),
        leading = { TextButton(onClick = onChangeCustomer) { Text("Change customer") } }
    ) {
        TextButton(onClick = onBack) { Text("Back") }
        Button(onClick = { save() }, enabled = !saving) { Text("Save") }
    }
}
