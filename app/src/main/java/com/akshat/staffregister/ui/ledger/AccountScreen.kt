package com.akshat.staffregister.ui.ledger

import com.akshat.staffregister.ui.common.LedgerAlertDialog
import com.akshat.staffregister.ui.common.SectionHeading
import com.akshat.staffregister.ui.common.LedgerRule
import com.akshat.staffregister.ui.common.MoneyText
import com.akshat.staffregister.ui.common.FitText
import com.akshat.staffregister.ui.common.maxWidthFraction
import com.akshat.staffregister.ui.theme.LocalLedgerColors
import com.akshat.staffregister.ui.common.PageTurn
import com.akshat.staffregister.ui.common.turnPages
import com.akshat.staffregister.ui.common.turningPage
import androidx.compose.animation.AnimatedContent
import com.akshat.staffregister.ui.common.AnimatedAmountText
import com.akshat.staffregister.ui.common.rememberOriginTracker
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import com.akshat.staffregister.ui.common.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import com.akshat.staffregister.ui.common.FilterChip
import androidx.compose.material3.Icon
import com.akshat.staffregister.ui.common.IconButton
import androidx.compose.material3.MaterialTheme
import com.akshat.staffregister.ui.common.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.akshat.staffregister.ui.common.TextButton
import com.akshat.staffregister.ui.common.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.core.formatInr
import com.akshat.staffregister.core.paiseToInput
import com.akshat.staffregister.domain.ActivityScope
import com.akshat.staffregister.domain.ActivityTypeFilter
import com.akshat.staffregister.domain.BalanceCalculator
import com.akshat.staffregister.domain.PayoutInfo
import com.akshat.staffregister.domain.model.LedgerType
import com.akshat.staffregister.ui.common.BalanceChip
import com.akshat.staffregister.ui.common.EmployeeFormDialog
import com.akshat.staffregister.ui.common.SimpleFactory
import com.akshat.staffregister.ui.common.WorkDatePickerDialog
import com.akshat.staffregister.ui.common.rememberContainer
import com.akshat.staffregister.ui.settings.backupStatusLabel
import com.akshat.staffregister.ui.settings.createAndShareBackup
import com.akshat.staffregister.ui.security.UnlockDialog
import kotlinx.coroutines.launch
import com.akshat.staffregister.ui.common.rememberRetained

private sealed interface FormMode {
    data object Add : FormMode
    data class Edit(val row: LedgerDisplayRow) : FormMode
}

private data class PendingTx(
    val editId: String?,
    val type: LedgerType,
    val date: String,
    val amountPaise: Long,
    val note: String?,
    val baseBalancePaise: Long
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountScreen(employeeId: String, onOpenDate: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val container = rememberContainer()
    val scope = rememberCoroutineScope()
    val vm: AccountViewModel = viewModel(
        key = "account-$employeeId",
        factory = SimpleFactory { AccountViewModel(container, employeeId) }
    )
    val state by vm.uiState.collectAsStateWithLifecycle()
    val monthTurn = remember { PageTurn() }
    val deletePreview by vm.deletePreview.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val lastBackup by container.backupSettings.lastBackupAt.collectAsStateWithLifecycle()
    val employee = state.employee
    val snackbarHostState = remember { SnackbarHostState() }
    val addTracker = rememberOriginTracker()
    val cs = MaterialTheme.colorScheme

    var menuOpen by remember { mutableStateOf(false) }
    var showEdit by remember { mutableStateOf(false) }
    var showDeactivate by remember { mutableStateOf(false) }
    var formMode by rememberRetained<FormMode?>("account-form") { null } // survives a rebuild (Phase S2)
    var pending by remember { mutableStateOf<PendingTx?>(null) }
    var actionRow by remember { mutableStateOf<LedgerDisplayRow?>(null) }
    var deleteRow by remember { mutableStateOf<LedgerDisplayRow?>(null) }
    var deleteStep by remember { mutableIntStateOf(0) } // 0 = none, 1 = summary, 2 = type the name
    var typedName by remember { mutableStateOf("") }
    var infoMessage by remember { mutableStateOf<String?>(null) }
    var unlockForBackup by remember { mutableStateOf(false) }
    var pickingFrom by remember { mutableStateOf(false) }
    var pickingTo by remember { mutableStateOf(false) }

    /** A non-blocking message with Undo and a close (✕) button. A new one replaces the old one. */
    fun showUndo(message: String, onUndo: () -> Unit) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = message,
                actionLabel = "Undo",
                withDismissAction = true,
                duration = SnackbarDuration.Long
            )
            if (result == SnackbarResult.ActionPerformed) onUndo()
        }
    }

    fun commit(p: PendingTx) {
        val name = employee?.name ?: "employee"
        if (p.editId == null) {
            vm.addTransaction(p.type, p.date, p.amountPaise, p.note) { newId ->
                if (newId != null) {
                    showUndo("${formatInr(p.amountPaise)} recorded for $name") { vm.deleteTransaction(newId) }
                }
            }
        } else {
            vm.updateTransaction(p.editId, p.type, p.date, p.amountPaise, p.note) { previous ->
                if (previous != null) {
                    showUndo("Transaction updated") {
                        vm.updateTransaction(
                            previous.id, previous.type, previous.transactionDate,
                            -previous.signedAmountPaise, previous.note
                        )
                    }
                }
            }
        }
        pending = null
        formMode = null
    }

    fun closeDelete() {
        deleteStep = 0
        typedName = ""
        vm.cancelDelete()
    }

    val filter = state.filter

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(employee?.name ?: "") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (employee != null) {
                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "More actions")
                            }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text("Edit details") },
                                    onClick = { menuOpen = false; showEdit = true }
                                )
                                if (employee.isActive) {
                                    DropdownMenuItem(
                                        text = { Text("Deactivate") },
                                        onClick = { menuOpen = false; showDeactivate = true }
                                    )
                                } else {
                                    DropdownMenuItem(
                                        text = { Text("Reactivate") },
                                        onClick = { menuOpen = false; vm.setActive(true) }
                                    )
                                    // Permanent delete is only offered for employees who are already inactive.
                                    DropdownMenuItem(
                                        text = { Text("Delete permanently", color = cs.error) },
                                        onClick = {
                                            menuOpen = false
                                            typedName = ""
                                            vm.prepareDelete()
                                            deleteStep = 1
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            )
        }
    ) { padding ->
        if (employee != null) {
            LazyColumn(
                Modifier.fillMaxSize().padding(padding),
                // Extra room at the bottom while the Undo message is showing, so it never hides a row.
                contentPadding = PaddingValues(bottom = if (snackbarHostState.currentSnackbarData != null) 96.dp else 32.dp)
            ) {
                // Cumulative balance is always the headline, whatever month is selected.
                item {
                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        color = cs.surfaceContainer,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Column(Modifier.padding(20.dp)) {
                            AnimatedAmountText(
                                state.balancePaise,
                                style = MaterialTheme.typography.displaySmall,
                                fontWeight = FontWeight.Bold
                            )
                            BalanceChip(BalanceCalculator.meaning(state.balancePaise), Modifier.padding(vertical = 8.dp))
                            val last = state.lastPayout
                            Text(
                                if (last == null) "No payout recorded yet"
                                else "Last paid: ${Dates.shortDisplay(last.date)}, ${formatInr(last.amountPaise)} " +
                                    "(${PayoutInfo.agoLabel(Dates.daysBetween(last.date, Dates.today()))})",
                                style = MaterialTheme.typography.bodyMedium,
                                color = cs.onSurfaceVariant
                            )
                            Text(
                                "Daily wage: " + (state.currentWagePaise?.let { formatInr(it) } ?: "not set"),
                                style = MaterialTheme.typography.bodyMedium,
                                color = cs.onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                            if (!employee.isActive) {
                                Text(
                                    "Inactive: hidden from the attendance register.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = cs.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                            employee.notes?.let {
                                Text(
                                    "Note: $it",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = cs.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }
                    }
                }
                item {
                    Button(
                        onClick = { addTracker.mark(); formMode = FormMode.Add },
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).heightIn(min = 48.dp)
                            .then(addTracker.modifier)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Add Transaction")
                    }
                }

                // Month selector: drives the summary and calendar (and the list when "Month" is chosen).
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 16.dp, start = 4.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { vm.shiftMonth(-1) }) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous month", tint = cs.primary)
                        }
                        Text(
                            Dates.monthLabel(state.month),
                            modifier = Modifier.weight(1f),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp),
                            color = cs.primary
                        )
                        IconButton(onClick = { vm.shiftMonth(1) }, enabled = state.canGoNextMonth) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next month")
                        }
                    }
                }
                item {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = cs.surfaceContainer,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            SummaryLine("Brought forward", formatInr(state.summary.openingPaise))
                            SummaryLine("Wages earned", formatInr(state.summary.wagesEarnedPaise))
                            SummaryLine("Paid out", formatInr(state.summary.paidPaise))
                            LedgerRule()
                            SummaryLine("Carried forward", formatInr(state.summary.closingPaise), bold = true)
                        }
                    }
                }
                item {
                    // Each month is a page: the next one lands from the right, the one before from the left.
                    AnimatedContent(
                        targetState = state.month,
                        transitionSpec = turnPages(monthTurn) { from, to -> to > from },
                        label = "calendarMonth"
                    ) { month ->
                        Box(Modifier.turningPage(this, monthTurn)) {
                            MonthCalendar(
                                month = month,
                                statuses = state.dayStatuses,
                                today = Dates.today(),
                                onDateClick = onOpenDate
                            )
                        }
                    }
                    CalendarLegend()
                }

                // ----- activity: date scope + type filter -----
                item {
                    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        SectionHeading("Activity", modifier = Modifier.padding(bottom = 8.dp))
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ScopeChip("Month", filter.scope == ActivityScope.MONTH) { vm.setScope(ActivityScope.MONTH) }
                            ScopeChip("All time", filter.scope == ActivityScope.ALL) { vm.setScope(ActivityScope.ALL) }
                            ScopeChip("Since last payment", filter.scope == ActivityScope.SINCE_LAST_PAYMENT) {
                                vm.setScope(ActivityScope.SINCE_LAST_PAYMENT)
                            }
                            ScopeChip("Custom range", filter.scope == ActivityScope.CUSTOM) { vm.setScope(ActivityScope.CUSTOM) }
                        }
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ScopeChip("All", filter.type == ActivityTypeFilter.ALL) { vm.setTypeFilter(ActivityTypeFilter.ALL) }
                            ScopeChip("Payments", filter.type == ActivityTypeFilter.PAYMENTS) { vm.setTypeFilter(ActivityTypeFilter.PAYMENTS) }
                            ScopeChip("Wages", filter.type == ActivityTypeFilter.WAGES) { vm.setTypeFilter(ActivityTypeFilter.WAGES) }
                        }

                        if (filter.scope == ActivityScope.CUSTOM) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(onClick = { pickingFrom = true }, modifier = Modifier.weight(1f)) {
                                    Text("From: ${Dates.shortDisplay(filter.from)}")
                                }
                                OutlinedButton(onClick = { pickingTo = true }, modifier = Modifier.weight(1f)) {
                                    Text("To: ${Dates.shortDisplay(filter.to)}")
                                }
                            }
                        }

                        if (filter.scope != ActivityScope.MONTH) {
                            val low = if (filter.from <= filter.to) filter.from else filter.to
                            val high = if (filter.from <= filter.to) filter.to else filter.from
                            val heading = when (filter.scope) {
                                ActivityScope.ALL -> "All activity"
                                ActivityScope.SINCE_LAST_PAYMENT -> state.lastPayout
                                    ?.let { "Since the last payment on ${Dates.shortDisplay(it.date)}" }
                                    ?: "No payment recorded yet, showing everything"
                                else -> "${Dates.shortDisplay(low)} – ${Dates.shortDisplay(high)}"
                            }
                            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                                Text(heading, fontWeight = FontWeight.Medium)
                                Text(
                                    "Earned ${formatInr(state.scopeEarnedPaise)} · Paid out ${formatInr(state.scopePaidPaise)} · " +
                                        "Net ${formatInr(state.scopeEarnedPaise - state.scopePaidPaise)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                if (state.rows.isEmpty()) {
                    item {
                        Text(
                            if (filter.scope == ActivityScope.MONTH) "No activity this month." else "No activity for this selection.",
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                        )
                    }
                }
                // Newest first; each row shows the running balance after it.
                items(state.rows.asReversed(), key = { it.id }) { row ->
                    Column(Modifier.animateItem()) {
                        HistoryRow(
                            row = row,
                            onClick = {
                                if (row.isManual) actionRow = row else onOpenDate(row.date)
                            }
                        )
                        LedgerRule()
                    }
                }
            }
        }
    }

    // ----- custom range pickers -----
    if (pickingFrom) {
        WorkDatePickerDialog(initial = filter.from, onPick = { vm.setCustomFrom(it) }, onDismiss = { pickingFrom = false })
    }
    if (pickingTo) {
        WorkDatePickerDialog(initial = filter.to, onPick = { vm.setCustomTo(it) }, onDismiss = { pickingTo = false })
    }

    // ----- add / edit transaction -----
    val mode = formMode
    if (mode != null && employee != null) {
        val editing = (mode as? FormMode.Edit)?.row
        TransactionFormDialog(
            title = if (editing == null) "Payment to ${employee.name}" else "Edit transaction for ${employee.name}",
            confirmLabel = if (editing == null) "Save" else "Update",
            origin = if (editing == null) addTracker.screenCenter else null,
            initialType = editing?.type ?: LedgerType.WAGE_PAYMENT,
            initialDate = editing?.date ?: Dates.today(),
            initialAmount = editing?.let { paiseToInput(-it.signedAmountPaise) } ?: "",
            initialNote = editing?.note ?: "",
            onDismiss = { formMode = null },
            onSubmit = { type, date, amount, note ->
                // When editing, the old amount is taken out first so the warning reflects the new balance.
                val base = state.balancePaise - (editing?.signedAmountPaise ?: 0L)
                val tx = PendingTx(editing?.id, type, date, amount, note, base)
                if (BalanceCalculator.needsNegativeWarning(base, amount)) pending = tx else commit(tx)
            }
        )
    }

    val warn = pending
    if (warn != null && employee != null) {
        val over = BalanceCalculator.overpaymentPaise(warn.baseBalancePaise, warn.amountPaise)
        val projected = BalanceCalculator.projectedBalance(warn.baseBalancePaise, warn.amountPaise)
        val noun = if (warn.type == LedgerType.ADVANCE) "advance" else "payment"
        NegativeBalanceDialog(
            text = "This $noun is ${formatInr(over)} more than ${employee.name}'s current payable balance. " +
                "Their new balance will be ${formatInr(projected)}. Future wages will offset this advance. " +
                "Record it anyway?",
            onGoBack = { pending = null },
            onConfirm = { commit(warn) }
        )
    }

    // ----- edit / delete an existing entry -----
    actionRow?.let { row ->
        TransactionActionSheet(
            summary = "${row.description} · ${formatInr(-row.signedAmountPaise)} · ${Dates.shortDisplay(row.date)}",
            onEdit = { formMode = FormMode.Edit(row); actionRow = null },
            onDelete = { deleteRow = row; actionRow = null },
            onDismiss = { actionRow = null }
        )
    }

    val toDelete = deleteRow
    if (toDelete != null && employee != null) {
        DeleteTransactionDialog(
            text = "Delete ${toDelete.description.lowercase()} of ${formatInr(-toDelete.signedAmountPaise)} " +
                "for ${employee.name} dated ${Dates.shortDisplay(toDelete.date)}? " +
                "Their balance will increase by that amount.",
            onDismiss = { deleteRow = null },
            onConfirm = {
                vm.deleteTransaction(toDelete.id) { removed ->
                    if (removed != null) showUndo("Entry deleted") { vm.restoreTransaction(removed) }
                }
                deleteRow = null
            }
        )
    }

    // ----- employee management -----
    if (showEdit && employee != null) {
        EmployeeFormDialog(
            title = "Edit details",
            confirmLabel = "Save",
            initialName = employee.name,
            initialWage = state.currentWagePaise?.let { paiseToInput(it) } ?: "",
            initialNotes = employee.notes ?: "",
            onDismiss = { showEdit = false },
            onConfirm = { name, wage, notes ->
                vm.saveDetails(name, wage, notes, state.currentWagePaise)
                showEdit = false
            }
        )
    }

    if (showDeactivate && employee != null) {
        val balance = state.balancePaise
        val warning = when {
            balance > 0 -> "${employee.name} is still owed ${formatInr(balance)}."
            balance < 0 -> "${employee.name} has an advance of ${formatInr(-balance)} that has not been worked off yet."
            else -> null
        }
        LedgerAlertDialog(
            onDismissRequest = { showDeactivate = false },
            title = { Text("Deactivate ${employee.name}?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (warning != null) {
                        Text(warning, color = cs.error, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(8.dp))
                        Text("They will disappear from the Staff ledger. You will find them, and this balance, under Settings → Inactive employees.")
                    } else {
                        Text("They will no longer appear in the attendance register or reminders. Their attendance and ledger history are kept, and you can reactivate them later from Settings → Inactive employees.")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.setActive(false)
                    showDeactivate = false
                    onBack()
                }) { Text(if (warning != null) "Deactivate anyway" else "Deactivate") }
            },
            dismissButton = { TextButton(onClick = { showDeactivate = false }) { Text("Cancel") } }
        )
    }

    // ----- permanent delete: step 1 (what will be lost) -----
    val preview = deletePreview
    if (deleteStep == 1 && preview != null && employee != null) {
        val balance = state.balancePaise
        val balanceSentence = when {
            balance > 0 -> "Balance: ${formatInr(balance)} is still due to ${employee.name}. Deleting erases the record of this debt."
            balance < 0 -> "Balance: ${employee.name} has an advance of ${formatInr(-balance)} not yet worked off. Deleting erases that record."
            else -> "Balance: ₹0, fully settled."
        }
        LedgerAlertDialog(
            onDismissRequest = { closeDelete() },
            title = { Text("Delete ${employee.name} permanently?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("This removes ${employee.name}, ${preview.attendanceDays} attendance days and ${preview.payments} payments and advances.")
                    Spacer(Modifier.height(8.dp))
                    Text(
                        balanceSentence,
                        color = if (balance != 0L) cs.error else cs.onSurface,
                        fontWeight = if (balance != 0L) FontWeight.SemiBold else FontWeight.Normal
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("Last backup: ${backupStatusLabel(lastBackup)}")
                    // The backup holds the Register and Billing too, so a set PIN is asked first (Phase S2).
                    TextButton(onClick = {
                        if (container.pinLock.locked.value) unlockForBackup = true
                        else scope.launch {
                            try {
                                createAndShareBackup(context, container)
                            } catch (e: Exception) {
                                infoMessage = "Could not create the backup file."
                            }
                        }
                    }) { Text("Back up now") }
                    if (unlockForBackup) {
                        UnlockDialog(
                            what = "the backup",
                            onDismiss = { unlockForBackup = false },
                            onUnlocked = {
                                unlockForBackup = false
                                scope.launch {
                                    try {
                                        createAndShareBackup(context, container)
                                    } catch (e: Exception) {
                                        infoMessage = "Could not create the backup file."
                                    }
                                }
                            }
                        )
                    }
                    Text(
                        "A safety copy is also saved automatically, and Settings → Backup → \"Undo last restore or delete\" can bring everything back.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = { TextButton(onClick = { deleteStep = 2 }) { Text("Continue") } },
            dismissButton = { TextButton(onClick = { closeDelete() }) { Text("Cancel") } }
        )
    }

    // ----- permanent delete: step 2 (type the name) -----
    if (deleteStep == 2 && employee != null) {
        val matches = typedName.trim().equals(employee.name.trim(), ignoreCase = true)
        LedgerAlertDialog(
            onDismissRequest = { closeDelete() },
            title = { Text("Type the name to confirm") },
            text = {
                Column {
                    Text("To permanently delete this employee, type their name exactly: ${employee.name}")
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = typedName,
                        onValueChange = { typedName = it },
                        singleLine = true,
                        label = { Text("Name") }
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = matches,
                    onClick = {
                        deleteStep = 0
                        vm.deleteEmployee { onBack() }
                    }
                ) { Text("Delete permanently", color = if (matches) cs.error else Color.Unspecified) }
            },
            dismissButton = { TextButton(onClick = { closeDelete() }) { Text("Cancel") } }
        )
    }

    error?.let {
        LedgerAlertDialog(
            onDismissRequest = { vm.clearError() },
            text = { Text(it) },
            confirmButton = { TextButton(onClick = { vm.clearError() }) { Text("OK") } }
        )
    }

    infoMessage?.let {
        LedgerAlertDialog(
            onDismissRequest = { infoMessage = null },
            text = { Text(it) },
            confirmButton = { TextButton(onClick = { infoMessage = null }) { Text("OK") } }
        )
    }
}

@Composable
private fun ScopeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(label) })
}

@Composable
private fun SummaryLine(label: String, value: String, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.weight(1f))
        MoneyText(
            value,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.padding(start = 12.dp).maxWidthFraction(0.55f)
        )
    }
}

@Composable
private fun HistoryRow(row: LedgerDisplayRow, onClick: () -> Unit) {
    val credit = row.signedAmountPaise >= 0
    val cs = MaterialTheme.colorScheme
    val lc = LocalLedgerColors.current
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(row.description, fontWeight = FontWeight.Medium)
            Text(
                Dates.shortDisplay(row.date) + (row.note?.let { " · $it" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant
            )
        }
        // Wages earned in green, money paid out in red: the same colours as everywhere else (Phase U2).
        Column(Modifier.padding(start = 12.dp).maxWidthFraction(0.5f), horizontalAlignment = Alignment.End) {
            MoneyText(
                (if (credit) "+" else "") + formatInr(row.signedAmountPaise),
                style = MaterialTheme.typography.titleMedium,
                color = if (credit) lc.moneyIn else lc.moneyOut
            )
            FitText("Balance ${formatInr(row.runningPaise)}", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
    }
}
