package com.akshat.staffregister.domain

import com.akshat.staffregister.domain.model.RegisterEntryType
import com.akshat.staffregister.domain.model.RegisterEntryType.CREDIT_SALE
import com.akshat.staffregister.domain.model.RegisterEntryType.DISCOUNT
import com.akshat.staffregister.domain.model.RegisterEntryType.PAYMENT_MADE
import com.akshat.staffregister.domain.model.RegisterEntryType.PAYMENT_RECEIVED
import com.akshat.staffregister.domain.model.RegisterEntryType.PURCHASE_ON_CREDIT
import com.akshat.staffregister.ui.register.EditPlace
import com.akshat.staffregister.ui.register.editPlace
import com.akshat.staffregister.ui.register.settleHint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.18.0: settling on the Daily Panna, the carry-over list and its reminder. */
class CarryOverLogicTest {
    private val day = "2026-12-17"
    private fun item(id: String, type: RegisterEntryType, net: Long) = SettleItem(id, type, net, day)
    private fun line(type: RegisterEntryType, amount: Long, settled: Boolean, who: String?) = RegisterLine(day, type, amount, settled, who)

    @Test fun settledEntriesGoLastAndTheRestKeepTheirOrder() {
        val rows = listOf("a" to EntryPlace.WAITING, "b" to EntryPlace.SETTLED, "c" to EntryPlace.REGISTER, "d" to EntryPlace.SETTLED, "e" to EntryPlace.WAITING)
        val (open, settled) = CarryOverRules.arrange(rows) { it.second }
        assertEquals(listOf("a", "c", "e"), open.map { it.first })
        assertEquals(listOf("b", "d"), settled.map { it.first })
    }

    @Test fun theMatchingPaymentIsTickedByItself() {
        val sale = item("s", CREDIT_SALE, 1_000)
        val plan = SettlePlan(sale, "Ramesh", true, listOf(item("p1", PAYMENT_RECEIVED, -300), item("p2", PAYMENT_RECEIVED, -1_000)), 0)
        assertEquals(setOf("p2"), plan.suggested)
        assertEquals(setOf("p1", "p2"), plan.copy(partners = listOf(item("p1", PAYMENT_RECEIVED, -300), item("p2", PAYMENT_RECEIVED, -700))).suggested)
        assertTrue(plan.copy(partners = listOf(item("p1", PAYMENT_RECEIVED, -300))).suggested.isEmpty())
    }

    @Test fun onlyCreditSalesAndTheirBillsCanBeSettledFromTheMenu() {
        assertTrue(CarryOverRules.canSettleLater(CREDIT_SALE, fromBill = false))
        assertTrue(CarryOverRules.canSettleLater(CREDIT_SALE, fromBill = true))
        assertTrue(CarryOverRules.canSettleLater(PAYMENT_RECEIVED, fromBill = true)) // the part paid on a bill
        (RegisterEntryType.entries - CREDIT_SALE).forEach { assertFalse(it.name, CarryOverRules.canSettleLater(it, fromBill = false)) }
    }

    @Test fun everyEntryHasAPlaceToBeEdited() {
        assertEquals(EditPlace.BILL, editPlace(CREDIT_SALE, fromBill = true))
        assertEquals(EditPlace.ACCOUNT, editPlace(RegisterEntryType.SET_OFF, fromBill = false))
        assertEquals(EditPlace.ACCOUNT, editPlace(RegisterEntryType.OPENING_BALANCE, fromBill = false))
        listOf(CREDIT_SALE, PURCHASE_ON_CREDIT, PAYMENT_RECEIVED, PAYMENT_MADE, DISCOUNT).forEach {
            assertEquals(it.name, EditPlace.HERE, editPlace(it, fromBill = false))
        }
    }

    @Test fun aPaymentIsSettledOnlyAgainstGoodsOfTheSameDay() {
        val pay = SettlePlan(item("p", PAYMENT_RECEIVED, -500), "Ramesh", true, listOf(item("s", CREDIT_SALE, 400)), 0)
        assertFalse(pay.allowed(emptySet()))
        assertFalse(pay.allowed(setOf("s")))
        assertNotNull(settleHint(pay, emptySet()))
        // Goods settled earlier that day cover it.
        assertTrue(pay.copy(settledNetPaise = 100).allowed(setOf("s")))
        assertTrue(pay.copy(settledNetPaise = 500).allowed(emptySet()))
        // Taking the mark off the goods alone would leave the payment settled for nothing.
        val off = SettlePlan(item("s", CREDIT_SALE, 500), "Ramesh", false, listOf(item("p", PAYMENT_RECEIVED, -500)), 0)
        assertFalse(off.allowed(emptySet()))
        assertTrue(off.allowed(setOf("p")))
        assertNull(settleHint(off, setOf("p")))
    }

    @Test fun goodsAndTheirPaymentCountOnceInTheDaysMoney() {
        assertEquals(DailyTotals(1_000, 0), DailyPageLogic.totals(listOf(line(CREDIT_SALE, 1_000, true, "r"), line(PAYMENT_RECEIVED, -1_000, true, "r"))))
        assertEquals(DailyTotals(980, 0), DailyPageLogic.totals(listOf(line(CREDIT_SALE, 1_000, true, "r"), line(PAYMENT_RECEIVED, -980, true, "r"), line(DISCOUNT, -20, true, "r"))))
        // The payment left to carry over is for something else, and other people's entries stay their own.
        assertEquals(
            DailyTotals(1_000 + 400 + 70 + 30, 0),
            DailyPageLogic.totals(
                listOf(
                    line(CREDIT_SALE, 1_000, true, "r"), line(PAYMENT_RECEIVED, -400, false, "r"),
                    line(CREDIT_SALE, 70, true, null), line(CREDIT_SALE, 30, true, null), line(CREDIT_SALE, 9_000, false, "m")
                )
            )
        )
        assertEquals(DailyTotals(0, 500), DailyPageLogic.totals(listOf(line(PURCHASE_ON_CREDIT, 500, true, "g"), line(PAYMENT_MADE, -500, true, "g"))))
    }

    @Test fun aSettledBillKeepsItsAmountsUnlessItBecomesPaid() {
        assertNull(BillEditRules.settledBlock(sameCustomer = true, sameAmounts = true, onCredit = true))
        assertNull(BillEditRules.settledBlock(sameCustomer = true, sameAmounts = false, onCredit = false))
        assertEquals(EditBlock.Settled, BillEditRules.settledBlock(sameCustomer = true, sameAmounts = false, onCredit = true))
        assertEquals(EditBlock.Settled, BillEditRules.settledBlock(sameCustomer = false, sameAmounts = true, onCredit = true))
    }

    @Test fun theReminderComesOnceADayWhileSomethingWaits() {
        assertTrue(CarryOverReminderLogic.shouldRemind(3, false))
        assertFalse(CarryOverReminderLogic.shouldRemind(0, false))
        assertFalse(CarryOverReminderLogic.shouldRemind(3, true))
        assertTrue(CarryOverReminderLogic.timePassed(21 * 60, 21 * 60))
        assertFalse(CarryOverReminderLogic.timePassed(21 * 60 - 1, 21 * 60))
        assertTrue(CarryOverReminderLogic.text(1).startsWith("1 entry is"))
        assertTrue(CarryOverReminderLogic.text(4).startsWith("4 entries are"))
    }
}
