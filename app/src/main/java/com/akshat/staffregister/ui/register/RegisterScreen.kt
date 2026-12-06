package com.akshat.staffregister.ui.register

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
        bottomBar = bottomBar
    ) { padding ->
        Box(
            Modifier.padding(padding).fillMaxSize().horizontalSwipe(
                onSwipeLeft = { if (tab < RegisterTabs.lastIndex) tab++ },
                onSwipeRight = { if (tab > 0) tab-- }
            )
        ) {
            when (tab) {
                0 -> DailyPage(onOpenParty, onOpenBill)
                1 -> PartyListPage(RegisterBook.MAIN, onOpenParty, onOpenArchived)
                else -> PartyListPage(RegisterBook.LOCAL, onOpenParty, onOpenArchived)
            }
        }
    }
}
