package com.akshat.staffregister.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.akshat.staffregister.data.local.StaffDatabase
import com.akshat.staffregister.data.repository.BillRepository
import com.akshat.staffregister.data.repository.EditResult
import com.akshat.staffregister.data.repository.PartyDraft
import com.akshat.staffregister.data.repository.RegisterRepository
import com.akshat.staffregister.data.repository.toCart
import com.akshat.staffregister.data.repository.toDoc
import com.akshat.staffregister.domain.BillCustomer
import com.akshat.staffregister.domain.BillLayout
import com.akshat.staffregister.domain.BillPayment
import com.akshat.staffregister.domain.Cart
import com.akshat.staffregister.domain.CartLine
import com.akshat.staffregister.domain.EditBlock
import com.akshat.staffregister.domain.model.BillStatus
import com.akshat.staffregister.domain.model.PartyType
import com.akshat.staffregister.domain.model.PaymentMode
import com.akshat.staffregister.domain.model.PricingUnit
import com.akshat.staffregister.domain.model.RegisterBook
import com.akshat.staffregister.domain.model.RegisterEntryType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Editing a bill on a real database (Phase B5, decision 21, scope 9.5, 11 and 14.2). */
@RunWith(AndroidJUnit4::class)
class BillEditDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val billDay = "2026-12-04"
    private val today = "2026-12-06"
    private lateinit var db: StaffDatabase
    private lateinit var bills: BillRepository
    private lateinit var register: RegisterRepository
    private lateinit var ramesh: String
    private lateinit var suresh: String

    @Before fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(context, StaffDatabase::class.java).build()
        bills = BillRepository(db)
        register = RegisterRepository(db) { today }
        ramesh = register.addParty(PartyDraft("Ramesh Kumar", PartyType.CUSTOMER, RegisterBook.MAIN, null, null))!!
        suresh = register.addParty(PartyDraft("Suresh Verma", PartyType.CUSTOMER, RegisterBook.LOCAL, null, null))!!
    }

    @After fun tearDown() = db.close()

    private fun line(rupees: Long) = CartLine(null, "Rice 25 kg bag", PricingUnit.PACK, "bag", rupees * 100, 1_000, rupees * 100)
    private fun cart(rupees: Long, partyId: String = ramesh, name: String = "Ramesh Kumar") =
        Cart(BillCustomer.Party(partyId, name), listOf(line(rupees)))

    /** With the entries still waiting on the Daily Panna counted. */
    private suspend fun balance(partyId: String = ramesh) = db.registerDao().run { partyBalance(partyId) + partyWaiting(partyId) }
    private suspend fun entries(billId: String) = db.registerDao().entriesForBill(billId)
    private suspend fun bill(id: String) = db.billDao().getBill(id)!!

    @Test fun editingACreditBillChangesItsSaleAndKeepsTheNumber() = runBlocking {
        // Scope 14.2 "Edit credit bill": ₹1,250 edited to ₹1,100.
        val saved = bills.generate(cart(1_250), BillPayment.Credit, billDay, now = 100)!!
        val saleId = entries(saved.id).single().id
        val result = bills.edit(saved.id, cart(1_100), BillPayment.Credit, today, now = 200)

        assertEquals(EditResult.Saved(saved), result)
        val b = bill(saved.id)
        assertEquals(1, b.billNumber)
        assertEquals(billDay, b.billDate)
        assertEquals(100L, b.createdAt)
        assertEquals(200L, b.editedAt)
        assertEquals(110_000L, b.totalPaise)
        assertEquals(110_000L, b.creditPaise)
        val sale = entries(saved.id).single()
        assertEquals(saleId, sale.id) // updated in place, so its clearing marks stay with it
        assertEquals(110_000L, sale.signedAmountPaise)
        assertEquals(billDay, sale.entryDate)
        assertEquals("Bill #1", sale.note)
        assertEquals(110_000L, balance())

        // The audit log holds both versions of the bill, and the entry's change.
        val audit = db.backupDao().audit()
        val edited = audit.single { it.entityType == "bill" && it.action == "EDITED" }
        assertTrue(edited.beforeValue!!.contains("total ₹1,250"))
        assertTrue(edited.afterValue!!.contains("total ₹1,100"))
        assertTrue(edited.afterValue.contains("Rice 25 kg bag"))
        assertEquals(1, audit.count { it.entityType == "register_entry" && it.action == "EDITED" })
    }

    @Test fun cashBillEditedToPartPaidMakesItsEntriesOnTheBillDate() = runBlocking {
        // Scope 14.2 "Edit Cash to Part paid": ₹900 to Part paid, ₹400 cash, Local customer.
        val saved = bills.generate(cart(900, suresh, "Suresh Verma"), BillPayment.Full(PaymentMode.CASH), billDay)!!
        assertTrue(entries(saved.id).isEmpty())
        val result = bills.edit(saved.id, cart(900, suresh, "Suresh Verma"), BillPayment.PartPaid(40_000, PaymentMode.CASH), today)

        assertTrue(result is EditResult.Saved)
        val made = entries(saved.id)
        assertEquals(listOf(RegisterEntryType.CREDIT_SALE), made.map { it.type })
        assertEquals(listOf(50_000L), made.map { it.signedAmountPaise })
        assertTrue(made.all { it.entryDate == billDay && it.partyId == suresh && it.note == "Bill #1" })
        assertEquals(50_000L, balance(suresh))
        val b = bill(saved.id)
        assertEquals(RegisterBook.LOCAL, b.creditBook)
        assertEquals(50_000L, b.creditPaise)
    }

    @Test fun aPartPaymentCannotCloseAnOlderSale() = runBlocking {
        val older = bills.generate(cart(500), BillPayment.Credit, billDay)!!
        bills.generate(cart(450), BillPayment.PartPaid(20_000, PaymentMode.UPI), billDay)!!
        // No payment towards the earlier bill: it may still move to another customer.
        assertTrue(bills.edit(older.id, cart(500, suresh, "Suresh Verma"), BillPayment.Credit, today) is EditResult.Saved)
        assertEquals(25_000L, balance())
        assertEquals(50_000L, balance(suresh))
    }

    @Test fun anEditBelowWhatWasPaidIsRefused() = runBlocking {
        // Scope 14.2 "Edit blocked": credit ₹1,250, the customer pays ₹800, then an edit to ₹700.
        val saved = bills.generate(cart(1_250), BillPayment.Credit, billDay)!!
        register.addEntry(ramesh, RegisterEntryType.PAYMENT_RECEIVED, today, 80_000, null)
        assertEquals(45_000L, balance())

        val refused = bills.edit(saved.id, cart(700), BillPayment.Credit, today)
        assertEquals(EditResult.Blocked(EditBlock.PaidMoreThanCredit(80_000), "Ramesh Kumar"), refused)
        val b = bill(saved.id)
        assertNull(b.editedAt)
        assertEquals(125_000L, b.totalPaise)
        assertEquals(125_000L, entries(saved.id).single().signedAmountPaise)
        assertEquals(45_000L, balance())
        assertTrue(db.backupDao().audit().none { it.action == "EDITED" })

        // ₹800 is allowed: the bill is then fully paid.
        assertTrue(bills.edit(saved.id, cart(800), BillPayment.Credit, today) is EditResult.Saved)
        assertEquals(0L, balance())
    }

    @Test fun onceSomethingIsPaidTheBillStaysOnCreditWithItsCustomer() = runBlocking {
        val saved = bills.generate(cart(1_250), BillPayment.Credit, billDay)!!
        register.addEntry(ramesh, RegisterEntryType.PAYMENT_RECEIVED, today, 10_000, null)

        assertEquals(
            EditResult.Blocked(EditBlock.MustStayOnCredit(10_000), "Ramesh Kumar"),
            bills.edit(saved.id, cart(1_250), BillPayment.Full(PaymentMode.CASH), today)
        )
        assertEquals(
            EditResult.Blocked(EditBlock.CustomerLocked(10_000), "Ramesh Kumar"),
            bills.edit(saved.id, cart(1_250, suresh, "Suresh Verma"), BillPayment.Credit, today)
        )
        assertEquals(115_000L, balance())
        assertEquals(0L, balance(suresh))
    }

    @Test fun creditToCashRemovesTheEntries() = runBlocking {
        val saved = bills.generate(cart(1_250), BillPayment.PartPaid(100_000, PaymentMode.UPI), billDay)!!
        assertEquals(25_000L, entries(saved.id).single().signedAmountPaise)
        assertTrue(bills.edit(saved.id, cart(1_250), BillPayment.Full(PaymentMode.UPI), today) is EditResult.Saved)

        assertTrue(entries(saved.id).isEmpty())
        assertEquals(0L, balance())
        val b = bill(saved.id)
        assertEquals(125_000L, b.paidPaise)
        assertEquals(PaymentMode.UPI, b.paidMode)
        assertEquals(0L, b.creditPaise)
        assertNull(b.creditBook)
        assertEquals(1, db.backupDao().audit().count { it.entityType == "register_entry" && it.action == "DELETED" })
    }

    @Test fun anUnpaidCreditBillCanMoveToAnotherCustomer() = runBlocking {
        val saved = bills.generate(cart(1_250), BillPayment.PartPaid(25_000, PaymentMode.CASH), billDay)!!
        val ids = entries(saved.id).map { it.id }
        assertTrue(bills.edit(saved.id, cart(1_250, suresh, "Suresh Verma"), BillPayment.PartPaid(25_000, PaymentMode.CASH), today) is EditResult.Saved)

        assertEquals(ids, entries(saved.id).map { it.id })
        assertTrue(entries(saved.id).all { it.partyId == suresh })
        assertEquals(0L, balance())
        assertEquals(100_000L, balance(suresh))
        val b = bill(saved.id)
        assertEquals("Suresh Verma", b.customerName)
        assertEquals(suresh, b.partyId)
        assertEquals(RegisterBook.LOCAL, b.creditBook)
    }

    @Test fun onlyActiveBillsFromTheLastSevenDaysCanBeEdited() = runBlocking {
        // Scope 14.2 "Edit window": 6 days ago yes, 7 days ago no.
        val sixDays = bills.generate(cart(100), BillPayment.Full(PaymentMode.CASH), "2026-11-30")!!
        val sevenDays = bills.generate(cart(100), BillPayment.Full(PaymentMode.CASH), "2026-11-29")!!
        assertTrue(bills.edit(sixDays.id, cart(120), BillPayment.Full(PaymentMode.CASH), today) is EditResult.Saved)
        assertEquals(EditResult.NotEditable, bills.edit(sevenDays.id, cart(120), BillPayment.Full(PaymentMode.CASH), today))
        assertEquals(10_000L, bill(sevenDays.id).totalPaise)

        val cancelled = bills.generate(cart(100), BillPayment.Full(PaymentMode.CASH), today)!!
        bills.cancel(cancelled.id)
        assertEquals(EditResult.NotEditable, bills.edit(cancelled.id, cart(120), BillPayment.Full(PaymentMode.CASH), today))
        assertEquals(EditResult.NotEditable, bills.edit("missing", cart(120), BillPayment.Full(PaymentMode.CASH), today))
    }

    @Test fun anEditThatCannotMakeABillChangesNothing() = runBlocking {
        val saved = bills.generate(cart(500), BillPayment.Full(PaymentMode.CASH), billDay)!!
        assertEquals(EditResult.Invalid, bills.edit(saved.id, Cart(), BillPayment.Full(PaymentMode.CASH), today))
        assertEquals(EditResult.Invalid, bills.edit(saved.id, Cart(lines = listOf(line(500))), BillPayment.Credit, today))
        assertEquals(50_000L, bill(saved.id).totalPaise)
        assertNull(bill(saved.id).editedAt)
    }

    @Test fun anArchivedCustomerKeepsItsCreditBillButTakesNoNewOne() = runBlocking {
        val saved = bills.generate(cart(1_250), BillPayment.Credit, billDay)!!
        val cash = bills.generate(cart(300, suresh, "Suresh Verma"), BillPayment.Full(PaymentMode.CASH), billDay)!!
        register.setArchived(ramesh, true)
        assertTrue(bills.edit(saved.id, cart(1_200), BillPayment.Credit, today) is EditResult.Saved)
        assertEquals(120_000L, balance())

        register.setArchived(suresh, true)
        assertEquals(
            EditResult.CustomerGone,
            bills.edit(cash.id, cart(300, suresh, "Suresh Verma"), BillPayment.Credit, today)
        )
    }

    @Test fun editingKeepsTheLinesInOrderAndTheNextNumberUnchanged() = runBlocking {
        val first = bills.generate(Cart(lines = listOf(line(100), line(200))), BillPayment.Full(PaymentMode.CASH), billDay)!!
        val newCart = Cart(BillCustomer.OneOff("Mohan"), listOf(line(300), line(50), line(25)), discountPaise = 500)
        assertTrue(bills.edit(first.id, newCart, BillPayment.Full(PaymentMode.CASH), today) is EditResult.Saved)

        val lines = db.billDao().lines(first.id)
        assertEquals(listOf(1, 2, 3), lines.map { it.lineNo })
        assertEquals(listOf(30_000L, 5_000L, 2_500L), lines.map { it.amountPaise })
        val b = bill(first.id)
        assertEquals("Mohan", b.customerName)
        assertEquals(500L, b.discountPaise)
        assertEquals(37_000L, b.totalPaise)
        // Loaded back for another edit, it is the same cart.
        assertEquals(newCart, b.toCart(lines))
        assertEquals(2, bills.generate(cart(10), BillPayment.Full(PaymentMode.CASH), today)!!.number)
        assertEquals(BillStatus.ACTIVE, b.status)
    }

    @Test fun anEditNeverComesBeforeTheBillEvenWithTheClockSetBack() = runBlocking {
        val saved = bills.generate(cart(500), BillPayment.Full(PaymentMode.CASH), billDay, now = 1_000)!!
        bills.edit(saved.id, cart(450), BillPayment.Full(PaymentMode.CASH), today, now = 400)
        assertEquals(1_000L, bill(saved.id).editedAt)
    }

    @Test fun theEditedBillSaysSoWhenShownAndPrinted() = runBlocking {
        val saved = bills.generate(cart(500), BillPayment.Full(PaymentMode.CASH), billDay)!!
        assertNull(bill(saved.id).toDoc(db.billDao().lines(saved.id)).edited)
        bills.edit(saved.id, cart(450), BillPayment.Full(PaymentMode.CASH), today)
        val doc = bill(saved.id).toDoc(db.billDao().lines(saved.id))
        val text = BillLayout.render(doc) { it }
        assertTrue(text.toString(), text[1].startsWith("Edited "))
    }
}
