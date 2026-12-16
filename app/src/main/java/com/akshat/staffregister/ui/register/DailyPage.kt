package com.akshat.staffregister.ui.register

import com.akshat.staffregister.ui.common.amountsFit
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import com.akshat.staffregister.ui.common.FitText
import com.akshat.staffregister.ui.common.MoneyText
import com.akshat.staffregister.ui.common.maxWidthFraction
import com.akshat.staffregister.ui.common.PageTurn
import com.akshat.staffregister.ui.common.turnDays
import com.akshat.staffregister.ui.common.turningPage
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import com.akshat.staffregister.ui.common.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.core.formatInr
import com.akshat.staffregister.data.local.RegisterEntryEntity
import com.akshat.staffregister.data.repository.DailyEntry
import com.akshat.staffregister.domain.model.RegisterEntryType
import com.akshat.staffregister.ui.common.AnimatedAmountText
import com.akshat.staffregister.ui.common.DateBar
import com.akshat.staffregister.ui.common.LedgerRule
import com.akshat.staffregister.ui.common.SectionHeading
import com.akshat.staffregister.ui.common.freshGlow
import com.akshat.staffregister.ui.theme.LocalLedgerColors
import com.akshat.staffregister.ui.theme.MoneyStyle
import com.akshat.staffregister.ui.common.SimpleFactory
import com.akshat.staffregister.ui.common.WorkDatePickerDialog
import com.akshat.staffregister.ui.common.rememberContainer
import com.akshat.staffregister.ui.common.rememberOriginTracker
import kotlinx.coroutines.launch
import kotlin.math.abs
import com.akshat.staffregister.ui.common.rememberRetained
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import com.akshat.staffregister.domain.CarryOverRules
import com.akshat.staffregister.ui.common.IconButton
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextDecoration
import com.akshat.staffregister.domain.EntryPlace
import com.akshat.staffregister.domain.model.RegisterBook

private sealed interface DailyForm {
    data class Add(val origin: Offset?) : DailyForm
    data class Edit(val entry: RegisterEntryEntity) : DailyForm
}

/**
 * The daily page (scope 6.1): a date bar, Money in / Money out for that day, the day's entries with
 * the newest at the top, and a large Add entry button. One row above them opens the carry-over list.
 * Each entry has a menu with Edit and, for a credit sale or a bill on credit, Settle. Tapping an entry
 * opens it too (see [editPlace]).
 */
@Composable
fun DailyPage(onOpenParty: (String) -> Unit, onOpenCarryOver: () -> Unit, onOpenBill: (id: String, edit: Boolean) -> Unit = { _, _ -> }) {
    val container = rememberContainer()
    val vm: DailyPageViewModel = viewModel(key = "daily-page", factory = SimpleFactory { DailyPageViewModel(container) })
    val state by vm.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val addTracker = rememberOriginTracker()
    val cs = MaterialTheme.colorScheme
    val lc = LocalLedgerColors.current

    // Retained, so an open form survives the screen being rebuilt (Phase S2).
    var form by rememberRetained<DailyForm?>("daily-form") { null }
    var justAdded by remember { mutableStateOf<String?>(null) }
    var showPicker by remember { mutableStateOf(false) }
    val dayTurn = remember { PageTurn() }

    fun showUndo(message: String, onUndo: () -> Unit) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = message, actionLabel = "Undo", withDismissAction = true, duration = SnackbarDuration.Long
            )
            if (result == SnackbarResult.ActionPerformed) onUndo()
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            DateBar(
                date = state.date,
                canGoNext = !state.isToday,
                onPrev = { vm.shiftDay(-1) },
                onNext = { vm.shiftDay(1) },
                onPick = { showPicker = true }
            )
            // Each day is a page: the next day lands from the right, the day before from the left.
            AnimatedContent(
                targetState = state,
                contentKey = { it.date },
                transitionSpec = turnDays(dayTurn) { it.date },
                label = "dailyDay",
                modifier = Modifier.weight(1f)
            ) { s ->
                val listState = rememberLazyListState()
                // A new entry lands at the top: bring it into view if the page was scrolled down.
                val newest = s.rows.firstOrNull()?.entry?.id
                LaunchedEffect(newest, justAdded) {
                    if (newest != null && newest == justAdded && listState.firstVisibleItemIndex > 0) listState.animateScrollToItem(0)
                }
                LazyColumn(Modifier.fillMaxSize().turningPage(this, dayTurn), state = listState, contentPadding = PaddingValues(bottom = 104.dp)) {
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = cs.surfaceContainer,
                            border = BorderStroke(1.dp, cs.outlineVariant),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                        ) {
                            // Side by side while both amounts fit at a readable size; one above the other when not.
                            BoxWithConstraints {
                                val sideBySide = amountsFit(
                                    listOf(formatInr(s.totals.moneyInPaise), formatInr(s.totals.moneyOutPaise)),
                                    DayTotalStyle(),
                                    (maxWidth - 1.dp) / 2 - 32.dp
                                )
                                if (sideBySide) {
                                    Row(Modifier.height(IntrinsicSize.Min)) {
                                        DayTotal("Money in", s.totals.moneyInPaise, lc.moneyIn, Modifier.weight(1f))
                                        VerticalDivider(color = cs.outlineVariant)
                                        DayTotal("Money out", s.totals.moneyOutPaise, lc.moneyOut, Modifier.weight(1f))
                                    }
                                } else {
                                    Column {
                                        DayTotal("Money in", s.totals.moneyInPaise, lc.moneyIn, Modifier.fillMaxWidth())
                                        HorizontalDivider(color = cs.outlineVariant)
                                        DayTotal("Money out", s.totals.moneyOutPaise, lc.moneyOut, Modifier.fillMaxWidth())
                                    }
                                }
                            }
                        }
                    }
                    if (s.waiting > 0 || (s.isToday && s.rows.isNotEmpty())) {
                        item(key = "carry-over") { CarryOverCard(s.waiting, onOpenCarryOver) }
                    }
                    if (s.rows.isNotEmpty()) {
                        item(key = "heading") {
                            SectionHeading(
                                "Entries",
                                trailing = "${s.rows.size} ${if (s.isToday) "today" else "on this day"}",
                                modifier = Modifier.animateItem()
                            )
                        }
                    }
                    if (!s.isLoading && s.rows.isEmpty()) {
                        item {
                            Text(
                                if (s.isToday) "Nothing written today yet.\nTap Add entry to write the first one."
                                else "Nothing was written on ${Dates.shortDisplay(s.date)}.",
                                color = cs.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(24.dp)
                            )
                        }
                    }
                    items(s.rows, key = { it.entry.id }) { row ->
                        val e = row.entry
                        fun open(editBill: Boolean) = when (editPlace(e.type, e.billId != null)) {
                            EditPlace.BILL -> onOpenBill(e.billId!!, editBill)
                            EditPlace.ACCOUNT -> onOpenParty(e.partyId!!)
                            EditPlace.HERE -> form = DailyForm.Edit(e)
                        }
                        DailyRow(
                            row,
                            fresh = e.id == justAdded,
                            onClick = { open(editBill = false) },
                            modifier = Modifier.animateItem(),
                            onEdit = { open(editBill = true) },
                            onSettle = { vm.settling.ask(e.id, it) }
                        )
                    }
                }
            }
        }

        SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter).padding(bottom = 88.dp))
        ExtendedFloatingActionButton(
            onClick = { addTracker.mark(); form = DailyForm.Add(addTracker.screenCenter) },
            icon = { Icon(Icons.Default.Add, contentDescription = null) },
            text = { Text("Add entry") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).then(addTracker.modifier)
        )
    }

    (form as? DailyForm.Add)?.let { f ->
        RegisterEntryForm(
            title = "Add entry",
            parties = state.parties,
            recentIds = state.recentIds,
            initialDate = state.date,
            rememberedMoney = vm.lastChoiceMoney,
            origin = f.origin,
            editing = null,
            allowAddAnother = true,
            onRememberChoice = { vm.lastChoiceMoney = it },
            onCreateParty = { draft, opening, linkTo, onAdded -> vm.addParty(draft, opening, linkTo, onAdded) },
            onDelete = null,
            onDismiss = { form = null },
            loadLines = { vm.clearingLines(it) },
            onSubmit = { draft, addAnother, discount ->
                vm.add(draft, discount) { id ->
                    justAdded = id
                    if (id != null) showUndo("${formatInr(draft.amountPaise)} ${draft.type.label().lowercase()} saved") { vm.delete(id) }
                }
                // Back-dated entries belong to their own day: show that day.
                if (draft.date != state.date) vm.setDate(draft.date)
                if (!addAnother) form = null
            }
        )
    }
    EntryEditor(vm, (form as? DailyForm.Edit)?.entry, onClose = { form = null }, showUndo = ::showUndo)

    SettleHost(vm.settling, ::showUndo)

    if (showPicker) {
        WorkDatePickerDialog(initial = state.date, onPick = { vm.setDate(it) }, onDismiss = { showPicker = false })
    }
}

/** Opens the carry-over list, and says how much is waiting. */
@Composable
private fun CarryOverCard(waiting: Int, onOpen: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val tracker = rememberOriginTracker()
    Surface(
        onClick = { tracker.mark(); onOpen() },
        shape = MaterialTheme.shapes.large,
        color = if (waiting > 0) cs.secondaryContainer else cs.surfaceContainer,
        contentColor = if (waiting > 0) cs.onSecondaryContainer else cs.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).then(tracker.modifier)
    ) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Carry over to the register", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (waiting > 0) "${entriesText(waiting)} waiting" else "Nothing waiting",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

@Composable
private fun DayTotal(label: String, paise: Long, color: Color, modifier: Modifier) {
    Column(modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        FitText(label.uppercase(), style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.8.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        AnimatedAmountText(paise, style = DayTotalStyle(), color = color)
    }
}

@Composable
private fun DayTotalStyle() = MaterialTheme.typography.headlineMedium.copy(fontSize = 28.sp)

/**
 * One line of the daily page or the carry-over list: name, kind (and note), amount, and where the
 * entry stands (nothing while it waits; a settled one is struck through). Its menu has Edit, and Settle or
 * Not settled where that applies ([onSettle] gets true or false). [onClick] null: not tappable.
 */
@Composable
internal fun DailyRow(
    row: DailyEntry,
    fresh: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    showDate: Boolean = false,
    onEdit: () -> Unit,
    onSettle: (Boolean) -> Unit
) {
    val e = row.entry
    val cs = MaterialTheme.colorScheme
    val lc = LocalLedgerColors.current
    val place = row.place()
    val settled = place == EntryPlace.SETTLED
    val strike = if (settled) TextDecoration.LineThrough else null
    Column(modifier.fillMaxWidth().freshGlow(fresh).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)) {
        Row(
            Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f).alpha(if (settled) 0.8f else 1f)) {
                Text(row.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, textDecoration = strike)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (e.billId != null) BillMark()
                    Text(
                        listOfNotNull(
                            // The two halves of a set-off share a name, so say which side each is.
                            e.type.label() + if (e.type == RegisterEntryType.SET_OFF) row.partyType?.let { " (${it.label().lowercase()} side)" } ?: "" else "",
                            if (place == EntryPlace.WAITING && row.book == RegisterBook.LOCAL) "Local" else null,
                            if (showDate) Dates.dayMonth(e.entryDate) else null,
                            e.note
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Column(Modifier.padding(start = 12.dp).maxWidthFraction(0.5f), horizontalAlignment = Alignment.End) {
                MoneyText(
                    formatInr(abs(e.signedAmountPaise)),
                    style = MoneyStyle.copy(fontSize = 19.sp),
                    textDecoration = strike,
                    color = when {
                        settled -> cs.onSurfaceVariant
                        e.type == RegisterEntryType.PAYMENT_RECEIVED -> lc.moneyIn
                        e.type == RegisterEntryType.PAYMENT_MADE -> lc.moneyOut
                        else -> cs.onSurface
                    }
                )
                if (place != EntryPlace.WAITING) DailyTagChip(dailyTag(settled, row.book), Modifier.padding(top = 4.dp))
            }
            EntryMenu(row, place, onEdit, onSettle)
        }
        LedgerRule()
    }
}

/** The three dots on an entry. */
@Composable
private fun EntryMenu(row: DailyEntry, place: EntryPlace, onEdit: () -> Unit, onSettle: (Boolean) -> Unit) {
    val e = row.entry
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Default.MoreVert, contentDescription = "More for ${row.name}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = {
                    Text(
                        when (editPlace(e.type, e.billId != null)) {
                            EditPlace.HERE -> "Edit"
                            EditPlace.BILL -> "Edit bill"
                            EditPlace.ACCOUNT -> "Edit in account"
                        }
                    )
                },
                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                onClick = { open = false; onEdit() }
            )
            if (place == EntryPlace.WAITING && CarryOverRules.canSettleLater(e.type, e.billId != null)) {
                DropdownMenuItem(
                    text = { Text("Settle") },
                    leadingIcon = { Icon(Icons.Default.Check, contentDescription = null) },
                    onClick = { open = false; onSettle(true) }
                )
            }
            // A name that is not saved is always settled, so its mark stays.
            if (place == EntryPlace.SETTLED && e.partyId != null) {
                DropdownMenuItem(
                    text = { Text("Not settled") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null) },
                    onClick = { open = false; onSettle(false) }
                )
            }
        }
    }
}

/** "Settled", "Register" or "Local": text, never colour alone. */
@Composable
private fun DailyTagChip(tag: String, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val (bg, fg) = when (tag) {
        "Settled" -> cs.surfaceContainerHighest to cs.onSurfaceVariant
        "Local" -> cs.tertiaryContainer to cs.onTertiaryContainer
        else -> cs.secondaryContainer to cs.onSecondaryContainer
    }
    Surface(shape = RoundedCornerShape(6.dp), color = bg, modifier = modifier) {
        FitText(tag, color = fg, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp))
    }
}
