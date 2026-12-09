package com.akshat.staffregister.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.akshat.staffregister.ui.theme.LocalLedgerColors
import kotlinx.coroutines.launch

/**
 * A heading over a list, written like the top of a ledger page: the title in serif red, a short
 * note on the right (for example "4 today"), and a gold rule underneath.
 */
@Composable
fun SectionHeading(title: String, modifier: Modifier = Modifier, trailing: String? = null) {
    val lc = LocalLedgerColors.current
    val cs = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 14.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleLarge.copy(fontSize = MaterialTheme.typography.titleMedium.fontSize),
                color = cs.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (trailing != null) {
                FitText(
                    trailing,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(start = 12.dp).maxWidthFraction(0.6f)
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(2.dp).background(lc.gold))
    }
}

/** The thin ruled line between two ledger rows. */
@Composable
fun LedgerRule(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(LocalLedgerColors.current.rule))
}

/**
 * A row that was just written lands like a rubber stamp (a touch large, then settling) and glows
 * gold for a moment so the eye finds it. Rows that were already there are left alone.
 */
@Composable
fun Modifier.freshGlow(fresh: Boolean): Modifier {
    val glow = LocalLedgerColors.current.glow
    val alpha = remember { Animatable(if (fresh) 1f else 0f) }
    val scale = remember { Animatable(if (fresh) 1.04f else 1f) }
    LaunchedEffect(fresh) {
        if (!fresh) return@LaunchedEffect
        launch { scale.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow)) }
        alpha.snapTo(1f)
        alpha.animateTo(0f, tween(1600, delayMillis = 300, easing = FastOutSlowInEasing))
    }
    return this
        .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
        .drawBehind { if (alpha.value > 0f) drawRect(glow.copy(alpha = alpha.value)) }
}
