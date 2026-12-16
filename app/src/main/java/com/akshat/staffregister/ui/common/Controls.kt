package com.akshat.staffregister.ui.common

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonElevation
import androidx.compose.material3.SelectableChipElevation
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.FloatingActionButtonElevation
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableChipColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Button as M3Button
import androidx.compose.material3.ExtendedFloatingActionButton as M3ExtendedFab
import androidx.compose.material3.FilledTonalButton as M3FilledTonalButton
import androidx.compose.material3.FilterChip as M3FilterChip
import androidx.compose.material3.IconButton as M3IconButton
import androidx.compose.material3.OutlinedButton as M3OutlinedButton
import androidx.compose.material3.TextButton as M3TextButton

/*
 * The app's own buttons (Phase U1). They take the same arguments as Material's, so a screen only
 * changes its import, and add two things everywhere:
 *  - a press you can feel: the button sinks a little while the finger is on it;
 *  - words that never break onto two lines: a label that does not fit shrinks slightly instead.
 * Every button is at least 48 high so it is easy to hit.
 */

/** Smallest height of every button: an easy target. */
val ButtonMinHeight = 48.dp

/** Sinks to [pressedScale] while pressed and springs back on release. */
@Composable
fun Modifier.pressScale(source: InteractionSource, pressedScale: Float = 0.96f): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessHigh),
        label = "press"
    )
    return this.graphicsLayer { scaleX = scale; scaleY = scale }
}

/**
 * Lays [content] out on one line. If it is wider than the room it is given, it is scaled down to
 * fit (to no less than 80%), so a label never wraps onto a second line. Only when even that is not
 * enough (a very large phone font) does the label wrap, scaled the same way, rather than be cut off.
 */
@Composable
fun SingleLine(content: @Composable RowScope.() -> Unit) {
    Layout(content = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center, content = content)
    }) { measurables, constraints ->
        val row = measurables.first()
        val natural = row.maxIntrinsicWidth(Constraints.Infinity)
        val maxW = constraints.maxWidth
        if (maxW == Constraints.Infinity || natural <= maxW) {
            // The width is passed on (not left open): a label with a weight would get no width at all.
            val p = row.measure(Constraints(maxWidth = maxW, minHeight = constraints.minHeight, maxHeight = constraints.maxHeight))
            val w = maxOf(p.width, constraints.minWidth)
            layout(w, p.height) { p.place((w - p.width) / 2, 0) }
        } else {
            val s = (maxW.toFloat() / natural).coerceAtLeast(MIN_SCALE)
            // Too wide even at the smallest size: let it wrap within the room it would have at that size.
            val wrapAt = if (natural * s > maxW) (maxW / s).toInt() else natural
            val p = row.measure(Constraints(maxWidth = wrapAt))
            val h = (p.height * s).toInt().coerceAtLeast(constraints.minHeight)
            layout(maxW, h) {
                p.placeWithLayer((maxW - p.width) / 2, (h - p.height) / 2) {
                    scaleX = s; scaleY = s
                    transformOrigin = TransformOrigin.Center
                }
            }
        }
    }
}

private const val MIN_SCALE = 0.8f

private val FilledPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp)
private val TextPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)

@Composable
fun Button(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.shape,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    elevation: ButtonElevation? = ButtonDefaults.buttonElevation(),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = FilledPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    M3Button(
        onClick, modifier.heightIn(min = ButtonMinHeight).pressScale(source), enabled, shape, colors,
        elevation, border, contentPadding, source
    ) { SingleLine(content) }
}

@Composable
fun FilledTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.filledTonalShape,
    colors: ButtonColors = ButtonDefaults.filledTonalButtonColors(),
    elevation: ButtonElevation? = ButtonDefaults.filledTonalButtonElevation(),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = FilledPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    M3FilledTonalButton(
        onClick, modifier.heightIn(min = ButtonMinHeight).pressScale(source), enabled, shape, colors,
        elevation, border, contentPadding, source
    ) { SingleLine(content) }
}

@Composable
fun OutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.outlinedShape,
    colors: ButtonColors = ButtonDefaults.outlinedButtonColors(),
    elevation: ButtonElevation? = null,
    border: BorderStroke? = null,
    contentPadding: PaddingValues = FilledPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val edge = border ?: BorderStroke(
        1.5.dp,
        if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    )
    M3OutlinedButton(
        onClick, modifier.heightIn(min = ButtonMinHeight).pressScale(source), enabled, shape, colors,
        elevation, edge, contentPadding, source
    ) { SingleLine(content) }
}

@Composable
fun TextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.textShape,
    colors: ButtonColors = ButtonDefaults.textButtonColors(),
    elevation: ButtonElevation? = null,
    border: BorderStroke? = null,
    contentPadding: PaddingValues = TextPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    M3TextButton(
        onClick, modifier.heightIn(min = ButtonMinHeight).pressScale(source), enabled, shape, colors,
        elevation, border, contentPadding, source
    ) { SingleLine(content) }
}

@Composable
fun IconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
    interactionSource: MutableInteractionSource? = null,
    content: @Composable () -> Unit
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    M3IconButton(onClick, modifier.pressScale(source, 0.88f), enabled, colors, source, content = content)
}

/** The big rounded action button at the bottom right (Add entry, Add party, Add item). */
@Composable
fun ExtendedFloatingActionButton(
    text: @Composable () -> Unit,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    expanded: Boolean = true,
    shape: Shape = CircleShape,
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
    elevation: FloatingActionButtonElevation = FloatingActionButtonDefaults.elevation(),
    interactionSource: MutableInteractionSource? = null
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    M3ExtendedFab(
        text = { SingleLine { text() } }, icon = icon, onClick = onClick,
        modifier = modifier.pressScale(source, 0.94f), expanded = expanded, shape = shape,
        containerColor = containerColor, contentColor = contentColor, elevation = elevation,
        interactionSource = source
    )
}

/** A choice chip: filled ledger red when chosen, outlined when not. */
@Composable
fun FilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    shape: Shape = CircleShape,
    colors: SelectableChipColors = ledgerChipColors(),
    elevation: SelectableChipElevation? = FilterChipDefaults.filterChipElevation(),
    border: BorderStroke? = FilterChipDefaults.filterChipBorder(
        enabled = enabled, selected = selected,
        borderColor = MaterialTheme.colorScheme.outlineVariant,
        selectedBorderColor = Color.Transparent
    ),
    interactionSource: MutableInteractionSource? = null
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    M3FilterChip(
        selected = selected, onClick = onClick, label = { SingleLine { label() } },
        modifier = modifier.heightIn(min = 40.dp).pressScale(source), enabled = enabled,
        leadingIcon = leadingIcon, trailingIcon = trailingIcon, shape = shape, colors = colors,
        elevation = elevation, border = border, interactionSource = source
    )
}

@Composable
fun ledgerChipColors(): SelectableChipColors {
    val cs = MaterialTheme.colorScheme
    return FilterChipDefaults.filterChipColors(
        containerColor = Color.Transparent,
        labelColor = cs.onSurface,
        iconColor = cs.primary,
        selectedContainerColor = cs.primary,
        selectedLabelColor = cs.onPrimary,
        selectedLeadingIconColor = cs.onPrimary,
        selectedTrailingIconColor = cs.onPrimary
    )
}

/**
 * Two buttons that sit side by side when both fit at the same width, and otherwise stack at full
 * width with [main] on top. Each lambda gets the modifier that sizes its button.
 */
@Composable
fun ButtonPair(
    other: @Composable (Modifier) -> Unit,
    main: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
    gap: Dp = 10.dp
) {
    Layout(
        contents = listOf({ other(Modifier) }, { main(Modifier) }),
        modifier = modifier
    ) { (otherM, mainM), constraints ->
        val o = otherM.first()
        val m = mainM.first()
        val gapPx = gap.roundToPx()
        val maxW = if (constraints.hasBoundedWidth) constraints.maxWidth else maxOf(o.maxIntrinsicWidth(Constraints.Infinity), m.maxIntrinsicWidth(Constraints.Infinity)) * 2 + gapPx
        val half = (maxW - gapPx) / 2
        val sideBySide = o.maxIntrinsicWidth(Constraints.Infinity) <= half && m.maxIntrinsicWidth(Constraints.Infinity) <= half
        if (sideBySide) {
            val op = o.measure(Constraints.fixedWidth(half).copy(maxHeight = constraints.maxHeight))
            val mp = m.measure(Constraints.fixedWidth(half).copy(maxHeight = constraints.maxHeight))
            val h = maxOf(op.height, mp.height)
            layout(maxW, h) {
                op.place(0, (h - op.height) / 2)
                mp.place(half + gapPx, (h - mp.height) / 2)
            }
        } else {
            val full = Constraints.fixedWidth(maxW)
            val mp = m.measure(full)
            val op = o.measure(full)
            val gapV = 8.dp.roundToPx()
            layout(maxW, mp.height + gapV + op.height) {
                mp.place(0, 0)
                op.place(0, mp.height + gapV)
            }
        }
    }
}
