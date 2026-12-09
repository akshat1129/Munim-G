package com.akshat.staffregister.ui.billing

import com.akshat.staffregister.ui.common.MoneyText
import com.akshat.staffregister.ui.common.FitText
import com.akshat.staffregister.ui.common.maxWidthFraction
import com.akshat.staffregister.ui.common.PageTurn
import com.akshat.staffregister.ui.common.turnDays
import com.akshat.staffregister.ui.common.turningPage
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.unit.sp
import com.akshat.staffregister.ui.common.LedgerRule
import com.akshat.staffregister.ui.common.SectionHeading
import com.akshat.staffregister.ui.theme.MoneyStyle
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import com.akshat.staffregister.ui.common.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.core.formatInr
import com.akshat.staffregister.data.local.BillRow
import com.akshat.staffregister.domain.BillLabels
import com.akshat.staffregister.domain.model.BillStatus
import com.akshat.staffregister.ui.common.DateBar
import com.akshat.staffregister.ui.common.WorkDatePickerDialog

/** "4:32 PM" from a bill's time. */
fun billTime(millis: Long): String = Dates.timeOfDay(millis)

/** The Bills tab (scope 9.4): a date bar like the daily page, and search by customer or number. */
@Composable
fun BillsTab(vm: BillsViewModel, onOpenBill: (String) -> Unit) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    var picking by remember { mutableStateOf(false) }
    val dayTurn = remember { PageTurn() }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = state.query,
            onValueChange = vm::setQuery,
            placeholder = { Text("Search customer or bill number", maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)
        )
        if (!state.isSearching) {
            DateBar(
                date = state.date,
                canGoNext = !state.isToday,
                onPrev = { vm.shiftDay(-1) },
                onNext = { vm.shiftDay(1) },
                onPick = { picking = true }
            )
        }
        AnimatedContent(
            targetState = state,
            contentKey = { if (it.isSearching) "search" else it.date },
            transitionSpec = {
                if (initialState.isSearching || targetState.isSearching) {
                    dayTurn.active = false
                    fadeIn(tween(200)) togetherWith fadeOut(tween(150))
                } else {
                    // Each day is a page: the next day lands from the right, the day before from the left.
                    turnDays<BillsUiState>(dayTurn) { it.date }(this)
                }
            },
            label = "billsDay",
            modifier = Modifier.weight(1f)
        ) { s ->
            LazyColumn(Modifier.fillMaxSize().turningPage(this, dayTurn), contentPadding = PaddingValues(bottom = 16.dp)) {
                item {
                    if (s.rows.isEmpty()) {
                        val empty = when {
                            s.isSearching -> "No bills match."
                            s.isLoading -> ""
                            else -> "No bills on this day."
                        }
                        Text(
                            empty,
                            style = MaterialTheme.typography.titleSmall,
                            color = cs.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 24.dp)
                        )
                    } else if (s.isSearching) {
                        SectionHeading(if (s.rows.size == 1) "1 bill found" else "${s.rows.size} bills found")
                    } else {
                        SectionHeading(
                            if (s.dayCount == 1) "1 bill" else "${s.dayCount} bills",
                            trailing = formatInr(s.dayTotalPaise) + " in all"
                        )
                    }
                }
                items(s.rows, key = { it.id }) { row ->
                    BillRowCard(row, showDate = s.isSearching, onClick = { onOpenBill(row.id) })
                }
            }
        }
    }

    if (picking) {
        WorkDatePickerDialog(
            initial = state.date,
            onPick = { picking = false; vm.setDate(it) },
            onDismiss = { picking = false }
        )
    }
}

@Composable
private fun BillRowCard(row: BillRow, showDate: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val cancelled = row.status == BillStatus.CANCELLED
    val strike = if (cancelled) TextDecoration.LineThrough else null
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "#${row.billNumber}",
                style = MoneyStyle.copy(fontSize = 15.sp),
                color = cs.primary,
                textDecoration = strike,
                maxLines = 1,
                modifier = Modifier.widthIn(min = 44.dp)
            )
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text(
                    row.customerName ?: "Walk-in",
                    style = MaterialTheme.typography.titleMedium,
                    textDecoration = strike,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val when_ = if (showDate) Dates.shortDisplay(row.billDate) + ", " + billTime(row.createdAt) else billTime(row.createdAt)
                val items = if (row.lineCount == 1) "1 item" else "${row.lineCount} items"
                Text(
                    listOfNotNull(when_, items, if (row.editedAt != null) "Edited" else null, if (cancelled) "Cancelled" else null).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (cancelled) cs.error else cs.onSurfaceVariant
                )
            }
            Column(Modifier.padding(start = 12.dp).maxWidthFraction(0.45f), horizontalAlignment = Alignment.End) {
                MoneyText(
                    formatInr(row.totalPaise),
                    style = MoneyStyle.copy(fontSize = 19.sp),
                    textDecoration = strike,
                    color = if (cancelled) cs.onSurfaceVariant else cs.onSurface
                )
                BillLabels.settlement(row.paidMode, row.creditPaise).takeIf { it.isNotEmpty() }?.let {
                    FitText(it, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
            }
        }
        LedgerRule()
    }
}
