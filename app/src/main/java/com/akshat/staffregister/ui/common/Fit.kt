package com.akshat.staffregister.ui.common

import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import com.akshat.staffregister.core.formatInr
import com.akshat.staffregister.ui.theme.Fraunces
import kotlin.math.roundToInt

/*
 * Phase U2: words and amounts that fit on any phone. A phone with a large font size or a narrow
 * screen leaves less room than the designer's phone; instead of being cut off, a line shrinks to
 * the room it has (down to [MIN_FIT] of its size), and only as a last resort ends in "…".
 */

/** Smallest share of its own size a fitted line may shrink to. */
const val MIN_FIT = 0.55f

/** Amounts may shrink further than words: an amount is never cut off (Phase U2). */
const val MIN_FIT_MONEY = 0.45f

/**
 * One line of text that shrinks to fit the width it is given instead of being cut off or wrapped.
 * It needs a bounded width to shrink in: give it a weight, a fill or a [maxWidthFraction].
 */
@Composable
fun FitText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    textAlign: TextAlign? = null,
    textDecoration: TextDecoration? = null,
    minScale: Float = MIN_FIT
) {
    val size = if (style.fontSize.isSpecified) style.fontSize else 14.sp
    // The smallest size as drawn: Android 14+ enlarges small sp sizes proportionally more under a
    // large font setting, so a plain share of the sp size would stay too big to fit.
    val minSize = with(LocalDensity.current) { (size.toDp() * minScale).toSp() }
    Text(
        text,
        modifier = modifier,
        color = color,
        autoSize = TextAutoSize.StepBased(
            minFontSize = minSize,
            maxFontSize = size,
            stepSize = 0.5.sp
        ),
        fontWeight = fontWeight,
        textAlign = textAlign,
        textDecoration = textDecoration,
        style = style,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis
    )
}

/** The style every amount is set in: Fraunces with figures of equal width. */
fun TextStyle.money(): TextStyle = copy(fontFamily = Fraunces, fontFeatureSettings = "tnum")

/** An amount in rupees that always fits on one line (see [FitText]). */
@Composable
fun MoneyText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    textAlign: TextAlign? = null,
    textDecoration: TextDecoration? = null,
    minScale: Float = MIN_FIT_MONEY
) = FitText(
    text, modifier, style.money(), color,
    fontWeight ?: style.fontWeight?.takeIf { it >= FontWeight.SemiBold } ?: FontWeight.SemiBold,
    textAlign, textDecoration, minScale
)

@Composable
fun MoneyText(
    paise: Long,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    textAlign: TextAlign? = null
) = MoneyText(formatInr(paise), modifier, style, color, fontWeight, textAlign)

/**
 * Lets this element take at most [fraction] of the width it is offered, so an amount at the end
 * of a row can never push the name next to it off the screen.
 */
fun Modifier.maxWidthFraction(fraction: Float): Modifier = layout { measurable, constraints ->
    val c = if (constraints.hasBoundedWidth) {
        val max = (constraints.maxWidth * fraction).roundToInt().coerceAtLeast(constraints.minWidth)
        constraints.copy(maxWidth = max)
    } else constraints
    val p = measurable.measure(c)
    layout(p.width, p.height) { p.place(0, 0) }
}

/**
 * A dialog's buttons. When they all fit, they sit in one row: [leading] at the start (e.g.
 * "Change customer", "Remove") and [content] at the end. When they do not (a narrow phone or a
 * large font), every button gets a line of its own at full width, the main (last) one on top,
 * so no label is ever squeezed or cut.
 */
@Composable
fun DialogButtons(
    modifier: Modifier = Modifier,
    gap: Dp = 8.dp,
    leading: @Composable () -> Unit = {},
    content: @Composable () -> Unit
) {
    Layout(contents = listOf(leading, content), modifier = modifier) { (lead, end), constraints ->
        val gapPx = gap.roundToPx()
        val all = lead + end
        val widths = all.map { it.maxIntrinsicWidth(Constraints.Infinity) }
        val needed = widths.sum() + gapPx * (all.size - 1).coerceAtLeast(0)
        val maxW = if (constraints.hasBoundedWidth) constraints.maxWidth else needed
        if (needed <= maxW) {
            val placed = all.mapIndexed { i, m -> m.measure(Constraints(minWidth = widths[i], maxWidth = widths[i])) }
            val h = placed.maxOfOrNull { it.height } ?: 0
            layout(maxW, h) {
                var x = 0
                placed.take(lead.size).forEach { p -> p.place(x, (h - p.height) / 2); x += p.width + gapPx }
                var xe = maxW
                placed.drop(lead.size).asReversed().forEach { p -> xe -= p.width; p.place(xe, (h - p.height) / 2); xe -= gapPx }
            }
        } else {
            // Main button first, then the others of the end group, then the leading ones.
            val order = end.asReversed() + lead
            val full = Constraints(minWidth = maxW, maxWidth = maxW)
            val placed = order.map { it.measure(full) }
            val gapV = 4.dp.roundToPx()
            val h = placed.sumOf { it.height } + gapV * (placed.size - 1).coerceAtLeast(0)
            layout(maxW, h) {
                var y = 0
                placed.forEach { p -> p.place(0, y); y += p.height + gapV }
            }
        }
    }
}

/**
 * [main] with [side] next to it at the end when both fit at their natural widths; otherwise [side]
 * goes underneath at full width. For a summary with a button beside it (Attendance's "All present").
 */
@Composable
fun SideOrBelow(
    modifier: Modifier = Modifier,
    gap: Dp = 12.dp,
    main: @Composable () -> Unit,
    side: @Composable () -> Unit
) {
    Layout(contents = listOf(main, side), modifier = modifier) { (mainM, sideM), constraints ->
        val m = mainM.first()
        val s = sideM.first()
        val gapPx = gap.roundToPx()
        val mainW = m.maxIntrinsicWidth(Constraints.Infinity)
        val sideW = s.maxIntrinsicWidth(Constraints.Infinity)
        val maxW = if (constraints.hasBoundedWidth) constraints.maxWidth else mainW + gapPx + sideW
        if (mainW + gapPx + sideW <= maxW) {
            val sp = s.measure(Constraints(minWidth = sideW, maxWidth = sideW))
            val mp = m.measure(Constraints.fixedWidth(maxW - sideW - gapPx))
            val h = maxOf(mp.height, sp.height)
            layout(maxW, h) {
                mp.place(0, (h - mp.height) / 2)
                sp.place(maxW - sp.width, (h - sp.height) / 2)
            }
        } else {
            val mp = m.measure(Constraints.fixedWidth(maxW))
            val sp = s.measure(Constraints.fixedWidth(maxW))
            layout(maxW, mp.height + gapPx + sp.height) {
                mp.place(0, 0)
                sp.place(0, mp.height + gapPx)
            }
        }
    }
}

/**
 * Whether every amount in [amounts] fits in [width] at [scale] of [style]'s size or more (set as
 * money, as [MoneyText] would). A card with two totals side by side asks this to stack them one
 * above the other when they would otherwise shrink to an unreadable size (Phase U2).
 */
@Composable
fun amountsFit(amounts: List<String>, style: TextStyle, width: Dp, scale: Float = 0.75f): Boolean =
    textsFit(amounts, style.money().copy(fontWeight = style.fontWeight?.takeIf { it >= FontWeight.SemiBold } ?: FontWeight.SemiBold), width, scale)

/** Whether every one of [texts] fits on one line in [width] at [scale] of [style]'s size or more. */
@Composable
fun textsFit(texts: List<String>, style: TextStyle, width: Dp, scale: Float = 0.75f): Boolean {
    val measurer = rememberTextMeasurer()
    val px = with(LocalDensity.current) { width.toPx() }
    return texts.all { measurer.measure(it, style, maxLines = 1, softWrap = false).size.width * scale <= px }
}

/**
 * One style for a row of labels (tabs, the bottom bar): [base] shrunk just enough for the longest
 * of [labels] to fit in [room], down to [minScale], so every label in the row stays the same size.
 * Shrinks the size as drawn: on Android 14+ a smaller sp size is enlarged proportionally more by
 * a large font setting, so scaling the sp alone would not shrink it enough.
 */
@Composable
fun sharedLabelStyle(labels: List<String>, base: TextStyle, room: Dp, minScale: Float = 0.4f): TextStyle {
    if (labels.isEmpty()) return base
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val px = with(density) { room.toPx() }
    val scale = labels.minOf { px / measurer.measure(it, base, maxLines = 1, softWrap = false).size.width.coerceAtLeast(1) }
        .coerceIn(minScale, 1f)
    if (scale >= 1f) return base
    return base.copy(fontSize = with(density) { (base.fontSize.toDp() * scale).toSp() })
}
