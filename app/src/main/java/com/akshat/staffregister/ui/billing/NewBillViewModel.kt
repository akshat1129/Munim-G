package com.akshat.staffregister.ui.billing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.akshat.staffregister.AppContainer
import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.data.repository.EditResult
import com.akshat.staffregister.data.repository.PartyDraft
import com.akshat.staffregister.data.repository.SavedBill
import com.akshat.staffregister.data.repository.payment
import com.akshat.staffregister.data.repository.toCatalogueItem
import com.akshat.staffregister.data.repository.toCart
import com.akshat.staffregister.domain.BillEditRules
import com.akshat.staffregister.domain.BillCustomer
import com.akshat.staffregister.domain.BillMath
import com.akshat.staffregister.domain.BillPayment
import com.akshat.staffregister.domain.BillOutputText
import com.akshat.staffregister.domain.OutputMessage
import com.akshat.staffregister.domain.BillTotals
import com.akshat.staffregister.domain.Cart
import com.akshat.staffregister.domain.CartError
import com.akshat.staffregister.domain.CartLine
import com.akshat.staffregister.domain.RecentItems
import com.akshat.staffregister.domain.CatalogueCategory
import com.akshat.staffregister.domain.CatalogueItem
import com.akshat.staffregister.domain.CatalogueSearch
import com.akshat.staffregister.domain.CategoryFilter
import com.akshat.staffregister.domain.ItemDraft
import com.akshat.staffregister.domain.PartySummary
import com.akshat.staffregister.domain.model.PartyType
import com.akshat.staffregister.domain.model.RegisterBook
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class NewBillUiState(
    val cart: Cart = Cart(),
    val totals: BillTotals = BillTotals(0, 0, 0, 0),
    val cartError: CartError? = CartError.EMPTY,
    val query: String = "",
    val filter: CategoryFilter = CategoryFilter.All,
    /** Items offered under the search box: only while searching or with a category chip chosen. */
    val picks: List<CatalogueItem> = emptyList(),
    val recentItems: List<CatalogueItem> = emptyList(),
    // The add form also needs archived names for duplicate warnings and empty categories.
    val allItems: List<CatalogueItem> = emptyList(),
    val allCategories: List<CatalogueCategory> = emptyList(),
    val categories: List<CatalogueCategory> = emptyList(),
    val hasUncategorised: Boolean = false,
    val activeItemCount: Int = 0,
    /** Today's list price of each item on sale, shown when a cart line is changed. */
    val listPrices: Map<String, Long> = emptyMap(),
    val customers: List<PartySummary> = emptyList(),
    val recentPartyIds: List<String> = emptyList(),
    val saving: Boolean = false,
    /** Set while an existing bill is being edited (scope 9.5); null on the New bill tab. */
    val editing: EditingBill? = null
) {
    val isPicking: Boolean get() = query.isNotBlank() || filter != CategoryFilter.All
}

/**
 * The bill being edited: its number, date and how it was paid before the edit. [creditPartyId] is the
 * customer it was on credit to, who may keep it even if archived since.
 */
data class EditingBill(val number: Int, val billDate: String, val payment: BillPayment, val creditPartyId: String? = null, val carriedOver: Boolean = false)

/** What came of Generate bill or Save changes. */
sealed interface SaveOutcome {
    data class Saved(val bill: SavedBill) : SaveOutcome
    /** Nothing was saved; [message] says why. */
    data class Refused(val message: String) : SaveOutcome
}

/**
 * The New bill tab (scope 9.1). The cart lives here and is written to preferences on every change,
 * so a bill left halfway is still there when the app is opened again.
 *
 * With [editBillId] the same editor edits a saved bill instead (scope 9.5): its cart is loaded from
 * the bill and kept in memory only, so the New bill tab's own cart is never touched.
 */
class NewBillViewModel(container: AppContainer, private val editBillId: String? = null) : ViewModel() {
    private val bills = container.billRepository
    private val register = container.registerRepository
    private val output = container.billOutput
    private val outputSettings = container.billingSettings
    private val store = container.cartStore
    private val cart = MutableStateFlow(if (editBillId == null) store.load() else Cart())
    private val editing = MutableStateFlow<EditingBill?>(null)
    /** The bill as it was when the edit began, to tell whether anything was changed. */
    private var original: Cart? = null
    private val query = MutableStateFlow("")
    private val filter = MutableStateFlow<CategoryFilter>(CategoryFilter.All)
    private val saving = MutableStateFlow(false)

    private val repo = container.catalogueRepository
    private data class PriceList(
        val all: List<CatalogueItem>,
        val categories: List<CatalogueCategory>,
        val history: List<String>
    ) {
        val active = all.filterNot { it.isArchived }
        val byId = active.associateBy { it.id }
        val prices = active.associate { it.id to it.pricePaise }
        val chips = categories.filter { c -> active.any { it.categoryId == c.id } }
    }

    private val catalogue = combine(
        repo.observeItems(), repo.observeCategories(), repo.observeRecentItemIds()
    ) { all, categories, ids ->
        PriceList(all, categories, ids)
    }.combine(store.recentIds) { list, picks -> list to picks }

    private val customers = combine(
        container.registerRepository.observeParties(),
        container.registerRepository.observeRecentPartyIds()
    ) { parties, recent -> parties.filter { it.type == PartyType.CUSTOMER } to recent }

    val uiState: StateFlow<NewBillUiState> =
        combine(cart, query, filter, catalogue, customers) { c, q, f, (list, confirmed), (parties, recent) ->
            val items = list.active
            val chip = when (f) {
                is CategoryFilter.Only -> if (list.chips.any { it.id == f.categoryId }) f else CategoryFilter.All
                CategoryFilter.None -> if (list.chips.isNotEmpty() && items.any { it.categoryId == null }) f else CategoryFilter.All
                CategoryFilter.All -> f
            }
            val picking = q.isNotBlank() || chip != CategoryFilter.All
            NewBillUiState(
                cart = c,
                totals = BillMath.totals(c.lines, c.discountPaise),
                cartError = BillMath.cartError(c),
                query = q,
                filter = chip,
                picks = if (picking) CatalogueSearch.apply(items, q, chip) else emptyList(),
                // Only categories with something on sale get a chip here.
                categories = list.chips,
                allCategories = list.categories,
                allItems = list.all,
                recentItems = if (picking) emptyList() else RecentItems.forBill(list.byId, confirmed, c, list.history),
                hasUncategorised = items.any { it.categoryId == null },
                activeItemCount = items.size,
                listPrices = list.prices,
                customers = parties,
                recentPartyIds = recent
            )
        }.combine(saving) { s, busy -> s.copy(saving = busy) }
            .combine(editing) { s, e -> s.copy(editing = e) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NewBillUiState(cart = cart.value))

    init {
        if (editBillId != null) {
            viewModelScope.launch {
                val bill = bills.getBill(editBillId) ?: return@launch
                val loaded = bill.toCart(bills.lines(editBillId))
                original = loaded
                cart.value = loaded
                editing.value = EditingBill(
                    bill.billNumber, bill.billDate, bill.payment(),
                    creditPartyId = bill.partyId.takeIf { bill.creditPaise > 0 },
                    carriedOver = bill.creditPaise > 0 && bills.isCarriedOver(editBillId)
                )
            }
        }
    }

    /** Something was changed since the edit began. */
    val hasChanges: Boolean get() = original != null && cart.value != original

    private fun change(block: (Cart) -> Cart) {
        cart.update(block)
        // Only the New bill tab's cart is kept; an edit stays in memory until it is saved or left.
        if (editBillId == null) store.save(cart.value)
    }

    fun addCategory(name: String, onAdded: (String?) -> Unit) {
        viewModelScope.launch { onAdded(repo.addCategory(name)) }
    }

    /** Save to the shop list first. Only confirmation in LineDialog changes this bill. */
    fun createItem(draft: ItemDraft, onSaved: (CatalogueItem?) -> Unit) {
        viewModelScope.launch {
            val id = repo.addItem(draft)
            val saved = id?.let { repo.getItem(it)?.toCatalogueItem() }
            onSaved(saved?.takeUnless { it.isArchived })
        }
    }

    fun setQuery(value: String) { query.value = value }

    fun setFilter(value: CategoryFilter) { filter.value = value }

    /** Adds a line; the search is cleared so the cart shows again. */
    fun addLine(line: CartLine) {
        change { BillMath.add(it, line) }
        line.itemId?.let(store::recordPick)
        query.value = ""
        filter.value = CategoryFilter.All
    }

    fun replaceLine(index: Int, line: CartLine) = change { BillMath.replace(it, index, line) }

    fun removeLine(index: Int, expected: CartLine? = null): CartLine? {
        val line = cart.value.lines.getOrNull(index) ?: return null
        if (expected != null && line !== expected) return null
        change { BillMath.remove(it, index) }
        return line
    }

    fun reinsertLine(index: Int, line: CartLine) = change { BillMath.reinsert(it, index, line) }

    fun setCustomer(customer: BillCustomer) = change { it.copy(customer = customer) }

    /**
     * Saves [name] as a new customer in [book] (scope 9.3: credit needs a saved party, or creates
     * one) and puts them on the bill. Reports false if the name is empty.
     */
    fun addCustomer(name: String, book: RegisterBook, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val clean = name.trim().replace(Regex("""\s+"""), " ")
            val id = register.addParty(PartyDraft(clean, PartyType.CUSTOMER, book, null, null))
            if (id != null) change { it.copy(customer = BillCustomer.Party(id, clean)) }
            onDone(id != null)
        }
    }

    fun setDiscount(paise: Long) = change { it.copy(discountPaise = paise) }

    /** Empties the cart. Returns what it held, for Undo. */
    fun clear(): Cart {
        val old = cart.value
        change { Cart() }
        return old
    }

    fun restore(old: Cart) = change { old }

    /**
     * New bill: saves the cart as a bill settled by [payment], dated today (a credit bill also writes
     * its register entries), and empties the cart. Editing: saves the changes to the bill (scope 9.5).
     */
    fun save(payment: BillPayment, onDone: (SaveOutcome) -> Unit) {
        if (saving.value) return
        saving.value = true
        viewModelScope.launch {
            val outcome = try {
                if (editBillId == null) {
                    bills.generate(cart.value, payment, Dates.today())
                        ?.let { SaveOutcome.Saved(it) }
                        ?: SaveOutcome.Refused("The bill was not saved. The customer may have been removed: choose again.")
                } else {
                    when (val r = bills.edit(editBillId, cart.value, payment, Dates.today())) {
                        is EditResult.Saved -> SaveOutcome.Saved(r.bill)
                        EditResult.NotEditable -> SaveOutcome.Refused("This bill can no longer be edited: it is cancelled or more than 7 days old.")
                        EditResult.Invalid -> SaveOutcome.Refused("The changes were not saved. Check the items and the payment.")
                        EditResult.CustomerGone -> SaveOutcome.Refused("The changes were not saved. The customer may have been removed: choose again.")
                        is EditResult.Blocked -> SaveOutcome.Refused(BillEditRules.message(r.block, r.customerName))
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // Never crash the app over a failed save (Phase S2): the database rolled back, so
                // nothing was written, and the cart is still here to try again.
                SaveOutcome.Refused("The bill was not saved. Nothing was changed: try again.")
            } finally {
                saving.value = false
            }
            if (outcome is SaveOutcome.Saved) {
                if (editBillId == null) change { Cart() } else original = cart.value
            }
            onDone(outcome)
        }
    }

    /** A printer is chosen, so a new bill will be printed. */
    val printerChosen: Boolean get() = outputSettings.state.value.printer != null

    /** After a bill is saved: its gallery image and its print (scope 9.1), then what to tell the owner. */
    fun finishBill(saved: SavedBill, onResult: (OutputMessage) -> Unit) {
        viewModelScope.launch {
            val (print, image) = output.afterGenerate(saved.id)
            onResult(BillOutputText.afterGenerate(saved.number, print, image))
        }
    }

    /** Retry after a failed print. */
    fun retryPrint(saved: SavedBill, onResult: (OutputMessage) -> Unit) {
        viewModelScope.launch { onResult(BillOutputText.afterPrint(saved.number, output.print(saved.id))) }
    }
}
