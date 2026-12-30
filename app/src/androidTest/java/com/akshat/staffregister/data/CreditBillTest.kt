package com.akshat.staffregister.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.akshat.staffregister.data.local.StaffDatabase
import com.akshat.staffregister.data.repository.BillRepository
import com.akshat.staffregister.data.repository.EntryDraft
import com.akshat.staffregister.data.repository.PartyDraft
import com.akshat.staffregister.data.repository.RegisterRepository
import com.akshat.staffregister.data.repository.toDoc
import com.akshat.staffregister.domain.BillCustomer
import com.akshat.staffregister.domain.BillPayment
import com.akshat.staffregister.domain.Cart
import com.akshat.staffregister.domain.CartLine
import com.akshat.staffregister.domain.model.BillStatus
import com.akshat.staffregister.domain.model.PartyType
import com.akshat.staffregister.domain.model.PaymentMode
import com.akshat.staffregister.domain.model.PricingUnit
import com.akshat.staffregister.domain.model.RegisterBook
import com.akshat.staffregister.domain.model.RegisterEntryType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Credit and part-paid bills and their register entries (Phase B4, scope 9.3, 11 and 14.2). */
@RunWith(AndroidJUnit4::class)
class CreditBillTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val day = "2026-12-05"
    private lateinit var db: StaffDatabase
    private lateinit var bills: BillRepository
    private lateinit var register: RegisterRepository
    private lateinit var ramesh: String

    @Before fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(context, StaffDatabase::class.java).build()
        bills = BillRepository(db)
        register = RegisterRepository(db) { day }
        ramesh = register.addParty(PartyDraft("Ramesh Kumar", PartyType.CUSTOMER, RegisterBook.MAIN, null, null))!!
    }

    @After fun tearDown() = db.close()

    /** The scope's ₹1,250 bill as one line. */
    private fun cart(customer: BillCustomer = BillCustomer.Party(ramesh, "Ramesh Kumar")) =
        Cart(customer, listOf(CartLine(null, "Rice 25 kg bag", PricingUnit.PACK, "bag", 125_000, 1_000, 125_000)))

    /** With the entries still waiting on the Daily Panna counted. */
    private suspend fun balance(partyId: String = ramesh) = db.registerDao().run { partyBalance(partyId) + partyWaiting(partyId) }
    private suspend fun entries(partyId: String = ramesh) = db.registerDao().entriesFor(partyId)

    @Test fun partPaidBillWaitsAsOneNetSaleUntilCarryOver() = runBlocking {
        // Scope 14.2: total ₹1,250, paid ₹1,000 cash, Main register.
        val saved = bills.generate(cart(), BillPayment.PartPaid(100_000, PaymentMode.CASH), day)!!
        val bill = db.billDao().getBill(saved.id)!!
        assertEquals(100_000L, bill.paidPaise)
        assertEquals(PaymentMode.CASH, bill.paidMode)
        assertEquals(25_000L, bill.creditPaise)
        assertEquals(RegisterBook.MAIN, bill.creditBook)

        val made = entries()
        assertEquals(listOf(RegisterEntryType.CREDIT_SALE), made.map { it.type })
        assertEquals(listOf(25_000L), made.map { it.signedAmountPaise })
        assertTrue(made.all { it.billId == saved.id && it.note == "Bill #1" && it.entryDate == day && !it.settledToday })
        assertEquals(25_000L, balance())

        val page = register.observeDay(day).first()
        assertEquals(1, page.size)
        assertEquals(100_000L, page.single().paidAtCheckout)
        assertEquals(0L, db.registerDao().partyBalance(ramesh))
        assertEquals(25_000L, db.registerDao().partyWaiting(ramesh))
        val id = made.single().id
        assertEquals(listOf(id), register.carryOver(listOf(id)))
        assertEquals(25_000L, db.registerDao().partyBalance(ramesh))
        assertEquals(0L, db.registerDao().partyWaiting(ramesh))
        assertEquals(listOf(id), register.undoCarryOver(listOf(id)))
        assertEquals(0L, db.registerDao().partyBalance(ramesh))
        assertTrue(page.all { it.name == "Ramesh Kumar" && it.book == RegisterBook.MAIN })
        assertEquals(1, db.backupDao().audit().count { it.entityType == "register_entry" && it.action == "ADDED" })
    }

    @Test fun cancellingTheCreditBillRemovesItsNetSale() = runBlocking {
        register.addEntry(ramesh, RegisterEntryType.CREDIT_SALE, day, 30_000, "before the bill")
        val before = balance()
        val saved = bills.generate(cart(), BillPayment.PartPaid(100_000, PaymentMode.CASH), day)!!
        assertEquals(before + 25_000, balance())

        assertTrue(bills.cancel(saved.id))
        assertEquals(before, balance())
        assertEquals(listOf("before the bill"), entries().map { it.note })
        assertEquals(BillStatus.CANCELLED, db.billDao().getBill(saved.id)!!.status)
        val deleted = db.backupDao().audit().filter { it.entityType == "register_entry" && it.action == "DELETED" }
        assertEquals(1, deleted.size)
        assertTrue(deleted.all { it.afterValue == "Bill #1 cancelled" })
        // Cancelling twice changes nothing.
        assertFalse(bills.cancel(saved.id))
    }

    @Test fun aCreditBillPutsTheWholeTotalOnCredit() = runBlocking {
        val saved = bills.generate(cart(), BillPayment.Credit, day)!!
        val bill = db.billDao().getBill(saved.id)!!
        assertEquals(0L, bill.paidPaise)
        assertNull(bill.paidMode)
        assertEquals(125_000L, bill.creditPaise)
        assertEquals(listOf(RegisterEntryType.CREDIT_SALE), entries().map { it.type })
        assertEquals(125_000L, balance())
        // The printed bill says so.
        assertEquals(125_000L, bill.toDoc(db.billDao().lines(saved.id)).creditPaise)
    }

    @Test fun aLocalCustomersCreditGoesToTheLocalRegister() = runBlocking {
        val mohan = register.addParty(PartyDraft("Mohan", PartyType.CUSTOMER, RegisterBook.LOCAL, null, null))!!
        val saved = bills.generate(cart(BillCustomer.Party(mohan, "Mohan")), BillPayment.Credit, day)!!
        assertEquals(RegisterBook.LOCAL, db.billDao().getBill(saved.id)!!.creditBook)
        assertTrue(register.observeEntriesInBook(RegisterBook.LOCAL).first().isEmpty()) // not before it is carried over
        register.carryOver(db.registerDao().entriesForBill(saved.id).map { it.id })
        assertEquals(listOf(mohan), register.observeEntriesInBook(RegisterBook.LOCAL).first().map { it.partyId })
        assertTrue(register.observeEntriesInBook(RegisterBook.MAIN).first().isEmpty())
    }

    @Test fun creditNeedsASavedActiveCustomer() = runBlocking {
        val gupta = register.addParty(PartyDraft("Gupta Wholesale", PartyType.SUPPLIER, RegisterBook.MAIN, null, null))!!
        val old = register.addParty(PartyDraft("Old Customer", PartyType.CUSTOMER, RegisterBook.MAIN, null, null))!!
        register.setArchived(old, true)

        assertNull(bills.generate(cart(BillCustomer.WalkIn), BillPayment.Credit, day))
        assertNull(bills.generate(cart(BillCustomer.OneOff("Mohan")), BillPayment.Credit, day))
        assertNull(bills.generate(cart(BillCustomer.Party(gupta, "Gupta Wholesale")), BillPayment.Credit, day))
        assertNull(bills.generate(cart(BillCustomer.Party(old, "Old Customer")), BillPayment.Credit, day))
        assertNull(bills.generate(cart(BillCustomer.Party("gone", "Gone")), BillPayment.Credit, day))
        assertNull(bills.generate(cart(), BillPayment.PartPaid(125_000, PaymentMode.UPI), day))
        assertNull(bills.generate(cart(), BillPayment.PartPaid(0, PaymentMode.UPI), day))
        // Nothing was saved, and no bill number was used up.
        assertTrue(db.backupDao().bills().isEmpty())
        assertTrue(db.backupDao().registerEntries().isEmpty())
        assertEquals(1, bills.generate(cart(), BillPayment.Credit, day)!!.number)
    }

    @Test fun cashAndUpiBillsStayOffTheDailyPage() = runBlocking {
        bills.generate(cart(), PaymentMode.CASH, day)!!
        bills.generate(cart(), BillPayment.Full(PaymentMode.UPI), day)!!
        assertTrue(register.observeDay(day).first().isEmpty())
        assertEquals(0L, balance())
    }

    @Test fun aBillsEntriesCannotBeChangedFromTheRegister() = runBlocking {
        bills.generate(cart(), BillPayment.PartPaid(100_000, PaymentMode.CASH), day)!!
        val sale = entries().single()
        assertNull(register.updateEntry(sale.id, RegisterEntryType.CREDIT_SALE, day, 1_000, null))
        assertNull(register.updateEntry(sale.id, EntryDraft(ramesh, null, RegisterEntryType.PAYMENT_RECEIVED, day, 1_000)))
        assertTrue(register.deleteEntry(sale.id).isEmpty())
        assertEquals(listOf(sale), entries())
        // Ordinary entries next to them still change as before.
        val own = register.addEntry(ramesh, RegisterEntryType.PAYMENT_RECEIVED, day, 5_000, null)!!
        assertNotNull(register.updateEntry(own, RegisterEntryType.PAYMENT_RECEIVED, day, 6_000, null))
        assertEquals(1, register.deleteEntry(own).size)
    }

    @Test fun aPartyWithCreditBillsCannotBeDeletedOnlyArchived() = runBlocking {
        val saved = bills.generate(cart(), BillPayment.Credit, day)!!
        assertEquals(1, register.deletePreview(ramesh).creditBills)
        assertFalse(register.deleteParty(ramesh))
        assertNotNull(db.registerDao().getParty(ramesh))
        assertEquals(125_000L, balance())

        register.setArchived(ramesh, true)
        assertTrue(db.registerDao().getParty(ramesh)!!.isArchived)
        register.setArchived(ramesh, false)

        // Once the bill is cancelled the party can go; the cancelled bill keeps the name.
        bills.cancel(saved.id)
        assertEquals(0, register.deletePreview(ramesh).creditBills)
        assertTrue(register.deleteParty(ramesh))
        assertNull(db.billDao().getBill(saved.id)!!.partyId)
        assertEquals("Ramesh Kumar", db.billDao().getBill(saved.id)!!.customerName)
    }

    @Test fun laterPaymentsClearTheBillLikeAnyCreditSale() = runBlocking {
        bills.generate(cart(), BillPayment.Credit, day)!!
        register.addEntry(ramesh, RegisterEntryType.PAYMENT_RECEIVED, day, 125_000, "paid in full")
        assertEquals(0L, balance())
        assertEquals(listOf(RegisterEntryType.CREDIT_SALE, RegisterEntryType.PAYMENT_RECEIVED), entries().map { it.type })
    }
}
