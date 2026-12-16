package com.akshat.staffregister.ui.register

import com.akshat.staffregister.ui.common.LedgerAlertDialog
import com.akshat.staffregister.ui.common.LedgerRule
import com.akshat.staffregister.ui.common.MoneyText
import com.akshat.staffregister.ui.common.FitText
import com.akshat.staffregister.ui.common.maxWidthFraction
import com.akshat.staffregister.ui.theme.LocalLedgerColors
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import com.akshat.staffregister.ui.common.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import com.akshat.staffregister.ui.common.FilledTonalButton
import androidx.compose.material3.Icon
import com.akshat.staffregister.ui.common.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.akshat.staffregister.ui.common.SectionHeading
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.core.formatInr
import com.akshat.staffregister.core.paiseToInput
import com.akshat.staffregister.data.local.RegisterEntryEntity
import com.akshat.staffregister.data.repository.PartyDraft
import com.akshat.staffregister.domain.BillState
import com.akshat.staffregister.domain.LinkRules
import com.akshat.staffregister.domain.RegisterBalances
import com.akshat.staffregister.domain.RegisterRules
import com.akshat.staffregister.domain.model.PartyType
import com.akshat.staffregister.domain.model.RegisterEntryType
import com.akshat.staffregister.ui.common.AnimatedAmountText
import com.akshat.staffregister.ui.common.SimpleFactory
import com.akshat.staffregister.ui.common.rememberContainer
import com.akshat.staffregister.ui.common.rememberOriginTracker
import com.akshat.staffregister.ui.ledger.DeleteTransactionDialog
import com.akshat.staffregister.ui.ledger.TransactionActionSheet
import kotlinx.coroutines.launch
import kotlin.math.abs
import com.akshat.staffregister.ui.common.rememberRetained
import androidx.compose.ui.text.style.TextDecoration

private sealed interface EntryFormMode {
    data class Add(val type: RegisterEntryType, val origin: Offset?) : EntryFormMode
    data class Edit(val entry: RegisterEntryEntity) : EntryFormMode
}

/**
 * A customer's or supplier's account: balance, quick entries and the full history. A person who is
 * also on the other side (owner decision 20) gets a linked card with the overall figure and Set off.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PartyAccountScreen(
    partyId: String,
    onBack: () -> Unit,
    onOpenParty: (String) -> Unit = {},
    onOpenBill: (String) -> Unit = {}
) {
    val container = rememberContainer()
    val scope = rememberCoroutineScope()
    val vm: PartyAccountViewModel = viewModel(
        key = "party-$partyId",
        factory = SimpleFactory { PartyAccountViewModel(container, partyId) }
    )
    val state by vm.uiState.collectAsStateWithLifecycle()
    val deletePreview by vm.deletePreview.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val party = state.party
    val snackbarHostState = remember { SnackbarHostState() }
    val cs = MaterialTheme.colorScheme

    var menuOpen by remember { mutableStateOf(false) }
    var showEdit by rememberSaveable { mutableStateOf(false) }
    var showArchive by remember { mutableStateOf(false) }
    var formMode by rememberRetained<EntryFormMode?>("party-form") { null } // survives a rebuild (Phase S2)
    var actionEntry by remember { mutableStateOf<RegisterEntryEntity?>(null) }
    var deleteEntry by remember { mutableStateOf<RegisterEntryEntity?>(null) }
    var deleteStep by remember { mutableIntStateOf(0) } // 0 = none, 1 = summary, 2 = type the name
    var typedName by remember { mutableStateOf("") }
    var showSetOff by rememberSaveable { mutableStateOf(false) }
    var editSetOff by rememberRetained<RegisterEntryEntity?>("party-set-off") { null }
    var showLink by remember { mutableStateOf(false) }
    var showUnlink by remember { mutableStateOf(false) }
    var showRange by remember { mutableStateOf(false) }
    var editDiscount by rememberRetained<RegisterEntryEntity?>("party-discount") { null }

    fun showUndo(message: String, onUndo: () -> Unit) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = message, actionLabel = "Undo", withDismissAction = true, duration = SnackbarDuration.Long
            )
            if (result == SnackbarResult.ActionPerformed) onUndo()
        }
    }

    fun closeDelete() {
        deleteStep = 0
        typedName = ""
        vm.cancelDelete()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(party?.name ?: "") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    if (party != null) {
                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "More actions")
                            }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(text = { Text("Edit details") }, onClick = { menuOpen = false; showEdit = true })
                                if (party.linkedPartyId == null) {
                                    val other = if (party.type == PartyType.CUSTOMER) "supplier" else "customer"
                                    DropdownMenuItem(text = { Text("Also a $other…") }, onClick = { menuOpen = false; showLink = true })
                                } else {
                                    DropdownMenuItem(text = { Text("Unlink ${state.linked?.type?.label()?.lowercase() ?: "other side"}") }, onClick = { menuOpen = false; showUnlink = true })
                                }
                                if (party.isArchived) {
                                    DropdownMenuItem(text = { Text("Unarchive") }, onClick = { menuOpen = false; vm.setArchived(false) })
                                } else {
                                    DropdownMenuItem(text = { Text("Archive") }, onClick = { menuOpen = false; showArchive = true })
                                }
                                DropdownMenuItem(
                                    text = { Text("Delete permanently", color = cs.error) },
                                    onClick = { menuOpen = false; typedName = ""; vm.prepareDelete(); deleteStep = 1 }
                                )
                            }
                        }
                    }
                }
            )
        }
    ) { padding ->
        if (party == null) {
            if (!state.isLoading) {
                Text("This party no longer exists.", modifier = Modifier.padding(padding).padding(20.dp))
            }
            return@Scaffold
        }
        val types = RegisterRules.entryTypesFor(party.type)
        val firstTracker = rememberOriginTracker()
        val secondTracker = rememberOriginTracker()

        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = if (snackbarHostState.currentSnackbarData != null) 96.dp else 32.dp)
        ) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = cs.surfaceContainer,
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Column(Modifier.padding(20.dp)) {
                        AnimatedAmountText(abs(state.balancePaise), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                        MeaningChip(RegisterBalances.meaning(party.type, state.balancePaise), Modifier.padding(vertical = 8.dp))
                        Text(balanceSentence(party.name, party.type, state.balancePaise), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            listOfNotNull(party.type.label(), party.book.label(), party.phone).joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                        party.note?.let {
                            Text("Note: $it", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
                        }
                        if (party.isArchived) {
                            Text(
                                "Archived: hidden from the ${party.book.label()} and its totals.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = cs.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
                }
            }
            if (state.waiting.isNotEmpty()) {
                item(key = "waiting") {
                    WaitingCard(
                        state.waiting,
                        after = balanceSentence(party.name, party.type, state.expectedPaise, future = true),
                        onClick = { e -> e.billId?.let(onOpenBill) ?: run { actionEntry = e } }
                    )
                }
            }
            val sides = state.sides
            val linked = state.linked
            if (sides != null && linked != null) {
                item {
                    LinkedCard(sides, linked, onOpenOther = { onOpenParty(linked.id) }, onSetOff = { showSetOff = true })
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { firstTracker.mark(); formMode = EntryFormMode.Add(types[0], firstTracker.screenCenter) },
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).then(firstTracker.modifier)
                    ) { Text(types[0].label()) }
                    FilledTonalButton(
                        onClick = { secondTracker.mark(); formMode = EntryFormMode.Add(types[1], secondTracker.screenCenter) },
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).then(secondTracker.modifier)
                    ) { Text(types[1].label()) }
                }
            }
            item {
                SectionHeading("History", modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
            }
            if (state.rows.isNotEmpty()) {
                item {
                    HistoryFilterRow(
                        filter = state.filter,
                        range = state.range,
                        openBills = state.rows.count { it.bill != null && it.bill.state != BillState.CLEARED },
                        onFilter = { vm.setFilter(it) },
                        onPickDates = { showRange = true },
                        onClearDates = { vm.setRange(null) }
                    )
                }
            }
            val visible = state.visibleRows
            if (visible.isEmpty()) {
                item {
                    Text(
                        when {
                            state.rows.isEmpty() -> "Nothing recorded yet."
                            state.filter == HistoryFilter.OPEN_BILLS -> "No open bills: everything is cleared."
                            else -> "Nothing recorded in these dates."
                        },
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                    )
                }
            }
            items(visible, key = { it.entry.id }) { row ->
                Column(Modifier.animateItem()) {
                    // A credit bill's entries cannot be changed here: they open the bill.
                    EntryRow(row, onClick = { row.entry.billId?.let(onOpenBill) ?: run { actionEntry = row.entry } })
                    LedgerRule()
                }
            }
        }
    }

    // ----- add / edit an entry: everyday entries use the fast form; an opening balance keeps its own -----
    val mode = formMode
    if (mode != null && party != null) {
        val editing = (mode as? EntryFormMode.Edit)?.entry
        if (editing?.type == RegisterEntryType.OPENING_BALANCE) {
            // When editing, the entry's own amount is taken out so the preview shows the new balance.
            val base = state.balancePaise - editing.signedAmountPaise
            EntryFormDialog(
                title = "Edit opening balance · ${party.name}",
                confirmLabel = "Update",
                partyName = party.name,
                partyType = party.type,
                baseBalancePaise = base,
                initialType = editing.type,
                initialDate = editing.entryDate,
                initialAmount = paiseToInput(abs(editing.signedAmountPaise)),
                initialNote = editing.note ?: "",
                initialOutstanding = editing.signedAmountPaise >= 0,
                onDismiss = { formMode = null },
                onSubmit = { input ->
                    vm.updateEntry(editing.id, input) { previous ->
                        if (previous != null) showUndo("Entry updated") { vm.revertEntry(previous) }
                    }
                    formMode = null
                }
            )
        } else {
            val add = mode as? EntryFormMode.Add
            RegisterEntryForm(
                title = if (editing == null) "${add?.type?.label()} · ${party.name}" else "Edit entry · ${party.name}",
                parties = state.allParties,
                recentIds = emptyList(),
                initialDate = Dates.today(),
                rememberedMoney = vm.lastChoiceMoney,
                origin = add?.origin,
                fixedPartyId = party.id,
                initialType = add?.type,
                editing = editing,
                onRememberChoice = { vm.lastChoiceMoney = it },
                onCreateParty = { _, _, _, _ -> },
                loadLines = { vm.clearingLines(it) },
                onDismiss = { formMode = null },
                onSubmit = { draft, _, discount ->
                    if (editing == null) {
                        val message = "${formatInr(draft.amountPaise)} ${draft.type.label().lowercase()} written on the Daily Panna" +
                            if (discount > 0) " with ${formatInr(discount)} discount" else ""
                        val onSaved: (String?) -> Unit = { id -> if (id != null) showUndo(message) { vm.deleteEntry(id) } }
                        if (discount > 0) vm.addPaymentWithDiscount(draft, discount, onSaved) else vm.addDraft(draft, onSaved)
                    } else {
                        vm.updateDraft(editing.id, draft) { previous ->
                            if (previous != null) showUndo("Entry updated") { vm.revertEntry(previous) }
                        }
                    }
                    formMode = null
                }
            )
        }
    }

    // ----- set-off: new, or edit both halves -----
    val sidesNow = state.sides
    if (sidesNow != null && (showSetOff || editSetOff != null)) {
        val editingSetOff = editSetOff
        SetOffDialog(
            sides = sidesNow,
            editingPaise = editingSetOff?.let { abs(it.signedAmountPaise) },
            initialDate = editingSetOff?.entryDate ?: Dates.today(),
            initialNote = editingSetOff?.note ?: "",
            onDismiss = { showSetOff = false; editSetOff = null },
            onDelete = editingSetOff?.let { e -> { editSetOff = null; deleteEntry = e } },
            onSubmit = { amount, date, note ->
                if (editingSetOff == null) {
                    vm.setOff(amount, date, note) { ids ->
                        if (ids != null) showUndo("${formatInr(amount)} set off on both sides") { vm.deleteEntry(ids.first) }
                    }
                } else {
                    vm.updateSetOff(editingSetOff.id, amount, date, note) { previous ->
                        if (previous.isNotEmpty()) showUndo("Set-off updated") { vm.revertEntries(previous) }
                    }
                }
                showSetOff = false
                editSetOff = null
            }
        )
    }

    actionEntry?.let { e ->
        TransactionActionSheet(
            summary = "${e.type.label()} · ${formatInr(abs(e.signedAmountPaise))} · ${Dates.shortDisplay(e.entryDate)}",
            onEdit = {
                if (e.type == RegisterEntryType.DISCOUNT) {
                    editDiscount = e
                } else if (e.type == RegisterEntryType.SET_OFF) {
                    if (state.sides != null) editSetOff = e
                    else vm.reportError("This set-off was made while ${party?.name ?: "the party"} was linked. Delete it here, or link the two again to edit it.")
                } else {
                    formMode = EntryFormMode.Edit(e)
                }
                actionEntry = null
            },
            onDelete = { deleteEntry = e; actionEntry = null },
            onDismiss = { actionEntry = null }
        )
    }

    val toDelete = deleteEntry
    if (toDelete != null && party != null) {
        // A payment's discount goes with it, so the balance afterwards adds both back.
        val discountWith = (state.rows.map { it.entry } + state.waiting)
            .filter { it.type == RegisterEntryType.DISCOUNT && it.pairedEntryId == toDelete.id }
            .sumOf { abs(it.signedAmountPaise) }
        val after = state.expectedPaise - (if (toDelete.settledToday) 0L else toDelete.signedAmountPaise) + discountWith
        val bothSides = when {
            toDelete.type == RegisterEntryType.SET_OFF -> " It is removed from both sides."
            discountWith > 0 -> " The ${formatInr(discountWith)} discount let go with it is deleted too."
            else -> ""
        }
        DeleteTransactionDialog(
            text = "Delete the ${toDelete.type.label().lowercase()} of ${formatInr(abs(toDelete.signedAmountPaise))} " +
                "dated ${Dates.shortDisplay(toDelete.entryDate)}?$bothSides Afterwards: ${balanceSentence(party.name, party.type, after)}.",
            onDismiss = { deleteEntry = null },
            onConfirm = {
                vm.deleteEntry(toDelete.id) { removed -> if (removed.isNotEmpty()) showUndo("Entry deleted") { vm.restoreEntries(removed) } }
                deleteEntry = null
            }
        )
    }

    editDiscount?.let { d ->
        DiscountDialog(
            amountPaise = abs(d.signedAmountPaise),
            note = d.note,
            paymentDate = d.pairedEntryId?.let { pid -> (state.rows.map { it.entry } + state.waiting).firstOrNull { it.id == pid }?.entryDate },
            onDismiss = { editDiscount = null },
            onDelete = { editDiscount = null; deleteEntry = d },
            onSubmit = { amount, note ->
                vm.updateDiscount(d.id, amount, note) { previous -> if (previous != null) showUndo("Discount updated") { vm.revertEntry(previous) } }
                editDiscount = null
            }
        )
    }

    if (showRange) {
        HistoryRangeDialog(initial = state.range, onPick = { vm.setRange(it) }, onDismiss = { showRange = false })
    }

    // ----- the party -----
    if (showEdit && party != null) {
        PartyFormDialog(
            title = "Edit details",
            confirmLabel = "Save",
            existing = state.allParties,
            editingId = party.id,
            initial = PartyDraft(party.name, party.type, party.book, party.phone, party.note),
            canChangeType = state.canChangeType,
            askOpeningBalance = false,
            onDismiss = { showEdit = false },
            onConfirm = { draft, _, _ -> vm.saveDetails(draft); showEdit = false }
        )
    }

    if (showArchive && party != null) {
        ArchivePartyDialog(
            party.name, party.type, party.book, state.expectedPaise,
            whereToUndo = "from \"Archived parties\" at the bottom of the list, or from Customers and suppliers",
            onDismiss = { showArchive = false },
            onArchive = { vm.setArchived(true); showArchive = false; onBack() }
        )
    }

    // ----- permanent delete: step 1 (what will be lost); a settled party needs only this one -----
    val preview = deletePreview
    if (deleteStep == 1 && preview != null && party != null && preview.creditBills > 0) {
        // Scope 14: a party with credit bills cannot be deleted; the bills would lose their entries.
        val bills = if (preview.creditBills == 1) "1 credit bill is" else "${preview.creditBills} credit bills are"
        LedgerAlertDialog(
            onDismissRequest = { closeDelete() },
            title = { Text("${party.name} cannot be deleted") },
            text = {
                Text(
                    "$bills in this account. Archive ${party.name} instead: it hides the party and keeps everything. " +
                        "To delete, first cancel those bills in Billing."
                )
            },
            confirmButton = {
                if (!party.isArchived) TextButton(onClick = { closeDelete(); showArchive = true }) { Text("Archive instead") }
            },
            dismissButton = { TextButton(onClick = { closeDelete() }) { Text("Close") } }
        )
    } else if (deleteStep == 1 && preview != null && party != null) {
        val balance = preview.balancePaise
        val confirmations = RegisterRules.deleteConfirmations(balance)
        LedgerAlertDialog(
            onDismissRequest = { closeDelete() },
            title = { Text("Delete ${party.name} permanently?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("This removes ${party.name} and ${entriesPhrase(preview.entries)}.")
                    preview.linkedName?.let { other ->
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "The link to $other is removed" + when (preview.setOffs) {
                                0 -> "."
                                1 -> ", and the 1 set-off is taken out of $other's account too."
                                else -> ", and the ${preview.setOffs} set-offs are taken out of $other's account too."
                            }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (balance == 0L) "Balance: ₹0, fully settled."
                        else balanceSentence(party.name, party.type, balance) + ". Deleting erases this record.",
                        color = if (balance != 0L) cs.error else cs.onSurface,
                        fontWeight = if (balance != 0L) FontWeight.SemiBold else FontWeight.Normal
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Archiving is safer: it hides the party but keeps everything. A safety copy is saved before " +
                            "deleting, and Settings → Backup → \"Undo last restore or delete\" can bring it back.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (!party.isArchived) {
                        TextButton(onClick = { closeDelete(); showArchive = true }) { Text("Archive instead") }
                    }
                }
            },
            confirmButton = {
                if (confirmations == 1) {
                    TextButton(onClick = { deleteStep = 0; vm.deleteParty { onBack() } }) { Text("Delete", color = cs.error) }
                } else {
                    TextButton(onClick = { deleteStep = 2 }) { Text("Continue") }
                }
            },
            dismissButton = { TextButton(onClick = { closeDelete() }) { Text("Cancel") } }
        )
    }

    // ----- permanent delete: step 2 (money is outstanding: state it again and type the name) -----
    if (deleteStep == 2 && preview != null && party != null) {
        val matches = typedName.trim().equals(party.name.trim(), ignoreCase = true)
        LedgerAlertDialog(
            onDismissRequest = { closeDelete() },
            title = { Text("Type the name to confirm") },
            text = {
                Column {
                    Text(
                        balanceSentence(party.name, party.type, preview.balancePaise) + ". To delete anyway, type: ${party.name}",
                        color = cs.error
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(value = typedName, onValueChange = { typedName = it }, singleLine = true, label = { Text("Name") })
                }
            },
            confirmButton = {
                TextButton(enabled = matches, onClick = { deleteStep = 0; vm.deleteParty { onBack() } }) {
                    Text("Delete permanently", color = if (matches) cs.error else Color.Unspecified)
                }
            },
            dismissButton = { TextButton(onClick = { closeDelete() }) { Text("Cancel") } }
        )
    }

    if (showLink && party != null) {
        val me = state.summary
        if (me != null) {
            LinkPartyDialog(
                party = me,
                candidates = LinkRules.candidates(me, state.allParties),
                onPick = { vm.link(it.id); showLink = false },
                onAddNew = { vm.addLinkedParty(); showLink = false },
                onDismiss = { showLink = false }
            )
        }
    }

    if (showUnlink && party != null) {
        val other = state.linked
        LedgerAlertDialog(
            onDismissRequest = { showUnlink = false },
            title = { Text("Unlink ${other?.name ?: ""}?") },
            text = {
                Text(
                    "The two accounts stay as they are, with their own balances and history, but no longer show each " +
                        "other or the overall figure. Earlier set-offs stay in both histories."
                )
            },
            confirmButton = { TextButton(onClick = { vm.unlink(); showUnlink = false }) { Text("Unlink") } },
            dismissButton = { TextButton(onClick = { showUnlink = false }) { Text("Cancel") } }
        )
    }

    error?.let {
        LedgerAlertDialog(
            onDismissRequest = { vm.clearError() },
            text = { Text(it) },
            confirmButton = { TextButton(onClick = { vm.clearError() }) { Text("OK") } }
        )
    }
}

/** What is written on the Daily Panna for this party but not carried over yet, and what it will change. */
@Composable
private fun WaitingCard(entries: List<RegisterEntryEntity>, after: String, onClick: (RegisterEntryEntity) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.large,
        color = cs.secondaryContainer,
        contentColor = cs.onSecondaryContainer,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Column(Modifier.padding(vertical = 12.dp)) {
            Text("On the Daily Panna, not carried over yet", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 16.dp))
            entries.forEach { e ->
                Row(
                    Modifier.fillMaxWidth().clickable { onClick(e) }.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (e.billId != null) BillMark()
                    Text(
                        e.type.label() + " · " + Dates.dayMonth(e.entryDate) + (e.note?.let { " · $it" } ?: ""),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    MoneyText(
                        (if (e.signedAmountPaise > 0) "+" else "") + formatInr(e.signedAmountPaise),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 12.dp)
                    )
                }
            }
            Text("Once carried over: $after.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp))
        }
    }
}

/**
 * One history line: what, when, the amount and the balance after it, with its clearing state
 * (scope 7.2). A fully paid bill has its kind and amount struck through, and one cleared earlier is
 * also faded; the ✓ lines match the paper marks; an overdue Local bill is highlighted.
 */
@Composable
private fun EntryRow(row: PartyEntryRow, onClick: () -> Unit) {
    val e = row.entry
    val cs = MaterialTheme.colorScheme
    val bill = row.bill
    val paid = bill?.state == BillState.CLEARED
    val strike = if (paid) TextDecoration.LineThrough else null
    val faded = paid && !bill.marked
    val clearing = when {
        bill != null -> billClearingText(bill, row.clearedByType, row.overdueDays)
        else -> row.credit?.let { creditClearingText(it) }
    }
    val marked = clearing?.startsWith("✓") == true
    Row(
        Modifier.fillMaxWidth()
            .background(if (row.overdueDays != null) cs.errorContainer.copy(alpha = 0.45f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp)
            .alpha(if (faded) 0.8f else 1f),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (e.billId != null) BillMark()
                Text(e.type.label(), fontWeight = FontWeight.Medium, textDecoration = strike)
            }
            Text(
                Dates.shortDisplay(e.entryDate) + (e.note?.let { " · $it" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant
            )
            clearing?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (marked || row.overdueDays != null) FontWeight.SemiBold else FontWeight.Normal,
                    color = when {
                        row.overdueDays != null -> cs.onErrorContainer
                        marked -> cs.primary
                        else -> cs.onSurfaceVariant
                    }
                )
            }
        }
        // Money received in green and paid out in red, as on the Daily Panna (Phase U2).
        val lc = LocalLedgerColors.current
        Column(Modifier.padding(start = 12.dp).maxWidthFraction(0.5f), horizontalAlignment = Alignment.End) {
            MoneyText(
                (if (e.signedAmountPaise > 0) "+" else "") + formatInr(e.signedAmountPaise),
                style = MaterialTheme.typography.titleMedium,
                textDecoration = strike,
                color = when {
                    e.type == RegisterEntryType.PAYMENT_RECEIVED -> lc.moneyIn
                    e.type == RegisterEntryType.PAYMENT_MADE -> lc.moneyOut
                    else -> cs.onSurface
                }
            )
            FitText("Balance ${formatInr(row.runningPaise)}", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
    }
}
