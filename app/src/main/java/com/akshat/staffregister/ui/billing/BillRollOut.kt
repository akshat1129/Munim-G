package com.akshat.staffregister.ui.billing

import com.akshat.staffregister.ui.common.FitText
import androidx.compose.foundation.layout.heightIn
import com.akshat.staffregister.ui.common.LocalPageShowing
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.akshat.staffregister.data.repository.SavedBill
import com.akshat.staffregister.domain.BillLabels
import com.akshat.staffregister.domain.OutputAction
import com.akshat.staffregister.domain.OutputMessage
import com.akshat.staffregister.ui.common.ButtonPair
import com.akshat.staffregister.ui.common.OutlinedButton
import com.akshat.staffregister.ui.common.Button
import com.akshat.staffregister.ui.common.SimpleFactory
import com.akshat.staffregister.ui.common.TextButton
import com.akshat.staffregister.ui.common.rememberAnimationsOn
import com.akshat.staffregister.ui.common.rememberContainer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.floor

/** How long the paper takes to come out of the printer slot, and when the stamp lands. */
private const val FEED_MS = 1300
private const val STAMP_AT_MS = 1450L
private const val BUTTONS_AT_MS = 1850L

/**
 * What the counter sees right after Generate bill (Phase U1): the saved bill feeds out of a printer
 * slot line by line (the real receipt, drawn exactly as printed), a rubber stamp lands on it
 * ("PAID · CASH", "ON CREDIT" …), and then Print, Share and Start a new bill rise into view.
 * A tap anywhere skips to the end; Back or Start a new bill closes it. When the phone is set to
 * remove animations it opens at its last frame.
 */
@Composable
fun BillRollOut(
    saved: SavedBill,
    /** What became of the automatic print and the gallery image, e.g. "Printed"; null while unknown. */
    status: String?,
    showMessage: (String, String?, (() -> Unit)?) -> Unit,
    onNewBill: () -> Unit
) {
    val container = rememberContainer()
    val vm: BillViewModel = viewModel(key = "bill-${saved.id}", factory = SimpleFactory { BillViewModel(container, saved.id) })
    val state by vm.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val cs = MaterialTheme.colorScheme
    val animate = rememberAnimationsOn()
    val scope = rememberCoroutineScope()

    val feed = remember { Animatable(if (animate) 0f else 1f) }
    val stampScale = remember { Animatable(if (animate) 2.4f else 1f) }
    val stampAlpha = remember { Animatable(if (animate) 0f else 1f) }
    val buttons = remember { Animatable(if (animate) 0f else 1f) }
    var finished by remember { mutableStateOf(!animate) }
    var paperHeight by remember { mutableStateOf(0) }
    var viewHeight by remember { mutableStateOf(0) }
    val density = androidx.compose.ui.platform.LocalDensity.current

    BackHandler(enabled = LocalPageShowing.current, onBack = onNewBill)

    fun stamp() {
        scope.launch { stampAlpha.animateTo(0.9f, tween(120)) }
        scope.launch {
            stampScale.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium))
        }
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    // The show starts once the receipt is drawn, so the paper never feeds out empty.
    val ready = state.picture != null
    LaunchedEffect(ready) {
        if (!ready || finished) return@LaunchedEffect
        val start = System.currentTimeMillis()
        launch { feed.animateTo(1f, tween(FEED_MS, easing = LinearEasing)) }
        delay(STAMP_AT_MS)
        stamp()
        delay((BUTTONS_AT_MS - (System.currentTimeMillis() - start)).coerceAtLeast(0))
        buttons.animateTo(1f, tween(320, easing = FastOutSlowInEasing))
        finished = true
    }

    fun skip() {
        if (finished) return
        finished = true
        scope.launch { feed.snapTo(1f) }
        scope.launch { stampAlpha.snapTo(0.9f); stampScale.snapTo(1f) }
        scope.launch { buttons.snapTo(1f) }
    }

    fun print() {
        val number = state.doc?.number ?: saved.number
        showMessage("Printing bill #$number…", null, null)
        vm.reprint(number) { m: OutputMessage ->
            if (m.action == OutputAction.RETRY_PRINT) showMessage(m.text, "Retry") { print() } else showMessage(m.text, null, null)
        }
    }

    val doc = state.doc
    Column(
        Modifier
            .fillMaxSize()
            .background(cs.background)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { skip() }
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        FitText(
            "Bill #${saved.number} saved",
            style = MaterialTheme.typography.headlineSmall,
            color = cs.primary,
            modifier = Modifier.padding(top = 22.dp)
        )
        AnimatedContent(targetState = status, label = "rollStatus") { s ->
            Text(
                s ?: "",
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 2,
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp)
            )
        }
        // The printer's slot: a dark lip the paper comes out from under.
        Box(
            Modifier
                .padding(top = 14.dp)
                .widthIn(max = 340.dp)
                .fillMaxWidth()
                .height(14.dp)
                .background(
                    Brush.verticalGradient(listOf(Color(0xFF1E0808), Color(0xFF3B1010))),
                    RoundedCornerShape(7.dp)
                )
        )
        Box(
            Modifier
                .weight(1f)
                .widthIn(max = 310.dp)
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .onSizeChanged { viewHeight = it.height }
                .clipToBounds(),
            contentAlignment = Alignment.TopCenter
        ) {
            val picture = state.picture
            if (picture == null) {
                CircularProgressIndicator(Modifier.padding(top = 48.dp).size(32.dp))
            } else {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState(), enabled = finished)) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .onSizeChanged { paperHeight = it.height }
                            .graphicsLayer {
                                // A thermal printer feeds in small jerks: step the paper out a line at a time.
                                val stepped = floor(feed.value * 28f) / 28f
                                translationY = -(1f - stepped) * paperHeight
                            }
                            .shadow(6.dp, RoundedCornerShape(bottomStart = 4.dp, bottomEnd = 4.dp))
                            .background(Color.White)
                    ) {
                        Image(
                            bitmap = picture.asImageBitmap(),
                            contentDescription = "Bill #${saved.number}",
                            contentScale = ContentScale.FillWidth,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (doc != null) {
                            // Low on the paper, but always where it can be seen without scrolling.
                            val top = with(density) {
                                minOf(paperHeight - 96.dp.roundToPx(), viewHeight - 150.dp.roundToPx()).coerceAtLeast(0).toDp()
                            }
                            val text = BillLabels.stamp(doc.paidMode, doc.paidPaise, doc.creditPaise)
                            RubberStamp(
                                text,
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = top, end = 10.dp)
                                    .graphicsLayer {
                                        scaleX = stampScale.value
                                        scaleY = stampScale.value
                                        alpha = stampAlpha.value
                                        rotationZ = -8f
                                    }
                                    .semantics { contentDescription = text }
                            )
                        }
                    }
                    Spacer(Modifier.height(96.dp))
                }
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 12.dp)
                .graphicsLayer {
                    alpha = buttons.value
                    translationY = (1f - buttons.value) * 40.dp.toPx()
                },
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            ButtonPair(
                other = { m ->
                    OutlinedButton(
                        onClick = {
                            vm.shareFile { file ->
                                if (file == null) showMessage("The bill could not be shared.", null, null)
                                else shareImage(context, file, saved.number)
                            }
                        },
                        enabled = finished && !state.busy,
                        modifier = m.heightIn(min = 54.dp)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Share")
                    }
                },
                main = { m ->
                    Button(onClick = { print() }, enabled = finished && !state.busy, modifier = m.heightIn(min = 54.dp)) {
                        Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Print")
                    }
                }
            )
            TextButton(onClick = onNewBill, enabled = finished, modifier = Modifier.fillMaxWidth()) {
                Text("Start a new bill")
            }
        }
    }
}

/** Red ink in a bordered box, tilted, a little see-through: a rubber stamp. */
@Composable
private fun RubberStamp(text: String, modifier: Modifier = Modifier) {
    val ink = Color(0xFFB3261E)
    Surface(
        color = Color.Transparent,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(3.dp, ink),
        modifier = modifier
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 5.dp)) {
            Text(
                text,
                color = ink,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                letterSpacing = 1.sp,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
