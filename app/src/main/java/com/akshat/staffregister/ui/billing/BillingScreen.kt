package com.akshat.staffregister.ui.billing

import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import com.akshat.staffregister.ui.common.lateralBody
import androidx.compose.animation.AnimatedContent
import com.akshat.staffregister.ui.common.PageTurn
import com.akshat.staffregister.ui.common.turnPages
import com.akshat.staffregister.ui.common.turningPage
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material3.Icon
import com.akshat.staffregister.ui.common.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.akshat.staffregister.ui.common.LateralTopBar
import com.akshat.staffregister.ui.common.SimpleFactory
import com.akshat.staffregister.ui.common.horizontalSwipe
import com.akshat.staffregister.ui.common.rememberContainer
import com.akshat.staffregister.ui.common.rememberOriginTracker
import kotlinx.coroutines.launch

private val BillingTabs = listOf("New bill", "Bills")

/**
 * The Billing lateral: New bill (the cart) and Bills (history), from Phase B2; the item list
 * (Phase B1) opens from the icon in the top bar (scope Section 4).
 */
@Composable
fun BillingScreen(
    onOpenSettings: () -> Unit,
    onOpenItems: () -> Unit,
    onOpenBill: (String) -> Unit,
    bottomBar: @Composable () -> Unit
) {
    val container = rememberContainer()
    val newBill: NewBillViewModel = viewModel(key = "newBill", factory = SimpleFactory { NewBillViewModel(container) })
    val bills: BillsViewModel = viewModel(key = "bills", factory = SimpleFactory { BillsViewModel(container) })
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabTurn = remember { PageTurn() }
    val itemsTracker = rememberOriginTracker()
    val openItems = { itemsTracker.mark(); onOpenItems() }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val cartShown = newBill.uiState.collectAsStateWithLifecycle().value.cart.lines.isNotEmpty()

    fun showMessage(message: String, actionLabel: String?, onAction: (() -> Unit)?) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = message,
                actionLabel = actionLabel,
                withDismissAction = true,
                duration = if (actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) onAction?.invoke()
        }
    }

    Scaffold(
        topBar = {
            LateralTopBar(
                title = "Billing",
                onOpenSettings = onOpenSettings,
                tabs = BillingTabs,
                selectedTab = tab,
                onSelectTab = { tab = it },
                extraActions = {
                    IconButton(onClick = openItems, modifier = itemsTracker.modifier) {
                        Icon(Icons.Default.Inventory2, contentDescription = "Items")
                    }
                }
            )
        },
        // On New bill the messages sit above the total and Generate bill, never over them.
        snackbarHost = {
            SnackbarHost(snackbarHostState, Modifier.padding(bottom = if (tab == 0 && cartShown) 84.dp else 0.dp))
        },
        bottomBar = bottomBar,
        // Clear, so that while the page turns the page underneath shows; the body is the page.
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) { padding ->
        Box(
            Modifier.padding(padding).fillMaxSize().lateralBody().horizontalSwipe(
                onSwipeLeft = { if (tab < BillingTabs.lastIndex) tab++ },
                onSwipeRight = { if (tab > 0) tab-- }
            )
        ) {
            // The tabs turn like pages: Bills lands from the right, New bill from the left.
            AnimatedContent(
                targetState = tab,
                transitionSpec = turnPages(tabTurn) { from, to -> to > from },
                label = "billingTab"
            ) { shown ->
                Box(Modifier.fillMaxSize().turningPage(this, tabTurn)) {
                    if (shown == 0) {
                        NewBillTab(newBill, ::showMessage, onOpenBill = onOpenBill, onOpenItems = openItems)
                    } else {
                        BillsTab(bills, onOpenBill = onOpenBill)
                    }
                }
            }
        }
    }
    StoragePermissionPrompt()
}
