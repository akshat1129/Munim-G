package com.akshat.staffregister.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.flow.first

/** How long a dialog takes to grow open. */
const val DIALOG_OPEN_MS = 240

/**
 * Waits until no dialog is still growing open (returns at once if none is). A text field that asks
 * for the keyboard as its dialog opens should wait for this first: the keyboard opening mid-growth
 * moves the dialog and makes it stutter.
 */
suspend fun awaitDialogsOpen() {
    snapshotFlow { DialogGrowth.growing }.first { it == 0 }
}

/** How many dialogs are growing open right now. */
private object DialogGrowth {
    var growing by mutableIntStateOf(0)
}

/** Counts one dialog as growing from when it is shown until it has grown (or is gone). */
private class Growing : RememberObserver {
    private var counted = false
    override fun onRemembered() {
        counted = true
        DialogGrowth.growing++
    }
    fun done() {
        if (counted) {
            counted = false
            DialogGrowth.growing--
        }
    }
    override fun onForgotten() = done()
    override fun onAbandoned() = done()
}

/**
 * A dialog that grows out of [origin] (a point in screen pixels, normally the button that opened
 * it) while fading in. With no origin it grows from its own centre.
 *
 * Smoothness: the system's own dialog animation is turned off (otherwise two animations play at
 * once), and the growth starts only after the dialog's first frame, the slow one in which its
 * contents are built, so no part of the growth is skipped.
 */
@Composable
fun GrowInDialog(origin: Offset?, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    // Counted here, outside the dialog's own content, so that a field's focus request made next to
    // this call (before the dialog has even drawn) already finds it growing.
    val growing = remember { Growing() }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.setWindowAnimations(0) }

        val progress = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            withFrameNanos { } // the first frame, while the contents are built
            try {
                progress.animateTo(1f, tween(DIALOG_OPEN_MS, easing = SlideEasing))
            } finally {
                growing.done()
            }
        }
        var topLeft by remember { mutableStateOf<Offset?>(null) }
        var size by remember { mutableStateOf(IntSize.Zero) }
        Box(
            Modifier
                .padding(horizontal = 24.dp)
                .onGloballyPositioned {
                    topLeft = it.positionOnScreen()
                    size = it.size
                }
                .graphicsLayer {
                    val p = progress.value
                    val s = 0.55f + 0.45f * p
                    scaleX = s
                    scaleY = s
                    alpha = (p / 0.6f).coerceAtMost(1f)
                    val tl = topLeft
                    transformOrigin = if (tl != null && origin != null && size.width > 0 && size.height > 0) {
                        TransformOrigin(
                            ((origin.x - tl.x) / size.width).coerceIn(-0.5f, 1.5f),
                            ((origin.y - tl.y) / size.height).coerceIn(-0.5f, 1.5f)
                        )
                    } else {
                        TransformOrigin.Center
                    }
                }
        ) {
            content()
        }
    }
}
