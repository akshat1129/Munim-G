package com.akshat.staffregister.ui.billing

import com.akshat.staffregister.domain.BillMath
import com.akshat.staffregister.domain.Cart
import com.akshat.staffregister.domain.CartLine
import com.akshat.staffregister.domain.model.PricingUnit
import org.junit.Assert.assertEquals
import org.junit.Test

/** Phase S2: cart rows keep their key while they stay in the cart. */
class CartLineKeysTest {
    private var next = 100L
    private fun keys(old: List<CartLine>, oldKeys: List<Long>, new: List<CartLine>) = CartLineKeys.next(old, oldKeys, new) { next++ }

    private fun line(name: String, item: String? = name) = CartLine(item, name, PricingUnit.PACK, "pc", 1_000, 1_000, 1_000)

    @Test fun removingALineKeepsTheKeysOfTheLinesBelow() {
        val a = line("A"); val b = line("B"); val c = line("C")
        assertEquals(listOf(1L, 3L), keys(listOf(a, b, c), listOf(1, 2, 3), listOf(a, c)))
    }

    @Test fun anAddedLineGetsANewKey() {
        val a = line("A"); val b = line("B")
        assertEquals(listOf(1L, 100L), keys(listOf(a), listOf(1), listOf(a, b)))
    }

    @Test fun aLineChangedInPlaceKeepsItsKey() {
        val cart = Cart(lines = listOf(line("A"), line("B")))
        val edited = BillMath.replace(cart, 1, line("B").copy(quantityMilli = 3_000, amountPaise = 3_000))
        assertEquals(listOf(1L, 2L), keys(cart.lines, listOf(1, 2), edited.lines))
        // A second pack of an item already in the cart adds to its line, which keeps its key.
        val merged = BillMath.add(cart, line("A"))
        assertEquals(listOf(1L, 2L), keys(cart.lines, listOf(1, 2), merged.lines))
    }

    @Test fun twoIdenticalLinesStillGetTwoKeys() {
        val a1 = line("Rice", null); val a2 = line("Rice", null)
        assertEquals(listOf(1L, 3L), keys(listOf(a1, line("B"), a2), listOf(1, 2, 3), listOf(a1, a2)))
    }
}
