package com.andik.wecker.model

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class AlarmSortTest {
    private val zone = ZoneId.of("Asia/Seoul")
    private val day = LocalDate.of(2026, 12, 22) // Dienstag
    private val now = LocalDateTime.of(day, LocalTime.of(12, 0)).atZone(zone).toInstant().toEpochMilli()
    private fun ids(l: List<Alarm>) = l.map { it.id }
    private fun daily(id: Int, h: Int, m: Int = 0, label: String = "") =
        Alarm(id = id, hour = h, minute = m, label = label, recurrence = Recurrence(type = RepeatType.DAILY, startDate = day.minusDays(30)))

    @Test fun time_sorts_by_hour_minute_id() {
        val l = listOf(daily(3, 9, 30), daily(1, 22), daily(2, 9, 30), daily(4, 7))
        assertEquals(listOf(4, 2, 3, 1), ids(sortAlarms(l, AlarmSort.TIME, now, zone)))
    }

    @Test fun date_sorts_by_next_ring_and_puts_disabled_last() {
        val laterToday = daily(1, 18)
        val tomorrowEarly = daily(2, 6)
        val nextWeek = Alarm(
            id = 3, hour = 5, minute = 0,
            recurrence = Recurrence(type = RepeatType.WEEKLY, weekdays = setOf(DayOfWeek.TUESDAY), startDate = day.minusDays(30)),
        ) // nächster Dienstag, 5 Uhr: heute schon vorbei
        val disabledEarly = daily(4, 1).copy(enabled = false)
        val disabledLate = daily(5, 23).copy(enabled = false)
        val l = listOf(disabledLate, nextWeek, tomorrowEarly, disabledEarly, laterToday)
        assertEquals(listOf(1, 2, 3, 4, 5), ids(sortAlarms(l, AlarmSort.DATE, now, zone)))
    }

    @Test fun date_uses_snooze_when_earlier_and_time_as_tiebreak() {
        val snoozing = daily(1, 20).copy(snoozeUntil = now + 60_000L)
        val regular = daily(2, 13)
        assertEquals(listOf(1, 2), ids(sortAlarms(listOf(regular, snoozing), AlarmSort.DATE, now, zone)))
        val a = daily(7, 18, 0)
        val b = daily(6, 18, 0)
        assertEquals(listOf(6, 7), ids(sortAlarms(listOf(a, b), AlarmSort.DATE, now, zone)))
    }

    @Test fun name_sorts_case_insensitive_korean_then_latin_and_empty_last() {
        val l = listOf(
            daily(1, 7, label = "운동"),
            daily(2, 8, label = ""),
            daily(3, 6, label = "  기상  "),
            daily(4, 9, label = "apple"),
            daily(5, 5, label = "Banana"),
            daily(6, 10, label = "   "),
        )
        assertEquals(listOf(4, 5, 3, 1, 2, 6), ids(sortAlarms(l, AlarmSort.NAME, now, zone)))
    }

    @Test fun name_ties_fall_back_to_time() {
        val l = listOf(daily(1, 9, label = "회사"), daily(2, 7, label = "회사"), daily(3, 7, 0, label = "Work"))
        assertEquals(listOf(3, 2, 1), ids(sortAlarms(l, AlarmSort.NAME, now, zone)))
    }

    @Test fun sorting_does_not_change_input() {
        val l = listOf(daily(2, 9), daily(1, 7))
        sortAlarms(l, AlarmSort.TIME, now, zone)
        assertEquals(listOf(2, 1), ids(l))
    }
}
