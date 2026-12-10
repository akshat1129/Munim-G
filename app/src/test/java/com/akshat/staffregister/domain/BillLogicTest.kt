package com.akshat.staffregister.domain

import com.akshat.staffregister.core.formatInrExact
import com.akshat.staffregister.domain.model.PaymentMode
import com.akshat.staffregister.domain.model.PricingUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BillLogicTest {

    private fun input(
        unit: PricingUnit = PricingUnit.KG,
        rate: Long? = 12_000,
        q: Long? = null,
        amount: Long? = null,
        byAmount: Boolean = false,
        id: String? = "sugar",
        label: String? = null
    ) = LineInput(id, "Sugar (loose)", unit, label, rate, byAmount, q, amount)

    private fun line(unit: PricingUnit, rate: Long, q: Long, id: String? = "x", label: String? = null): CartLine =
        BillMath.buildLine(LineInput(id, "Item $id", unit, label, rate, false, q, null)).first!!

    // ----- scope 14.2 -----

    @Test
    fun looseByQuantity_250gAt120PerKg_is30Rupees() {
        val (line, error) = BillMath.buildLine(input(q = 250))
        assertNull(error)
        assertEquals(3_000L, line!!.amountPaise)
        assertEquals(250L, line.quantityMilli)
    }

    @Test
    fun looseByAmount_50RupeesAt120PerKg_is417gAndAmountStays() {
        val (line, error) = BillMath.buildLine(input(amount = 5_000, byAmount = true))
        assertNull(error)
        assertEquals(417L, line!!.quantityMilli)
        assertEquals(5_000L, line.amountPaise)
        assertTrue(line.byAmount)
    }

    @Test
    fun roundOff_subtotal1234_50_totals1235WithPlus50Paise() {
        val lines = listOf(line(PricingUnit.PIECE, 123_450, 1000))
        val t = BillMath.totals(lines, 0)
        assertEquals(123_450L, t.subtotalPaise)
        assertEquals(123_500L, t.totalPaise)
        assertEquals(50L, t.roundOffPaise)
        assertEquals("+₹0.50", BillLabels.roundOff(t.roundOffPaise))
    }

    // ----- maths -----

    @Test
    fun amountsRoundHalfUpToThePaisa() {
        // 333 g at ₹10.01/kg = 333.333 paise -> 333; 1 g at ₹5/kg = 0.5 paise -> 1
        assertEquals(333L, BillMath.lineAmount(1_001, 333, PricingUnit.KG))
        assertEquals(1L, BillMath.lineAmount(500, 1, PricingUnit.KG))
        // per 100 g: 250 g at ₹12 per 100 g = ₹30
        assertEquals(3_000L, BillMath.lineAmount(1_200, 250, PricingUnit.HUNDRED_GRAM))
        // packed: 3 bags at ₹1,150
        assertEquals(345_000L, BillMath.lineAmount(115_000, 3_000, PricingUnit.PACK))
    }

    @Test
    fun totalSubtractsDiscountThenRoundsBothWays() {
        val lines = listOf(line(PricingUnit.KG, 4_400, 2_500), line(PricingUnit.PACK, 115_000, 1_000, id = "rice", label = "bag"))
        val t = BillMath.totals(lines, 1_000)
        assertEquals(126_000L, t.subtotalPaise)
        assertEquals(125_000L, t.totalPaise)
        assertEquals(0L, t.roundOffPaise)

        val down = BillMath.totals(listOf(line(PricingUnit.PIECE, 123_440, 1000)), 0)
        assertEquals(123_400L, down.totalPaise)
        assertEquals(-40L, down.roundOffPaise)
        assertEquals("-₹0.40", BillLabels.roundOff(down.roundOffPaise))
    }

    @Test
    fun lineErrors() {
        assertEquals(LineError.RATE_MISSING, BillMath.buildLine(input(rate = null, q = 250)).second)
        assertEquals(LineError.RATE_MISSING, BillMath.buildLine(input(rate = 0, q = 250)).second)
        assertEquals(LineError.QUANTITY_MISSING, BillMath.buildLine(input(q = null)).second)
        assertEquals(LineError.AMOUNT_MISSING, BillMath.buildLine(input(byAmount = true)).second)
        // ₹0.01 worth of a ₹120/kg item is 0.08 g: too small to weigh
        assertEquals(LineError.TOO_SMALL, BillMath.buildLine(input(amount = 1, byAmount = true)).second)
        assertEquals(LineError.WHOLE_COUNT, BillMath.buildLine(input(unit = PricingUnit.PIECE, q = 1_500)).second)
        assertEquals(LineError.TOO_LARGE, BillMath.buildLine(input(q = BillMath.MAX_QUANTITY_MILLI + 1)).second)
    }

    @Test
    fun packedItemsIgnoreByAmount() {
        val (line, _) = BillMath.buildLine(input(unit = PricingUnit.PACK, rate = 115_000, q = 2_000, amount = 5_000, byAmount = true, label = "bag"))
        assertFalse(line!!.byAmount)
        assertEquals(230_000L, line.amountPaise)
    }

    @Test
    fun parseQuantity() {
        assertEquals(2_500L, BillMath.parseQuantity("2.5", 1000))
        assertEquals(417L, BillMath.parseQuantity("417", 1))
        assertEquals(250L, BillMath.parseQuantity(".25", 1000))
        assertEquals(3_000L, BillMath.parseQuantity("3", 1000))
        assertNull(BillMath.parseQuantity("2.5", 1))       // half a gram
        assertNull(BillMath.parseQuantity("1.2345", 1000)) // finer than a gram
        assertNull(BillMath.parseQuantity("0", 1000))
        assertNull(BillMath.parseQuantity("abc", 1000))
        assertNull(BillMath.parseQuantity("", 1000))
    }

    // ----- cart -----

    @Test
    fun addingTheSamePackedItemAddsToItsCount() {
        val bag = line(PricingUnit.PACK, 115_000, 1_000, id = "rice", label = "bag")
        var cart = BillMath.add(Cart(), bag)
        cart = BillMath.add(cart, bag.copy(quantityMilli = 2_000, amountPaise = 230_000))
        assertEquals(1, cart.lines.size)
        assertEquals(3_000L, cart.lines[0].quantityMilli)
        assertEquals(345_000L, cart.lines[0].amountPaise)
        // at another rate it is a separate line
        cart = BillMath.add(cart, line(PricingUnit.PACK, 110_000, 1_000, id = "rice", label = "bag"))
        assertEquals(2, cart.lines.size)
    }

    @Test
    fun looseItemsAlwaysGetTheirOwnLine() {
        val sugar = line(PricingUnit.KG, 4_400, 500, id = "sugar")
        val cart = BillMath.add(BillMath.add(Cart(), sugar), sugar)
        assertEquals(2, cart.lines.size)
    }

    @Test
    fun removeAndReinsertRestoresTheOrder() {
        val a = line(PricingUnit.KG, 100, 1000, id = "a")
        val b = line(PricingUnit.KG, 100, 1000, id = "b")
        val c = line(PricingUnit.KG, 100, 1000, id = "c")
        val cart = Cart(lines = listOf(a, b, c))
        val removed = BillMath.remove(cart, 1)
        assertEquals(listOf(a, c), removed.lines)
        assertEquals(listOf(a, b, c), BillMath.reinsert(removed, 1, b).lines)
        assertEquals(cart, BillMath.remove(cart, 7))
    }

    @Test
    fun cartErrors() {
        val one = line(PricingUnit.PIECE, 1_000, 1_000)
        assertEquals(CartError.EMPTY, BillMath.cartError(Cart()))
        assertEquals(CartError.NAME_MISSING, BillMath.cartError(Cart(BillCustomer.OneOff("  "), listOf(one))))
        assertEquals(CartError.DISCOUNT_TOO_LARGE, BillMath.cartError(Cart(lines = listOf(one), discountPaise = 1_000)))
        assertEquals(CartError.DISCOUNT_TOO_LARGE, BillMath.cartError(Cart(lines = listOf(one), discountPaise = -1)))
        // ₹0.40 of goods rounds to a ₹0 bill
        assertEquals(CartError.TOTAL_ZERO, BillMath.cartError(Cart(lines = listOf(line(PricingUnit.PIECE, 40, 1_000)))))
        assertNull(BillMath.cartError(Cart(BillCustomer.OneOff("Mohan"), listOf(one), discountPaise = 500)))
    }

    @Test
    fun cartIsEmptyOnlyWithNothingChosen() {
        assertTrue(Cart().isEmpty)
        assertFalse(Cart(customer = BillCustomer.OneOff("Mohan")).isEmpty)
        assertFalse(Cart(lines = listOf(line(PricingUnit.PIECE, 1_000, 1_000))).isEmpty)
    }

    // ----- labels and layout -----

    @Test
    fun quantityLabels() {
        assertEquals("250 g", BillLabels.quantity(250, PricingUnit.KG, null))
        assertEquals("2.5 kg", BillLabels.quantity(2_500, PricingUnit.KG, null))
        assertEquals("1 kg", BillLabels.quantity(1_000, PricingUnit.HUNDRED_GRAM, null))
        assertEquals("500 ml", BillLabels.quantity(500, PricingUnit.LITRE, null))
        assertEquals("1.5 litre", BillLabels.quantity(1_500, PricingUnit.LITRE, null))
        assertEquals("3 pc", BillLabels.quantity(3_000, PricingUnit.PIECE, null))
        assertEquals("1 bag", BillLabels.quantity(1_000, PricingUnit.PACK, "bag"))
        assertEquals("₹12.00/100 g", BillLabels.rate(1_200, PricingUnit.HUNDRED_GRAM))
        assertEquals("₹1,150.00", formatInrExact(115_000))
    }

    @Test
    fun layoutMatchesTheScopeExample() {
        val sugar = line(PricingUnit.KG, 4_400, 2_500, id = "s").copy(itemName = "Sugar (loose)")
        val rice = line(PricingUnit.PACK, 115_000, 1_000, id = "r", label = "bag").copy(itemName = "Rice 25 kg bag")
        val doc = BillDoc(
            number = 128, date = "2026-12-05", time = "4:32 PM", customerName = "Ramesh Kumar",
            lines = listOf(sugar, rice), totals = BillMath.totals(listOf(sugar, rice), 1_000),
            paidMode = PaymentMode.CASH, paidPaise = 125_000, cancelled = false
        )
        val text = BillLayout.render(doc) { "Fri, 5 Dec 2026" }
        val expected = listOf(
            "Bill #128        Fri, 5 Dec 2026",
            "Customer: Ramesh Kumar   4:32 PM",
            "--------------------------------",
            "Sugar (loose)",
            "  2.5 kg × ₹44.00        ₹110.00",
            "Rice 25 kg bag",
            "  1 bag × ₹1,150.00    ₹1,150.00",
            "--------------------------------",
            "Subtotal               ₹1,260.00",
            "Discount                 -₹10.00",
            "Round-off                  ₹0.00",
            "TOTAL     ₹1,250",
            "Paid: Cash ₹1,250"
        )
        assertEquals(expected, text)
        text.forEach { assertTrue(it, it.length <= BillLayout.WIDTH_58MM) }
    }

    @Test
    fun layoutWrapsLongNamesAndMarksCancelledBills() {
        val long = line(PricingUnit.PIECE, 2_000, 1_000).copy(itemName = "Extra long premium basmati rice special pack")
        val doc = BillDoc(3, "2026-12-05", "9:05 AM", null, listOf(long), BillMath.totals(listOf(long), 0), PaymentMode.UPI, 2_000, true)
        val text = BillLayout.render(doc) { "Sat, 5 Dec 2026" }
        assertTrue(text[0].contains("CANCELLED"))
        assertTrue(text.any { it.startsWith("Customer: Walk-in") })
        assertTrue(text.contains("Extra long premium basmati rice"))
        assertTrue(text.contains("special pack"))
        assertEquals("Paid: UPI ₹20", text.last())
        text.forEach { assertTrue(it, it.length <= BillLayout.WIDTH_58MM) }
        // a pair too wide for one line goes on two
        assertEquals(listOf("Customer: Someone With A Very", "Long Name", "    4:32 PM".padStart(32)),
            BillLayout.spread("Customer: Someone With A Very Long Name", "4:32 PM", 32))
    }

    @Test
    fun searchByNameOrNumber() {
        assertTrue(BillSearch.matches(128, "Ramesh Kumar", "ram"))
        assertTrue(BillSearch.matches(128, "Ramesh Kumar", "kumar ramesh"))
        assertTrue(BillSearch.matches(128, null, "walk"))
        assertTrue(BillSearch.matches(128, "Ramesh", "#128"))
        assertTrue(BillSearch.matches(128, "Ramesh", "128"))
        assertFalse(BillSearch.matches(12, "Ramesh", "128"))
        assertFalse(BillSearch.matches(128, "Mohan", "ram"))
        assertTrue(BillSearch.matches(1, "Mohan", "  "))
    }

    // ----- Phase B4: Credit and Part paid -----

    private val ramesh = BillCustomer.Party("p1", "Ramesh Kumar")

    @Test
    fun creditAndPartPaidNeedASavedCustomer() {
        assertNull(BillMath.paymentError(BillCustomer.WalkIn, BillPayment.Full(PaymentMode.CASH), 125_000))
        assertEquals(PaymentError.NEEDS_SAVED_CUSTOMER, BillMath.paymentError(BillCustomer.WalkIn, BillPayment.Credit, 125_000))
        assertEquals(PaymentError.NEEDS_SAVED_CUSTOMER, BillMath.paymentError(BillCustomer.OneOff("Mohan"), BillPayment.Credit, 125_000))
        assertEquals(
            PaymentError.NEEDS_SAVED_CUSTOMER,
            BillMath.paymentError(BillCustomer.OneOff("Mohan"), BillPayment.PartPaid(100_000, PaymentMode.CASH), 125_000)
        )
        assertNull(BillMath.paymentError(ramesh, BillPayment.Credit, 125_000))
    }

    @Test
    fun aPartPaymentIsAboveZeroAndBelowTheTotal() {
        fun err(paid: Long) = BillMath.paymentError(ramesh, BillPayment.PartPaid(paid, PaymentMode.UPI), 125_000)
        assertEquals(PaymentError.PAID_MISSING, err(0))
        assertEquals(PaymentError.PAID_NOT_LESS_THAN_TOTAL, err(125_000))
        assertEquals(PaymentError.PAID_NOT_LESS_THAN_TOTAL, err(130_000))
        assertNull(err(100_000))
        assertNull(err(1))
        assertNull(err(124_999))
    }

    @Test
    fun paymentsSplitIntoPaidNowAndOnCredit() {
        assertEquals(125_000L to 0L, BillMath.split(BillPayment.Full(PaymentMode.CASH), 125_000))
        assertEquals(0L to 125_000L, BillMath.split(BillPayment.Credit, 125_000))
        assertEquals(100_000L to 25_000L, BillMath.split(BillPayment.PartPaid(100_000, PaymentMode.CASH), 125_000))
    }

    @Test
    fun billListsSayHowEachBillWasSettled() {
        assertEquals("Cash", BillLabels.settlement(PaymentMode.CASH, 0))
        assertEquals("UPI", BillLabels.settlement(PaymentMode.UPI, 0))
        assertEquals("Credit", BillLabels.settlement(null, 125_000))
        assertEquals("Part paid (Cash)", BillLabels.settlement(PaymentMode.CASH, 25_000))
        assertEquals("Part paid (UPI)", BillLabels.settlement(PaymentMode.UPI, 25_000))
        assertEquals("Bill #128", BillLabels.registerNote(128))
    }

    private fun scopeDoc(paidMode: PaymentMode?, paid: Long, credit: Long): BillDoc {
        val sugar = line(PricingUnit.KG, 4_400, 2_500, id = "s").copy(itemName = "Sugar (loose)")
        val rice = line(PricingUnit.PACK, 115_000, 1_000, id = "r", label = "bag").copy(itemName = "Rice 25 kg bag")
        return BillDoc(
            number = 128, date = "2026-12-05", time = "4:32 PM", customerName = "Ramesh Kumar",
            lines = listOf(sugar, rice), totals = BillMath.totals(listOf(sugar, rice), 1_000),
            paidMode = paidMode, paidPaise = paid, cancelled = false, creditPaise = credit
        )
    }

    @Test
    fun aCreditBillSaysItIsOnCredit() {
        val text = BillLayout.render(scopeDoc(null, 0, 125_000)) { "Fri, 5 Dec 2026" }
        assertEquals(listOf("TOTAL     ₹1,250", "On credit: ₹1,250"), text.takeLast(2))
        assertFalse(text.any { it.startsWith("Paid:") })
    }

    @Test
    fun aPartPaidBillShowsBothParts() {
        val text = BillLayout.render(scopeDoc(PaymentMode.CASH, 100_000, 25_000)) { "Fri, 5 Dec 2026" }
        assertEquals(listOf("TOTAL     ₹1,250", "Paid: Cash ₹1,000", "On credit: ₹250"), text.takeLast(3))
        text.forEach { assertTrue(it, it.length <= BillLayout.WIDTH_58MM) }
    }

    @Test fun cashGivenShowsTheChangeToReturn() {
        // Phase S3: on screen only. ₹1,250 bill.
        assertEquals(75_000L, BillMath.cashChange(125_000, 200_000)) // ₹2,000 given → ₹750 back
        assertEquals(0L, BillMath.cashChange(125_000, 125_000))
        assertEquals(-25_000L, BillMath.cashChange(125_000, 100_000)) // ₹250 short
        assertNull(BillMath.cashChange(125_000, null))
    }
}
