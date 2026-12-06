package com.akshat.staffregister.ui.register

import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import com.akshat.staffregister.ui.common.lateralBody
import androidx.compose.animation.AnimatedContent
import androidx.compose.runtime.remember
import com.akshat.staffregister.ui.common.PageTurn
import com.akshat.staffregister.ui.common.turnPages
import com.akshat.staffregister.ui.common.turningPage
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.akshat.staffregister.domain.model.RegisterBook
import com.akshat.staffregister.ui.common.LateralTopBar
import com.akshat.staffregister.ui.common.horizontalSwipe

private val RegisterTabs = listOf("Daily Panna", "Register", "Local")

/** The Register lateral: the Daily Panna, the main Register and the Local register. */
@Composable
fun RegisterScreen(
    onOpenSettings: () -> Unit,
    onOpenParty: (String) -> Unit,
    onOpenArchived: () -> Unit,
    onOpenBill: (String) -> Unit,
    bottomBar: @Composable () -> Unit
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabTurn = remember { PageTurn() }
    // Clear, so that while the page turns the page underneath shows; the body is the page.
    Scaffold(
        topBar = {
            LateralTopBar(
                title = "Register",
                onOpenSettings = onOpenSettings,
                tabs = RegisterTabs,
                selectedTab = tab,
                onSelectTab = { tab = it }
            )
        },
        bottomBar = bottomBar,
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) { padding ->
        Box(
            Modifier.padding(padding).fillMaxSize().lateralBody().horizontalSwipe(
                onSwipeLeft = { if (tab < RegisterTabs.lastIndex) tab++ },
                onSwipeRight = { if (tab > 0) tab-- }
            )
        ) {
            // The tabs turn like pages: the next one lands from the right, the one before from the left.
            AnimatedContent(
                targetState = tab,
                transitionSpec = turnPages(tabTurn) { from, to -> to > from },
                label = "registerTab"
            ) { shown ->
                Box(Modifier.fillMaxSize().turningPage(this, tabTurn)) {
                    when (shown) {
                        0 -> DailyPage(onOpenParty, onOpenBill)
                        1 -> PartyListPage(RegisterBook.MAIN, onOpenParty, onOpenArchived)
                        else -> PartyListPage(RegisterBook.LOCAL, onOpenParty, onOpenArchived)
                    }
                }
            }
        }
    }
}
