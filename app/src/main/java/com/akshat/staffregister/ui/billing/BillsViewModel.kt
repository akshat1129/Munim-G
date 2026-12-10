package com.akshat.staffregister.ui.billing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.akshat.staffregister.AppContainer
import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.data.local.BillRow
import com.akshat.staffregister.domain.BillSearch
import com.akshat.staffregister.domain.model.BillStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import com.akshat.staffregister.domain.TodayFollow
import com.akshat.staffregister.ui.common.followToday

data class BillsUiState(
    val isLoading: Boolean = true,
    val date: String = Dates.today(),
    val isToday: Boolean = true,
    val query: String = "",
    /** The day's bills, or every matching bill while searching; newest first. */
    val rows: List<BillRow> = emptyList(),
    /** The day's bills that are not cancelled, and what they come to. */
    val dayCount: Int = 0,
    val dayTotalPaise: Long = 0
) {
    val isSearching: Boolean get() = query.isNotBlank()
}

/** The Bills tab (scope 9.4): one date at a time, or a search by customer name or bill number. */
@OptIn(ExperimentalCoroutinesApi::class)
class BillsViewModel(container: AppContainer) : ViewModel() {
    private val repo = container.billRepository
    private val date = MutableStateFlow(container.todayClock.today.value)
    private val query = MutableStateFlow("")

    init {
        // A Bills tab left open on today moves on to the new day at midnight (Phase S2).
        followToday(container.todayClock.today) { old, new -> date.value = TodayFollow.date(date.value, old, new) }
    }

    private val day = date.flatMapLatest { d -> repo.observeBillsOn(d).map { d to it } }
    private val found = query.flatMapLatest { q ->
        if (q.isBlank()) kotlinx.coroutines.flow.flowOf(emptyList())
        else repo.observeAllBills().map { all -> all.filter { BillSearch.matches(it.billNumber, it.customerName, q) } }
    }

    val uiState: StateFlow<BillsUiState> = combine(day, found, query) { (d, dayRows), matches, q ->
        val active = dayRows.filter { it.status == BillStatus.ACTIVE }
        BillsUiState(
            isLoading = false,
            date = d,
            isToday = d >= Dates.today(),
            query = q,
            rows = if (q.isBlank()) dayRows else matches,
            dayCount = active.size,
            dayTotalPaise = active.sumOf { it.totalPaise }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BillsUiState())

    fun shiftDay(days: Long) {
        val next = Dates.shift(date.value, days)
        if (next <= Dates.today()) date.value = next
    }

    fun setDate(value: String) {
        if (value <= Dates.today()) date.value = value
    }

    fun setQuery(value: String) { query.value = value }
}
