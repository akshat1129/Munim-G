package com.akshat.staffregister.domain

import com.akshat.staffregister.domain.model.PartyType
import com.akshat.staffregister.domain.model.RegisterBook
import com.akshat.staffregister.domain.model.RegisterEntryType
import com.akshat.staffregister.domain.model.RegisterEntryType.CREDIT_SALE
import com.akshat.staffregister.domain.model.RegisterEntryType.OPENING_BALANCE
import com.akshat.staffregister.domain.model.RegisterEntryType.PAYMENT_MADE
import com.akshat.staffregister.domain.model.RegisterEntryType.PAYMENT_RECEIVED
import com.akshat.staffregister.domain.model.RegisterEntryType.PURCHASE_ON_CREDIT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The R1 hand-worked example (amounts in rupees):
 *
 *  Sharma Stores (customer, Main):  opening 10,000 owed; credit sale 27,000; payment 15,000;
 *                                    a 1,200 sale settled the same day (not in the balance).
 *                                    Balance 10,000 + 27,000 - 15,000 = 22,000 to receive.
 *  Gupta Oils (supplier, Main):     opening advance 500 (we had paid ahead); purchase 8,000;
 *                                    payment 3,000. Balance -500 + 8,000 - 3,000 = 4,500 to pay.
 *  Ravi (customer, Local):          paid 2,000 with no bill. Balance -2,000, an advance.
 *
 *  Totals: to receive 22,000 (Ravi's advance is not counted); to pay 4,500.
 */
class RegisterLogicTest {
    private fun r(rupees: Long) = rupees * 100

    private val sharma = listOf(
        RegisterLine("2026-11-01", OPENING_BALANCE, r(10_000)),
        RegisterLine("2026-11-03", CREDIT_SALE, r(27_000)),
        RegisterLine("2026-11-04", CREDIT_SALE, r(1_200), settledToday = true),
        RegisterLine("2026-11-05", PAYMENT_RECEIVED, -r(15_000))
    )
    private val gupta = listOf(
        RegisterLine("2026-11-01", OPENING_BALANCE, -r(500)),
        RegisterLine("2026-11-02", PURCHASE_ON_CREDIT, r(8_000)),
        RegisterLine("2026-11-06", PAYMENT_MADE, -r(3_000))
    )
    private val ravi = listOf(RegisterLine("2026-11-07", PAYMENT_RECEIVED, -r(2_000)))

    private fun summary(id: String, name: String, type: PartyType, book: RegisterBook, balance: Long, phone: String? = null, note: String? = null) =
        PartySummary(id, name, type, book, phone, note, isArchived = false, balancePaise = balance)

    private val rows = listOf(
        summary("p1", "Sharma Stores", PartyType.CUSTOMER, RegisterBook.MAIN, RegisterBalances.balance(sharma), "98450 12345", "near bus stand"),
        summary("p2", "Gupta Oils", PartyType.SUPPLIER, RegisterBook.MAIN, RegisterBalances.balance(gupta)),
        summary("p3", "ravi", PartyType.CUSTOMER, RegisterBook.LOCAL, RegisterBalances.balance(ravi))
    )

    // ----- balances -----

    @Test fun handWorkedBalances() {
        assertEquals(r(22_000), RegisterBalances.balance(sharma))
        assertEquals(r(4_500), RegisterBalances.balance(gupta))
        assertEquals(-r(2_000), RegisterBalances.balance(ravi))
    }

    @Test fun settledTodayEntriesNeverChangeTheBalance() {
        val onlySettled = listOf(RegisterLine("2026-11-04", CREDIT_SALE, r(20_000), settledToday = true))
        assertEquals(0L, RegisterBalances.balance(onlySettled))
    }

    @Test fun runningBalancesSkipSettledLines() {
        assertEquals(listOf(r(10_000), r(37_000), r(37_000), r(22_000)), RegisterBalances.runningBalances(sharma))
        assertEquals(listOf(-r(500), r(7_500), r(4_500)), RegisterBalances.runningBalances(gupta))
    }

    @Test fun meaningsFollowPartyTypeAndSign() {
        assertEquals(PartyBalanceMeaning.TO_RECEIVE, RegisterBalances.meaning(PartyType.CUSTOMER, 1))
        assertEquals(PartyBalanceMeaning.TO_PAY, RegisterBalances.meaning(PartyType.SUPPLIER, 1))
        assertEquals(PartyBalanceMeaning.ADVANCE, RegisterBalances.meaning(PartyType.CUSTOMER, -1))
        assertEquals(PartyBalanceMeaning.ADVANCE, RegisterBalances.meaning(PartyType.SUPPLIER, -1))
        assertEquals(PartyBalanceMeaning.SETTLED, RegisterBalances.meaning(PartyType.SUPPLIER, 0))
    }

    @Test fun totalsLeaveOutAdvances() {
        assertEquals(RegisterTotals(toReceivePaise = r(22_000), toPayPaise = r(4_500)), RegisterBalances.totals(rows))
        assertEquals(RegisterTotals(0, 0), RegisterBalances.totals(emptyList()))
    }

    @Test fun projectedBalanceShowsAnAdvanceWithoutBlocking() {
        // Sharma owes 22,000 and pays 25,000: advance of 3,000.
        assertEquals(-r(3_000), RegisterBalances.projected(r(22_000), PAYMENT_RECEIVED, r(25_000)))
        assertEquals(r(23_000), RegisterBalances.projected(r(22_000), CREDIT_SALE, r(1_000)))
    }

    // ----- list search / filter / sort -----

    @Test fun customersAndSuppliersScreenKeepsArchivedApart() {
        // Phase S3: both books together by name; the archived only under their own filter.
        val withArchived = rows + summary("p4", "Arora Traders", PartyType.SUPPLIER, RegisterBook.LOCAL, 0).copy(isArchived = true)
        assertEquals(listOf("p2", "p3", "p1"), PartyListLogic.manage(withArchived, "", PartyListLogic.Show.ALL).map { it.id })
        assertEquals(listOf("p2"), PartyListLogic.manage(withArchived, "", PartyListLogic.Show.SUPPLIERS).map { it.id })
        assertEquals(listOf("p3", "p1"), PartyListLogic.manage(withArchived, "", PartyListLogic.Show.CUSTOMERS).map { it.id })
        assertEquals(listOf("p4"), PartyListLogic.manage(withArchived, "", PartyListLogic.Show.ARCHIVED).map { it.id })
        assertTrue(PartyListLogic.manage(withArchived, "sharma", PartyListLogic.Show.ARCHIVED).isEmpty())
    }

    @Test fun sortsByNameIgnoringCase() {
        assertEquals(listOf("Gupta Oils", "ravi", "Sharma Stores"), PartyListLogic.apply(rows, "", PartyFilter.ALL, PartySort.NAME).map { it.name })
    }

    @Test fun sortsByLargestBalanceFirst() {
        assertEquals(listOf("p1", "p2", "p3"), PartyListLogic.apply(rows, "", PartyFilter.ALL, PartySort.BALANCE).map { it.id })
    }

    @Test fun filtersByType() {
        assertEquals(listOf("p2"), PartyListLogic.apply(rows, "", PartyFilter.SUPPLIERS, PartySort.NAME).map { it.id })
        assertEquals(setOf("p1", "p3"), PartyListLogic.apply(rows, "", PartyFilter.CUSTOMERS, PartySort.NAME).map { it.id }.toSet())
    }

    @Test fun searchesNameNoteAndPhone() {
        assertEquals(listOf("p1"), PartyListLogic.apply(rows, "sharma", PartyFilter.ALL, PartySort.NAME).map { it.id })
        assertEquals(listOf("p1"), PartyListLogic.apply(rows, "bus", PartyFilter.ALL, PartySort.NAME).map { it.id })
        assertEquals(listOf("p1"), PartyListLogic.apply(rows, "12345", PartyFilter.ALL, PartySort.NAME).map { it.id })
        assertTrue(PartyListLogic.apply(rows, "zzz", PartyFilter.ALL, PartySort.NAME).isEmpty())
        // Search and filter combine.
        assertTrue(PartyListLogic.apply(rows, "sharma", PartyFilter.SUPPLIERS, PartySort.NAME).isEmpty())
    }

    // ----- rules -----

    @Test fun entryTypesMatchThePartyType() {
        assertEquals(listOf(CREDIT_SALE, PAYMENT_RECEIVED), RegisterRules.entryTypesFor(PartyType.CUSTOMER))
        assertEquals(listOf(PURCHASE_ON_CREDIT, PAYMENT_MADE), RegisterRules.entryTypesFor(PartyType.SUPPLIER))
        assertFalse(RegisterRules.allowed(PartyType.CUSTOMER, PAYMENT_MADE))
        assertFalse(RegisterRules.allowed(PartyType.SUPPLIER, CREDIT_SALE))
        assertTrue(RegisterRules.allowed(PartyType.SUPPLIER, OPENING_BALANCE))
        assertTrue(RegisterRules.allowed(PartyType.CUSTOMER, RegisterEntryType.DISCOUNT))
    }

    @Test fun signedAmountsFollowTheType() {
        assertEquals(r(500), RegisterRules.signedAmount(CREDIT_SALE, r(500)))
        assertEquals(-r(500), RegisterRules.signedAmount(PAYMENT_RECEIVED, r(500)))
        assertEquals(-r(500), RegisterRules.signedAmount(PAYMENT_MADE, r(500), outstanding = true)) // direction ignored
        assertEquals(r(12_000), RegisterRules.signedAmount(OPENING_BALANCE, r(12_000)))
        assertEquals(-r(12_000), RegisterRules.signedAmount(OPENING_BALANCE, r(12_000), outstanding = false))
    }

    @Test fun entryValidation() {
        val today = "2026-12-05"
        assertNull(RegisterRules.entryError(PartyType.CUSTOMER, CREDIT_SALE, 100, "2026-12-05", today))
        assertNull(RegisterRules.entryError(PartyType.CUSTOMER, CREDIT_SALE, 100, "2025-01-31", today)) // back-dated is fine
        assertNotNull(RegisterRules.entryError(PartyType.CUSTOMER, CREDIT_SALE, 0, today, today))
        assertNotNull(RegisterRules.entryError(PartyType.CUSTOMER, CREDIT_SALE, -5, today, today))
        assertNotNull(RegisterRules.entryError(PartyType.CUSTOMER, CREDIT_SALE, 100, "2026-12-06", today))
        assertNotNull(RegisterRules.entryError(PartyType.CUSTOMER, CREDIT_SALE, 100, "5/12/2026", today))
        assertNotNull(RegisterRules.entryError(PartyType.CUSTOMER, PURCHASE_ON_CREDIT, 100, today, today))
    }

    @Test fun typeCanChangeOnlyWhileThereIsJustAnOpeningBalance() {
        assertTrue(RegisterRules.canChangeType(emptyList()))
        assertTrue(RegisterRules.canChangeType(listOf(OPENING_BALANCE)))
        assertFalse(RegisterRules.canChangeType(listOf(OPENING_BALANCE, CREDIT_SALE)))
    }

    @Test fun sameNameWarningIgnoresCaseSpacesAndPunctuation() {
        assertEquals(listOf("p1"), RegisterRules.sameName("  sharma   STORES. ", rows).map { it.id })
        assertTrue(RegisterRules.sameName("Sharma Stores", rows, excludeId = "p1").isEmpty())
        assertTrue(RegisterRules.sameName("Sharma", rows).isEmpty())
        assertTrue(RegisterRules.sameName("   ", rows).isEmpty())
    }

    @Test fun deleteNeedsTwoConfirmationsWhenMoneyIsOutstanding() {
        assertEquals(1, RegisterRules.deleteConfirmations(0))
        assertEquals(2, RegisterRules.deleteConfirmations(r(22_000)))
        assertEquals(2, RegisterRules.deleteConfirmations(-r(2_000)))
    }
}
