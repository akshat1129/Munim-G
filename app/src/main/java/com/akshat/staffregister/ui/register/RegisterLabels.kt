package com.akshat.staffregister.ui.register

import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.core.formatInr
import com.akshat.staffregister.domain.BillState
import com.akshat.staffregister.domain.BillStatus
import com.akshat.staffregister.domain.CreditStatus
import com.akshat.staffregister.domain.PaymentPreview
import com.akshat.staffregister.domain.PartyBalanceMeaning
import com.akshat.staffregister.domain.model.PartyType
import com.akshat.staffregister.domain.model.RegisterBook
import com.akshat.staffregister.domain.model.RegisterEntryType
import com.akshat.staffregister.ui.theme.LocalStatusColors
import kotlin.math.abs

// Owner-facing words for the register. Pure functions, so the wording is unit tested.

fun RegisterEntryType.label(): String = when (this) {
    RegisterEntryType.CREDIT_SALE -> "Credit sale"
    RegisterEntryType.PAYMENT_RECEIVED -> "Payment received"
    RegisterEntryType.PURCHASE_ON_CREDIT -> "Purchase on credit"
    RegisterEntryType.PAYMENT_MADE -> "Payment made"
    RegisterEntryType.DISCOUNT -> "Discount"
    RegisterEntryType.OPENING_BALANCE -> "Opening balance"
    RegisterEntryType.SET_OFF -> "Set-off"
}

fun PartyType.label(): String = when (this) {
    PartyType.CUSTOMER -> "Customer"
    PartyType.SUPPLIER -> "Supplier"
}

fun RegisterBook.label(): String = when (this) {
    RegisterBook.MAIN -> "Main register"
    RegisterBook.LOCAL -> "Local register"
}

fun PartyBalanceMeaning.label(): String = when (this) {
    PartyBalanceMeaning.TO_RECEIVE -> "To receive"
    PartyBalanceMeaning.TO_PAY -> "To pay"
    PartyBalanceMeaning.ADVANCE -> "Advance"
    PartyBalanceMeaning.SETTLED -> "Settled"
}

/** The two ways an opening balance can go, worded for the party's type. */
fun openingDirectionLabels(type: PartyType): Pair<String, String> = when (type) {
    PartyType.CUSTOMER -> "They owe the shop" to "Paid in advance"
    PartyType.SUPPLIER -> "Shop owes them" to "Paid in advance"
}

/** A plain sentence for a balance, e.g. "Sharma Stores will owe ₹22,000". [future] = "will" vs present tense. */
fun balanceSentence(name: String, type: PartyType, balancePaise: Long, future: Boolean = false): String {
    val amount = formatInr(abs(balancePaise))
    return when {
        balancePaise == 0L -> if (future) "$name will be fully settled" else "$name is fully settled"
        balancePaise < 0L -> if (future) "$name will have an advance of $amount" else "$name has an advance of $amount"
        type == PartyType.CUSTOMER -> if (future) "$name will owe the shop $amount" else "$name owes the shop $amount"
        else -> if (future) "The shop will owe $name $amount" else "The shop owes $name $amount"
    }
}

/** The customer side of a linked person, e.g. "Ramesh owes the shop ₹5,000". */
fun customerSideSentence(name: String, balancePaise: Long): String = when {
    balancePaise > 0 -> "$name owes the shop ${formatInr(balancePaise)}"
    balancePaise < 0 -> "$name has paid ${formatInr(-balancePaise)} in advance"
    else -> "Nothing due on the customer side"
}

/** The supplier side of a linked person, e.g. "The shop owes Ramesh ₹3,000". */
fun supplierSideSentence(name: String, balancePaise: Long): String = when {
    balancePaise > 0 -> "The shop owes $name ${formatInr(balancePaise)}"
    balancePaise < 0 -> "The shop has paid $name ${formatInr(-balancePaise)} in advance"
    else -> "Nothing due on the supplier side"
}

/** After adding a party whose link to the same person on the other side was refused ([reason]). */
fun linkRefusedText(name: String, reason: String): String =
    "${name.trim()} was added, but the link was not made. $reason."

/** The person's overall figure across both sides: customer balance less supplier balance. */
fun overallSentence(netPaise: Long): String = when {
    netPaise > 0 -> "Overall ${formatInr(netPaise)} to receive"
    netPaise < 0 -> "Overall ${formatInr(-netPaise)} to pay"
    else -> "Overall settled"
}

/** The small tag on a daily page row that is settled or already carried over: where it went. */
fun dailyTag(settledToday: Boolean, book: RegisterBook?): String = when {
    settledToday -> "Settled"
    book == RegisterBook.LOCAL -> "Local"
    else -> "Register"
}

/**
 * The clearing line under a bill in the account (scope 7.2): "Open", "Partly paid · ₹25,500 still
 * due", "Cleared", or on the last bill a payment cleared, "✓ Cleared by payment of 10 Dec".
 * [clearedByType] is the kind of entry that cleared it; [overdueDays] is set for an overdue Local bill.
 */
fun billClearingText(s: BillStatus, clearedByType: RegisterEntryType? = null, overdueDays: Long? = null): String {
    val overdue = overdueDays?.let { " · overdue, $it days" } ?: ""
    return when (s.state) {
        BillState.OPEN -> "Open$overdue"
        BillState.PARTLY_PAID -> "Partly paid · ${formatInr(s.duePaise)} still due$overdue"
        BillState.CLEARED -> if (s.marked && s.clearedByDate != null) {
            val by = when (clearedByType) {
                RegisterEntryType.SET_OFF -> "set-off"
                RegisterEntryType.OPENING_BALANCE -> "the opening advance"
                RegisterEntryType.DISCOUNT -> "discount"
                else -> "payment"
            }
            if (clearedByType == RegisterEntryType.OPENING_BALANCE) "✓ Cleared by $by" else "✓ Cleared by $by of ${Dates.dayMonth(s.clearedByDate)}"
        } else {
            "Cleared"
        }
    }
}

/** The clearing line under a payment (or set-off): "✓ Cleared up to 3 Dec", "Towards the 1 Dec bill", or an advance. */
fun creditClearingText(c: CreditStatus): String? {
    val advance = if (c.unusedPaise > 0) "${formatInr(c.unusedPaise)} left as advance" else null
    val main = when {
        c.clearedUpTo != null -> "✓ Cleared up to ${Dates.dayMonth(c.clearedUpTo)}"
        c.partlyTowards != null -> "Towards the ${Dates.dayMonth(c.partlyTowards)} bill"
        else -> null
    }
    return listOfNotNull(main, advance).joinToString(" · ").ifEmpty { null }
}

/**
 * What a payment being typed will do, before it is saved: "Clears the 1 Dec and 2 Dec bills.
 * ₹500 still due on the 3 Dec bill." Null when there are no bills to clear and nothing left over.
 */
fun paymentPreviewText(p: PaymentPreview): String? {
    val parts = mutableListOf<String>()
    val dates = p.clearsDates.map { Dates.dayMonth(it) }
    when {
        dates.size == 1 -> parts += "Clears the ${dates[0]} bill."
        dates.size in 2..3 -> parts += "Clears the ${dates.dropLast(1).joinToString(", ")} and ${dates.last()} bills."
        dates.size > 3 -> parts += "Clears ${dates.size} bills, ${dates.first()} to ${dates.last()}."
    }
    if (p.partlyDate != null) parts += "${formatInr(p.partlyLeftPaise)} still due on the ${Dates.dayMonth(p.partlyDate)} bill."
    if (p.advancePaise > 0) parts += "${formatInr(p.advancePaise)} left as advance."
    return parts.joinToString(" ").ifEmpty { null }
}

/** "no entries", "their 1 entry", "all 3 of their entries" */
fun entriesPhrase(count: Int): String = when (count) {
    0 -> "no entries"
    1 -> "their 1 entry"
    else -> "all $count of their entries"
}

/** "To receive" (green), "To pay" (amber), "Advance" (blue) or "Settled" (neutral). Text, never colour alone. */
@Composable
fun MeaningChip(meaning: PartyBalanceMeaning, modifier: Modifier = Modifier) {
    val sc = LocalStatusColors.current
    val cs = MaterialTheme.colorScheme
    val (bg, fg) = when (meaning) {
        PartyBalanceMeaning.TO_RECEIVE -> sc.presentBg to sc.presentFg
        PartyBalanceMeaning.TO_PAY -> sc.halfBg to sc.halfFg
        PartyBalanceMeaning.ADVANCE -> cs.secondaryContainer to cs.onSecondaryContainer
        PartyBalanceMeaning.SETTLED -> cs.surfaceContainerHighest to cs.onSurfaceVariant
    }
    Surface(shape = RoundedCornerShape(12.dp), color = bg, modifier = modifier) {
        Text(
            meaning.label(),
            color = fg,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
        )
    }
}

/** The small bill icon on register entries made by a credit bill (scope 11); tapping the entry opens the bill. */
@androidx.compose.runtime.Composable
fun BillMark() {
    androidx.compose.material3.Icon(
        androidx.compose.material.icons.Icons.AutoMirrored.Filled.ReceiptLong,
        contentDescription = "From a bill",
        tint = androidx.compose.material3.MaterialTheme.colorScheme.primary,
        modifier = androidx.compose.ui.Modifier.padding(end = 4.dp).size(16.dp)
    )
}
