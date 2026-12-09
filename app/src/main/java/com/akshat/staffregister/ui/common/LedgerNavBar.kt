package com.akshat.staffregister.ui.common

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.text.TextStyle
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
fun LedgerNavBar(labels: List<String> = emptyList(), content: @Composable RowScope.() -> Unit) {
    val lc = LocalLedgerColors.current
    // While the laterals slide, the bar cross-fades so the chosen lateral changes in place.
    Column(Modifier.lateralChrome()) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        BoxWithConstraints {
            // All the labels at one size, the largest at which the longest fits (Phase U2).
            val style = sharedLabelStyle(
                labels,
                MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                (maxWidth - 16.dp) / labels.size.coerceAtLeast(1) - 8.dp
            )
            CompositionLocalProvider(LocalNavLabelStyle provides style) {
                NavigationBar(containerColor = lc.navBar, tonalElevation = 0.dp, content = content)
            }
        }
    }
}

private val LocalNavLabelStyle = compositionLocalOf<TextStyle?> { null }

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
            FitText(
                label,
                style = LocalNavLabelStyle.current ?: MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                minScale = 0.6f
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
