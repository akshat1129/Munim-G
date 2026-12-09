package com.akshat.staffregister.ui.register

import com.akshat.staffregister.ui.common.amountsFit
import com.akshat.staffregister.core.formatInr
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.HorizontalDivider
import com.akshat.staffregister.ui.common.FitText
import com.akshat.staffregister.ui.common.maxWidthFraction
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.akshat.staffregister.domain.PartyBalanceMeaning
import com.akshat.staffregister.ui.common.LedgerRule
import com.akshat.staffregister.ui.theme.LocalLedgerColors
import com.akshat.staffregister.ui.theme.MoneyStyle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import com.akshat.staffregister.ui.common.ExtendedFloatingActionButton
import com.akshat.staffregister.ui.common.FilterChip
import androidx.compose.material3.Icon
import com.akshat.staffregister.ui.common.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.akshat.staffregister.ui.common.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.akshat.staffregister.data.repository.PartyDraft
import com.akshat.staffregister.domain.Clearing
import com.akshat.staffregister.domain.PartyFilter
import com.akshat.staffregister.domain.PartySort
import com.akshat.staffregister.domain.PartySummary
import com.akshat.staffregister.domain.RegisterBalances
import com.akshat.staffregister.domain.model.PartyType
import com.akshat.staffregister.domain.model.RegisterBook
import com.akshat.staffregister.ui.common.AnimatedAmountText
import com.akshat.staffregister.ui.common.SimpleFactory
import com.akshat.staffregister.ui.common.rememberContainer
import com.akshat.staffregister.ui.common.rememberOriginTracker
import kotlin.math.abs

/** The Register (main book) or Local page: search, filters, totals, the party list and Add party. */
@Composable
fun PartyListPage(book: RegisterBook, onOpenParty: (String) -> Unit, onOpenArchived: () -> Unit) {
    val container = rememberContainer()
    val vm: PartyListViewModel = viewModel(
        key = "parties-${book.name}",
        factory = SimpleFactory { PartyListViewModel(container, book) }
    )
    val state by vm.uiState.collectAsStateWithLifecycle()
    val masked by vm.totalsMasked.collectAsStateWithLifecycle()
    var showAdd by remember { mutableStateOf(false) }
    val addTracker = rememberOriginTracker()
    val cs = MaterialTheme.colorScheme
    val lc = LocalLedgerColors.current

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = cs.surfaceContainer,
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp)
                ) {
                    val eye: @Composable () -> Unit = {
                        IconButton(onClick = vm::toggleTotalsMasked) {
                            Icon(
                                if (masked) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (masked) "Show totals" else "Hide totals",
                                tint = cs.primary
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                    }
                    // Side by side while both amounts fit at a readable size; one above the other when not.
                    BoxWithConstraints {
                        val sideBySide = amountsFit(
                            listOf(formatInr(state.totals.toReceivePaise), formatInr(state.totals.toPayPaise)),
                            TotalStyle(),
                            (maxWidth - 53.dp) / 2 - 32.dp
                        )
                        if (sideBySide) {
                            Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                                TotalColumn("To receive", state.totals.toReceivePaise, masked, lc.moneyIn, Modifier.weight(1f))
                                VerticalDivider(color = cs.outlineVariant)
                                TotalColumn("To pay", state.totals.toPayPaise, masked, lc.moneyOut, Modifier.weight(1f))
                                eye()
                            }
                        } else {
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TotalColumn("To receive", state.totals.toReceivePaise, masked, lc.moneyIn, Modifier.weight(1f))
                                    eye()
                                }
                                HorizontalDivider(color = cs.outlineVariant)
                                TotalColumn("To pay", state.totals.toPayPaise, masked, lc.moneyOut, Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            }
            item {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = vm::setQuery,
                    placeholder = { Text("Search name, phone or note", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (state.query.isNotEmpty()) {
                            IconButton(onClick = { vm.setQuery("") }) { Icon(Icons.Default.Clear, contentDescription = "Clear search") }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = cs.surfaceContainer,
                        focusedContainerColor = cs.surfaceContainer,
                        unfocusedBorderColor = cs.outlineVariant
                    ),
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp)
                )
            }
            item {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(state.filter == PartyFilter.ALL, { vm.setFilter(PartyFilter.ALL) }, { Text("All") })
                    FilterChip(state.filter == PartyFilter.CUSTOMERS, { vm.setFilter(PartyFilter.CUSTOMERS) }, { Text("Customers") })
                    FilterChip(state.filter == PartyFilter.SUPPLIERS, { vm.setFilter(PartyFilter.SUPPLIERS) }, { Text("Suppliers") })
                    FilterChip(
                        selected = false,
                        onClick = vm::toggleSort,
                        label = { Text(if (state.sort == PartySort.NAME) "Sort: Name" else "Sort: Balance") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = null) }
                    )
                }
            }
            if (!state.isLoading && state.rows.isEmpty()) {
                item {
                    Text(
                        when {
                            state.bookPartyCount == 0 ->
                                "No parties in the ${book.label()} yet.\nTap Add party to add a customer or supplier."
                            else -> "No parties match."
                        },
                        color = cs.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(24.dp)
                    )
                }
            }
            items(state.rows, key = { it.id }) { row ->
                PartyRow(
                    row,
                    onClick = { onOpenParty(row.id) },
                    modifier = Modifier.animateItem(),
                    overdue = row.id in state.overdueIds,
                    activity = state.lastActivity[row.id]
                )
            }
            if (state.archivedCount > 0) {
                item {
                    TextButton(onClick = onOpenArchived, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        Text("Archived parties (${state.archivedCount})")
                    }
                }
            }
        }

        ExtendedFloatingActionButton(
            onClick = { addTracker.mark(); showAdd = true },
            icon = { Icon(Icons.Default.PersonAdd, contentDescription = null) },
            text = { Text("Add party") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).then(addTracker.modifier)
        )
    }

    if (showAdd) {
        PartyFormDialog(
            title = "Add party",
            confirmLabel = "Add",
            existing = state.allParties,
            origin = addTracker.screenCenter,
            initial = PartyDraft("", PartyType.CUSTOMER, book, null, null),
            onDismiss = { showAdd = false },
            onConfirm = { draft, opening, linkTo ->
                vm.addParty(draft, opening, linkTo)
                showAdd = false
            }
        )
    }
}

/** One total on the card. When [masked], the amount is replaced by [RegisterSettings.MASKED_AMOUNT]. */
@Composable
private fun TotalColumn(label: String, paise: Long, masked: Boolean, color: Color, modifier: Modifier) {
    Column(modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        FitText(label.uppercase(), style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.8.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Crossfade(targetState = masked, label = "total-mask") { hide ->
            if (hide) {
                FitText(
                    RegisterSettings.MASKED_AMOUNT,
                    style = MoneyStyle.copy(fontSize = 26.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                AnimatedAmountText(paise, style = TotalStyle(), color = color)
            }
        }
    }
}

@Composable
private fun TotalStyle() = MaterialTheme.typography.headlineMedium.copy(fontSize = 26.sp)

/**
 * One party as a ruled ledger row: name, then its type and what happened last (Phase U1), and on
 * the right the balance in colour with what it means in words. A Local party with an overdue sale
 * is highlighted and says so in words.
 */
@Composable
fun PartyRow(
    row: PartySummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showBook: Boolean = false,
    overdue: Boolean = false,
    activity: String? = null
) {
    val cs = MaterialTheme.colorScheme
    val lc = LocalLedgerColors.current
    val tracker = rememberOriginTracker()
    val meaning = RegisterBalances.meaning(row.type, row.balancePaise)
    Column(
        modifier
            .then(tracker.modifier)
            .fillMaxWidth()
            .background(if (overdue) cs.errorContainer.copy(alpha = 0.45f) else Color.Transparent)
            .clickable { tracker.mark(); onClick() }
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(row.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val details = listOfNotNull(
                    row.type.label(),
                    if (showBook) row.book.label() else null,
                    activity ?: row.phone
                ).joinToString(" · ")
                Text(
                    details,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
                if (overdue) {
                    Text(
                        "Overdue: a sale not cleared in ${Clearing.OVERDUE_AFTER_DAYS} days",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = cs.onErrorContainer
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            // The balance never takes more than half the row, so the name always shows (Phase U2).
            Column(Modifier.maxWidthFraction(0.5f), horizontalAlignment = Alignment.End) {
                AnimatedAmountText(
                    abs(row.balancePaise),
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp),
                    color = when (meaning) {
                        PartyBalanceMeaning.TO_RECEIVE -> lc.moneyIn
                        PartyBalanceMeaning.TO_PAY -> lc.moneyOut
                        PartyBalanceMeaning.ADVANCE -> cs.secondary
                        PartyBalanceMeaning.SETTLED -> cs.onSurfaceVariant
                    }
                )
                FitText(meaning.label(), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
            }
        }
        LedgerRule()
    }
}
