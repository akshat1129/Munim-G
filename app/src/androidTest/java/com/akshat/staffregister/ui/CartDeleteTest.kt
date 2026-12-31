package com.akshat.staffregister.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.akshat.staffregister.StaffApp
import com.akshat.staffregister.domain.Cart
import com.akshat.staffregister.domain.CartLine
import com.akshat.staffregister.domain.model.PricingUnit
import com.akshat.staffregister.ui.billing.BillingScreen
import com.akshat.staffregister.ui.theme.StaffTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Start on Billing > New bill. Resolve gestures inside the named row, independent of screen size. */
@RunWith(AndroidJUnit4::class)
class CartDeleteTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store get() = (context.applicationContext as StaffApp).container.cartStore
    private var original: Cart? = null

    // Each action resolves a fresh node. Row indices change on deletion and while Undo runs.
    private fun row(name: String) = compose.onNodeWithText(name)
    private fun reveal(name: String) {
        row(name).performTouchInput { swipeLeft() }
        row("Delete").assertIsDisplayed()
    }

    private fun hide(name: String) {
        row(name).performTouchInput { swipeRight() }
        row("Delete").assertDoesNotExist()
    }

    private fun names() = store.load().lines.map { it.itemName }

    @Before fun openNewBill() {
        check(context.packageName == "com.akshat.staffregister.phoneqa")
        original = store.load()
        fun line(name: String) = CartLine(null, name, PricingUnit.PIECE, null, 1_000, 1_000, 1_000)
        store.save(Cart(lines = listOf(line("Test tea"), line("Test flour"))))
        compose.setContent {
            StaffTheme(darkTheme = false) {
                BillingScreen(onOpenSettings = {}, onOpenItems = {}, onOpenBill = {}, bottomBar = {})
            }
        }
        compose.prepareNewBill()
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText("Test tea")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @After fun restoreDraft() {
        original?.let { store.save(it) }
    }

    @Test fun shortFlickLeavesTheRowClosedAndTheCartIntact() {
        row("Test tea").performTouchInput {
            swipe(center, center.copy(x = center.x - 24.dp.toPx()), durationMillis = 80)
        }
        row("Delete").assertDoesNotExist()
        assertEquals(listOf("Test tea", "Test flour"), names())
    }

    @Test fun swipesOnlyRevealAndHideThenTapStillEdits() {
        row("Delete").assertDoesNotExist()
        hide("Test tea")
        reveal("Test tea")
        hide("Test tea")
        assertEquals(listOf("Test tea", "Test flour"), names())
        row("Test tea").performClick()
        row("Save").assertIsDisplayed()
        row("Cancel").performClick()
        assertEquals(listOf("Test tea", "Test flour"), names())
    }

    @Test fun onlyTheLastRevealedRowCanBeDeletedAndUndoRestoresItsPosition() {
        reveal("Test flour")
        reveal("Test tea")
        assertEquals(listOf("Test tea", "Test flour"), names())
        row("Delete").performClick()
        row("Test tea").assertDoesNotExist()
        assertEquals(listOf("Test flour"), names())
        row("Undo").performClick()
        row("Test tea").assertIsDisplayed()
        assertEquals(listOf("Test tea", "Test flour"), names())
    }
}
