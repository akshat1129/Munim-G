package com.akshat.staffregister.ui.common

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.akshat.staffregister.domain.model.BalanceMeaning
import com.akshat.staffregister.ui.theme.LocalStatusColors

/** "Due to employee" (green), "Advance to work off" (amber) or "Settled" (neutral). */
@Composable
fun BalanceChip(meaning: BalanceMeaning, modifier: Modifier = Modifier) {
    val sc = LocalStatusColors.current
    val cs = MaterialTheme.colorScheme
    val (bg, fg) = when (meaning) {
        BalanceMeaning.DUE_TO_EMPLOYEE -> sc.presentBg to sc.presentFg
        BalanceMeaning.ADVANCE_TO_WORK_OFF -> sc.halfBg to sc.halfFg
        BalanceMeaning.SETTLED -> cs.surfaceContainerHighest to cs.onSurfaceVariant
    }
    Surface(shape = RoundedCornerShape(12.dp), color = bg, modifier = modifier) {
        FitText(
            meaning.label(),
            color = fg,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
        )
    }
}
