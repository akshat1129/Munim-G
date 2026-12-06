package com.akshat.staffregister.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.akshat.staffregister.ui.theme.LocalLedgerColors

/** The bottom bar: a warm paper strip with a thin rule on top; the chosen lateral sits in a soft pill. */
@Composable
fun LedgerNavBar(content: @Composable RowScope.() -> Unit) {
    val lc = LocalLedgerColors.current
    // While a lateral's page turns, the bar cross-fades so the chosen lateral changes in place.
    Column(Modifier.lateralChrome()) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        NavigationBar(containerColor = lc.navBar, tonalElevation = 0.dp, content = content)
    }
}

/** One entry of [LedgerNavBar]; its label never wraps and turns bold when chosen. */
@Composable
fun RowScope.LedgerNavItem(
    selected: Boolean,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
    label: String
) {
    val lc = LocalLedgerColors.current
    val cs = MaterialTheme.colorScheme
    NavigationBarItem(
        selected = selected,
        onClick = onClick,
        icon = icon,
        label = {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false
            )
        },
        colors = NavigationBarItemDefaults.colors(
            selectedIconColor = cs.primary,
            selectedTextColor = cs.primary,
            indicatorColor = lc.navIndicator,
            unselectedIconColor = cs.onSurfaceVariant,
            unselectedTextColor = cs.onSurfaceVariant
        )
    )
}
