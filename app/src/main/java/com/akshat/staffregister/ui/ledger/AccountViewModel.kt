package com.akshat.staffregister.ui.ledger

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.akshat.staffregister.AppContainer
import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.data.local.EmployeeEntity
import com.akshat.staffregister.data.local.LedgerTransactionEntity
import com.akshat.staffregister.data.repository.DeletePreview
import com.akshat.staffregister.domain.ActivityFilters
import com.akshat.staffregister.domain.ActivityScope
import com.akshat.staffregister.domain.ActivityTypeFilter
import com.akshat.staffregister.domain.BalanceCalculator
import com.akshat.staffregister.domain.LastPayout
import com.akshat.staffregister.domain.PayoutInfo
import com.akshat.staffregister.domain.WageCalculator
import com.akshat.staffregister.domain.model.DayStatus
import com.akshat.staffregister.domain.model.LedgerEntry
import com.akshat.staffregister.domain.model.LedgerType
import com.akshat.staffregister.domain.model.MonthSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.YearMonth
import com.akshat.staffregister.domain.TodayFollow
import com.akshat.staffregister.ui.common.followToday

data class LedgerDisplayRow(
    val id: String,
    val date: String,
    val type: LedgerType,
    val signedAmountPaise: Long,
    val note: String?,
    val attendanceRecordId: String?,
    val runningPaise: Long,
    val description: String
) {
    /** Wage credits come from attendance; only manual payments and advances can be edited here. */
    val isManual: Boolean get() = attendanceRecordId == null
}

/** Which part of the history is listed: a date scope plus an optional type filter. */
data class ActivityFilterState(
    val scope: ActivityScope,
    val type: ActivityTypeFilter,
    val from: String,
    val to: String
)

data class AccountUiState(
    val employee: EmployeeEntity?,
    val balancePaise: Long,
    val currentWagePaise: Long?,
    val month: YearMonth,
    val filter: ActivityFilterState,
    val summary: MonthSummary,
    /** Earned / paid across the whole selected date scope (ignores the type filter). */
    val scopeEarnedPaise: Long,
    val scopePaidPaise: Long,
    val rows: List<LedgerDisplayRow>,
    val dayStatuses: Map<String, DayStatus>,
    val lastPayout: LastPayout?
) {
    val canGoNextMonth: Boolean get() = month < YearMonth.now()
}

private data class LedgerPart(
    val balancePaise: Long,
    val month: YearMonth,
    val filter: ActivityFilterState,
    val summary: MonthSummary,
    val scopeEarnedPaise: Long,
    val scopePaidPaise: Long,
    val rows: List<LedgerDisplayRow>,
    val dayStatuses: Map<String, DayStatus>,
    val lastPayout: LastPayout?
)

@OptIn(ExperimentalCoroutinesApi::class)
class AccountViewModel(container: AppContainer, private val employeeId: String) : ViewModel() {
    private val employees = container.employeeRepository
    private val ledger = container.ledgerRepository
    private val backup = container.backupRepository

    private val month = MutableStateFlow(YearMonth.now())
    private val filter = MutableStateFlow(
        ActivityFilterState(
            scope = ActivityScope.MONTH,
            type = ActivityTypeFilter.ALL,
            from = YearMonth.now().atDay(1).toString(),
            to = Dates.today()
        )
    )

    init {
        // The current month, and a range ending today, move on with the date (Phase S2).
        followToday(container.todayClock.today) { old, new ->
            month.value = TodayFollow.month(month.value, old, new)
            filter.update { f ->
                val from = if (f.from == YearMonth.from(Dates.parse(old)).atDay(1).toString() && f.scope == ActivityScope.MONTH)
                    YearMonth.from(Dates.parse(new)).atDay(1).toString() else f.from
                f.copy(from = from, to = TodayFollow.date(f.to, old, new))
            }
        }
    }

    private val _deletePreview = MutableStateFlow<DeletePreview?>(null)
    val deletePreview: StateFlow<DeletePreview?> = _deletePreview.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val monthAttendance = month.flatMapLatest { m ->
        val (start, end) = Dates.monthBounds(m)
        ledger.observeAttendanceInRange(employeeId, start, end)
    }

    private val ledgerPart = combine(
        ledger.observeEntries(employeeId), monthAttendance, month, filter
    ) { entities, attendance, m, f ->
        val entries = entities.map { LedgerEntry(it.transactionDate, it.type, it.signedAmountPaise) }
        val running = BalanceCalculator.runningBalances(entries)
        val dayById = attendance.associate { it.id to WageCalculator.dayStatus(it.firstHalf, it.secondHalf) }
        val allRows = entities.mapIndexed { i, e ->
            LedgerDisplayRow(
                id = e.id,
                date = e.transactionDate,
                type = e.type,
                signedAmountPaise = e.signedAmountPaise,
                note = e.note,
                attendanceRecordId = e.attendanceRecordId,
                runningPaise = running[i],
                description = describe(e, dayById)
            )
        }
        val result = ActivityFilters.apply(entries, f.scope, f.type, m, f.from, f.to)
        LedgerPart(
            balancePaise = BalanceCalculator.balance(entries),
            month = m,
            filter = f,
            summary = BalanceCalculator.monthSummary(entries, m),
            scopeEarnedPaise = result.earnedPaise,
            scopePaidPaise = result.paidPaise,
            rows = result.indices.map { allRows[it] },
            dayStatuses = attendance.associate { it.workDate to WageCalculator.dayStatus(it.firstHalf, it.secondHalf) },
            lastPayout = PayoutInfo.last(entries)
        )
    }

    val uiState: StateFlow<AccountUiState> = combine(
        employees.observeById(employeeId), employees.observeCurrentWage(employeeId), ledgerPart
    ) { employee, wage, part ->
        AccountUiState(
            employee = employee,
            balancePaise = part.balancePaise,
            currentWagePaise = wage,
            month = part.month,
            filter = part.filter,
            summary = part.summary,
            scopeEarnedPaise = part.scopeEarnedPaise,
            scopePaidPaise = part.scopePaidPaise,
            rows = part.rows,
            dayStatuses = part.dayStatuses,
            lastPayout = part.lastPayout
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        AccountUiState(
            employee = null, balancePaise = 0L, currentWagePaise = null, month = YearMonth.now(),
            filter = filter.value, summary = MonthSummary(0, 0, 0, 0), scopeEarnedPaise = 0L,
            scopePaidPaise = 0L, rows = emptyList(), dayStatuses = emptyMap(), lastPayout = null
        )
    )

    private fun describe(e: LedgerTransactionEntity, dayById: Map<String, DayStatus>): String = when (e.type) {
        LedgerType.WAGE_EARNED -> {
            val day = e.attendanceRecordId?.let { dayById[it] }
            val suffix = when (day) {
                DayStatus.FULL_DAY -> " · Full day"
                DayStatus.HALF_DAY -> " · Half day"
                else -> ""
            }
            "Wage earned$suffix"
        }
        LedgerType.WAGE_PAYMENT -> "Wage payment"
        LedgerType.ADVANCE -> "Advance"
        LedgerType.OPENING_BALANCE -> "Opening balance"
    }

    // ---- month and activity filters ----

    fun shiftMonth(delta: Long) {
        val next = month.value.plusMonths(delta)
        if (next <= YearMonth.now()) month.value = next
    }

    fun setScope(scope: ActivityScope) = filter.update { it.copy(scope = scope) }
    fun setTypeFilter(type: ActivityTypeFilter) = filter.update { it.copy(type = type) }
    fun setCustomFrom(date: String) = filter.update { it.copy(from = date) }
    fun setCustomTo(date: String) = filter.update { it.copy(to = date) }

    // ---- transactions (each reports what an Undo needs) ----

    fun addTransaction(
        type: LedgerType, date: String, amountPaise: Long, note: String?,
        onSaved: (newId: String?) -> Unit = {}
    ) {
        viewModelScope.launch { onSaved(ledger.addTransaction(employeeId, type, date, amountPaise, note)) }
    }

    fun updateTransaction(
        id: String, type: LedgerType, date: String, amountPaise: Long, note: String?,
        onSaved: (previous: LedgerTransactionEntity?) -> Unit = {}
    ) {
        viewModelScope.launch { onSaved(ledger.updateTransaction(id, type, date, amountPaise, note)) }
    }

    fun deleteTransaction(id: String, onDeleted: (deleted: LedgerTransactionEntity?) -> Unit = {}) {
        viewModelScope.launch { onDeleted(ledger.deleteTransaction(id)) }
    }

    fun restoreTransaction(entry: LedgerTransactionEntity) {
        viewModelScope.launch { ledger.restoreTransaction(entry) }
    }

    // ---- employee management ----

    fun saveDetails(name: String, wagePaise: Long?, notes: String?, currentWagePaise: Long?) {
        viewModelScope.launch {
            employees.updateDetails(employeeId, name, notes)
            if (wagePaise != null && wagePaise != currentWagePaise) employees.changeWage(employeeId, wagePaise)
        }
    }

    fun setActive(active: Boolean) {
        viewModelScope.launch { employees.setActive(employeeId, active) }
    }

    // ---- permanent delete (inactive employees only) ----

    fun prepareDelete() {
        viewModelScope.launch { _deletePreview.value = employees.deletePreview(employeeId) }
    }

    fun cancelDelete() {
        _deletePreview.value = null
    }

    /**
     * Saves a safety copy first, then deletes. If the safety copy cannot be saved, nothing is
     * deleted. [onDone] runs after a successful delete.
     */
    fun deleteEmployee(onDone: () -> Unit) {
        viewModelScope.launch {
            try {
                backup.saveSafetyCopy()
                employees.deleteEmployee(employeeId)
                _deletePreview.value = null
                onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = "Could not delete safely, so nothing was deleted."
            }
        }
    }

    fun clearError() {
        _error.value = null
    }
}
