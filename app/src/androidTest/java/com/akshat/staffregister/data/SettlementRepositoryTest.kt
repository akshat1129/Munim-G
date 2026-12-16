package com.akshat.staffregister.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.akshat.staffregister.data.backup.BackupSnapshot
import com.akshat.staffregister.data.backup.BackupValidator
import com.akshat.staffregister.data.local.StaffDatabase
import com.akshat.staffregister.data.repository.EntryDraft
import com.akshat.staffregister.data.repository.PartyDraft
import com.akshat.staffregister.data.repository.RegisterRepository
import com.akshat.staffregister.data.repository.toClearingLine
import com.akshat.staffregister.domain.BillState
import com.akshat.staffregister.domain.Clearing
import com.akshat.staffregister.domain.model.PartyType
import com.akshat.staffregister.domain.model.RegisterBook
import com.akshat.staffregister.domain.model.RegisterEntryType.CREDIT_SALE
import com.akshat.staffregister.domain.model.RegisterEntryType.DISCOUNT
import com.akshat.staffregister.domain.model.RegisterEntryType.PAYMENT_RECEIVED
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Phase R3 against a real Room database: clearing from stored entries, a payment with its discount, Local overdue. */
@RunWith(AndroidJUnit4::class)
class SettlementRepositoryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db: StaffDatabase
    private lateinit var repo: RegisterRepository
    private val today = "2026-12-10"

    private fun r(rupees: Long) = rupees * 100

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, StaffDatabase::class.java).build()
        repo = RegisterRepository(db) { today }
    }

    @After fun tearDown() = db.close()

    /** With the entries still waiting on the Daily Panna counted. */
    private suspend fun balanceOf(id: String) = repo.observeParties().first().single { it.id == id }.expectedPaise

    /** Sharma with the scope's three bills: 27,000 · 12,500 · 36,000. */
    private suspend fun sharmaWithBills(): String {
        val id = repo.addParty(PartyDraft("Sharma Stores", PartyType.CUSTOMER, RegisterBook.MAIN, null, null))!!
        repo.addEntry(EntryDraft(id, null, CREDIT_SALE, "2026-12-01", r(27_000)))!!
        repo.addEntry(EntryDraft(id, null, CREDIT_SALE, "2026-12-02", r(12_500)))!!
        repo.addEntry(EntryDraft(id, null, CREDIT_SALE, "2026-12-03", r(36_000)))!!
        return id
    }

    private suspend fun snapshot() = BackupSnapshot(
        createdAt = 0L, audit = emptyList(),
        employees = emptyList(), wageRates = emptyList(), attendance = emptyList(), ledger = emptyList(),
        parties = db.registerDao().allParties(),
        registerEntries = db.registerDao().allParties().flatMap { db.registerDao().entriesFor(it.id) }
    )

    @Test fun storedEntriesClearOldestFirst() = runBlocking {
        val id = sharmaWithBills()
        val pay = repo.addEntry(EntryDraft(id, null, PAYMENT_RECEIVED, "2026-12-10", r(50_000)))!!
        val res = Clearing.clear(repo.clearingLines(id))
        assertEquals(setOf(BillState.CLEARED, BillState.PARTLY_PAID), res.bills.values.map { it.state }.toSet())
        assertEquals("2026-12-02", res.credits.getValue(pay).clearedUpTo)
        assertEquals(r(25_500), balanceOf(id))

        // Editing the old payment recalculates every mark.
        repo.updateEntry(pay, EntryDraft(id, null, PAYMENT_RECEIVED, "2026-12-10", r(75_500)))
        val after = Clearing.clear(repo.clearingLines(id))
        assertTrue(after.bills.values.all { it.state == BillState.CLEARED })
        assertEquals(0L, balanceOf(id))
    }

    @Test fun aPaymentWithItsDiscountIsSavedMovedAndDeletedTogether() = runBlocking {
        val id = sharmaWithBills()
        val pay = repo.addPaymentWithDiscount(EntryDraft(id, null, PAYMENT_RECEIVED, "2026-12-10", r(75_000)), r(500))!!
        assertEquals(0L, balanceOf(id))
        val discount = repo.clearingLines(id).single { it.type == DISCOUNT }
        assertEquals(pay, discount.pairedEntryId)
        assertEquals("2026-12-10", discount.date)
        val res = Clearing.clear(repo.clearingLines(id))
        assertTrue(res.bills.values.all { it.state == BillState.CLEARED })
        assertEquals("2026-12-03", res.credits.getValue(pay).clearedUpTo)
        assertTrue(BackupValidator.structuralErrors(snapshot()).isEmpty())

        // Moving the payment's date moves the discount; Undo moves both back.
        val before = repo.updateEntry(pay, EntryDraft(id, null, PAYMENT_RECEIVED, "2026-12-09", r(75_000)))!!
        assertEquals("2026-12-09", repo.clearingLines(id).single { it.type == DISCOUNT }.date)
        assertTrue(BackupValidator.structuralErrors(snapshot()).isEmpty())
        repo.revertEntry(before)
        assertEquals("2026-12-10", repo.clearingLines(id).single { it.type == DISCOUNT }.date)

        // Deleting the payment deletes the discount; restoring brings both back.
        val removed = repo.deleteEntry(pay)
        assertEquals(2, removed.size)
        assertEquals(r(75_500), balanceOf(id))
        repo.restoreEntries(removed)
        assertEquals(0L, balanceOf(id))
        assertEquals(pay, repo.clearingLines(id).single { it.type == DISCOUNT }.pairedEntryId)
    }

    @Test fun aDiscountCanBeEditedOrDeletedOnItsOwn() = runBlocking {
        val id = sharmaWithBills()
        val pay = repo.addPaymentWithDiscount(EntryDraft(id, null, PAYMENT_RECEIVED, "2026-12-10", r(75_000)), r(500))!!
        val discountId = repo.clearingLines(id).single { it.type == DISCOUNT }.id
        assertNotNull(repo.updateDiscount(discountId, r(300), "rounded"))
        assertEquals(r(200), balanceOf(id))
        assertNull(repo.updateDiscount(pay, r(300), null)) // only discounts
        assertEquals(1, repo.deleteEntry(discountId).size)  // the payment stays
        assertEquals(r(500), balanceOf(id))
    }

    @Test fun refusesADiscountWithoutAPayment() = runBlocking {
        val id = sharmaWithBills()
        assertNull(repo.addPaymentWithDiscount(EntryDraft(id, null, CREDIT_SALE, "2026-12-10", r(100)), r(50)))
        assertNull(repo.addPaymentWithDiscount(EntryDraft(id, null, PAYMENT_RECEIVED, "2026-12-10", r(100)), 0))
        assertEquals(r(75_500), balanceOf(id))
    }

    @Test fun localOverdueComesFromTheBooksEntries() = runBlocking {
        val ravi = repo.addParty(PartyDraft("Ravi", PartyType.CUSTOMER, RegisterBook.LOCAL, null, null))!!
        val mohan = repo.addParty(PartyDraft("Mohan", PartyType.CUSTOMER, RegisterBook.LOCAL, null, null))!!
        repo.addEntry(EntryDraft(ravi, null, CREDIT_SALE, "2026-12-06", r(300)))   // 4 days old: overdue
        repo.addEntry(EntryDraft(mohan, null, CREDIT_SALE, "2026-12-07", r(300)))  // 3 days old: not yet
        repo.carryOver(repo.observeCarryOverList(today).first().map { it.entry.id })
        val entries = repo.observeEntriesInBook(RegisterBook.LOCAL).first()
        val overdue = entries.groupBy { it.partyId }.filter { (_, l) ->
            Clearing.overdueBills(l.map { e -> e.toClearingLine() }, today).isNotEmpty()
        }.keys
        assertEquals(setOf(ravi), overdue)
        assertTrue(repo.observeEntriesInBook(RegisterBook.MAIN).first().isEmpty())
    }
}
