package com.andik.wecker.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class CurrentAlarmTest {
    private val zone = ZoneId.of("Asia/Seoul")
    // 2026-12-22 ist ein Dienstag.
    private val day = LocalDate.of(2026, 12, 22)
    private fun at(h: Int, m: Int = 0, s: Int = 0) = LocalDateTime.of(day, java.time.LocalTime.of(h, m, s)).atZone(zone).toInstant().toEpochMilli()
    private fun daily(id: Int, h: Int, m: Int = 0) =
        Alarm(id = id, hour = h, minute = m, recurrence = Recurrence(type = RepeatType.DAILY, startDate = day.minusDays(30)))

    private val five = listOf(daily(1, 7), daily(2, 10), daily(3, 12), daily(4, 15), daily(5, 17))

    @Test fun picks_latest_alarm_before_now() {
        assertEquals(3, currentSlotAlarmId(five, at(14, 30), zone))
    }

    @Test fun exact_time_counts_as_reached() {
        assertEquals(4, currentSlotAlarmId(five, at(15, 0), zone))
        assertEquals(3, currentSlotAlarmId(five, at(14, 59, 59), zone))
    }

    @Test fun null_when_all_alarms_are_in_the_future() {
        assertNull(currentSlotAlarmId(five, at(6, 59), zone))
        assertNull(currentSlotAlarmId(emptyList(), at(12), zone))
    }

    @Test fun disabled_alarms_are_ignored() {
        val list = listOf(daily(1, 7), daily(2, 12).copy(enabled = false))
        assertEquals(1, currentSlotAlarmId(list, at(14), zone))
    }

    @Test fun alarms_not_ringing_today_are_ignored() {
        val weekly = Recurrence(type = RepeatType.WEEKLY, weekdays = setOf(DayOfWeek.MONDAY), startDate = day.minusDays(30))
        val tuesday = weekly.copy(weekdays = setOf(DayOfWeek.TUESDAY))
        val list = listOf(
            daily(1, 7),
            Alarm(id = 2, hour = 12, minute = 0, recurrence = weekly),   // nur montags
            Alarm(id = 3, hour = 9, minute = 0, recurrence = tuesday),   // dienstags: zählt
        )
        assertEquals(3, currentSlotAlarmId(list, at(14), zone))
    }

    @Test fun paused_alarms_are_ignored() {
        val paused = daily(2, 12).copy(pausedUntil = day.plusDays(3))
        assertEquals(1, currentSlotAlarmId(listOf(daily(1, 7), paused), at(14), zone))
        val expired = daily(2, 12).copy(pausedUntil = day) // Pause endet heute: klingelt wieder
        assertEquals(2, currentSlotAlarmId(listOf(daily(1, 7), expired), at(14), zone))
    }

    @Test fun one_time_alarms_count_only_when_dated_today() {
        val today = Alarm(id = 1, hour = 8, minute = 0, recurrence = Recurrence(type = RepeatType.ONCE, startDate = day))
        val other = Alarm(id = 2, hour = 9, minute = 0, recurrence = Recurrence(type = RepeatType.ONCE, startDate = day.plusDays(1)))
        val undated = Alarm(id = 3, hour = 10, minute = 0)
        assertEquals(1, currentSlotAlarmId(listOf(today, other, undated), at(14), zone))
    }

    @Test fun ties_use_smallest_id_and_test_alarms_are_skipped() {
        assertEquals(2, currentSlotAlarmId(listOf(daily(5, 12), daily(2, 12)), at(13), zone))
        assertEquals(1, currentSlotAlarmId(listOf(daily(1, 7), daily(9, 12).copy(temporary = true)), at(13), zone))
    }
}
