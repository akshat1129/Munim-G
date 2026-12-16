package com.akshat.staffregister.ui.register

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.akshat.staffregister.AppContainer
import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.data.repository.PartyDraft
import com.akshat.staffregister.data.repository.toClearingLine
import com.akshat.staffregister.domain.Clearing
import com.akshat.staffregister.domain.LastActivity
import com.akshat.staffregister.domain.PartyFilter
import com.akshat.staffregister.domain.PartyListLogic
import com.akshat.staffregister.domain.PartySort
import com.akshat.staffregister.domain.PartySummary
import com.akshat.staffregister.domain.RegisterBalances
import com.akshat.staffregister.domain.RegisterTotals
import com.akshat.staffregister.domain.model.RegisterBook
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PartyListUiState(
    val isLoading: Boolean = true,
    val query: String = "",
    val filter: PartyFilter = PartyFilter.ALL,
    val sort: PartySort = PartySort.NAME,
    /** The rows to show after search, filter and sort. */
    val rows: List<PartySummary> = emptyList(),
    /** Totals over every party in this book that is not archived (search does not change them). */
    val totals: RegisterTotals = RegisterTotals(0, 0),
    val bookPartyCount: Int = 0,
    val archivedCount: Int = 0,
    /** Every party in both books, for the same-name warning. */
    val allParties: List<PartySummary> = emptyList(),
    /** Local parties with a sale not cleared more than 3 days after its date (scope 5.5). */
    val overdueIds: Set<String> = emptySet(),
    /** The line under each party's name: what was written last and when (Phase U1). */
    val lastActivity: Map<String, String> = emptyMap()
)

/** The Register (main book) or Local list. One instance per book. */
class PartyListViewModel(container: AppContainer, private val book: RegisterBook) : ViewModel() {
    private val repo = container.registerRepository
    private val query = MutableStateFlow("")
    private val filter = MutableStateFlow(PartyFilter.ALL)
    private val sort = MutableStateFlow(PartySort.NAME)

    /** Only the Local register highlights overdue sales, so the main register does not read every entry. */
    private val overdue = if (book == RegisterBook.LOCAL) {
        repo.observeEntriesInBook(book).map { entries ->
            entries.groupBy { it.partyId }.filter { (_, list) ->
                Clearing.overdueBills(list.map { it.toClearingLine() }, Dates.today()).isNotEmpty()
            }.keys.filterNotNull().toSet()
        }
    } else {
        flowOf(emptySet())
    }

    private val marks = combine(overdue, repo.observeLatestEntries(book)) { od, latest ->
        val today = Dates.today()
        od to latest.mapValues { (_, e) -> LastActivity.describe(e.type, e.signedAmountPaise, e.entryDate, e.billNumber, today) }
    }

    val uiState: StateFlow<PartyListUiState> = combine(repo.observeParties(), query, filter, sort, marks) { all, q, f, s, (od, activity) ->
        val inBook = all.filter { it.book == book }
        val active = inBook.filter { !it.isArchived }
        PartyListUiState(
            isLoading = false,
            query = q,
            filter = f,
            sort = s,
            rows = PartyListLogic.apply(active, q, f, s),
            totals = RegisterBalances.totals(active),
            bookPartyCount = active.size,
            archivedCount = inBook.count { it.isArchived },
            allParties = all,
            overdueIds = od,
            lastActivity = activity
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PartyListUiState())

    fun setQuery(value: String) { query.value = value }
    fun setFilter(value: PartyFilter) { filter.value = value }
    fun toggleSort() { sort.value = if (sort.value == PartySort.NAME) PartySort.BALANCE else PartySort.NAME }

    private val registerSettings = container.registerSettings

    /** Shared by the Register and Local pages: the container holds one RegisterSettings. */
    val totalsMasked: StateFlow<Boolean> = registerSettings.totalsMasked

    fun toggleTotalsMasked() = registerSettings.toggleTotalsMasked()

    private val _notice = MutableStateFlow<String?>(null)
    /** Something to tell the owner, e.g. a new party that could not be linked; null when nothing. */
    val notice: StateFlow<String?> = _notice

    fun clearNotice() { _notice.value = null }

    fun addParty(draft: PartyDraft, opening: OpeningBalance?, linkTo: String? = null, onAdded: (String?) -> Unit = {}) {
        viewModelScope.launch {
            onAdded(
                repo.addParty(
                    draft,
                    openingPaise = opening?.amountPaise,
                    openingOutstanding = opening?.outstanding ?: true,
                    openingDate = opening?.date ?: Dates.today(),
                    linkTo = linkTo,
                    onLinkRefused = { reason -> _notice.value = linkRefusedText(draft.name, reason) }
                )
            )
        }
    }
}
