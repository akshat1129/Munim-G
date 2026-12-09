package com.akshat.staffregister.ui.attendance

import com.akshat.staffregister.ui.common.textsFit
import androidx.compose.ui.platform.LocalConfiguration
import com.akshat.staffregister.ui.common.WorkDatePickerDialog
import com.akshat.staffregister.ui.common.FitText
import com.akshat.staffregister.ui.common.SideOrBelow
import androidx.compose.material3.LocalTextStyle
import androidx.compose.foundation.layout.WindowInsets
import com.akshat.staffregister.ui.common.PageTurn
import com.akshat.staffregister.ui.common.turnDays
import com.akshat.staffregister.ui.common.turningPage
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.height
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.rememberCoroutineScope
import com.akshat.staffregister.ui.common.LedgerRule
import com.akshat.staffregister.ui.common.OutlinedButton
import com.akshat.staffregister.ui.theme.LocalLedgerColors
import com.akshat.staffregister.ui.theme.MoneyStyle
import kotlinx.coroutines.launch
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import com.akshat.staffregister.ui.common.rememberOriginTracker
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import com.akshat.staffregister.ui.common.FilledTonalButton
import androidx.compose.material3.Icon
import com.akshat.staffregister.ui.common.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.akshat.staffregister.ui.common.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.domain.model.AttendanceStatus
import com.akshat.staffregister.domain.model.Half
import com.akshat.staffregister.ui.common.DateBar
import com.akshat.staffregister.ui.common.EmployeeFormDialog
import com.akshat.staffregister.ui.common.SimpleFactory
import com.akshat.staffregister.ui.common.cellLabel
import com.akshat.staffregister.ui.common.rememberContainer
import com.akshat.staffregister.ui.theme.LocalStatusColors
import java.time.Instant
import java.time.ZoneOffset
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.key


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttendanceScreen(
    onOpenAccount: (String) -> Unit,
    onDateRequested: () -> Unit = {}
) {
    val container = rememberContainer()
    val vm: AttendanceViewModel = viewModel(factory = SimpleFactory { AttendanceViewModel(container) })
    val state by vm.uiState.collectAsStateWithLifecycle()

    // Show a date requested from the employee calendar or a reminder tap (the navigation host
    // switches to Attendance, and [onDateRequested] brings this page into view).
    LaunchedEffect(Unit) {
        container.attendanceDateRequest.collect { requested ->
            if (requested != null) {
                onDateRequested()
                vm.setDate(requested)
                container.attendanceDateRequest.value = null
            }
        }
    }

    var showAdd by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }
    val dayTurn = remember { PageTurn() }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    // A page of the Attendance lateral, which supplies the header, bottom bar and background.
    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        contentWindowInsets = WindowInsets(0)
    ) { padding ->
        // The table squeezes "Not marked" below three quarters of its size: use the stacked rows.
        val chipRoom = (LocalConfiguration.current.screenWidthDp.dp - 98.dp) / 3.2f - 16.dp
        val compact = !textsFit(listOf("Not marked"), LocalTextStyle.current.copy(fontSize = 12.sp), chipRoom)
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            item {
                DateBar(
                    date = state.date,
                    canGoNext = !state.isToday,
                    onPrev = { vm.shiftDay(-1) },
                    onNext = { vm.shiftDay(1) },
                    onPick = { showPicker = true }
                )
            }
            if (state.rows.isNotEmpty()) {
                item {
                    DaySummary(
                        state,
                        onAllPresent = {
                            vm.markAllPresent { date, changed ->
                                if (changed.isEmpty()) return@markAllPresent
                                scope.launch {
                                    snackbarHostState.currentSnackbarData?.dismiss()
                                    val people = changed.map { it.first }.distinct().size
                                    val result = snackbarHostState.showSnackbar(
                                        message = "Marked $people ${if (people == 1) "person" else "people"} present",
                                        actionLabel = "Undo",
                                        withDismissAction = true,
                                        duration = SnackbarDuration.Long
                                    )
                                    if (result == SnackbarResult.ActionPerformed) vm.undoMarkAll(date, changed)
                                }
                            }
                        }
                    )
                }
            }
            // Very large text on a narrow phone: each row puts its two halves under the name, each
            // with its own label, instead of squeezing them into table columns (Phase U2).
            item { if (!compact) HeaderRow() }
            item {
                // Each day is a page: the next day lands from the right, the day before from the left.
                AnimatedContent(
                    targetState = state,
                    contentKey = { it.date },
                    transitionSpec = turnDays(dayTurn) { it.date },
                    label = "register"
                ) { shown ->
                    Column(Modifier.fillMaxWidth().turningPage(this, dayTurn)) {
                        shown.rows.forEach { row ->
                            key(row.employeeId) {
                                AttendanceRowCard(
                                    row = row,
                                    compact = compact,
                                    onCycle = { half -> vm.cycleStatus(row.employeeId, half) },
                                    onLedger = { onOpenAccount(row.employeeId) }
                                )
                            }
                        }
                    }
                }
            }
            item {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (!state.isLoading && state.rows.isEmpty()) {
                        Text(
                            "No employees yet. Add your first employee to start the register.",
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 12.dp)
                        )
                    }
                    FilledTonalButton(onClick = { showAdd = true }) {
                        Icon(Icons.Default.PersonAdd, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Add Employee")
                    }
                }
            }
        }
    }

    if (showAdd) {
        EmployeeFormDialog(
            title = "Add Employee",
            confirmLabel = "Add",
            onDismiss = { showAdd = false },
            onConfirm = { name, wage, notes ->
                vm.addEmployee(name, wage, notes)
                showAdd = false
            }
        )
    }

    if (showPicker) {
        WorkDatePickerDialog(
            initial = state.date,
            onPick = { vm.setDate(it) },
            onDismiss = { showPicker = false }
        )
    }
}

/**
 * The day at a glance: how many are present and absent (and not marked yet), with "All present"
 * to mark every half that is still blank in one tap (Phase U1). Marked halves are left alone.
 */
@Composable
private fun DaySummary(state: AttendanceUiState, onAllPresent: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val lc = LocalLedgerColors.current
    Surface(
        shape = MaterialTheme.shapes.small,
        color = cs.surfaceContainer,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        // The button moves under the counts when they do not fit side by side (large fonts, narrow phones).
        SideOrBelow(
            Modifier.padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            main = {
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    DayCount(state.presentCount, "Present", lc.moneyIn, Modifier.weight(1f, fill = false))
                    DayCount(state.absentCount, "Absent", lc.moneyOut, Modifier.weight(1f, fill = false))
                    if (state.unmarkedCount > 0) {
                        DayCount(state.unmarkedCount, "Not marked", cs.onSurfaceVariant, Modifier.weight(1f, fill = false))
                    }
                }
            },
            side = {
                OutlinedButton(
                    onClick = onAllPresent,
                    enabled = state.unmarkedCount > 0,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text("All present")
                }
            }
        )
    }
}

@Composable
private fun DayCount(count: Int, label: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier) {
        AnimatedContent(
            targetState = count,
            transitionSpec = {
                val up = targetState > initialState
                (slideInVertically(tween(220)) { if (up) it else -it } + fadeIn(tween(220))) togetherWith
                    (slideOutVertically(tween(220)) { if (up) -it else it } + fadeOut(tween(160)))
            },
            label = "dayCount"
        ) { n ->
            FitText("$n", style = MoneyStyle.copy(fontSize = 26.sp), color = color)
        }
        FitText(
            label.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.6.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun HeaderRow() {
    val style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.6.sp)
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 14.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(end = 50.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FitText("EMPLOYEE", Modifier.weight(1.2f), style = style, color = color)
            FitText("FIRST HALF", Modifier.weight(1f), style = style, color = color, textAlign = TextAlign.Center)
            FitText("SECOND HALF", Modifier.weight(1f), style = style, color = color, textAlign = TextAlign.Center)
        }
        Box(Modifier.fillMaxWidth().height(2.dp).background(MaterialTheme.colorScheme.primary))
    }
}

@Composable
private fun AttendanceRowCard(
    row: AttendanceRow,
    compact: Boolean,
    onCycle: (Half) -> Unit,
    onLedger: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val walletTracker = rememberOriginTracker()
    if (compact) {
        Column(modifier.fillMaxWidth()) {
            Row(Modifier.padding(start = 16.dp, top = 8.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(row.name, style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (!row.wageSet) Text("Wage not set", color = cs.error, fontSize = 11.sp)
                }
                IconButton(onClick = { walletTracker.mark(); onLedger() }, modifier = walletTracker.modifier) {
                    Icon(Icons.Default.AccountBalanceWallet, contentDescription = "Open ledger for ${row.name}", tint = cs.primary)
                }
            }
            Row(
                Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(Half.FIRST to "First half", Half.SECOND to "Second half").forEach { (half, label) ->
                    Column(Modifier.weight(1f)) {
                        FitText(
                            label,
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp, bottom = 2.dp)
                        )
                        StatusChip(if (half == Half.FIRST) row.first else row.second, Modifier.fillMaxWidth()) { onCycle(half) }
                    }
                }
            }
            LedgerRule()
        }
        return
    }
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1.2f)) {
                Text(
                    row.name,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!row.wageSet) {
                    Text("Wage not set", color = cs.error, fontSize = 11.sp)
                }
            }
            StatusChip(row.first, Modifier.weight(1f)) { onCycle(Half.FIRST) }
            StatusChip(row.second, Modifier.weight(1f)) { onCycle(Half.SECOND) }
            IconButton(
                onClick = { walletTracker.mark(); onLedger() },
                modifier = walletTracker.modifier
            ) {
                Icon(
                    Icons.Default.AccountBalanceWallet,
                    contentDescription = "Open ledger for ${row.name}",
                    tint = cs.primary
                )
            }
        }
        LedgerRule()
    }
}

/**
 * One tap cycles Not marked -> Present -> Absent. Only this button carries green or red. The colour
 * fades between states and the button gives a tiny press "squish".
 */
@Composable
private fun StatusChip(status: AttendanceStatus?, modifier: Modifier, onClick: () -> Unit) {
    val sc = LocalStatusColors.current
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(50)
    val targetBg: Color
    val targetFg: Color
    when (status) {
        AttendanceStatus.PRESENT -> { targetBg = sc.presentBg; targetFg = sc.presentFg }
        AttendanceStatus.ABSENT -> { targetBg = sc.absentBg; targetFg = sc.absentFg }
        null -> { targetBg = Color.Transparent; targetFg = cs.onSurfaceVariant }
    }
    val bg by animateColorAsState(targetBg, tween(180), label = "chipBg")
    val fg by animateColorAsState(targetFg, tween(180), label = "chipFg")
    val dashAlpha by animateFloatAsState(if (status == null) 1f else 0f, tween(180), label = "chipDash")
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.94f else 1f, tween(90), label = "chipPress")
    // A change of mark lands like a small rubber stamp; the first showing (or a new date) does not.
    val stamp = remember { Animatable(1f) }
    var seen by remember { mutableStateOf(status) }
    LaunchedEffect(status) {
        if (status == seen) return@LaunchedEffect
        seen = status
        stamp.snapTo(1.12f)
        stamp.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow))
    }
    val dash = cs.outline
    Box(
        modifier
            .graphicsLayer { scaleX = scale * stamp.value; scaleY = scale * stamp.value }
            .heightIn(min = 44.dp)
            .clip(shape)
            .background(bg)
            .drawBehind {
                if (dashAlpha > 0f) {
                    drawRoundRect(
                        color = dash.copy(alpha = dashAlpha),
                        cornerRadius = CornerRadius(size.height / 2),
                        style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
                    )
                }
            }
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClickLabel = "Change status",
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        FitText(
            status.cellLabel(),
            color = fg,
            style = LocalTextStyle.current.copy(fontSize = if (status == null) 12.sp else 14.sp),
            fontWeight = if (status == null) FontWeight.Normal else FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            minScale = 0.6f,
            modifier = Modifier.padding(horizontal = 8.dp)
        )
    }
}

