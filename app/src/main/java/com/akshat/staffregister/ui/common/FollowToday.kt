package com.akshat.staffregister.ui.common

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Calls [onNewDay] with the old and new date each time today changes (Phase S2), so a view model can
 * move a screen that was showing today on to the new day (see [com.akshat.staffregister.domain.TodayFollow]).
 */
fun ViewModel.followToday(today: StateFlow<String>, onNewDay: (oldToday: String, newToday: String) -> Unit) {
    viewModelScope.launch {
        var old = today.value
        today.collect { t ->
            if (t != old) {
                onNewDay(old, t)
                old = t
            }
        }
    }
}
