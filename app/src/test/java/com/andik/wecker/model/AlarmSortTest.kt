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

    @Test fun date_keeps_todays_alarms_on_top_even_if_time_passed() {
        val morning = daily(1, 7)
        val later = daily(2, 10, 40)
        val weeklyOtherDay = Alarm(
            id = 3, hour = 6, minute = 0,
            recurrence = Recurrence(type = RepeatType.WEEKLY, weekdays = setOf(DayOfWeek.FRIDAY), startDate = day.minusDays(30)),
        ) // erst Freitag
        val disabledEarly = daily(4, 1).copy(enabled = false)
        val t = LocalDateTime.of(day, LocalTime.of(10, 24)).atZone(zone).toInstant().toEpochMilli()
        val l = listOf(disabledEarly, weeklyOtherDay, later, morning)
        assertEquals(listOf(1, 2, 3, 4), ids(sortAlarms(l, AlarmSort.DATE, t, zone)))
    }

    @Test fun date_sorts_future_dates_after_today_and_disabled_last() {
        val laterToday = daily(1, 18)
        val pastToday = daily(2, 6)
        val friday = Alarm(
            id = 3, hour = 5, minute = 0,
            recurrence = Recurrence(type = RepeatType.WEEKLY, weekdays = setOf(DayOfWeek.FRIDAY), startDate = day.minusDays(30)),
        )
        val onceTomorrow = Alarm(
            id = 6, hour = 4, minute = 0,
            recurrence = Recurrence(type = RepeatType.ONCE, startDate = day.plusDays(1)),
        )
        val disabledLate = daily(5, 23).copy(enabled = false)
        val l = listOf(disabledLate, friday, onceTomorrow, laterToday, pastToday)
        assertEquals(listOf(2, 1, 6, 3, 5), ids(sortAlarms(l, AlarmSort.DATE, now, zone)))
    }

    @Test fun date_ties_fall_back_to_time_then_id() {
        val a = daily(7, 18, 0)
        val b = daily(6, 18, 0)
        assertEquals(listOf(6, 7), ids(sortAlarms(listOf(a, b), AlarmSort.DATE, now, zone)))
    }

    @Test fun current_time_puts_current_slot_first_then_next_ring_order() {
        val t = LocalDateTime.of(day, LocalTime.of(10, 24)).atZone(zone).toInstant().toEpochMilli()
        val early = daily(1, 7)
        val slot = daily(2, 10, 10)
        val next = daily(3, 10, 40)
        val evening = daily(4, 19)
        val disabled = daily(5, 9).copy(enabled = false)
        val l = listOf(disabled, evening, early, next, slot)
        // 10:10 (aktuell) → 10:40 → 19:00 → 7:00 morgen → aus
        assertEquals(listOf(2, 3, 4, 1, 5), ids(sortAlarms(l, AlarmSort.CURRENT_TIME, t, zone)))
    }

    @Test fun current_time_without_slot_is_next_ring_order() {
        val t = LocalDateTime.of(day, LocalTime.of(6, 0)).atZone(zone).toInstant().toEpochMilli()
        val l = listOf(daily(1, 19), daily(2, 7))
        assertEquals(listOf(2, 1), ids(sortAlarms(l, AlarmSort.CURRENT_TIME, t, zone)))
    }

    @Test fun legacy_time_value_maps_to_date() {
        assertEquals(AlarmSort.DATE, parseAlarmSort("TIME"))
        assertEquals(AlarmSort.DATE, parseAlarmSort("junk"))
        assertEquals(AlarmSort.DATE, parseAlarmSort(null))
        assertEquals(AlarmSort.CURRENT_TIME, parseAlarmSort("CURRENT_TIME"))
        assertEquals(AlarmSort.NAME, parseAlarmSort("NAME"))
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
        sortAlarms(l, AlarmSort.DATE, now, zone)
        assertEquals(listOf(2, 1), ids(l))
    }
}
