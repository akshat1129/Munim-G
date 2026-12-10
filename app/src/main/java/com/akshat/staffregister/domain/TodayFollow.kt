package com.akshat.staffregister.domain

import com.akshat.staffregister.core.Dates
import java.time.YearMonth
import java.time.ZonedDateTime

/**
 * When the day changes while the app is open or waiting in the background (Phase S2): a screen
 * that was showing today moves on to the new today; a date the owner picked on purpose stays.
 */
object TodayFollow {
    /** The date a screen shows after today changed from [oldToday] to [newToday]. */
    fun date(shown: String, oldToday: String, newToday: String): String = if (shown == oldToday) newToday else shown

    /** The same for a month (an employee's account): the current month moves on, an older one stays. */
    fun month(shown: YearMonth, oldToday: String, newToday: String): YearMonth =
        if (shown == YearMonth.from(Dates.parse(oldToday))) YearMonth.from(Dates.parse(newToday)) else shown

    /** Milliseconds from [now] until the next midnight in its time zone. */
    fun millisToNextMidnight(now: ZonedDateTime): Long {
        val next = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
        return java.time.Duration.between(now, next).toMillis().coerceAtLeast(0)
    }
}
