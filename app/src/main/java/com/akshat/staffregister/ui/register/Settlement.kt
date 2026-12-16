package com.akshat.staffregister.ui.register

import com.akshat.staffregister.ui.common.LedgerAlertDialog
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import com.akshat.staffregister.ui.common.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import com.akshat.staffregister.ui.common.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.core.formatInr
import com.akshat.staffregister.core.paiseToInput
import com.akshat.staffregister.core.parseRupeesToPaise
import java.time.Instant
import java.time.ZoneOffset

// Phase R3 pieces of the party account: the history filter and the discount editor.

/** All / Open bills / Dates (scope 6.4). The Dates chip shows the chosen range; Clear shows everything again. */
@Composable
fun HistoryFilterRow(
    filter: HistoryFilter,
    range: Pair<String, String>?,
    openBills: Int,
    onFilter: (HistoryFilter) -> Unit,
    onPickDates: () -> Unit,
    onClearDates: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilterChip(selected = filter == HistoryFilter.ALL, onClick = { onFilter(HistoryFilter.ALL) }, label = { Text("All") })
        FilterChip(
            selected = filter == HistoryFilter.OPEN_BILLS,
            onClick = { onFilter(HistoryFilter.OPEN_BILLS) },
            label = { Text(if (openBills > 0) "Open bills ($openBills)" else "Open bills") }
        )
        val dates = filter == HistoryFilter.DATES && range != null
        FilterChip(
            selected = dates,
            onClick = onPickDates,
            label = { Text(if (dates) rangeLabel(range!!) else "Dates…") }
        )
        if (dates) {
            TextButton(onClick = onClearDates) { Text("Clear") }
        }
    }
}

/** "1 Dec – 5 Dec", or a single day. */
fun rangeLabel(range: Pair<String, String>): String =
    if (range.first == range.second) Dates.dayMonth(range.first) else "${Dates.dayMonth(range.first)} – ${Dates.dayMonth(range.second)}"

/** Pick the first and last day to show. Future days cannot be chosen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryRangeDialog(initial: Pair<String, String>?, onPick: (Pair<String, String>) -> Unit, onDismiss: () -> Unit) {
    fun millis(d: String) = Dates.parse(d).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    fun date(m: Long) = Instant.ofEpochMilli(m).atZone(ZoneOffset.UTC).toLocalDate().toString()
    val today = Dates.today()
    val state = rememberDateRangePickerState(
        initialSelectedStartDateMillis = initial?.let { millis(it.first) },
        initialSelectedEndDateMillis = initial?.let { millis(it.second) },
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = date(utcTimeMillis) <= today
        }
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = state.selectedStartDateMillis != null,
                onClick = {
                    val start = state.selectedStartDateMillis?.let(::date)
                    if (start != null) {
                        val end = state.selectedEndDateMillis?.let(::date) ?: start
                        onPick(start to end)
                    }
                    onDismiss()
                }
            ) { Text("Show") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    ) {
        DateRangePicker(state = state, title = { Text("Show entries from…to", Modifier.padding(start = 24.dp, top = 16.dp)) }, modifier = Modifier.height(500.dp))
    }
}

/**
 * Edit a discount let go at settlement: its amount and note. Its date follows its payment, and
 * deleting the payment deletes it too.
 */
@Composable
fun DiscountDialog(
    amountPaise: Long,
    note: String?,
    paymentDate: String?,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onSubmit: (Long, String?) -> Unit
) {
    var amount by rememberSaveable { mutableStateOf(paiseToInput(amountPaise)) }
    var text by rememberSaveable { mutableStateOf(note ?: "") }
    var error by remember { mutableStateOf(false) }
    val paise = parseRupeesToPaise(amount)?.takeIf { it > 0 }
    LedgerAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit discount") },
        text = {
            Column {
                Text(
                    paymentDate?.let { "Let go with the payment of ${Dates.dayMonth(it)}. It keeps that payment's date." }
                        ?: "A discount on the account.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it; error = false },
                    label = { Text("Amount (₹)") },
                    singleLine = true,
                    isError = error,
                    supportingText = { if (error) Text("Enter an amount above 0") else paise?.let { Text("Discount of ${formatInr(it)}") } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Note (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(onClick = onDelete, modifier = Modifier.padding(top = 4.dp)) {
                    Text("Delete this discount", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (paise == null) error = true else onSubmit(paise, text.ifBlank { null }) }) { Text("Update") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
