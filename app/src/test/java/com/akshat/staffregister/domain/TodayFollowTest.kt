package com.akshat.staffregister.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime

/** Phase S2: screens showing today move on at midnight; dates picked on purpose stay. */
class TodayFollowTest {
    @Test fun aScreenOnTodayMovesToTheNewDay() {
        assertEquals("2026-12-12", TodayFollow.date("2026-12-11", "2026-12-11", "2026-12-12"))
    }

    @Test fun aPickedDateStays() {
        assertEquals("2026-12-03", TodayFollow.date("2026-12-03", "2026-12-11", "2026-12-12"))
    }

    @Test fun aPhoneThatSleptThroughSeveralDaysCatchesUp() {
        assertEquals("2026-12-14", TodayFollow.date("2026-12-11", "2026-12-11", "2026-12-14"))
    }

    @Test fun theCurrentMonthMovesOnAtTheTurnOfTheMonth() {
        assertEquals(YearMonth.of(2027, 1), TodayFollow.month(YearMonth.of(2026, 12), "2026-12-31", "2027-01-01"))
        // Within the month nothing changes.
        assertEquals(YearMonth.of(2026, 12), TodayFollow.month(YearMonth.of(2026, 12), "2026-12-11", "2026-12-12"))
        // An older month picked on purpose stays.
        assertEquals(YearMonth.of(2026, 10), TodayFollow.month(YearMonth.of(2026, 10), "2026-12-31", "2027-01-01"))
    }

    @Test fun timeToMidnight() {
        val zone = ZoneId.of("Asia/Kolkata")
        assertEquals(60_000L, TodayFollow.millisToNextMidnight(ZonedDateTime.of(2026, 12, 11, 23, 59, 0, 0, zone)))
        assertEquals(24 * 3_600_000L, TodayFollow.millisToNextMidnight(ZonedDateTime.of(2026, 12, 11, 0, 0, 0, 0, zone)))
    }
}
