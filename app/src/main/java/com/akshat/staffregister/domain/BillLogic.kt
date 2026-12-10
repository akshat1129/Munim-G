package com.akshat.staffregister.domain

import com.akshat.staffregister.core.formatInr
import com.akshat.staffregister.core.formatInrExact
import com.akshat.staffregister.domain.model.PaymentMode
import com.akshat.staffregister.domain.model.PricingUnit
import java.math.BigDecimal

/** Who a bill is for (scope 9.1). */
sealed interface BillCustomer {
    /** The default: no name on the bill. */
    data object WalkIn : BillCustomer

    /** A saved party of the register. The name is copied onto the bill. */
    data class Party(val partyId: String, val name: String) : BillCustomer

    /** A name typed for this bill only. */
    data class OneOff(val name: String) : BillCustomer
}

/**
 * One line of the cart. The item's name, unit and rate are copies, so a later change to the item
 * never alters a bill. Quantity is in thousandths of the item's unit for packed items (1000 = one
 * piece or pack) and in grams or millilitres for loose items.
 */
data class CartLine(
    val itemId: String?,
    val itemName: String,
    val pricingUnit: PricingUnit,
    val packLabel: String?,
    val ratePaise: Long,
    val quantityMilli: Long,
    val amountPaise: Long,
    /** Entered as an amount ("₹50 worth"): the amount was fixed and the quantity worked out. */
    val byAmount: Boolean = false
)

/** The bill being built. Kept in preferences until it is generated or cleared (scope 9.1). */
data class Cart(
    val customer: BillCustomer = BillCustomer.WalkIn,
    val lines: List<CartLine> = emptyList(),
    val discountPaise: Long = 0
) {
    val isEmpty: Boolean get() = lines.isEmpty() && customer == BillCustomer.WalkIn && discountPaise == 0L
}

data class BillTotals(val subtotalPaise: Long, val discountPaise: Long, val roundOffPaise: Long, val totalPaise: Long)

/**
 * How a bill is settled when it is generated (scope 9.3). Credit and Part paid need a saved
 * customer: the unpaid part becomes a Credit sale in that customer's register (scope 11).
 */
sealed interface BillPayment {
    /** Paid in full at the counter. */
    data class Full(val mode: PaymentMode) : BillPayment

    /** Nothing paid now: the whole total goes on credit. */
    data object Credit : BillPayment

    /** [paidPaise] paid now by [mode]; the rest goes on credit. */
    data class PartPaid(val paidPaise: Long, val mode: PaymentMode) : BillPayment
}

/** Why a payment cannot be used for the bill. */
enum class PaymentError { NEEDS_SAVED_CUSTOMER, PAID_MISSING, PAID_NOT_LESS_THAN_TOTAL }

/** What the line form holds when Add is pressed. */
data class LineInput(
    val itemId: String?,
    val itemName: String,
    val pricingUnit: PricingUnit,
    val packLabel: String?,
    val ratePaise: Long?,
    val byAmount: Boolean,
    val quantityMilli: Long?,
    val amountPaise: Long?
)

enum class LineError { RATE_MISSING, QUANTITY_MISSING, AMOUNT_MISSING, TOO_SMALL, TOO_LARGE, WHOLE_COUNT }

enum class CartError { EMPTY, NAME_MISSING, DISCOUNT_TOO_LARGE, TOTAL_ZERO }

/** The calculation rules of scope 9.2. Whole paise and whole grams only; no floating point. */
object BillMath {
    /** Highest rate accepted on a line: ₹1 crore. */
    const val MAX_RATE_PAISE = 1_000_000_000L

    /** Highest quantity on a line: 100,000 of the unit (100 tonnes, or 100,000 pieces). */
    const val MAX_QUANTITY_MILLI = 100_000_000L

    /** Quick quantities offered for loose items: 100 g, 250 g, 500 g, 1 kg (or ml / litre). */
    val QUICK_QUANTITIES = listOf(100L, 250L, 500L, 1000L)

    /** How many thousandths make the quantity the rate is for: 1000 g in a kg, 100 g for "per 100 g". */
    fun unitMilli(unit: PricingUnit): Long = if (unit == PricingUnit.HUNDRED_GRAM) 100L else 1000L

    /** a ÷ b rounded half-up, for a ≥ 0 and b > 0. */
    fun divHalfUp(a: Long, b: Long): Long = (2 * a + b) / (2 * b)

    /** Line amount = rate × quantity, rounded half-up to the paisa. 250 g at ₹120/kg -> ₹30.00. */
    fun lineAmount(ratePaise: Long, quantityMilli: Long, unit: PricingUnit): Long =
        divHalfUp(ratePaise * quantityMilli, unitMilli(unit))

    /** Quantity for an amount, rounded to the gram or ml. ₹50 at ₹120/kg -> 417 g. */
    fun quantityForAmount(amountPaise: Long, ratePaise: Long, unit: PricingUnit): Long =
        divHalfUp(amountPaise * unitMilli(unit), ratePaise)

    /** Rounded half-up to the nearest rupee, for amounts ≥ 0. */
    fun roundToRupee(paise: Long): Long = divHalfUp(paise, 100) * 100

    /** Subtotal, discount, round-off and total. Total = subtotal − discount, rounded to the rupee. */
    fun totals(lines: List<CartLine>, discountPaise: Long): BillTotals {
        val subtotal = lines.sumOf { it.amountPaise }
        val net = subtotal - discountPaise
        val total = if (net > 0) roundToRupee(net) else 0L
        return BillTotals(subtotal, discountPaise, total - net, total)
    }

    /** Builds the cart line, or says what is wrong with the input. */
    fun buildLine(input: LineInput): Pair<CartLine?, LineError?> {
        val rate = input.ratePaise
        if (rate == null || rate <= 0) return null to LineError.RATE_MISSING
        if (rate > MAX_RATE_PAISE) return null to LineError.TOO_LARGE
        val unit = input.pricingUnit
        val byAmount = input.byAmount && unit.isLoose
        val quantity: Long
        val amount: Long
        if (byAmount) {
            val a = input.amountPaise
            if (a == null || a <= 0) return null to LineError.AMOUNT_MISSING
            if (a > MAX_RATE_PAISE * 100) return null to LineError.TOO_LARGE
            quantity = quantityForAmount(a, rate, unit)
            amount = a
        } else {
            val q = input.quantityMilli
            if (q == null || q <= 0) return null to LineError.QUANTITY_MISSING
            if (!unit.isLoose && q % 1000 != 0L) return null to LineError.WHOLE_COUNT
            quantity = q
            amount = if (q > MAX_QUANTITY_MILLI) 0 else lineAmount(rate, q, unit)
        }
        if (quantity > MAX_QUANTITY_MILLI) return null to LineError.TOO_LARGE
        if (quantity <= 0 || amount <= 0) return null to LineError.TOO_SMALL
        val line = CartLine(
            itemId = input.itemId,
            itemName = input.itemName.trim(),
            pricingUnit = unit,
            packLabel = input.packLabel,
            ratePaise = rate,
            quantityMilli = quantity,
            amountPaise = amount,
            byAmount = byAmount
        )
        return line to null
    }

    /**
     * Parses a typed quantity, e.g. "2.5" with [milliPerUnit] 1000 (kg) -> 2500, or "417" with 1 (g)
     * -> 417. Null when it is not a number, has more decimals than the unit allows, or is zero.
     */
    fun parseQuantity(text: String, milliPerUnit: Long): Long? {
        val s = text.trim().replace(",", "")
        if (!Regex("""\d+(\.\d+)?|\.\d+""").matches(s)) return null
        return try {
            val v = BigDecimal(s).multiply(BigDecimal(milliPerUnit)).stripTrailingZeros()
            if (v.scale() > 0) null else v.longValueExact().takeIf { it > 0 }
        } catch (e: ArithmeticException) {
            null
        }
    }

    /**
     * Can [payment] settle a bill of [totalPaise] for [customer]? Null when it can. Credit and Part
     * paid need a saved customer; a part payment must be above zero and below the total.
     */
    /**
     * The change to hand back when the customer pays [givenPaise] in cash for a bill of [totalPaise]
     * (Phase S3, on screen only; nothing is saved). Negative when the cash given is short; null when
     * nothing has been typed.
     */
    fun cashChange(totalPaise: Long, givenPaise: Long?): Long? = givenPaise?.let { it - totalPaise }

    fun paymentError(customer: BillCustomer, payment: BillPayment, totalPaise: Long): PaymentError? = when (payment) {
        is BillPayment.Full -> null
        BillPayment.Credit -> if (customer is BillCustomer.Party) null else PaymentError.NEEDS_SAVED_CUSTOMER
        is BillPayment.PartPaid -> when {
            customer !is BillCustomer.Party -> PaymentError.NEEDS_SAVED_CUSTOMER
            payment.paidPaise <= 0 -> PaymentError.PAID_MISSING
            payment.paidPaise >= totalPaise -> PaymentError.PAID_NOT_LESS_THAN_TOTAL
            else -> null
        }
    }

    /** Paid now and left on credit, in paise. */
    fun split(payment: BillPayment, totalPaise: Long): Pair<Long, Long> = when (payment) {
        is BillPayment.Full -> totalPaise to 0L
        BillPayment.Credit -> 0L to totalPaise
        is BillPayment.PartPaid -> payment.paidPaise to (totalPaise - payment.paidPaise)
    }

    /** Can the cart be generated as a bill? Null when it can. */
    fun cartError(cart: Cart): CartError? {
        if (cart.lines.isEmpty()) return CartError.EMPTY
        val c = cart.customer
        if (c is BillCustomer.OneOff && c.name.isBlank()) return CartError.NAME_MISSING
        val t = totals(cart.lines, cart.discountPaise)
        if (cart.discountPaise < 0 || cart.discountPaise >= t.subtotalPaise) return CartError.DISCOUNT_TOO_LARGE
        if (t.totalPaise <= 0) return CartError.TOTAL_ZERO
        return null
    }

    /**
     * Adds a line. Adding a packed item already in the cart at the same rate adds to its count
     * instead of making a second line; loose items always get a line of their own.
     */
    fun add(cart: Cart, line: CartLine): Cart {
        if (!line.pricingUnit.isLoose && line.itemId != null) {
            val i = cart.lines.indexOfFirst {
                it.itemId == line.itemId && it.ratePaise == line.ratePaise && it.pricingUnit == line.pricingUnit
            }
            if (i >= 0) {
                val old = cart.lines[i]
                val q = old.quantityMilli + line.quantityMilli
                if (q <= MAX_QUANTITY_MILLI) {
                    val merged = old.copy(quantityMilli = q, amountPaise = lineAmount(old.ratePaise, q, old.pricingUnit))
                    return cart.copy(lines = cart.lines.toMutableList().also { it[i] = merged })
                }
            }
        }
        return cart.copy(lines = cart.lines + line)
    }

    fun replace(cart: Cart, index: Int, line: CartLine): Cart =
        if (index !in cart.lines.indices) cart else cart.copy(lines = cart.lines.toMutableList().also { it[index] = line })

    fun remove(cart: Cart, index: Int): Cart =
        if (index !in cart.lines.indices) cart else cart.copy(lines = cart.lines.toMutableList().also { it.removeAt(index) })

    /** Puts a removed line back where it was (Undo). */
    fun reinsert(cart: Cart, index: Int, line: CartLine): Cart =
        cart.copy(lines = cart.lines.toMutableList().also { it.add(index.coerceIn(0, it.size), line) })
}

/** How quantities and rates are written on the cart and the bill. */
object BillLabels {
    /**
     * The rubber stamp on a freshly generated bill (Phase U1): "PAID · CASH" or "PAID · UPI" when
     * paid in full, "ON CREDIT" when nothing was paid, "PART PAID" otherwise.
     */
    fun stamp(paidMode: PaymentMode?, paidPaise: Long, creditPaise: Long): String = when {
        creditPaise <= 0 && paidMode != null -> "PAID · " + paidMode.name
        paidPaise <= 0 -> "ON CREDIT"
        else -> "PART PAID"
    }

    /** Thousandths as a plain decimal: 2500 -> "2.5", 1000 -> "1", 1417 -> "1.417". */
    fun decimal(milli: Long): String = BigDecimal(milli).movePointLeft(3).stripTrailingZeros().toPlainString()

    /** "250 g", "2.5 kg", "500 ml", "1.5 litre", "3 pc", "2 bag". */
    fun quantity(quantityMilli: Long, unit: PricingUnit, packLabel: String?): String = when (unit) {
        PricingUnit.KG, PricingUnit.HUNDRED_GRAM ->
            if (quantityMilli < 1000) "$quantityMilli g" else decimal(quantityMilli) + " kg"
        PricingUnit.LITRE -> if (quantityMilli < 1000) "$quantityMilli ml" else decimal(quantityMilli) + " litre"
        PricingUnit.PIECE -> decimal(quantityMilli) + " pc"
        PricingUnit.PACK -> decimal(quantityMilli) + " " + (packLabel?.takeIf { it.isNotBlank() } ?: "pack")
    }

    /** The rate as printed after "×": "₹44.00", or "₹12.00/100 g" for items priced per 100 g. */
    fun rate(ratePaise: Long, unit: PricingUnit): String =
        formatInrExact(ratePaise) + if (unit == PricingUnit.HUNDRED_GRAM) "/100 g" else ""

    /** "2.5 kg × ₹44.00". */
    fun lineDetail(line: CartLine): String =
        quantity(line.quantityMilli, line.pricingUnit, line.packLabel) + " × " + rate(line.ratePaise, line.pricingUnit)

    /** Quick-quantity button text: "100 g", "1 kg", "250 ml", "1 litre". */
    fun quick(quantityMilli: Long, unit: PricingUnit): String = quantity(quantityMilli, unit, null)

    fun customerName(customer: BillCustomer): String? = when (customer) {
        BillCustomer.WalkIn -> null
        is BillCustomer.Party -> customer.name
        is BillCustomer.OneOff -> customer.name.trim()
    }

    fun paymentLabel(mode: PaymentMode): String = when (mode) {
        PaymentMode.CASH -> "Cash"
        PaymentMode.UPI -> "UPI"
    }

    /** How a saved bill was settled, for lists: "Cash", "UPI", "Credit", "Part paid (Cash)". */
    fun settlement(paidMode: PaymentMode?, creditPaise: Long): String = when {
        creditPaise <= 0 -> paidMode?.let(::paymentLabel) ?: ""
        paidMode == null -> "Credit"
        else -> "Part paid (" + paymentLabel(paidMode) + ")"
    }

    /** The note on the register entries a credit bill makes (scope 11). */
    fun registerNote(number: Int): String = "Bill #$number"

    /** A message for a [PaymentError]. */
    fun paymentError(error: PaymentError): String = when (error) {
        PaymentError.NEEDS_SAVED_CUSTOMER -> "Credit needs a saved customer. Choose or add one."
        PaymentError.PAID_MISSING -> "Enter the amount paid now."
        PaymentError.PAID_NOT_LESS_THAN_TOTAL -> "The amount paid must be less than the total. For the full amount use Cash or UPI."
    }

    /** Round-off with its sign: "+₹0.50", "-₹0.40", "₹0.00". */
    fun roundOff(paise: Long): String = if (paise > 0) "+" + formatInrExact(paise) else formatInrExact(paise)
}

/** A saved bill as it is shown and printed. */
data class BillDoc(
    val number: Int,
    val date: String,
    /** "4:32 PM": worked out from the bill's time by the caller. */
    val time: String,
    val customerName: String?,
    val lines: List<CartLine>,
    val totals: BillTotals,
    val paidMode: PaymentMode?,
    val paidPaise: Long,
    val cancelled: Boolean,
    /** The part left on credit (Phase B4). */
    val creditPaise: Long = 0,
    /** When the bill was last edited, e.g. "6 Dec, 4:40 PM" (Phase B5); null if never edited. */
    val edited: String? = null
)

/**
 * The bill laid out in fixed-width lines (scope 10.2). The same lines are drawn on the screen, in the
 * gallery image and on the printer, so all three always match.
 */
object BillLayout {
    /** Characters per line on 58 mm paper. */
    const val WIDTH_58MM = 32

    /** The bill with its styles: the shop's header and footer around it when [shop] is given. */
    fun lines(doc: BillDoc, shop: ShopDetails?, width: Int = WIDTH_58MM, dateLabel: (String) -> String): List<PrintLine> {
        val out = mutableListOf<PrintLine>()
        fun plain(texts: List<String>) = texts.forEach { out += PrintLine(it) }
        out += BillPrint.header(shop, width)
        if (doc.cancelled) out += PrintLine(center("*** CANCELLED ***", width), PrintStyle.BOLD)
        plain(spread("Bill #${doc.number}", dateLabel(doc.date), width))
        // An edited bill says so, so a reprint never passes for the first copy (scope 9.5).
        doc.edited?.let { plain(wrap("Edited $it", width)) }
        plain(spread("Customer: " + (doc.customerName ?: "Walk-in"), doc.time, width))
        out += BillPrint.rule(width)
        doc.lines.forEach { line ->
            plain(wrap(line.itemName, width))
            plain(spread("  " + BillLabels.lineDetail(line), formatInrExact(line.amountPaise), width))
        }
        out += BillPrint.rule(width)
        val t = doc.totals
        plain(spread("Subtotal", formatInrExact(t.subtotalPaise), width))
        if (t.discountPaise > 0) plain(spread("Discount", "-" + formatInrExact(t.discountPaise), width))
        plain(spread("Round-off", BillLabels.roundOff(t.roundOffPaise), width))
        // The total in double-size letters, so it is the first thing read.
        spread("TOTAL", formatInr(t.totalPaise), width / 2).forEach { out += PrintLine(it, PrintStyle.LARGE) }
        doc.paidMode?.let { plain(wrap("Paid: " + BillLabels.paymentLabel(it) + " " + formatInr(doc.paidPaise), width)) }
        if (doc.creditPaise > 0) plain(wrap("On credit: " + formatInr(doc.creditPaise), width))
        out += BillPrint.footer(shop, width)
        return out
    }

    /** The same lines as plain text. */
    fun render(doc: BillDoc, width: Int = WIDTH_58MM, shop: ShopDetails? = null, dateLabel: (String) -> String): List<String> =
        lines(doc, shop, width, dateLabel).map { it.text }

    /** [left] and [right] on one line with spaces between; on two lines when they do not fit. */
    fun spread(left: String, right: String, width: Int): List<String> {
        val gap = width - left.length - right.length
        return if (gap >= 1) listOf(left + " ".repeat(gap) + right)
        else wrap(left, width) + listOf(right.padStart(width))
    }

    private fun center(text: String, width: Int): String = " ".repeat(((width - text.length) / 2).coerceAtLeast(0)) + text

    /** Word-wraps [text] to [width]; a word longer than the line is cut. */
    fun wrap(text: String, width: Int): List<String> {
        val lines = mutableListOf<String>()
        var current = ""
        text.trim().split(Regex("\\s+")).forEach { word ->
            var w = word
            while (w.length > width) {
                if (current.isNotEmpty()) { lines += current; current = "" }
                lines += w.take(width); w = w.drop(width)
            }
            current = when {
                current.isEmpty() -> w
                current.length + 1 + w.length <= width -> "$current $w"
                else -> { lines += current; w }
            }
        }
        if (current.isNotEmpty() || lines.isEmpty()) lines += current
        return lines
    }
}

/** The Bills tab's search (scope 9.4): by customer name, or by number ("128" or "#128"). */
object BillSearch {
    fun matches(number: Int, customerName: String?, query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        val digits = q.removePrefix("#").trim()
        if (digits.isNotEmpty() && digits.all { it.isDigit() }) return digits.toIntOrNull() == number
        val name = CatalogueRules.normalizeName(customerName ?: "walk-in")
        return CatalogueSearch.words(q).all { name.contains(it) }
    }
}
