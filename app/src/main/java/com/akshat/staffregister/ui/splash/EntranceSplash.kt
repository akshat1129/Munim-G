package com.akshat.staffregister.ui.splash

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.akshat.staffregister.ui.theme.Fraunces
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

// Colours of the book itself: the same in light and dark, as it is an object on the screen.
private val Cloth = Color(0xFF6E1717)
private val Ledger = Color(0xFF7F1D1D)
private val Paper = Color(0xFFFBF6EC)
private val Gold = Color(0xFFD4A24C)
private val GoldLight = Color(0xFFE9C27A)
private val Ink = Color(0xFFA32626)
private val RuleInk = Color(0xFFE2D3BA)
private val Thread = Color(0xFFD22B2B)
private val ThreadLight = Color(0xFFF3E3C3)

private val EaseOut = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
private val EaseIn = CubicBezierEasing(0.5f, 0f, 0.75f, 0f)
private val CoverEase = CubicBezierEasing(0.6f, 0.05f, 0.25f, 1f)

/** Length of the entrance, in milliseconds. */
private const val FULL_MS = 2900

/** 0..1 progress of a step that starts at [start] ms and lasts [dur] ms, at time [t] ms. */
private fun step(t: Float, start: Int, dur: Int, easing: Easing = LinearEasing): Float =
    easing.transform(((t - start) / dur).coerceIn(0f, 1f))

private fun lerp(a: Float, b: Float, f: Float) = a + (b - a) * f

/**
 * The entrance (Phase U1, "Bahi khata").
 *
 * Every time the app opens: a red cloth account book arrives, its red-and-cream thread slips off,
 * the cover swings open, the page's ruled lines draw themselves, the date and greeting are written
 * in, the munim's "मु" seal is stamped, and the book dissolves into the app, whose red header was
 * waiting underneath. About 2.9 s. (Until v1.14 a quick reopen got only a short seal; the owner
 * preferred the full entrance every time, with the skip.)
 *
 * Tap anywhere to skip.
 *
 * The clock is read only while drawing (every part takes it as a function), so a frame of the
 * entrance never recomposes anything: it only moves, fades and clips what is already there. (MainActivity does not show it at all when the phone is set to remove
 * animations, when opened from a reminder, or when the screen is only being recreated.)
 */
@Composable
fun EntranceSplash(
    dark: Boolean,
    title: String,
    subtitle: String,
    onFinished: () -> Unit
) {
    val total = FULL_MS
    val clock = remember { Animatable(0f) }
    val leave = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var finishing by remember { mutableStateOf(false) }

    fun finish(fast: Boolean) {
        if (finishing) return
        finishing = true
        scope.launch {
            if (fast) leave.animateTo(0f, tween(200))
            onFinished()
        }
    }

    LaunchedEffect(Unit) {
        clock.animateTo(total.toFloat(), tween(total, easing = LinearEasing))
        finish(fast = false)
    }

    // The seal lands with a small buzz.
    LaunchedEffect(Unit) {
        val stampAt = 2150f
        snapshotFlow { clock.value >= stampAt }.first { it }
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    val t = { clock.value }

    // It ends by fading away to show the app beneath.
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = (1f - step(t(), 2500, 380)) * leave.value }
            .background(if (dark) Color(0xFF3D1111) else Ledger)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { finish(fast = true) },
        contentAlignment = Alignment.Center
    ) {
        // The book is a drawn object of a fixed size, so its writing keeps its designed size even
        // when the phone's font is set larger (Phase U2); otherwise the date and lines are cut off.
        val d = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale = 1f)) {
            Book(t, title, subtitle)
        }
        Text(
            "Tap anywhere to skip",
            color = Color(0xFFF1D9C7),
            fontSize = 13.sp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 56.dp)
                .graphicsLayer {
                    val p = step(t(), 600, 400)
                    alpha = p
                    translationY = (1f - p) * 8.dp.toPx()
                }
        )
    }
}

/** The account book, from closed with its thread to open with the greeting written in. */
@Composable
private fun Book(t: () -> Float, title: String, subtitle: String) {
    Box(
        Modifier
            .size(width = 250.dp, height = 330.dp)
            .graphicsLayer {
                val enter = step(t(), 0, 500, EaseOut)
                val zoom = step(t(), 2450, 450, EaseIn)
                val s = lerp(0.94f, 1f, enter) * lerp(1f, 1.6f, zoom)
                scaleX = s
                scaleY = s
                alpha = enter * (1f - zoom)
                translationY = (1f - enter) * 28.dp.toPx()
            }
    ) {
        Page(t, title, subtitle)
        Cover(t)
        ThreadTie(t)
    }
}

/** The first page: the date, the greeting written in, ruled lines, and the seal. */
@Composable
private fun Page(t: () -> Float, title: String, subtitle: String) {
    val date = remember { LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault())) }
    Box(
        Modifier
            .fillMaxSize()
            .shadow(24.dp, RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 12.dp, bottomEnd = 12.dp))
            .background(Paper)
            .padding(horizontal = 24.dp, vertical = 28.dp)
    ) {
        Column(Modifier.fillMaxSize()) {
            Text(
                date.uppercase(),
                color = Color(0xFF8A6F5A),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.2.sp,
                maxLines = 1,
                modifier = Modifier.graphicsLayer {
                    val p = step(t(), 1350, 400)
                    alpha = p
                    translationY = (1f - p) * 8.dp.toPx()
                }
            )
            // The greeting appears as if written left to right with a pen.
            Text(
                title,
                fontFamily = Fraunces,
                fontWeight = FontWeight.SemiBold,
                fontSize = if (title.length > 14) 24.sp else 30.sp,
                lineHeight = if (title.length > 14) 28.sp else 34.sp,
                color = Ledger,
                maxLines = 2,
                modifier = Modifier
                    .padding(top = 6.dp)
                    .drawWithContent {
                        val write = step(t(), 1450, 650, EaseOut)
                        clipRect(right = size.width * write) { this@drawWithContent.drawContent() }
                    }
            )
            Column(Modifier.padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                repeat(5) { i ->
                    Box(Modifier.fillMaxWidth().height(23.5.dp)) {
                        if (i == 0) {
                            Text(
                                subtitle,
                                color = Color(0xFF6E5A4A),
                                fontSize = 13.sp,
                                maxLines = 1,
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(bottom = 3.dp)
                                    .graphicsLayer { alpha = step(t(), 1800, 350) }
                            )
                        }
                        Box(
                            Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .height(1.5.dp)
                                .graphicsLayer {
                                    scaleX = step(t(), 1200 + i * 70, 350, EaseOut)
                                    transformOrigin = TransformOrigin(0f, 0.5f)
                                }
                                .background(RuleInk)
                        )
                    }
                }
            }
        }
        Seal(t, Modifier.align(Alignment.BottomEnd).offset(x = 4.dp, y = 6.dp))
    }
}

/** The munim's round "मु" seal, stamped: big and tilted, then pressed down a little, then settled. */
@Composable
private fun Seal(t: () -> Float, modifier: Modifier) {
    Box(
        modifier
            .size(70.dp)
            .graphicsLayer {
                val p = step(t(), 2000, 450, EaseOut)
                val (s, r) = if (p < 0.6f) {
                    val f = p / 0.6f
                    lerp(1.9f, 0.9f, f) to lerp(-14f, 2f, f)
                } else {
                    val f = (p - 0.6f) / 0.4f
                    lerp(0.9f, 1f, f) to lerp(2f, -6f, f)
                }
                scaleX = s
                scaleY = s
                rotationZ = r
                alpha = (p / 0.6f).coerceAtMost(1f)
            }
            .border(3.dp, Ink, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text("मु", color = Ink, fontSize = 34.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}

/** The red cloth cover with its gold border and medallion; it swings open on its left edge. */
@Composable
private fun Cover(t: () -> Float) {
    val shape = RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 12.dp, bottomEnd = 12.dp)
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val angle = -180f * step(t(), 850, 800, CoverEase)
                rotationY = angle
                transformOrigin = TransformOrigin(0f, 0.5f)
                cameraDistance = 14f * density
                // Only the outside of the cover is drawn: once it passes upright it has gone over.
                alpha = if (angle < -90f) 0f else 1f
            }
            .shadow(24.dp, shape)
            .clip(shape)
            .background(Cloth)
            .drawBehind {
                // A faint woven texture, and the shadow where the spine folds.
                val gap = 6.dp.toPx()
                var x = -size.height
                while (x < size.width) {
                    drawLine(
                        Color.White.copy(alpha = 0.035f),
                        Offset(x, size.height), Offset(x + size.height, 0f),
                        strokeWidth = 2.dp.toPx()
                    )
                    x += gap
                }
                drawRect(
                    Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.35f), Color.Transparent), endX = 18.dp.toPx())
                )
            }
            .padding(14.dp)
            .border(1.5.dp, Color(0xFFC9963F), RoundedCornerShape(topStart = 3.dp, bottomStart = 3.dp, topEnd = 8.dp, bottomEnd = 8.dp)),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier
                    .size(108.dp)
                    .drawBehind {
                        drawCircle(Gold, radius = size.minDimension / 2)
                        drawCircle(Cloth, radius = size.minDimension / 2 - 2.dp.toPx())
                        drawCircle(Gold, radius = size.minDimension / 2 - 6.dp.toPx())
                    },
                contentAlignment = Alignment.Center
            ) {
                Text("मु", color = Color(0xFF5C1414), fontSize = 48.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(18.dp))
            Text("Munim G", fontFamily = Fraunces, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, color = GoldLight)
        }
    }
}

/** The red-and-cream thread tied round the closed book; it slips off to the right before it opens. */
@Composable
private fun ThreadTie(t: () -> Float) {
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val off = step(t(), 400, 500, EaseIn)
                translationX = off * 190.dp.toPx()
                rotationZ = off * 10f
                alpha = 1f - off
            }
    ) {
        Box(
            Modifier
                .offset(x = (-24).dp, y = 196.dp)
                .width(298.dp)
                .height(7.dp)
                .clip(RoundedCornerShape(4.dp))
                .drawBehind {
                    drawRect(
                        Brush.linearGradient(
                            0f to Thread, 0.66f to Thread, 0.66f to ThreadLight, 1f to ThreadLight,
                            start = Offset.Zero,
                            end = Offset(9.dp.toPx(), 3.dp.toPx()),
                            tileMode = TileMode.Repeated
                        )
                    )
                }
        )
        Box(
            Modifier
                .offset(x = 260.dp, y = 186.dp)
                .size(26.dp)
                .border(5.dp, Thread, CircleShape)
        )
    }
}
