package com.akshat.staffregister.domain

import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.core.formatInr
import com.akshat.staffregister.domain.model.BillStatus as SavedBillStatus

/** Why an edit to a credit bill is refused (scope 9.5). */
sealed interface EditBlock {
    /** The customer has paid [paidPaise] towards the bill; the new amount on credit would be less. */
    data class PaidMoreThanCredit(val paidPaise: Long) : EditBlock

    /** The customer has paid [paidPaise] towards the bill, so it cannot move to another customer. */
    data class CustomerLocked(val paidPaise: Long) : EditBlock

    /**
     * The customer has paid [paidPaise] towards the bill, so it cannot change to Cash or UPI paid in
     * full: at least that much must stay on credit (Phase S2; it used to say "another customer").
     */
    data class MustStayOnCredit(val paidPaise: Long) : EditBlock

    /** Its entries are struck off as settled on the Daily Panna, for the amounts the bill had then. */
    data object Settled : EditBlock
}

/**
 * The rules for editing a bill (decision 21, scope 9.5). Plain Kotlin, so they are unit tested.
 */
object BillEditRules {
    /** A bill can be edited while it is dated today or in the six days before: 7 days, counting today. */
    const val EDIT_DAYS = 7L

    /** Active bills within [EDIT_DAYS] of [today], going by the bill date. */
    fun canEdit(status: SavedBillStatus, billDate: String, today: String): Boolean =
        status == SavedBillStatus.ACTIVE && Dates.daysBetween(billDate, today) in 0 until EDIT_DAYS

    /**
     * How much the customer has paid towards a credit bill since it was made: the part of its Credit
     * sale ([saleId]) that the customer's other credits clear, oldest first (scope 7.1). The bill's
     * own part-paid payment ([ownPaymentId]) is left out, because the edit sets it afresh.
     * [lines] are the customer's entries in register order.
     */
    fun paidTowards(lines: List<ClearingLine>, saleId: String, ownPaymentId: String?): Long {
        val others = lines.filter { it.id != ownPaymentId }
        val sale = others.firstOrNull { it.id == saleId } ?: return 0L
        val status = Clearing.clear(others).bills[saleId] ?: return 0L
        return (sale.signedAmountPaise - status.duePaise).coerceAtLeast(0L)
    }

    /**
     * Whether the edit may go ahead. Once something has been paid towards the bill, the amount left
     * on credit ([newCreditPaise]) may not fall below it (so a change to Cash or UPI is refused too),
     * and the bill must stay with the same customer. Null when the edit is allowed.
     */
    fun check(paidTowardsPaise: Long, oldPartyId: String?, newPartyId: String?, newCreditPaise: Long): EditBlock? = when {
        paidTowardsPaise <= 0 -> null
        newPartyId == null -> EditBlock.MustStayOnCredit(paidTowardsPaise)
        newPartyId != oldPartyId -> EditBlock.CustomerLocked(paidTowardsPaise)
        newCreditPaise < paidTowardsPaise -> EditBlock.PaidMoreThanCredit(paidTowardsPaise)
        else -> null
    }

    /**
     * A bill settled on the Daily Panna may change its items, or become paid in full, but not the
     * amounts or customer it was settled for: the difference would be in neither place.
     */
    fun settledBlock(sameCustomer: Boolean, sameAmounts: Boolean, onCredit: Boolean): EditBlock? =
        if (onCredit && !(sameCustomer && sameAmounts)) EditBlock.Settled else null

    /** The message for a refused edit, naming the customer. */
    fun message(block: EditBlock, customerName: String): String = when (block) {
        is EditBlock.PaidMoreThanCredit ->
            "$customerName has already paid ${formatInr(block.paidPaise)} towards this bill. " +
                "The amount on credit can't be less than that. Record a payment or discount instead, or cancel the bill."
        is EditBlock.CustomerLocked ->
            "$customerName has already paid ${formatInr(block.paidPaise)} towards this bill, " +
                "so it can't move to another customer. Cancel it and make a new bill instead."
        is EditBlock.MustStayOnCredit ->
            "$customerName has already paid ${formatInr(block.paidPaise)} towards this bill, " +
                "so at least ${formatInr(block.paidPaise)} must stay on credit. Choose Credit or Part paid, or cancel the bill."
        EditBlock.Settled ->
            "This bill is settled on the Daily Panna. To change its amounts or customer, first tap Settled there " +
                "to take the mark off. If it was paid in full, you can change it to Cash or UPI here."
    }

    /** "6 Dec, 4:40 PM": when the bill was last edited, as shown on the bill. */
    fun editedLabel(editedAt: Long): String = Dates.dayMonth(Dates.dateOf(editedAt)) + ", " + Dates.timeOfDay(editedAt)
}
