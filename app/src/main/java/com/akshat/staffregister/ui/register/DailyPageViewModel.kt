package com.akshat.staffregister.ui.register

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.akshat.staffregister.AppContainer
import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.data.local.RegisterEntryEntity
import com.akshat.staffregister.data.repository.DailyEntry
import com.akshat.staffregister.data.repository.EntryDraft
import com.akshat.staffregister.domain.ClearingLine
import com.akshat.staffregister.data.repository.PartyDraft
import com.akshat.staffregister.domain.DailyPageLogic
import com.akshat.staffregister.domain.DailyTotals
import com.akshat.staffregister.domain.PartySummary
import com.akshat.staffregister.domain.RegisterLine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.akshat.staffregister.domain.TodayFollow
import com.akshat.staffregister.ui.common.followToday

data class DailyPageUiState(
    val isLoading: Boolean = true,
    val date: String = Dates.today(),
    val isToday: Boolean = true,
    /** The day's entries, the latest written first, so the newest is always in view (Phase U2). */
    val rows: List<DailyEntry> = emptyList(),
    val totals: DailyTotals = DailyTotals(0, 0),
    /** Every party with its balance, for the entry form's search and preview. */
    val parties: List<PartySummary> = emptyList(),
    val recentIds: List<String> = emptyList(),
    /** Entries waiting on the Daily Panna, on any day, to be settled or carried over. */
    val waiting: Int = 0
)

/** The daily page: one date at a time, its entries and its Money in / Money out. */
@OptIn(ExperimentalCoroutinesApi::class)
class DailyPageViewModel(container: AppContainer) : ViewModel() {
    private val repo = container.registerRepository
    private val settings = container.registerSettings
    private val date = MutableStateFlow(container.todayClock.today.value)

    init {
        // A page left open on today moves on to the new day at midnight (Phase S2).
        followToday(container.todayClock.today) { old, new -> date.value = TodayFollow.date(date.value, old, new) }
    }

    private val day = date.flatMapLatest { d -> repo.observeDay(d).map { d to it } }

    val uiState: StateFlow<DailyPageUiState> = combine(
        day, repo.observeParties(), repo.observeRecentPartyIds(), repo.observeWaitingCount()
    ) { (d, rows), parties, recent, waiting ->
        DailyPageUiState(
            isLoading = false,
            date = d,
            isToday = d >= Dates.today(),
            rows = rows.asReversed(),
            totals = DailyPageLogic.totals(rows.map { RegisterLine(it.entry.entryDate, it.entry.type, it.entry.signedAmountPaise, it.entry.settledToday, it.entry.partyId, it.paidAtCheckout) }),
            parties = parties,
            recentIds = recent,
            waiting = waiting
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DailyPageUiState())

    val settling = SettleController(repo, viewModelScope)

    var lastChoiceMoney: Boolean
        get() = settings.lastChoiceMoney
        set(value) {
            settings.lastChoiceMoney = value
        }

    fun shiftDay(days: Long) {
        val next = Dates.shift(date.value, days)
        if (next <= Dates.today()) date.value = next
    }

    fun setDate(value: String) {
        if (value <= Dates.today()) date.value = value
    }

    /** Saves the entry, with a discount let go alongside a payment when [discountPaise] is above 0. */
    fun add(draft: EntryDraft, discountPaise: Long = 0L, onSaved: (String?) -> Unit = {}) {
        viewModelScope.launch {
            onSaved(if (discountPaise > 0) repo.addPaymentWithDiscount(draft, discountPaise) else repo.addEntry(draft))
        }
    }

    suspend fun clearingLines(partyId: String): List<ClearingLine> = repo.clearingLines(partyId)

    fun update(id: String, draft: EntryDraft, onSaved: (RegisterEntryEntity?) -> Unit = {}) {
        viewModelScope.launch {
            val previous = repo.updateEntry(id, draft)
            if (previous == null && draft.settledToday) _notice.value = SETTLED_TOGETHER_NOTICE
            onSaved(previous)
        }
    }

    fun updateDiscount(entry: RegisterEntryEntity, amountPaise: Long, note: String?, onSaved: (RegisterEntryEntity?) -> Unit) {
        viewModelScope.launch {
            val previous = repo.updateDiscount(entry.id, amountPaise, note)
            if (previous == null && entry.settledToday) _notice.value = SETTLED_TOGETHER_NOTICE
            onSaved(previous)
        }
    }

    fun revert(previous: RegisterEntryEntity) {
        viewModelScope.launch { repo.revertEntry(previous) }
    }

    /** [settled] goods may be refused, while a payment is settled together with them. */
    fun delete(id: String, settled: Boolean = false, onDeleted: (List<RegisterEntryEntity>) -> Unit = {}) {
        viewModelScope.launch {
            val removed = repo.deleteEntry(id)
            if (removed.isEmpty() && settled) _notice.value = SETTLED_TOGETHER_NOTICE
            onDeleted(removed)
        }
    }

    fun restore(entries: List<RegisterEntryEntity>) {
        viewModelScope.launch { repo.restoreEntries(entries) }
    }

    private val _notice = MutableStateFlow<String?>(null)
    /** Something to tell the owner, e.g. a new party that could not be linked; null when nothing. */
    val notice: StateFlow<String?> = _notice

    fun clearNotice() { _notice.value = null }

    fun addParty(draft: PartyDraft, opening: OpeningBalance?, linkTo: String?, onAdded: (String?) -> Unit) {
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
