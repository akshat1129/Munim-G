package com.akshat.staffregister.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp

/**
 * The app's own alert dialog (Phase U2), in place of Material's AlertDialog: the same arguments, but
 * it grows in like every other dialog of the app, has the same card, and its buttons stack at full
 * width when they do not fit in one row ([DialogButtons]), so no label is ever cut off.
 *
 * Long [text] is not scrolled here (as with Material's): a text that may run long scrolls itself.
 */
@Composable
fun LedgerAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    origin: Offset? = null
) {
    val cs = MaterialTheme.colorScheme
    GrowInDialog(origin = origin, onDismiss = onDismissRequest) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = cs.surfaceContainerHigh,
            tonalElevation = 6.dp,
            modifier = modifier.fillMaxWidth().widthIn(max = 560.dp).padding(vertical = 24.dp)
        ) {
            Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 16.dp)) {
                if (title != null) {
                    CompositionLocalProvider(LocalContentColor provides cs.onSurface) {
                        ProvideTextStyle(MaterialTheme.typography.headlineSmall) { title() }
                    }
                    Spacer(Modifier.height(16.dp))
                }
                if (text != null) {
                    Box(Modifier.weight(1f, fill = false)) {
                        CompositionLocalProvider(LocalContentColor provides cs.onSurfaceVariant) {
                            ProvideTextStyle(MaterialTheme.typography.bodyMedium) { text() }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }
                DialogButtons(Modifier.fillMaxWidth()) {
                    dismissButton?.invoke()
                    confirmButton()
                }
            }
        }
    }
}
