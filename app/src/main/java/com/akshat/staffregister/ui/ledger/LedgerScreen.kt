package com.akshat.staffregister.ui.ledger

import com.akshat.staffregister.ui.common.maxWidthFraction
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.graphics.Color
import com.akshat.staffregister.ui.common.AnimatedAmountText
import com.akshat.staffregister.ui.common.rememberOriginTracker
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.akshat.staffregister.ui.common.LedgerRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.akshat.staffregister.core.formatInr
import com.akshat.staffregister.domain.BalanceCalculator
import com.akshat.staffregister.ui.common.BalanceChip
import com.akshat.staffregister.ui.common.SimpleFactory
import com.akshat.staffregister.ui.common.rememberContainer

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LedgerScreen(onOpenAccount: (String) -> Unit) {
    val container = rememberContainer()
    val vm: LedgerViewModel = viewModel(factory = SimpleFactory { LedgerViewModel(container) })
    val state by vm.uiState.collectAsStateWithLifecycle()

    // A page of the Attendance lateral, which supplies the header, bottom bar and background.
    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        contentWindowInsets = WindowInsets(0)
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(vertical = 8.dp)
        ) {
            if (!state.isLoading && state.active.isEmpty()) {
                item {
                    Text(
                        "No active employees. Add employees from the Today page.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
            items(state.active, key = { it.id }) { row ->
                LedgerListItem(row, onClick = { onOpenAccount(row.id) }, modifier = Modifier.animateItem())
            }
        }
    }
}

/** One employee as a ruled ledger row: name, what the balance means, and the running balance. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LedgerListItem(row: LedgerRow, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val tracker = rememberOriginTracker()
    Column(modifier.then(tracker.modifier).fillMaxWidth().clickable { tracker.mark(); onClick() }) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(row.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                BalanceChip(BalanceCalculator.meaning(row.balancePaise), Modifier.padding(top = 6.dp))
            }
            AnimatedAmountText(
                row.balancePaise,
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
                modifier = Modifier.padding(start = 12.dp).maxWidthFraction(0.5f)
            )
        }
        LedgerRule()
    }
}
