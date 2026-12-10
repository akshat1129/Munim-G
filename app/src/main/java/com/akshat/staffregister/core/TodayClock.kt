package com.akshat.staffregister.core

import com.akshat.staffregister.domain.TodayFollow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

/**
 * Today's date for the whole app (Phase S2). It moves on just after midnight while the app runs,
 * and is checked again whenever the app comes back to the screen ([refresh]), which also catches a
 * phone that slept through midnight or had its clock or time zone changed.
 */
class TodayClock(scope: CoroutineScope) {
    private val _today = MutableStateFlow(Dates.today())
    val today: StateFlow<String> = _today.asStateFlow()

    init {
        scope.launch {
            while (true) {
                delay(TodayFollow.millisToNextMidnight(ZonedDateTime.now()) + 1_000)
                refresh()
            }
        }
    }

    fun refresh() {
        _today.value = Dates.today()
    }
}
