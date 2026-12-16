package com.akshat.staffregister.ui.register

import com.akshat.staffregister.domain.BillState
import com.akshat.staffregister.domain.BillStatus
import com.akshat.staffregister.domain.CreditStatus
import com.akshat.staffregister.domain.PaymentPreview
import com.akshat.staffregister.domain.model.PartyType
import com.akshat.staffregister.domain.model.RegisterEntryType
import com.akshat.staffregister.domain.model.RegisterBook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The plain sentences the owner reads about a balance. */
class RegisterLabelsTest {
    @Test fun customerSentences() {
        assertEquals("Sharma owes the shop ₹22,000", balanceSentence("Sharma", PartyType.CUSTOMER, 2_200_000))
        assertEquals("Sharma will owe the shop ₹22,000", balanceSentence("Sharma", PartyType.CUSTOMER, 2_200_000, future = true))
        assertEquals("Sharma has an advance of ₹3,000", balanceSentence("Sharma", PartyType.CUSTOMER, -300_000))
    }

    @Test fun aRefusedLinkSaysThePartyWasStillAdded() {
        assertEquals(
            "Gupta was added, but the link was not made. Gupta Wholesale is already linked to someone else.",
            linkRefusedText(" Gupta ", "Gupta Wholesale is already linked to someone else")
        )
    }

    @Test fun supplierSentences() {
        assertEquals("The shop owes Gupta ₹4,500", balanceSentence("Gupta", PartyType.SUPPLIER, 450_000))
        assertEquals("Gupta will have an advance of ₹500", balanceSentence("Gupta", PartyType.SUPPLIER, -50_000, future = true))
    }

    @Test fun settledSentences() {
        assertEquals("Ravi is fully settled", balanceSentence("Ravi", PartyType.CUSTOMER, 0))
        assertEquals("Ravi will be fully settled", balanceSentence("Ravi", PartyType.SUPPLIER, 0, future = true))
    }

    @Test fun openingDirectionWordsFitTheType() {
        assertEquals("They owe the shop" to "Paid in advance", openingDirectionLabels(PartyType.CUSTOMER))
        assertEquals("Shop owes them" to "Paid in advance", openingDirectionLabels(PartyType.SUPPLIER))
    }

    @Test fun entryCountsReadNaturally() {
        assertEquals("no entries", entriesPhrase(0))
        assertEquals("their 1 entry", entriesPhrase(1))
        assertEquals("all 3 of their entries", entriesPhrase(3))
    }

    @Test fun linkedCardWords() {
        assertEquals("Ramesh owes the shop ₹5,000", customerSideSentence("Ramesh", 500_000))
        assertEquals("Ramesh has paid ₹200 in advance", customerSideSentence("Ramesh", -20_000))
        assertEquals("Nothing due on the customer side", customerSideSentence("Ramesh", 0))
        assertEquals("The shop owes Ramesh ₹3,000", supplierSideSentence("Ramesh", 300_000))
        assertEquals("The shop has paid Ramesh ₹100 in advance", supplierSideSentence("Ramesh", -10_000))
        assertEquals("Overall ₹2,000 to receive", overallSentence(200_000))
        assertEquals("Overall ₹2,000 to pay", overallSentence(-200_000))
        assertEquals("Overall settled", overallSentence(0))
    }

    @Test fun dailyPageTags() {
        assertEquals("Settled", dailyTag(true, RegisterBook.LOCAL))
        assertEquals("Settled", dailyTag(true, null))
        assertEquals("Register", dailyTag(false, RegisterBook.MAIN))
        assertEquals("Local", dailyTag(false, RegisterBook.LOCAL))
    }

    @Test fun clearingMarksReadLikeThePaper() {
        assertEquals("Open", billClearingText(BillStatus(BillState.OPEN, 100)))
        assertEquals("Partly paid · ₹25,500 still due", billClearingText(BillStatus(BillState.PARTLY_PAID, 2_550_000)))
        assertEquals("Cleared", billClearingText(BillStatus(BillState.CLEARED, 0, "p", "2026-12-10")))
        assertEquals(
            "✓ Cleared by payment of 10 Dec",
            billClearingText(BillStatus(BillState.CLEARED, 0, "p", "2026-12-10", marked = true), RegisterEntryType.PAYMENT_RECEIVED)
        )
        assertEquals(
            "✓ Cleared by set-off of 6 Dec",
            billClearingText(BillStatus(BillState.CLEARED, 0, "s", "2026-12-06", marked = true), RegisterEntryType.SET_OFF)
        )
        assertEquals("Open · overdue, 5 days", billClearingText(BillStatus(BillState.OPEN, 100), overdueDays = 5))
        assertEquals("✓ Cleared up to 3 Dec", creditClearingText(CreditStatus(clearedUpTo = "2026-12-03")))
        assertEquals("✓ Cleared up to 3 Dec · ₹4,500 left as advance", creditClearingText(CreditStatus(clearedUpTo = "2026-12-03", unusedPaise = 450_000)))
        assertEquals("Towards the 1 Dec bill", creditClearingText(CreditStatus(partlyTowards = "2026-12-01")))
        assertNull(creditClearingText(CreditStatus()))
    }

    @Test fun paymentPreviewWords() {
        assertEquals(
            "Clears the 1 Dec and 2 Dec bills. ₹500 still due on the 3 Dec bill.",
            paymentPreviewText(PaymentPreview(listOf("2026-12-01", "2026-12-02"), "2026-12-03", 50_000, 0, 50_000))
        )
        assertEquals(
            "Clears the 1 Dec, 2 Dec and 3 Dec bills. ₹4,500 left as advance.",
            paymentPreviewText(PaymentPreview(listOf("2026-12-01", "2026-12-02", "2026-12-03"), null, 0, 450_000, 0))
        )
        assertEquals(
            "Clears 4 bills, 1 Dec to 4 Dec.",
            paymentPreviewText(PaymentPreview(listOf("2026-12-01", "2026-12-02", "2026-12-03", "2026-12-04"), null, 0, 0, 0))
        )
        assertEquals("Clears the 1 Dec bill.", paymentPreviewText(PaymentPreview(listOf("2026-12-01"), null, 0, 0, 0)))
        assertNull(paymentPreviewText(PaymentPreview(emptyList(), null, 0, 0, 0)))
    }
}
