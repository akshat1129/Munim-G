package com.akshat.staffregister.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen

/** Where the last tapped button was, so the next screen can grow out of it. */
class TransitionOriginHolder {
    var origin: TransformOrigin = TransformOrigin.Center
}

val LocalTransitionOrigin = compositionLocalOf { TransitionOriginHolder() }

/** Put [modifier] on a button, then call [mark] when it is tapped, just before navigating. */
class OriginTracker(private val holder: TransitionOriginHolder) {
    /** Centre of the button in screen pixels (used to grow dialogs, which sit in a window of their own). */
    var screenCenter: Offset? = null
        private set
    private var fraction: TransformOrigin = TransformOrigin.Center

    val modifier: Modifier = Modifier.onGloballyPositioned { c ->
        val root = c.findRootCoordinates()
        val rootSize = root.size
        if (rootSize.width > 0 && rootSize.height > 0) {
            val center = root.localPositionOf(c, Offset(c.size.width / 2f, c.size.height / 2f))
            fraction = TransformOrigin(
                (center.x / rootSize.width).coerceIn(0f, 1f),
                (center.y / rootSize.height).coerceIn(0f, 1f)
            )
        }
        val w = c.positionOnScreen()
        screenCenter = Offset(w.x + c.size.width / 2f, w.y + c.size.height / 2f)
    }

    fun mark() {
        holder.origin = fraction
    }
}

@Composable
fun rememberOriginTracker(): OriginTracker {
    val holder = LocalTransitionOrigin.current
    return remember(holder) { OriginTracker(holder) }
}
