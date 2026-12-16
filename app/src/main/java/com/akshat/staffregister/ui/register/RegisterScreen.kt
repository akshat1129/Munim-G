package com.akshat.staffregister.ui.register

import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import com.akshat.staffregister.ui.common.LocalPageShowing
import com.akshat.staffregister.ui.common.slideToTab
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import com.akshat.staffregister.ui.common.lateralBody
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.akshat.staffregister.domain.model.RegisterBook
import com.akshat.staffregister.ui.common.LateralTopBar
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material3.Icon
import com.akshat.staffregister.ui.common.IconButton

private val RegisterTabs = listOf("Daily Panna", "Register", "Local")

/** The Register lateral: the Daily Panna, the main Register and the Local register. */
@Composable
fun RegisterScreen(
    onOpenSettings: () -> Unit,
    onOpenParty: (String) -> Unit,
    /** Customers and suppliers (Phase S3); true opens it on the archived ones. */
    onOpenParties: (archived: Boolean) -> Unit,
    onOpenCarryOver: () -> Unit,
    onOpenBill: (id: String, edit: Boolean) -> Unit,
    bottomBar: @Composable () -> Unit
) {
    val pager = rememberPagerState { RegisterTabs.size }
    val scope = rememberCoroutineScope()
    // Clear, so that while the lateral slides the one beside it shows; the body is the page.
    Scaffold(
        topBar = {
            LateralTopBar(
                title = "Register",
                onOpenSettings = onOpenSettings,
                tabs = RegisterTabs,
                selectedTab = pager.currentPage,
                onSelectTab = { scope.launch { pager.slideToTab(it) } },
                tabPosition = { pager.currentPage + pager.currentPageOffsetFraction },
                // Where Billing has its Items button (Phase S3).
                extraActions = {
                    IconButton(onClick = { onOpenParties(false) }) {
                        Icon(Icons.Default.Groups, contentDescription = "Customers and suppliers")
                    }
                }
            )
        },
        bottomBar = bottomBar,
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) { padding ->
        // The tabs slide side by side and follow the finger. All three stay ready, so a slide never
        // waits for a page to be built.
        HorizontalPager(
            state = pager,
            beyondViewportPageCount = RegisterTabs.size - 1,
            modifier = Modifier.padding(padding).fillMaxSize().lateralBody()
        ) { page ->
            CompositionLocalProvider(LocalPageShowing provides (page == pager.currentPage)) {
                when (page) {
                    0 -> DailyPage(onOpenParty, onOpenCarryOver, onOpenBill)
                    1 -> PartyListPage(RegisterBook.MAIN, onOpenParty) { onOpenParties(true) }
                    else -> PartyListPage(RegisterBook.LOCAL, onOpenParty) { onOpenParties(true) }
                }
            }
        }
    }
}
