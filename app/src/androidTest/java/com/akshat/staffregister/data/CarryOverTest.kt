package com.akshat.staffregister.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.akshat.staffregister.data.backup.BackupCodec
import com.akshat.staffregister.data.backup.BackupRepository
import com.akshat.staffregister.data.backup.BackupSettings
import com.akshat.staffregister.data.backup.BackupValidator
import com.akshat.staffregister.data.local.StaffDatabase
import com.akshat.staffregister.data.repository.BillRepository
import com.akshat.staffregister.data.repository.EditResult
import com.akshat.staffregister.data.repository.EntryDraft
import com.akshat.staffregister.data.repository.PartyDraft
import com.akshat.staffregister.data.repository.RegisterRepository
import com.akshat.staffregister.domain.BillCustomer
import com.akshat.staffregister.domain.BillPayment
import com.akshat.staffregister.domain.CarryOverRules
import com.akshat.staffregister.domain.Cart
import com.akshat.staffregister.domain.CartLine
import com.akshat.staffregister.domain.DailyPageLogic
import com.akshat.staffregister.domain.DailyTotals
import com.akshat.staffregister.domain.EditBlock
import com.akshat.staffregister.domain.RegisterLine
import com.akshat.staffregister.domain.model.PartyType
import com.akshat.staffregister.domain.model.PaymentMode
import com.akshat.staffregister.domain.model.PricingUnit
import com.akshat.staffregister.domain.model.RegisterBook
import com.akshat.staffregister.domain.model.RegisterEntryType.CREDIT_SALE
import com.akshat.staffregister.domain.model.RegisterEntryType.DISCOUNT
import com.akshat.staffregister.domain.model.RegisterEntryType.PAYMENT_MADE
import com.akshat.staffregister.domain.model.RegisterEntryType.PAYMENT_RECEIVED
import com.akshat.staffregister.domain.model.RegisterEntryType.PURCHASE_ON_CREDIT
import com.akshat.staffregister.ui.register.place
import java.io.File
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

/** v1.18.0 against a real database: settling on the Daily Panna, and carrying over to the register. */
@RunWith(AndroidJUnit4::class)
class CarryOverTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db: StaffDatabase
    private lateinit var repo: RegisterRepository
    private lateinit var bills: BillRepository
    private lateinit var ramesh: String
    private val today = "2026-12-17"
    private val yesterday = "2026-12-16"

    @Before fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(context, StaffDatabase::class.java).build()
        repo = RegisterRepository(db) { today }
        bills = BillRepository(db)
        ramesh = repo.addParty(PartyDraft("Ramesh Kumar", PartyType.CUSTOMER, RegisterBook.MAIN, null, null), openingPaise = 10_000)!!
    }

    @After fun tearDown() = db.close()

    private suspend fun sale(amount: Long, date: String = today) = repo.addEntry(EntryDraft(ramesh, null, CREDIT_SALE, date, amount))!!
    private suspend fun payment(amount: Long, date: String = today) = repo.addEntry(EntryDraft(ramesh, null, PAYMENT_RECEIVED, date, amount))!!
    private suspend fun entry(id: String) = db.registerDao().getEntry(id)!!
    private suspend fun balance() = db.registerDao().partyBalance(ramesh)
    private suspend fun waiting() = db.registerDao().waitingCount()
    private suspend fun totals() = DailyPageLogic.totals(repo.observeDay(today).first().map {
        RegisterLine(it.entry.entryDate, it.entry.type, it.entry.signedAmountPaise, it.entry.settledToday, it.entry.partyId, it.paidAtCheckout)
    })

    private suspend fun creditBill(amount: Long, payment: BillPayment = BillPayment.Credit) = bills.generate(cart(amount), payment, today)!!
    private fun cart(amount: Long) =
        Cart(BillCustomer.Party(ramesh, "Ramesh Kumar"), listOf(CartLine(null, "Rice", PricingUnit.PACK, "bag", amount, 1_000, amount)))

    /** A backup of what is here now is always one the app accepts. */
    private suspend fun assertBackupIsValid() {
        val s = BackupRepository(db, BackupSettings(context), File(context.cacheDir, "carry-over-test")).createSnapshot()
        assertEquals(emptyList<String>(), BackupValidator.structuralErrors(s))
        assertEquals(s.registerEntries, BackupCodec.decode(BackupCodec.encode(s)).registerEntries)
    }

    @Test fun entriesReachTheRegisterOnlyWhenCarriedOver() = runBlocking {
        val sale = sale(50_000)
        val pay = payment(20_000)
        assertEquals(2, waiting()) // the opening balance is in the register at once
        assertEquals(10_000L, balance())
        val row = repo.observeParties().first().single()
        assertEquals(10_000L to 40_000L, row.balancePaise to row.expectedPaise)
        assertTrue(repo.observeEntriesInBook(RegisterBook.MAIN).first().none { it.id == sale })

        assertEquals(listOf(sale, pay), repo.carryOver(listOf(sale, pay)))
        assertEquals(0, waiting())
        assertEquals(40_000L, balance())
        assertTrue(repo.carryOver(listOf(sale, pay)).isEmpty()) // a second press does nothing
        assertEquals(40_000L, balance())
        assertEquals(2, db.backupDao().audit().count { it.action == "CARRIED_OVER" })
        assertBackupIsValid()

        assertEquals(listOf(sale, pay), repo.undoCarryOver(listOf(sale, pay)))
        assertEquals(10_000L, balance())
        assertEquals(2, waiting())
    }

    @Test fun aSettledSaleNeverReachesTheRegisterAndCountsAsCash() = runBlocking {
        val sale = sale(50_000)
        val plan = repo.settlePlan(sale, true)!!
        assertTrue(plan.partners.isEmpty() && plan.allowed(emptySet()))
        assertEquals(listOf(sale), repo.setSettled(listOf(sale), true))
        assertEquals(DailyTotals(50_000, 0), totals())
        assertTrue(repo.carryOver(listOf(sale)).isEmpty())
        assertEquals(10_000L, balance())
        assertBackupIsValid()

        assertEquals(listOf(sale), repo.setSettled(listOf(sale), false))
        assertTrue(entry(sale).isWaiting)
        assertEquals(DailyTotals(0, 0), totals())
        // Once in the register, it is paid with a payment, not struck off here.
        repo.carryOver(listOf(sale))
        assertNull(repo.settlePlan(sale, true))
        assertTrue(repo.setSettled(listOf(sale), true).isEmpty())
        assertEquals(60_000L, balance())
    }

    @Test fun aSaleAndItsPaymentSettleTogetherAndCountOnce() = runBlocking {
        val sale = sale(50_000)
        val pay = payment(50_000)
        assertEquals(setOf(pay), repo.settlePlan(sale, true)!!.suggested)
        assertEquals(2, repo.setSettled(listOf(sale, pay), true).size)
        assertEquals(DailyTotals(50_000, 0), totals())
        assertEquals(0, waiting())

        // The goods cannot lose their mark, or be deleted or made smaller, while the payment is settled for them.
        assertTrue(repo.setSettled(listOf(sale), false).isEmpty())
        assertTrue(repo.deleteEntry(sale).isEmpty())
        assertNull(repo.updateEntry(sale, EntryDraft(ramesh, null, CREDIT_SALE, today, 30_000, settledToday = true)))
        assertNull(repo.updateEntry(sale, EntryDraft(ramesh, null, CREDIT_SALE, yesterday, 50_000, settledToday = true)))
        assertNotNull(repo.updateEntry(sale, EntryDraft(ramesh, null, CREDIT_SALE, today, 60_000, settledToday = true, note = "two bags")))
        // Editing the settled payment keeps its mark.
        assertNotNull(repo.updateEntry(pay, EntryDraft(ramesh, null, PAYMENT_RECEIVED, today, 55_000, settledToday = true)))
        assertTrue(entry(pay).settledToday)
        assertBackupIsValid()

        assertEquals(2, repo.setSettled(listOf(sale, pay), false).size)
        assertEquals(2, waiting())
    }

    @Test fun aPaymentForOlderGoodsCannotBeStruckOff() = runBlocking {
        val pay = payment(10_000)
        assertNull(repo.settlePlan(pay, true)) // a payment on its own has no Settle
        assertTrue(repo.setSettled(listOf(pay), true).isEmpty())
        val small = sale(4_000)
        assertTrue(repo.setSettled(listOf(pay, small), true).isEmpty()) // 6,000 of it would be lost
        repo.carryOver(listOf(pay, small))
        assertEquals(4_000L, balance())
    }

    @Test fun aDiscountAlwaysGoesWithItsPayment() = runBlocking {
        val sale = sale(50_000)
        val pay = repo.addPaymentWithDiscount(EntryDraft(ramesh, null, PAYMENT_RECEIVED, today, 49_000), 1_000)!!
        val discount = db.registerDao().entriesPairedTo(pay).single()
        assertTrue(discount.isWaiting)
        // Settling by the discount settles its payment.
        assertEquals(3, repo.setSettled(listOf(sale, discount.id), true).size)
        assertEquals(DailyTotals(49_000, 0), totals())
        assertBackupIsValid()
        repo.setSettled(listOf(sale, pay), false)
        assertEquals(setOf(sale, pay, discount.id), repo.carryOver(listOf(sale, pay)).toSet())
        assertEquals(10_000L, balance())
        assertTrue(entry(discount.id).carriedOver && entry(discount.id).type == DISCOUNT)
    }

    @Test fun checkoutPaymentNeverClearsAnOlderDebtAndOnlyTheRemainderMoves() = runBlocking {
        val bill = creditBill(45_000, BillPayment.PartPaid(20_000, PaymentMode.UPI))
        val sale = db.registerDao().entriesForBill(bill.id).single()
        assertEquals(25_000L, sale.signedAmountPaise)
        assertEquals(1, waiting())
        assertEquals(10_000L, balance()) // opening balance
        assertEquals(DailyTotals(20_000, 0), totals())
        assertEquals(listOf(sale.id), repo.carryOver(listOf(sale.id)))
        assertEquals(35_000L, balance())
        assertEquals(DailyTotals(20_000, 0), totals())
        assertTrue(bills.edit(bill.id, cart(45_000), BillPayment.PartPaid(30_000, PaymentMode.CASH), today) is EditResult.Saved)
        assertEquals(25_000L, balance())
        assertEquals(DailyTotals(30_000, 0), totals())
        assertEquals(listOf(sale.id), repo.undoCarryOver(listOf(sale.id)))
        assertEquals(10_000L, balance())
        assertEquals(15_000L, entry(sale.id).signedAmountPaise)
        assertTrue(bills.cancel(bill.id))
        assertEquals(0, waiting())
        assertEquals(DailyTotals(0, 0), totals())
        assertBackupIsValid()
    }

    @Test fun billsShowTheLatestSettlementUntilUndoneOrCancelled() = runBlocking {
        val bill = creditBill(45_000, BillPayment.PartPaid(20_000, PaymentMode.UPI))
        val id = db.registerDao().entriesForBill(bill.id).single().id
        suspend fun row() = db.billDao().observeBillsOn(today).first().single()
        suspend fun lastStamp() = db.backupDao().audit().last { it.entityId == id && it.action == "SETTLED" }.changedAt
        assertFalse(row().settled)
        repo.setSettled(listOf(id), true)
        val first = lastStamp()
        assertTrue(row().settled)
        assertEquals(first, row().settledAt)
        assertEquals(PaymentMode.UPI, row().paidMode)
        assertEquals(25_000L, row().creditPaise)
        assertTrue(bills.edit(bill.id, cart(45_000), BillPayment.PartPaid(20_000, PaymentMode.UPI), today) is EditResult.Saved)
        assertEquals(first, row().settledAt)
        repo.setSettled(listOf(id), false)
        assertFalse(row().settled)
        assertEquals(null, row().settledAt)
        repo.setSettled(listOf(id), true)
        assertEquals(lastStamp(), db.billDao().observeAllBills().first().single().settledAt)
        assertTrue(bills.cancel(bill.id))
        assertFalse(row().settled)
        assertEquals(null, row().settledAt)
    }

    @Test fun aCreditBillSettlesWhole() = runBlocking {
        val bill = creditBill(50_000, BillPayment.PartPaid(20_000, PaymentMode.CASH))
        val sale = db.registerDao().entriesForBill(bill.id).single()
        assertTrue(sale.isWaiting)
        assertEquals(DailyTotals(20_000, 0), totals())
        val plan = repo.settlePlan(sale.id, true)!!
        assertEquals(sale.id, plan.item.id)
        assertEquals(30_000L, plan.item.netPaise)
        val later = payment(30_000)
        assertEquals(setOf(later), repo.settlePlan(sale.id, true)!!.suggested)
        assertEquals(2, repo.setSettled(listOf(sale.id, later), true).size)
        assertEquals(DailyTotals(50_000, 0), totals())
        assertBackupIsValid()

        // A settled bill keeps its amounts; its items may change.
        val blocked = bills.edit(bill.id, cart(60_000), BillPayment.PartPaid(20_000, PaymentMode.CASH), today)
        assertEquals(EditBlock.Settled, (blocked as EditResult.Blocked).block)
        assertTrue(bills.edit(bill.id, cart(50_000), BillPayment.PartPaid(20_000, PaymentMode.CASH), today) is EditResult.Saved)

        // Cancelled: the later payment is not lost, it waits to be carried over.
        assertTrue(bills.cancel(bill.id))
        assertTrue(entry(later).isWaiting)
        assertEquals(DailyTotals(30_000, 0), totals())
        assertBackupIsValid()
    }

    @Test fun editingABillKeepsItWhereItIs() = runBlocking {
        val bill = creditBill(50_000)
        repo.carryOver(db.registerDao().entriesForBill(bill.id).map { it.id })
        assertTrue(bills.edit(bill.id, cart(60_000), BillPayment.PartPaid(10_000, PaymentMode.UPI), today) is EditResult.Saved)
        assertTrue(db.registerDao().entriesForBill(bill.id).let { e -> e.single().carriedOver })
        assertEquals(60_000L, balance())
        val waitingBill = creditBill(20_000)
        assertTrue(bills.edit(waitingBill.id, cart(30_000), BillPayment.PartPaid(5_000, PaymentMode.UPI), today) is EditResult.Saved)
        assertTrue(db.registerDao().entriesForBill(waitingBill.id).all { it.isWaiting })
        assertBackupIsValid()
    }

    @Test fun theListHasEveryEntryInOrderWithTheSettledLast() = runBlocking {
        val old = sale(1_000, yesterday)
        val oldSettled = sale(1_500, yesterday)
        val first = sale(2_000)
        val second = sale(3_000)
        val third = sale(4_000)
        repo.setSettled(listOf(oldSettled, first), true)
        repo.carryOver(listOf(second))
        val (open, settled) = CarryOverRules.arrange(repo.observeCarryOverList(today).first()) { it.place() }
        val opening = repo.observeDay(today).first().first().entry.id
        assertEquals(listOf(old, opening, second, third), open.map { it.entry.id })
        assertEquals(listOf(oldSettled, first), settled.map { it.entry.id })
        // With nothing left waiting yesterday, only today is listed.
        repo.carryOver(listOf(old))
        assertEquals(setOf(opening, first, second, third), repo.observeCarryOverList(today).first().map { it.entry.id }.toSet())
    }

    @Test fun editsAndUndoNeverTakeAnEntryBackOutOfTheRegister() = runBlocking {
        val sale = sale(5_000)
        val before = repo.updateEntry(sale, EntryDraft(ramesh, null, CREDIT_SALE, today, 6_000))!!
        assertTrue(entry(sale).isWaiting)
        repo.carryOver(listOf(sale))
        repo.revertEntry(before)
        assertTrue(entry(sale).carriedOver)
        repo.updateEntry(sale, EntryDraft(ramesh, null, CREDIT_SALE, today, 7_000))
        assertTrue(entry(sale).carriedOver)
        assertEquals(17_000L, balance())
        // Delete and Undo put it back exactly where it was.
        repo.restoreEntries(repo.deleteEntry(sale))
        assertEquals(17_000L, balance())
    }

    @Test fun whatTheShopOwesIsNeverSettledLater() = runBlocking {
        val gupta = repo.addParty(PartyDraft("Gupta Wholesale", PartyType.SUPPLIER, RegisterBook.MAIN, null, null))!!
        val owed = repo.addEntry(EntryDraft(gupta, null, PURCHASE_ON_CREDIT, today, 5_000))!!
        val paid = repo.addEntry(EntryDraft(gupta, null, PAYMENT_MADE, today, 5_000))!!
        assertNull(repo.settlePlan(owed, true))
        assertNull(repo.settlePlan(paid, true))
        assertTrue(repo.setSettled(listOf(owed), true).isEmpty())
        assertTrue(repo.setSettled(listOf(owed, paid), true).isEmpty())
        // Nor can it slip in beside a credit sale.
        val sale = sale(5_000)
        assertTrue(repo.setSettled(listOf(sale, owed), true).isEmpty())
        assertTrue(entry(sale).isWaiting && entry(owed).isWaiting)

        // Paid on the spot, it is marked while it is written. The mark can come off, and Undo puts it back.
        val spot = repo.addEntry(EntryDraft(gupta, null, PURCHASE_ON_CREDIT, today, 2_000, settledToday = true))!!
        assertEquals(listOf(spot), repo.setSettled(listOf(spot), false))
        assertTrue(repo.setSettled(listOf(spot), true).isEmpty())
        assertEquals(listOf(spot), repo.setSettled(listOf(spot), true, undo = true))
        assertBackupIsValid()
    }

    @Test fun aNameThatIsNotSavedIsAlwaysSettled() = runBlocking {
        val id = repo.addEntry(EntryDraft(null, "Walk-in", CREDIT_SALE, today, 5_000, settledToday = true))!!
        assertNull(repo.settlePlan(id, false))
        assertTrue(repo.setSettled(listOf(id), false).isEmpty())
        assertTrue(repo.carryOver(listOf(id)).isEmpty())
    }
}
