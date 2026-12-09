package com.akshat.staffregister.ui.common

import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import com.akshat.staffregister.core.Dates
import java.time.Instant
import java.time.ZoneOffset

/** Dates up to today: future days are greyed out and cannot be chosen. */
@OptIn(ExperimentalMaterial3Api::class)
object PastAndToday : SelectableDates {
    private fun todayEndUtc(): Long =
        Dates.parse(Dates.today()).plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis < todayEndUtc()
    override fun isSelectableYear(year: Int): Boolean = year <= Dates.parse(Dates.today()).year
}

/** Date picker returning a YYYY-MM-DD work date. Future dates cannot be picked (and are ignored). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkDatePickerDialog(initial: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = Dates.parse(initial).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates = PastAndToday
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let {
                    val picked = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString()
                    if (picked <= Dates.today()) onPick(picked)
                }
                onDismiss()
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    ) {
        DatePicker(state = state)
    }
}
