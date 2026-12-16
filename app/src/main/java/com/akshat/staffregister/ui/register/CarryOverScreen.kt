package com.akshat.staffregister.ui.register

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.akshat.staffregister.AppContainer
import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.data.local.RegisterEntryEntity
import com.akshat.staffregister.data.repository.DailyEntry
import com.akshat.staffregister.domain.CarryOverRules
import com.akshat.staffregister.domain.EntryPlace
import com.akshat.staffregister.notifications.Notifications
import com.akshat.staffregister.notifications.ReminderKind
import com.akshat.staffregister.notifications.ReminderScheduler
import com.akshat.staffregister.notifications.canScheduleExact
import com.akshat.staffregister.notifications.formatMinutes
import com.akshat.staffregister.notifications.notificationsAllowed
import com.akshat.staffregister.ui.common.Button
import com.akshat.staffregister.ui.common.IconButton
import com.akshat.staffregister.ui.common.LedgerRule
import com.akshat.staffregister.ui.common.SectionHeading
import com.akshat.staffregister.ui.common.SimpleFactory
import com.akshat.staffregister.ui.common.TopAppBar
import com.akshat.staffregister.ui.common.rememberContainer
import com.akshat.staffregister.ui.common.rememberRetained
import com.akshat.staffregister.ui.security.rememberOwnerCheck
import com.akshat.staffregister.ui.settings.ReminderTimeDialog
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

fun DailyEntry.place(): EntryPlace = CarryOverRules.place(entry.settledToday, entry.carriedOver)

data class CarryOverUiState(
    val isLoading: Boolean = true,
    val today: String = Dates.today(),
    /** Waiting or already in the register, in the order they were written, day by day. */
    val open: List<DailyEntry> = emptyList(),
    /** Settled: listed last, struck through, and never carried over. */
    val settled: List<DailyEntry> = emptyList()
) {
    val waitingIds: List<String> get() = open.filter { it.place() == EntryPlace.WAITING }.map { it.entry.id }
    val days: Map<String, List<DailyEntry>> get() = open.groupBy { it.entry.entryDate }
}

/** Everything written today (and whatever still waits from other days), to settle or carry over. */
@OptIn(ExperimentalCoroutinesApi::class)
class CarryOverViewModel(container: AppContainer) : ViewModel() {
    private val repo = container.registerRepository
    private val appScope = container.appScope
    val settling = SettleController(repo, viewModelScope)

    val uiState: StateFlow<CarryOverUiState> = container.todayClock.today
        .flatMapLatest { today -> repo.observeCarryOverList(today).map { today to it } }
        .map { (today, rows) ->
            val (open, settled) = CarryOverRules.arrange(rows) { it.place() }
            CarryOverUiState(isLoading = false, today = today, open = open, settled = settled)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CarryOverUiState())

    private val _carried = MutableStateFlow<List<String>?>(null)
    /** The entries just carried over, for the message and its Undo. */
    val carried: StateFlow<List<String>?> = _carried

    /** Runs outside this screen, so leaving it straight after the fingerprint never stops it half way. */
    fun carryOver(ids: List<String>) {
        appScope.launch { _carried.value = repo.carryOver(ids) }
    }

    fun undo(ids: List<String>) {
        appScope.launch { repo.undoCarryOver(ids) }
    }

    fun clearCarried() { _carried.value = null }
}

/**
 * The end-of-day list: every entry in the order it was written, the settled ones at the end struck
 * through, and one button that carries the rest over to the register after the owner's fingerprint.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CarryOverScreen(onBack: () -> Unit, onOpenParty: (String) -> Unit, onEditBill: (String) -> Unit) {
    val container = rememberContainer()
    val context = LocalContext.current
    val vm: CarryOverViewModel = viewModel(key = "carry-over", factory = SimpleFactory { CarryOverViewModel(container) })
    val entries: DailyPageViewModel = viewModel(key = "carry-over-edit", factory = SimpleFactory { DailyPageViewModel(container) })
    var editing by rememberRetained<RegisterEntryEntity?>("carry-over-form") { null }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val carried by vm.carried.collectAsStateWithLifecycle()
    val reminders by container.reminderSettings.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val owner = rememberOwnerCheck()
    var pickTime by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    val waiting = state.waitingIds

    fun showUndo(message: String, onUndo: () -> Unit) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(message, actionLabel = "Undo", withDismissAction = true, duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) onUndo()
        }
    }

    LaunchedEffect(carried) {
        val ids = carried ?: return@LaunchedEffect
        vm.clearCarried()
        if (ids.isNotEmpty()) {
            Notifications.clearCarryOver(context)
            showUndo("${entriesText(ids.size)} carried over to the register") { vm.undo(ids) }
        }
    }
    SettleHost(vm.settling, ::showUndo)
    EntryEditor(entries, editing, onClose = { editing = null }, showUndo = ::showUndo)

    fun edit(e: RegisterEntryEntity) = when (editPlace(e.type, e.billId != null)) {
        EditPlace.BILL -> onEditBill(e.billId!!)
        EditPlace.ACCOUNT -> onOpenParty(e.partyId!!)
        EditPlace.HERE -> editing = e
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("Carry over") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                }
            )
        },
        bottomBar = {
            Surface(color = cs.surfaceContainer, tonalElevation = 3.dp) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
                    Button(
                        onClick = {
                            owner.ask("Carry over to the register", entriesText(waiting.size)) { vm.carryOver(waiting) }
                        },
                        enabled = waiting.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    ) {
                        Icon(Icons.Default.Fingerprint, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (waiting.isEmpty()) "Nothing to carry over" else "Carry over ${entriesText(waiting.size)}")
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 16.dp)) {
            item(key = "reminder") {
                val off = !reminders.carryOverEnabled
                Row(
                    Modifier.fillMaxWidth().clickable { pickTime = true }.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Alarm, contentDescription = null, tint = cs.primary)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (off) "Reminder is off" else "Reminder at ${formatMinutes(reminders.carryOverMinutes)}",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            when {
                                off -> "Tap to choose a time"
                                !notificationsAllowed(context) -> "Notifications are off for this app, so it cannot appear. Turn them on in Settings."
                                !canScheduleExact(context) -> "Tap to choose the time. It may come late until exact alarms are allowed in Settings."
                                else -> "Tap to choose the time"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                }
                LedgerRule()
            }
            if (!state.isLoading && state.open.isEmpty() && state.settled.isEmpty()) {
                item(key = "empty") {
                    Text(
                        "Nothing written today yet.",
                        color = cs.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(24.dp)
                    )
                }
            }
            state.days.forEach { (date, rows) ->
                item(key = "day-$date") {
                    SectionHeading(
                        if (date == state.today) "Today" else Dates.shortDisplay(date),
                        trailing = entriesText(rows.size),
                        modifier = Modifier.animateItem()
                    )
                }
                items(rows, key = { it.entry.id }) { row ->
                    DailyRow(
                        row, fresh = false, onClick = null, modifier = Modifier.animateItem(),
                        onEdit = { edit(row.entry) },
                        onSettle = { vm.settling.ask(row.entry.id, it) }
                    )
                }
            }
            if (state.settled.isNotEmpty()) {
                item(key = "settled") {
                    SectionHeading("Settled", trailing = "not carried over", modifier = Modifier.animateItem())
                }
                items(state.settled, key = { it.entry.id }) { row ->
                    DailyRow(
                        row, fresh = false, onClick = null, modifier = Modifier.animateItem(),
                        showDate = row.entry.entryDate != state.today,
                        onEdit = { edit(row.entry) },
                        onSettle = { vm.settling.ask(row.entry.id, it) }
                    )
                }
            }
        }
    }

    if (pickTime) {
        ReminderTimeDialog(
            title = "Carry-over reminder",
            initialMinutes = reminders.carryOverMinutes,
            onDismiss = { pickTime = false },
            onConfirm = { minutes ->
                container.reminderSettings.setTime(ReminderKind.CARRY_OVER, minutes)
                container.reminderSettings.setCarryOverEnabled(true)
                ReminderScheduler.scheduleAll(context)
                pickTime = false
            }
        )
    }
}

/** "1 entry", "5 entries". */
fun entriesText(count: Int): String = if (count == 1) "1 entry" else "$count entries"
