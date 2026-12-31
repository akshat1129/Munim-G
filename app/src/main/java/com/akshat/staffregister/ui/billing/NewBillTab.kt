package com.akshat.staffregister.ui.billing

import com.akshat.staffregister.ui.common.FitText
import com.akshat.staffregister.ui.common.MoneyText
import com.akshat.staffregister.ui.common.maxWidthFraction
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.unit.sp
import com.akshat.staffregister.ui.common.AnimatedAmountText
import com.akshat.staffregister.ui.common.LedgerRule
import com.akshat.staffregister.ui.common.freshGlow
import com.akshat.staffregister.ui.theme.LocalLedgerColors
import com.akshat.staffregister.ui.theme.MoneyStyle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.key
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import com.akshat.staffregister.ui.common.Button
import com.akshat.staffregister.ui.common.FilterChip
import androidx.compose.material3.Icon
import com.akshat.staffregister.ui.common.IconButton
import androidx.compose.material3.MaterialTheme
import com.akshat.staffregister.ui.common.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import com.akshat.staffregister.ui.common.LocalPageShowing
import androidx.compose.material3.Text
import com.akshat.staffregister.ui.common.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.core.formatInrExact
import com.akshat.staffregister.data.repository.SavedBill
import com.akshat.staffregister.domain.OutputAction
import com.akshat.staffregister.domain.OutputMessage
import com.akshat.staffregister.domain.BillCustomer
import com.akshat.staffregister.domain.BillLabels
import com.akshat.staffregister.domain.CartError
import com.akshat.staffregister.domain.CartLine
import com.akshat.staffregister.domain.CatalogueItem
import com.akshat.staffregister.domain.CatalogueRules
import com.akshat.staffregister.domain.CategoryFilter
import com.akshat.staffregister.ui.common.rememberOriginTracker
import com.akshat.staffregister.ui.register.label
import com.akshat.staffregister.ui.common.rememberRetained

private sealed interface NewBillDialog {
    val origin: Offset?
    class Create(val name: String, val categoryId: String?, override val origin: Offset?) : NewBillDialog {
        var busy by mutableStateOf(false)
        var error by mutableStateOf<String?>(null)
    }
    data class Line(val target: LineTarget, override val origin: Offset?) : NewBillDialog
    /** [forCredit]: opened from the payment dialog's credit page, which it returns to. */
    data class Customer(override val origin: Offset?, val forCredit: PaymentStep? = null) : NewBillDialog
    data class Discount(override val origin: Offset?) : NewBillDialog
    data class Payment(override val origin: Offset?, val step: PaymentStep = PaymentStep.CHOOSE) : NewBillDialog
}

private fun CartError.message(): String = when (this) {
    CartError.EMPTY -> "Add an item first"
    CartError.NAME_MISSING -> "Type the customer's name"
    CartError.DISCOUNT_TOO_LARGE -> "The discount is more than the bill"
    CartError.TOTAL_ZERO -> "The total comes to ₹0"
}

private fun BillCustomer.label(): String = BillLabels.customerName(this) ?: "Walk-in"

/**
 * The New bill tab (scope 9.1): the customer, the item search with category chips, the cart and
 * its totals, and Generate bill. The same editor edits a saved bill (scope 9.5) when [vm] was made
 * for one: the button then reads Save changes, and [onEdited] is called once the changes are saved.
 */
@Composable
fun NewBillTab(
    vm: NewBillViewModel,
    showMessage: (String, String?, (() -> Unit)?) -> Unit,
    onOpenBill: (String) -> Unit,
    onOpenItems: () -> Unit,
    onEdited: (SavedBill) -> Unit = {}
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    val focusManager = LocalFocusManager.current
    // Retained, so an open line, discount or payment dialog survives the screen being rebuilt (Phase S2).
    var dialog by rememberRetained<NewBillDialog?>("new-bill-dialog") { null }
    fun choose(item: CatalogueItem, origin: Offset?) {
        focusManager.clearFocus()
        dialog = NewBillDialog.Line(
            LineTarget(item.id, item.name, item.pricingUnit, item.packLabel, item.pricePaise), origin
        )
    }
    val cart = state.cart
    val lineKeys = rememberCartLineKeys(cart.lines)
    // The pager keeps both tabs composed. A revealed action belongs only to this visible cart.
    var openLine by remember(cart.lines, state.isPicking, LocalPageShowing.current, dialog) {
        mutableStateOf<Long?>(null)
    }
    val editing = state.editing
    /** The bill just generated, shown rolling out of the printer until Start a new bill (Phase U1). */
    var rolledOut by remember { mutableStateOf<SavedBill?>(null) }
    var rollStatus by remember { mutableStateOf<String?>(null) }
    /** The line just added, which glows gold for a moment. */
    var lastAdded by remember { mutableStateOf<CartLine?>(null) }

    /** What happened to a new bill's image and print, with View or Retry. */
    fun showOutput(saved: SavedBill, message: OutputMessage) {
        // While the bill is rolling out it is already on screen: say how it went there, not with View.
        if (rolledOut?.id == saved.id && message.action == OutputAction.VIEW) {
            rollStatus = message.text.removePrefix("Bill #${saved.number} ").replaceFirstChar { it.uppercase() }
            return
        }
        when (message.action) {
            OutputAction.VIEW -> showMessage(message.text, "View") { onOpenBill(saved.id) }
            OutputAction.RETRY_PRINT -> showMessage(message.text, "Retry") {
                showMessage("Printing bill #${saved.number}…", null, null)
                vm.retryPrint(saved) { showOutput(saved, it) }
            }
            null -> showMessage(message.text, null, null)
        }
    }

    fun removeLine(index: Int, expected: CartLine? = null) {
        val line = vm.removeLine(index, expected) ?: return
        showMessage("${line.itemName} removed", "Undo") { vm.reinsertLine(index, line) }
    }

    rolledOut?.let { saved ->
        BillRollOut(saved, rollStatus, showMessage, onNewBill = { rolledOut = null; rollStatus = null })
        return
    }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 16.dp)) {
            item(key = "customer") {
                val tracker = rememberOriginTracker()
                Surface(
                    onClick = { tracker.mark(); dialog = NewBillDialog.Customer(tracker.screenCenter) },
                    shape = MaterialTheme.shapes.small,
                    color = cs.surfaceContainer,
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    modifier = tracker.modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp)
                ) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Person, contentDescription = null, tint = cs.onSurfaceVariant)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Customer", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                            Text(cart.customer.label(), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text("Change", color = cs.primary, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            item(key = "search") {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = state.query,
                        onValueChange = vm::setQuery,
                        placeholder = { Text("Search items", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = cs.primary) },
                        trailingIcon = {
                            if (state.query.isNotEmpty()) {
                                IconButton(onClick = { vm.setQuery("") }) { Icon(Icons.Default.Clear, contentDescription = "Clear search") }
                            }
                        },
                        singleLine = true,
                        shape = MaterialTheme.shapes.small,
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedContainerColor = cs.surfaceContainer,
                            focusedContainerColor = cs.surfaceContainer,
                            unfocusedBorderColor = cs.primary.copy(alpha = 0.55f)
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    val tracker = rememberOriginTracker()
                    TextButton(
                        onClick = {
                            tracker.mark()
                            focusManager.clearFocus()
                            dialog = NewBillDialog.Create(
                                state.query.trim(), (state.filter as? CategoryFilter.Only)?.categoryId, tracker.screenCenter
                            )
                        },
                        modifier = tracker.modifier.padding(start = 4.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Text("Add item")
                    }
                }
            }
            if (state.categories.isNotEmpty()) {
                item(key = "chips") {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Tapping the chosen chip again goes back to the cart.
                        state.categories.forEach { c ->
                            val chip = CategoryFilter.Only(c.id)
                            val on = state.filter == chip
                            FilterChip(on, { vm.setFilter(if (on) CategoryFilter.All else chip) }, { Text(c.name) })
                        }
                        if (state.hasUncategorised) {
                            val on = state.filter == CategoryFilter.None
                            FilterChip(on, { vm.setFilter(if (on) CategoryFilter.All else CategoryFilter.None) }, { Text("No category") })
                        }
                    }
                }
            }
            if (state.activeItemCount == 0) {
                item(key = "noItems") {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Tap Add item to save your first item and price.", color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
                        OutlinedButton(onClick = onOpenItems, modifier = Modifier.padding(top = 8.dp)) { Text("Open item list") }
                    }
                }
            } else if (state.isPicking) {
                if (state.picks.isEmpty()) {
                    item(key = "noMatch") {
                        Text("No items match.", color = cs.onSurfaceVariant, modifier = Modifier.fillMaxWidth().padding(24.dp), textAlign = TextAlign.Center)
                    }
                }
                items(state.picks, key = { "pick-" + it.id }) { item ->
                    PickRow(item) { origin -> choose(item, origin) }
                }
            } else if (state.recentItems.isNotEmpty()) {
                item(key = "recent") {
                    RecentItemsGrid(state.recentItems, ::choose)
                }
            }

            if (cart.lines.isNotEmpty()) {
                item(key = "cartHeader") {
                    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Cart · " + if (cart.lines.size == 1) "1 item" else "${cart.lines.size} items",
                                style = MaterialTheme.typography.titleLarge.copy(fontSize = 16.sp),
                                color = cs.primary,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = {
                                val old = vm.clear()
                                showMessage("Cart cleared", "Undo") { vm.restore(old) }
                            }) { Text("Clear") }
                        }
                        Box(Modifier.fillMaxWidth().height(2.dp).background(cs.primary))
                    }
                }
                // Steady keys (Phase S2): removing a line no longer re-keys every line below it.
                itemsIndexed(cart.lines, key = { i, _ -> "line-${lineKeys.getOrElse(i) { -1L - i }}" }) { index, line ->
                    val lineKey = lineKeys[index]
                    CartLineRow(
                        line = line,
                        revealed = openLine == lineKey,
                        onReveal = { openLine = if (it) lineKey else null },
                        fresh = line === state.cart.lines.lastOrNull() && line === lastAdded,
                        modifier = Modifier.animateItem(),
                        onClick = { origin ->
                            dialog = NewBillDialog.Line(
                                LineTarget(
                                    line.itemId, line.itemName, line.pricingUnit, line.packLabel,
                                    line.itemId?.let { state.listPrices[it] } ?: line.ratePaise, line, index
                                ),
                                origin
                            )
                        },
                        onRemove = {
                            // A second tap during the removal animation must not hit the next line.
                            if (openLine == lineKey) {
                                openLine = null
                                removeLine(index, line)
                            }
                        }
                    )
                }
                item(key = "totals") {
                    val tracker = rememberOriginTracker()
                    TotalsCard(
                        subtotal = state.totals.subtotalPaise,
                        discount = state.totals.discountPaise,
                        roundOff = state.totals.roundOffPaise,
                        onDiscount = { tracker.mark(); dialog = NewBillDialog.Discount(tracker.screenCenter) },
                        modifier = tracker.modifier
                    )
                }
            } else if (!state.isPicking && state.activeItemCount > 0 && state.recentItems.isEmpty()) {
                item(key = "hint") {
                    Text(
                        if (state.categories.isEmpty()) "Search by name or tap Add item to create one."
                        else "Search by name or tap a category to browse items.",
                        color = cs.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(24.dp)
                    )
                }
            }
        }

        // The total and Generate bill stay in view while the cart scrolls.
        if (cart.lines.isNotEmpty()) {
            // A double gold rule, like the line drawn under a ledger's total.
            val gold = LocalLedgerColors.current.gold
            Column(Modifier.fillMaxWidth().background(cs.surfaceContainer)) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(gold))
                Spacer(Modifier.height(2.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(gold))
            }
            val tracker = rememberOriginTracker()
            Row(Modifier.fillMaxWidth().background(cs.surfaceContainer).padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    FitText("TOTAL", style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.8.sp), color = cs.onSurfaceVariant)
                    AnimatedAmountText(
                        state.totals.totalPaise,
                        style = MaterialTheme.typography.headlineMedium.copy(fontSize = 30.sp),
                        fontWeight = FontWeight.Bold
                    )
                    state.cartError?.let { Text(it.message(), style = MaterialTheme.typography.bodySmall, color = cs.error) }
                }
                Spacer(Modifier.width(12.dp))
                Button(
                    onClick = { focusManager.clearFocus(); tracker.mark(); dialog = NewBillDialog.Payment(tracker.screenCenter) },
                    enabled = state.cartError == null,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 26.dp, vertical = 8.dp),
                    // At most half the bar, so the total beside it always has room (Phase U2).
                    modifier = tracker.modifier.heightIn(min = 56.dp).maxWidthFraction(0.5f)
                ) { Text(if (editing != null) "Save changes" else "Generate bill", fontSize = 17.sp) }
            }
        }
    }

    when (val d = dialog) {
        null -> Unit
        is NewBillDialog.Create -> ItemFormDialog(
            editing = null,
            existing = state.allItems,
            categories = state.allCategories,
            initialCategoryId = d.categoryId,
            initialName = d.name,
            fromBill = true,
            saving = d.busy,
            saveError = d.error,
            origin = d.origin,
            onDismiss = { dialog = null },
            onAdd = { draft, _ ->
                if (!d.busy) {
                    d.busy = true
                    d.error = null
                    vm.createItem(draft) { item ->
                        d.busy = false
                        if (item == null) d.error = "Check the item and category, then try again."
                        else if (dialog === d) choose(item, d.origin)
                    }
                }
            },
            onSave = {}, onArchiveToggle = {}, onDelete = {},
            onAddCategory = vm::addCategory
        )
        is NewBillDialog.Line -> LineDialog(
            target = d.target,
            origin = d.origin,
            onDismiss = { dialog = null },
            onDone = { line ->
                dialog = null
                if (d.target.existing == null) { lastAdded = line; vm.addLine(line) } else vm.replaceLine(d.target.index, line)
            },
            onRemove = if (d.target.existing == null) null else ({ dialog = null; removeLine(d.target.index) })
        )
        is NewBillDialog.Customer -> {
            // Back to the credit page after choosing, so the bill can be saved straight away.
            fun next() { dialog = d.forCredit?.let { NewBillDialog.Payment(d.origin, it) } }
            CustomerDialog(
                current = cart.customer,
                customers = state.customers,
                recentIds = state.recentPartyIds,
                origin = d.origin,
                onDismiss = { dialog = d.forCredit?.let { NewBillDialog.Payment(d.origin, it) } },
                onPick = { vm.setCustomer(it); next() },
                onAdd = { name, book ->
                    vm.addCustomer(name, book) { ok ->
                        if (ok) {
                            showMessage("$name saved as a customer in the ${book.label()}", null, null)
                            next()
                        } else {
                            showMessage("The customer was not saved. Check the name.", null, null)
                        }
                    }
                },
                forCredit = d.forCredit != null
            )
        }
        is NewBillDialog.Discount -> DiscountDialog(
            currentPaise = cart.discountPaise,
            subtotalPaise = state.totals.subtotalPaise,
            origin = d.origin,
            onDismiss = { dialog = null },
            onSave = { dialog = null; vm.setDiscount(it) }
        )
        is NewBillDialog.Payment -> PaymentDialog(
            totalPaise = state.totals.totalPaise,
            customerLabel = cart.customer.label(),
            // An archived customer keeps a credit bill it already has (scope 9.5), but takes no new one.
            creditParty = (cart.customer as? BillCustomer.Party)?.let { c ->
                state.customers.firstOrNull { it.id == c.partyId && (!it.isArchived || it.id == editing?.creditPartyId) }
            },
            startStep = d.step,
            saving = state.saving,
            origin = d.origin,
            onDismiss = { dialog = null },
            onChooseCustomer = { step -> dialog = NewBillDialog.Customer(d.origin, forCredit = step) },
            onPay = { payment ->
                vm.save(payment) { outcome ->
                    dialog = null
                    when (outcome) {
                        is SaveOutcome.Refused -> showMessage(outcome.message, null, null)
                        is SaveOutcome.Saved -> {
                            val saved = outcome.bill
                            if (editing != null) {
                                onEdited(saved)
                            } else {
                                rollStatus = if (vm.printerChosen) "Printing…" else null
                                rolledOut = saved
                                vm.finishBill(saved) { showOutput(saved, it) }
                            }
                        }
                    }
                }
            },
            dayLabel = when {
                editing?.carriedOver == true -> null
                editing == null || editing.billDate == Dates.today() -> "today's Daily Panna"
                else -> "the Daily Panna of " + Dates.compact(editing.billDate)
            },
            initial = editing?.payment
        )
    }
}

/** Fit all five choices above the cart without competing with the Bills pager for a swipe. */
@Composable
private fun RecentItemsGrid(items: List<CatalogueItem>, choose: (CatalogueItem, Offset?) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text("Recently used", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = if (maxWidth / LocalDensity.current.fontScale >= 320.dp) 3 else 2
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items.chunked(columns).forEach { row ->
                    Row(
                        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        row.forEach { item ->
                            key(item.id) {
                                val tracker = rememberOriginTracker()
                                Surface(
                                    onClick = { tracker.mark(); choose(item, tracker.screenCenter) },
                                    modifier = tracker.modifier.weight(1f).fillMaxHeight().heightIn(min = 52.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    color = cs.surfaceContainer,
                                    border = BorderStroke(1.dp, cs.outlineVariant)
                                ) {
                                    Column(
                                        Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Text(
                                            item.name, style = MaterialTheme.typography.labelLarge,
                                            color = cs.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis
                                        )
                                        FitText(
                                            CatalogueRules.priceLabel(item),
                                            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** An item offered under the search box. */
@Composable
private fun PickRow(item: CatalogueItem, onClick: (Offset?) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val tracker = rememberOriginTracker()
    Column(tracker.modifier.fillMaxWidth().clickable { tracker.mark(); onClick(tracker.screenCenter) }) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Add, contentDescription = null, tint = cs.primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Text(item.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            FitText(
                CatalogueRules.priceLabel(item),
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp).maxWidthFraction(0.45f)
            )
        }
        LedgerRule()
    }
}

/** A horizontal gesture only reveals or hides an action. Deleting always needs a separate tap. */
@Composable
internal fun CartLineRow(
    line: CartLine,
    fresh: Boolean,
    revealed: Boolean,
    onReveal: (Boolean) -> Unit,
    onClick: (Offset?) -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val tracker = rememberOriginTracker()
    val threshold = with(LocalDensity.current) { 36.dp.toPx() }
    var distance by remember { mutableFloatStateOf(0f) }
    val drag = rememberDraggableState { distance += it }
    Row(
        modifier.fillMaxWidth().height(IntrinsicSize.Min)
            .draggable(
                state = drag,
                orientation = Orientation.Horizontal,
                onDragStarted = { distance = 0f },
                onDragStopped = {
                    when {
                        distance <= -threshold -> onReveal(true)
                        distance >= threshold -> onReveal(false)
                    }
                }
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            tracker.modifier
                .weight(1f)
                .background(cs.background)
                .freshGlow(fresh)
                .semantics {
                    customActions = listOf(CustomAccessibilityAction(if (revealed) "Hide delete" else "Show delete") {
                        onReveal(!revealed)
                        true
                    })
                }
                .clickable {
                    if (revealed) onReveal(false) else {
                        tracker.mark()
                        onClick(tracker.screenCenter)
                    }
                }
        ) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(line.itemName, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(BillLabels.lineDetail(line), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
                Spacer(Modifier.width(12.dp))
                MoneyText(formatInrExact(line.amountPaise), style = MoneyStyle.copy(fontSize = 18.sp), modifier = Modifier.maxWidthFraction(0.45f))
            }
            LedgerRule()
        }
        AnimatedVisibility(
            visible = revealed,
            enter = expandHorizontally(expandFrom = Alignment.End),
            exit = shrinkHorizontally(shrinkTowards = Alignment.End)
        ) {
            Row(
                Modifier.fillMaxHeight().heightIn(min = 48.dp).background(cs.error)
                    .clickable(enabled = revealed, role = Role.Button, onClick = onRemove)
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Delete, contentDescription = null, tint = cs.onError, modifier = Modifier.size(18.dp))
                Text("Delete", color = cs.onError, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun TotalsCard(subtotal: Long, discount: Long, roundOff: Long, onDiscount: () -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.small,
        color = cs.surfaceContainer,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            TotalRow("Subtotal", formatInrExact(subtotal))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Discount", modifier = Modifier.weight(1f))
                TextButton(onClick = onDiscount, modifier = Modifier.maxWidthFraction(0.6f)) {
                    Text(if (discount > 0) "-" + formatInrExact(discount) else "Add discount")
                }
            }
            TotalRow("Round-off", BillLabels.roundOff(roundOff))
        }
    }
}

@Composable
private fun TotalRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        FitText(value, modifier = Modifier.padding(start = 12.dp).maxWidthFraction(0.6f))
    }
}
