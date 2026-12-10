package com.akshat.staffregister.ui.attendance

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.akshat.staffregister.AppContainer
import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.domain.model.AttendanceStatus
import com.akshat.staffregister.domain.model.Half
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.akshat.staffregister.domain.TodayFollow
import com.akshat.staffregister.ui.common.followToday

data class AttendanceRow(
    val employeeId: String,
    val name: String,
    val first: AttendanceStatus?,
    val second: AttendanceStatus?,
    val wageSet: Boolean
)

data class AttendanceUiState(
    val date: String,
    val rows: List<AttendanceRow>,
    val isLoading: Boolean
) {
    val isToday: Boolean get() = date >= Dates.today()

    /** Staff with at least one half Present. */
    val presentCount: Int get() = rows.count { it.first == AttendanceStatus.PRESENT || it.second == AttendanceStatus.PRESENT }

    /** Staff marked Absent for both halves. */
    val absentCount: Int get() = rows.count { it.first == AttendanceStatus.ABSENT && it.second == AttendanceStatus.ABSENT }

    /** Staff with a half still not marked; "All present" fills those halves. */
    val unmarkedCount: Int get() = rows.count { it.first == null || it.second == null }
}

@OptIn(ExperimentalCoroutinesApi::class)
class AttendanceViewModel(private val container: AppContainer) : ViewModel() {

    private val employees = container.employeeRepository
    private val attendance = container.attendanceRepository
    private val selectedDate = MutableStateFlow(container.todayClock.today.value)

    init {
        // The Today page left open moves on to the new day at midnight (Phase S2).
        followToday(container.todayClock.today) { old, new ->
            selectedDate.value = TodayFollow.date(selectedDate.value, old, new)
        }
    }

    val uiState: StateFlow<AttendanceUiState> = selectedDate.flatMapLatest { date ->
        combine(
            employees.activeEmployees,
            attendance.observeForDate(date),
            employees.observeEmployeeIdsWithWage()
        ) { emps, records, withWage ->
            val byEmployee = records.associateBy { it.employeeId }
            AttendanceUiState(
                date = date,
                rows = emps.map { e ->
                    val r = byEmployee[e.id]
                    AttendanceRow(e.id, e.name, r?.firstHalf, r?.secondHalf, e.id in withWage)
                },
                isLoading = false
            )
        }
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        AttendanceUiState(selectedDate.value, emptyList(), true)
    )

    /** Future dates are not a normal workflow, so they are ignored. */
    fun setDate(date: String) {
        if (date <= Dates.today()) selectedDate.value = date
    }

    fun shiftDay(days: Long) = setDate(Dates.shift(selectedDate.value, days))

    /** One tap: Not marked -> Present -> Absent -> Not marked. */
    fun cycleStatus(employeeId: String, half: Half) {
        val date = selectedDate.value
        viewModelScope.launch { attendance.cycleStatus(employeeId, date, half) }
    }

    fun setStatus(employeeId: String, half: Half, status: AttendanceStatus?, date: String = selectedDate.value) {
        viewModelScope.launch { attendance.setStatus(employeeId, date, half, status) }
    }

    /** Marks Present every half not yet marked on the shown date; [onDone] gets what changed, for Undo. */
    fun markAllPresent(onDone: (date: String, changed: List<Pair<String, Half>>) -> Unit) {
        val date = selectedDate.value
        val ids = uiState.value.rows.map { it.employeeId }
        viewModelScope.launch { onDone(date, attendance.markUnmarkedPresent(ids, date)) }
    }

    fun undoMarkAll(date: String, changed: List<Pair<String, Half>>) {
        viewModelScope.launch { attendance.clearHalves(changed, date) }
    }

    fun addEmployee(name: String, dailyWagePaise: Long?, notes: String?) {
        viewModelScope.launch { employees.addEmployee(name, dailyWagePaise, notes) }
    }
}
