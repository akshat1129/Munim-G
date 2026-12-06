package com.akshat.staffregister.ui.attendance

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.akshat.staffregister.ui.common.LateralTopBar
import com.akshat.staffregister.ui.common.LocalPageShowing
import com.akshat.staffregister.ui.common.lateralBody
import com.akshat.staffregister.ui.common.slideToTab
import com.akshat.staffregister.ui.ledger.LedgerScreen
import kotlinx.coroutines.launch

private val AttendanceTabs = listOf("Today", "Staff ledger")

/**
 * The Attendance lateral: one header and bottom bar over two pages, Today and the Staff ledger,
 * which slide side by side and follow the finger. Back on the Staff ledger returns to Today.
 */
@Composable
fun AttendanceLateral(
    onOpenAccount: (String) -> Unit,
    onOpenSettings: () -> Unit,
    bottomBar: @Composable () -> Unit
) {
    val pager = rememberPagerState { AttendanceTabs.size }
    val scope = rememberCoroutineScope()
    BackHandler(enabled = pager.currentPage != 0) { scope.launch { pager.slideToTab(0) } }
    Scaffold(
        topBar = {
            LateralTopBar(
                title = "Attendance",
                onOpenSettings = onOpenSettings,
                tabs = AttendanceTabs,
                selectedTab = pager.currentPage,
                onSelectTab = { scope.launch { pager.slideToTab(it) } },
                tabPosition = { pager.currentPage + pager.currentPageOffsetFraction }
            )
        },
        bottomBar = bottomBar,
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground
    ) { padding ->
        HorizontalPager(
            state = pager,
            beyondViewportPageCount = 1, // both pages stay ready, so a slide never waits for one to build
            modifier = Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize().lateralBody()
        ) { page ->
            CompositionLocalProvider(LocalPageShowing provides (page == pager.currentPage)) {
                if (page == 0) {
                    AttendanceScreen(onOpenAccount, onDateRequested = { scope.launch { pager.scrollToPage(0) } })
                } else {
                    LedgerScreen(onOpenAccount)
                }
            }
        }
    }
}
