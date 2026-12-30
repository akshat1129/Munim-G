package com.akshat.staffregister.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel

/** Holds a screen's [rememberRetained] values; it lives as long as the screen is in the back stack. */
class RetainedStates : ViewModel() {
    val states = HashMap<String, MutableState<*>>()
}

/**
 * Like `remember { mutableStateOf(..) }`, but kept when the screen is rebuilt (dark mode or font size
 * changed while the app is open), for values that cannot be written into saved state, such as which
 * form is open (Phase S2). Fields inside the form use `rememberSaveable`, so a form left open keeps
 * what was typed. [key] must be unique on the screen.
 */
@Composable
fun <T> rememberRetained(key: String, initial: () -> T): MutableState<T> {
    val holder: RetainedStates = viewModel()
    return remember(holder, key) {
        @Suppress("UNCHECKED_CAST")
        holder.states.getOrPut(key) { mutableStateOf(initial()) } as MutableState<T>
    }
}
