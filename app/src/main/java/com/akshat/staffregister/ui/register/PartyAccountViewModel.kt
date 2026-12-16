package com.akshat.staffregister.ui.register

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.akshat.staffregister.AppContainer
import com.akshat.staffregister.data.local.PartyEntity
import com.akshat.staffregister.data.local.RegisterEntryEntity
import com.akshat.staffregister.data.repository.EntryDraft
import com.akshat.staffregister.data.repository.PartyDeletePreview
import com.akshat.staffregister.data.repository.PartyDraft
import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.data.repository.toClearingLine
import com.akshat.staffregister.domain.BillState
import com.akshat.staffregister.domain.BillStatus
import com.akshat.staffregister.domain.Clearing
import com.akshat.staffregister.domain.ClearingLine
import com.akshat.staffregister.domain.CreditStatus
import com.akshat.staffregister.domain.PartySummary
import com.akshat.staffregister.domain.model.RegisterBook
import com.akshat.staffregister.domain.model.RegisterEntryType
import com.akshat.staffregister.domain.RegisterBalances
import com.akshat.staffregister.domain.RegisterLine
import com.akshat.staffregister.domain.RegisterRules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * One history line with the balance after it and its clearing state (scope 7.2): [bill] for a sale,
 * purchase or owed opening balance; [credit] for a payment, discount, set-off or opening advance.
 * [overdueDays] is set on an overdue bill of a Local party.
 */
data class PartyEntryRow(
    val entry: RegisterEntryEntity,
    val runningPaise: Long,
    val bill: BillStatus? = null,
    val credit: CreditStatus? = null,
    val clearedByType: RegisterEntryType? = null,
    val overdueDays: Long? = null
)

/** The account's history filter (scope 6.4): everything, bills not yet paid, or a date range. */
enum class HistoryFilter { ALL, OPEN_BILLS, DATES }

data class PartyAccountUiState(
    val isLoading: Boolean = true,
    val party: PartyEntity? = null,
    val balancePaise: Long = 0L,
    /** Newest first, as in the staff ledger: every entry in the register. */
    val rows: List<PartyEntryRow> = emptyList(),
    /** Written on the Daily Panna but not carried over yet, in order: not part of the balance. */
    val waiting: List<RegisterEntryEntity> = emptyList(),
    val filter: HistoryFilter = HistoryFilter.ALL,
    /** First and last day (inclusive) when [filter] is DATES. */
    val range: Pair<String, String>? = null,
    val canChangeType: Boolean = true,
    val allParties: List<PartySummary> = emptyList(),
    /** This party as a summary (with its balance and link). */
    val summary: PartySummary? = null,
    /** The same person's other side, when linked (owner decision 20). */
    val linked: PartySummary? = null
) {
    /** The balance once the waiting entries are carried over. */
    val expectedPaise: Long get() = balancePaise + waiting.sumOf { it.signedAmountPaise }

    val sides: LinkedSides? get() = if (summary != null && linked != null) LinkedSides.of(summary, linked) else null

    /** The rows the filter lets through. Running balances stay those of the full history. */
    val visibleRows: List<PartyEntryRow>
        get() = when (filter) {
            HistoryFilter.ALL -> rows
            HistoryFilter.OPEN_BILLS -> rows.filter { it.bill != null && it.bill.state != BillState.CLEARED }
            HistoryFilter.DATES -> range?.let { (from, to) -> rows.filter { it.entry.entryDate in from..to } } ?: rows
        }
}

class PartyAccountViewModel(container: AppContainer, private val partyId: String) : ViewModel() {
    private val repo = container.registerRepository
    private val backup = container.backupRepository
    private val settings = container.registerSettings

    private val _deletePreview = MutableStateFlow<PartyDeletePreview?>(null)
    val deletePreview: StateFlow<PartyDeletePreview?> = _deletePreview.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val filter = MutableStateFlow(HistoryFilter.ALL)
    private val range = MutableStateFlow<Pair<String, String>?>(null)

    val uiState: StateFlow<PartyAccountUiState> = combine(
        repo.observeParty(partyId), repo.observeEntries(partyId), repo.observeParties(), filter, range
    ) { party, everything, all, f, r ->
        // Settled entries stay on their Daily Panna; only what was carried over is in the account.
        val entries = everything.filter { it.carriedOver && !it.settledToday }
        val lines = entries.map { RegisterLine(it.entryDate, it.type, it.signedAmountPaise, it.settledToday) }
        val running = RegisterBalances.runningBalances(lines)
        val summary = all.firstOrNull { it.id == partyId }
        val clearing = Clearing.clear(entries.map { it.toClearingLine() })
        val typeById = entries.associate { it.id to it.type }
        val today = Dates.today()
        val local = party?.book == RegisterBook.LOCAL
        PartyAccountUiState(
            isLoading = false,
            party = party,
            balancePaise = RegisterBalances.balance(lines),
            rows = entries.mapIndexed { i, e ->
                val bill = clearing.bills[e.id]
                val overdue = bill != null && local && Clearing.isOverdue(e.entryDate, bill.state, today)
                PartyEntryRow(
                    e, running[i], bill, clearing.credits[e.id],
                    clearedByType = bill?.clearedBy?.let { typeById[it] },
                    overdueDays = if (overdue) Dates.daysBetween(e.entryDate, today) else null
                )
            }.asReversed(),
            waiting = everything.filter { it.isWaiting },
            filter = f,
            range = r,
            canChangeType = RegisterRules.canChangeType(everything.map { it.type }, linked = party?.linkedPartyId != null),
            allParties = all,
            summary = summary,
            linked = party?.linkedPartyId?.let { id -> all.firstOrNull { it.id == id } }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PartyAccountUiState())

    fun setFilter(value: HistoryFilter) {
        filter.value = value
    }

    /** Shows only [from]..[to] (inclusive), or everything again when null. */
    fun setRange(value: Pair<String, String>?) {
        range.value = value
        filter.value = if (value == null) HistoryFilter.ALL else HistoryFilter.DATES
    }

    // ----- entries (each reports what an Undo needs) -----

    /** A payment with a small remainder let go as a discount, saved together. Reports the payment's id. */
    fun addPaymentWithDiscount(draft: EntryDraft, discountPaise: Long, onSaved: (String?) -> Unit = {}) {
        viewModelScope.launch { onSaved(repo.addPaymentWithDiscount(draft, discountPaise)) }
    }

    fun updateDiscount(id: String, amountPaise: Long, note: String?, onSaved: (RegisterEntryEntity?) -> Unit = {}) {
        viewModelScope.launch { onSaved(repo.updateDiscount(id, amountPaise, note)) }
    }

    suspend fun clearingLines(id: String): List<ClearingLine> = repo.clearingLines(id)

    fun addDraft(draft: EntryDraft, onSaved: (String?) -> Unit = {}) {
        viewModelScope.launch { onSaved(repo.addEntry(draft)) }
    }

    fun updateDraft(id: String, draft: EntryDraft, onSaved: (RegisterEntryEntity?) -> Unit = {}) {
        viewModelScope.launch { onSaved(repo.updateEntry(id, draft)) }
    }

    var lastChoiceMoney: Boolean
        get() = settings.lastChoiceMoney
        set(value) {
            settings.lastChoiceMoney = value
        }

    fun addEntry(input: EntryInput, onSaved: (String?) -> Unit = {}) {
        viewModelScope.launch {
            onSaved(repo.addEntry(partyId, input.type, input.date, input.amountPaise, input.note, input.outstanding))
        }
    }

    fun updateEntry(id: String, input: EntryInput, onSaved: (RegisterEntryEntity?) -> Unit = {}) {
        viewModelScope.launch {
            onSaved(repo.updateEntry(id, input.type, input.date, input.amountPaise, input.note, input.outstanding))
        }
    }

    fun revertEntry(previous: RegisterEntryEntity) {
        viewModelScope.launch { repo.revertEntry(previous) }
    }

    fun revertEntries(previous: List<RegisterEntryEntity>) {
        viewModelScope.launch { repo.revertEntries(previous) }
    }

    // ----- linked party and set-off -----

    fun setOff(amountPaise: Long, date: String, note: String?, onSaved: (Pair<String, String>?) -> Unit = {}) {
        viewModelScope.launch { onSaved(repo.setOff(partyId, amountPaise, date, note)) }
    }

    fun updateSetOff(entryId: String, amountPaise: Long, date: String, note: String?, onSaved: (List<RegisterEntryEntity>) -> Unit = {}) {
        viewModelScope.launch { onSaved(repo.updateSetOff(entryId, amountPaise, date, note)) }
    }

    fun link(otherId: String) {
        viewModelScope.launch { repo.linkParties(partyId, otherId)?.let { _error.value = it } }
    }

    fun addLinkedParty() {
        viewModelScope.launch { if (repo.addLinkedParty(partyId) == null) _error.value = "Could not add the other side." }
    }

    fun unlink() {
        viewModelScope.launch { repo.unlinkParty(partyId) }
    }

    /** Deletes the entry (both halves of a set-off) and reports what was removed. */
    fun deleteEntry(id: String, onDeleted: (List<RegisterEntryEntity>) -> Unit = {}) {
        viewModelScope.launch { onDeleted(repo.deleteEntry(id)) }
    }

    fun restoreEntries(entries: List<RegisterEntryEntity>) {
        viewModelScope.launch { repo.restoreEntries(entries) }
    }

    // ----- the party -----

    fun saveDetails(draft: PartyDraft) {
        viewModelScope.launch {
            if (!repo.updateParty(partyId, draft)) {
                _error.value = "The type cannot change once entries are recorded, so nothing was changed."
            }
        }
    }

    fun setArchived(archived: Boolean) {
        viewModelScope.launch { repo.setArchived(partyId, archived) }
    }

    fun prepareDelete() {
        viewModelScope.launch { _deletePreview.value = repo.deletePreview(partyId) }
    }

    fun cancelDelete() {
        _deletePreview.value = null
    }

    /** Saves a safety copy first; if that fails, nothing is deleted. [onDone] runs after the delete. */
    fun deleteParty(onDone: () -> Unit) {
        viewModelScope.launch {
            try {
                backup.saveSafetyCopy()
                val deleted = repo.deleteParty(partyId)
                _deletePreview.value = null
                if (deleted) onDone() else _error.value = "Not deleted: credit bills are linked to this party. Archive it instead."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = "Could not delete safely, so nothing was deleted."
            }
        }
    }

    fun reportError(message: String) {
        _error.value = message
    }

    fun clearError() {
        _error.value = null
    }
}
