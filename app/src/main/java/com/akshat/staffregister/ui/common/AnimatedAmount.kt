package com.akshat.staffregister.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.akshat.staffregister.core.formatInr
import kotlin.math.roundToLong

/** Values that arrive this soon after the screen appears are loading, so they are shown at once. */
private const val LOAD_WINDOW_MS = 700L

/**
 * Shows an amount that counts up or down when it really changes. While a screen is still loading
 * it snaps straight to the value, and the settled figure is always exact.
 */
@Composable
fun AnimatedAmountText(
    paise: Long,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    fontWeight: FontWeight? = null,
    color: Color = Color.Unspecified,
    textAlign: TextAlign? = null
) {
    var shown by remember { mutableLongStateOf(paise) }
    val progress = remember { Animatable(0f) }
    val enteredAt = remember { System.currentTimeMillis() }

    LaunchedEffect(paise) {
        if (shown == paise) return@LaunchedEffect
        if (System.currentTimeMillis() - enteredAt < LOAD_WINDOW_MS) {
            shown = paise // still loading: no count-up from a placeholder
            return@LaunchedEffect
        }
        val start = shown
        progress.snapTo(0f)
        progress.animateTo(1f, tween(700, easing = FastOutSlowInEasing)) {
            shown = start + ((paise - start).toDouble() * value).roundToLong()
        }
        shown = paise
    }

    // Money is always set in Fraunces with figures of equal width, so a rolling total doesn't jiggle,
    // and shrinks to fit rather than being cut off (Phase U2).
    MoneyText(
        formatInr(shown),
        modifier = modifier,
        style = style,
        fontWeight = fontWeight,
        color = color,
        textAlign = textAlign
    )
}