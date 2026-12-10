package com.akshat.staffregister.domain

import com.akshat.staffregister.domain.model.BillStatus
import com.akshat.staffregister.domain.model.PaymentMode
import com.akshat.staffregister.domain.model.PricingUnit
import com.akshat.staffregister.domain.model.RegisterEntryType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules for editing a bill (Phase B5, decision 21, scope 9.5 and 14.2). */
class BillEditTest {
    private val today = "2026-12-06"

    private fun sale(id: String, date: String, paise: Long) = ClearingLine(id, date, RegisterEntryType.CREDIT_SALE, paise)
    private fun paid(id: String, date: String, paise: Long) = ClearingLine(id, date, RegisterEntryType.PAYMENT_RECEIVED, -paise)

    // ----- The 7-day window -----

    @Test fun billsFromTodayAndTheSixDaysBeforeCanBeEdited() {
        // Scope 14.2 "Edit window": 6 days ago yes, 7 days ago no.
        assertTrue(BillEditRules.canEdit(BillStatus.ACTIVE, today, today))
        assertTrue(BillEditRules.canEdit(BillStatus.ACTIVE, "2026-11-30", today))
        assertFalse(BillEditRules.canEdit(BillStatus.ACTIVE, "2026-11-29", today))
    }

    @Test fun cancelledBillsAndFutureDatesCannotBeEdited() {
        assertFalse(BillEditRules.canEdit(BillStatus.CANCELLED, today, today))
        assertFalse(BillEditRules.canEdit(BillStatus.ACTIVE, "2026-12-07", today))
    }

    @Test fun theWindowCrossesMonthsAndYears() {
        assertTrue(BillEditRules.canEdit(BillStatus.ACTIVE, "2026-12-31", "2027-01-06"))
        assertFalse(BillEditRules.canEdit(BillStatus.ACTIVE, "2026-12-30", "2027-01-06"))
    }

    // ----- What has been paid towards a bill -----

    @Test fun nothingPaidOnAFreshCreditBill() {
        val lines = listOf(sale("s", today, 125_000))
        assertEquals(0L, BillEditRules.paidTowards(lines, "s", null))
    }

    @Test fun aLaterPaymentCountsTowardsTheBill() {
        // Scope 14.2 "Edit blocked": credit bill ₹1,250, the customer later pays ₹800.
        val lines = listOf(sale("s", "2026-12-04", 125_000), paid("p", today, 80_000))
        assertEquals(80_000L, BillEditRules.paidTowards(lines, "s", null))
    }

    @Test fun theBillsOwnCounterPaymentIsNotCounted() {
        // Part paid ₹1,000 at the counter on a ₹1,250 bill, then ₹100 later: only the ₹100 counts.
        val lines = listOf(sale("s", "2026-12-04", 125_000), paid("own", "2026-12-04", 100_000), paid("p", today, 10_000))
        assertEquals(10_000L, BillEditRules.paidTowards(lines, "s", "own"))
        assertEquals(0L, BillEditRules.paidTowards(lines.dropLast(1), "s", "own"))
    }

    @Test fun anOlderOpenBillIsPaidFirst() {
        // Oldest first (scope 7.1): a ₹500 payment goes to the older ₹500 sale, not to this bill.
        val lines = listOf(sale("old", "2026-12-01", 50_000), sale("s", "2026-12-04", 125_000), paid("p", today, 50_000))
        assertEquals(0L, BillEditRules.paidTowards(lines, "s", null))
        val more = lines + paid("p2", today, 30_000)
        assertEquals(30_000L, BillEditRules.paidTowards(more, "s", null))
    }

    @Test fun anAdvanceCountsAsPaidTowardsTheBill() {
        val lines = listOf(paid("adv", "2026-12-01", 30_000), sale("s", "2026-12-04", 125_000))
        assertEquals(30_000L, BillEditRules.paidTowards(lines, "s", null))
    }

    @Test fun aFullyPaidBillCountsItsWholeAmount() {
        val lines = listOf(sale("s", "2026-12-04", 125_000), paid("p", today, 200_000))
        assertEquals(125_000L, BillEditRules.paidTowards(lines, "s", null))
    }

    // ----- When an edit is refused -----

    @Test fun nothingPaidMeansAnythingGoes() {
        assertNull(BillEditRules.check(0, "a", "b", 0))
        assertNull(BillEditRules.check(0, "a", null, 0))
    }

    @Test fun theCreditMayNotFallBelowWhatWasPaid() {
        // Scope 14.2: ₹800 paid; ₹700 is refused, ₹800 or more is allowed.
        assertEquals(EditBlock.PaidMoreThanCredit(80_000), BillEditRules.check(80_000, "a", "a", 70_000))
        assertNull(BillEditRules.check(80_000, "a", "a", 80_000))
        assertNull(BillEditRules.check(80_000, "a", "a", 110_000))
    }

    @Test fun cashOrUpiIsRefusedOnceSomethingWasPaid() {
        // A change to Cash or UPI leaves nothing on credit and no customer on the register side.
        // Phase S2: it gets its own message, not "can't move to another customer".
        assertEquals(EditBlock.MustStayOnCredit(80_000), BillEditRules.check(80_000, "a", null, 0))
    }

    @Test fun theCashOrUpiMessageSaysHowMuchMustStayOnCredit() {
        val m = BillEditRules.message(EditBlock.MustStayOnCredit(80_000), "Ramesh Kumar")
        assertEquals(
            "Ramesh Kumar has already paid ₹800 towards this bill, so at least ₹800 must stay on credit. " +
                "Choose Credit or Part paid, or cancel the bill.",
            m
        )
    }

    @Test fun theBillStaysWithItsCustomerOnceSomethingWasPaid() {
        assertEquals(EditBlock.CustomerLocked(80_000), BillEditRules.check(80_000, "a", "b", 125_000))
    }

    @Test fun messagesNameTheCustomerAndTheAmount() {
        val m = BillEditRules.message(EditBlock.PaidMoreThanCredit(80_000), "Ramesh Kumar")
        assertTrue(m, m.startsWith("Ramesh Kumar has already paid ₹800 towards this bill."))
        assertTrue(BillEditRules.message(EditBlock.CustomerLocked(80_000), "Ramesh Kumar").contains("can't move to another customer"))
    }

    // ----- The Edited mark on the bill -----

    @Test fun anEditedBillSaysSoUnderItsNumber() {
        val line = CartLine(null, "Rice 25 kg bag", PricingUnit.PACK, "bag", 110_000, 1_000, 110_000)
        val doc = BillDoc(
            number = 6, date = "2026-12-05", time = "4:32 PM", customerName = "Ramesh Kumar",
            lines = listOf(line), totals = BillMath.totals(listOf(line), 0),
            paidMode = PaymentMode.CASH, paidPaise = 110_000, cancelled = false, edited = "6 Dec, 4:40 PM"
        )
        val text = BillLayout.render(doc) { "Sat, 5 Dec 2026" }
        assertEquals(BillLayout.spread("Bill #6", "Sat, 5 Dec 2026", BillLayout.WIDTH_58MM).single(), text[0])
        assertEquals("Edited 6 Dec, 4:40 PM", text[1])
        assertTrue(text[2].startsWith("Customer: Ramesh Kumar"))
        val plain = BillLayout.render(doc.copy(edited = null)) { "Sat, 5 Dec 2026" }
        assertTrue(plain.none { it.startsWith("Edited") })
        assertEquals(text.size - 1, plain.size)
    }

    @Test fun theEditedLabelReadsDayMonthAndTime() {
        val millis = java.time.LocalDateTime.of(2026, 12, 6, 16, 40)
            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals("6 Dec, 4:40 PM", BillEditRules.editedLabel(millis))
    }
}
