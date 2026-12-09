package com.akshat.staffregister.ui.ledger

import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.akshat.staffregister.domain.model.DayStatus
import com.akshat.staffregister.ui.theme.LocalStatusColors
import java.time.YearMonth

/** Background and text colour for a day, taken from the active theme. */
@Composable
private fun DayStatus.dayColors(): Pair<Color, Color> {
    val sc = LocalStatusColors.current
    val cs = MaterialTheme.colorScheme
    return when (this) {
        DayStatus.FULL_DAY -> sc.presentBg to sc.presentFg
        DayStatus.HALF_DAY -> sc.halfBg to sc.halfFg
        DayStatus.ABSENT -> sc.absentBg to sc.absentFg
        DayStatus.INCOMPLETE -> cs.surfaceContainerHighest to cs.onSurfaceVariant
    }
}

@Composable
fun MonthCalendar(
    month: YearMonth,
    statuses: Map<String, DayStatus>,
    today: String,
    onDateClick: (String) -> Unit
) {
    val lead = month.atDay(1).dayOfWeek.value - 1 // Monday = 0
    val days = month.lengthOfMonth()
    val totalCells = ((lead + days + 6) / 7) * 7

    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth()) {
            listOf("M", "T", "W", "T", "F", "S", "S").forEach {
                Text(
                    it, Modifier.weight(1f), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        for (rowStart in 0 until totalCells step 7) {
            Row(Modifier.fillMaxWidth()) {
                for (i in rowStart until rowStart + 7) {
                    val day = i - lead + 1
                    if (day < 1 || day > days) {
                        Spacer(Modifier.weight(1f).height(48.dp))
                    } else {
                        val date = month.atDay(day).toString()
                        DayCell(
                            day = day,
                            status = statuses[date] ?: DayStatus.INCOMPLETE,
                            isToday = date == today,
                            isFuture = date > today,
                            modifier = Modifier.weight(1f),
                            onClick = { onDateClick(date) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DayCell(
    day: Int,
    status: DayStatus,
    isToday: Boolean,
    isFuture: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(10.dp)
    val (bg, fg) = status.dayColors()
    Box(
        modifier
            .padding(2.dp)
            .height(44.dp)
            .clip(shape)
            .background(if (isFuture) Color.Transparent else bg)
            .then(if (isToday) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .then(if (!isFuture) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                day.toString(),
                fontSize = 13.sp,
                color = if (isFuture) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f) else fg
            )
            val mark = when (status) {
                DayStatus.FULL_DAY -> "✓"
                DayStatus.HALF_DAY -> "½"
                DayStatus.ABSENT -> "✗"
                DayStatus.INCOMPLETE -> ""
            }
            if (!isFuture && mark.isNotEmpty()) Text(mark, fontSize = 10.sp, color = fg)
        }
    }
}

@Composable
fun CalendarLegend() {
    val sc = LocalStatusColors.current
    val cs = MaterialTheme.colorScheme
    // Wraps onto a second line, rather than squeezing, when the four do not fit in one (Phase U2).
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        LegendItem(sc.presentBg, "Full day ✓")
        LegendItem(sc.halfBg, "Half day ½")
        LegendItem(sc.absentBg, "Absent ✗")
        LegendItem(cs.surfaceContainerHighest, "Not marked")
    }
}

@Composable
private fun LegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(color))
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
    }
}
