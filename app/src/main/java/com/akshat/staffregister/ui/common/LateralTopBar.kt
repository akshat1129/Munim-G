package com.akshat.staffregister.ui.common

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.dp
import com.akshat.staffregister.ui.theme.LocalLedgerColors
import androidx.compose.material3.TopAppBar as M3TopAppBar

/** The thin gold line under every red header, like the edge of a ledger's cover. */
@Composable
fun GoldRule(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(3.dp).background(LocalLedgerColors.current.gold))
}

/**
 * The app's header bar: ledger red with light text and a gold rule underneath. Takes the same
 * main arguments as Material's TopAppBar so screens only change their import.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopAppBar(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    scrollBehavior: TopAppBarScrollBehavior? = null,
    withRule: Boolean = true
) {
    val lc = LocalLedgerColors.current
    Column(modifier) {
        M3TopAppBar(
            title = title,
            navigationIcon = navigationIcon,
            actions = actions,
            scrollBehavior = scrollBehavior,
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = lc.header,
                scrolledContainerColor = lc.header,
                titleContentColor = lc.onHeader,
                navigationIconContentColor = lc.onHeader,
                actionIconContentColor = lc.onHeader
            )
        )
        if (withRule) GoldRule()
    }
}

/**
 * What each lateral's header showed last, so a header that is built afresh (Today and Staff ledger
 * are two screens) can slide its underline on from where the last one left it, and fade in only
 * when the lateral itself changes.
 */
private object HeaderMemory {
    var lastTitle: String? = null
    val lastTab = mutableMapOf<String, Int>()
}

/**
 * The header every lateral (Attendance, Register, Billing) shares: its title, the Settings gear,
 * and an optional row of tabs underneath whose gold underline slides to the chosen tab.
 * With [tabPosition] (a pager's page, with its fraction while it is being dragged) the underline
 * follows the pages exactly, finger and all.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LateralTopBar(
    title: String,
    onOpenSettings: () -> Unit,
    tabs: List<String> = emptyList(),
    selectedTab: Int = 0,
    onSelectTab: (Int) -> Unit = {},
    tabPosition: (() -> Float)? = null,
    extraActions: @Composable () -> Unit = {}
) {
    val gearTracker = rememberOriginTracker()
    val lc = LocalLedgerColors.current
    val newLateral = remember { HeaderMemory.lastTitle != title }
    val underline = remember { Animatable((HeaderMemory.lastTab[title] ?: selectedTab).toFloat()) }
    LaunchedEffect(selectedTab) {
        if (tabPosition == null) underline.animateTo(selectedTab.toFloat(), tween(SLIDE_MS, easing = SlideEasing))
    }
    SideEffect {
        HeaderMemory.lastTitle = title
        HeaderMemory.lastTab[title] = selectedTab
    }
    Column(Modifier.lateralChrome(fadeIn = newLateral)) {
        TopAppBar(
            title = { FitText(title, style = MaterialTheme.typography.headlineMedium, minScale = 0.7f) },
            actions = {
                extraActions()
                IconButton(
                    onClick = { gearTracker.mark(); onOpenSettings() },
                    modifier = gearTracker.modifier
                ) {
                    Icon(Icons.Default.Settings, contentDescription = "Settings")
                }
            },
            withRule = tabs.isEmpty()
        )
        if (tabs.isNotEmpty()) BoxWithConstraints {
            // Every tab label at one size: the largest at which the longest still fits its tab
            // (16dp padding each side), down to half size. Large fonts and narrow phones shrink all
            // of them alike instead of cutting one off or setting it apart (Phase U2).
            val labelStyle = sharedLabelStyle(tabs, MaterialTheme.typography.labelLarge, maxWidth / tabs.size - 32.dp)
            PrimaryTabRow(
                selectedTabIndex = selectedTab,
                containerColor = lc.header,
                contentColor = lc.onHeader,
                indicator = {
                    // The gold underline glides between tabs, matching each label's width.
                    Box(
                        Modifier
                            .tabIndicatorLayout { measurable, constraints, positions ->
                                if (positions.isEmpty()) return@tabIndicatorLayout layout(0, 0) {}
                                val f = (tabPosition?.invoke() ?: underline.value).coerceIn(0f, positions.lastIndex.toFloat())
                                val i = f.toInt().coerceAtMost(positions.lastIndex)
                                val j = (i + 1).coerceAtMost(positions.lastIndex)
                                val t = f - i
                                val a = positions[i]
                                val b = positions[j]
                                val startA = a.left + (a.width - a.contentWidth) / 2
                                val startB = b.left + (b.width - b.contentWidth) / 2
                                val x = lerp(startA, startB, t).roundToPx()
                                val w = lerp(a.contentWidth, b.contentWidth, t).roundToPx()
                                val h = 3.dp.roundToPx()
                                val placeable = measurable.measure(Constraints.fixed(w, h))
                                layout(constraints.maxWidth, constraints.maxHeight) {
                                    // Just above the gold rule, so it reads as a thicker band under the tab.
                                    placeable.place(x, constraints.maxHeight - h - 3.dp.roundToPx())
                                }
                            }
                            .background(lc.goldBright, RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
                    )
                },
                divider = { GoldRule() }
            ) {
                tabs.forEachIndexed { index, label ->
                    Tab(
                        selected = index == selectedTab,
                        onClick = { if (index != selectedTab) onSelectTab(index) },
                        text = {
                            Text(label, style = labelStyle, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        },
                        selectedContentColor = lc.onHeader,
                        unselectedContentColor = lc.onHeaderDim
                    )
                }
            }
        }
    }
}
