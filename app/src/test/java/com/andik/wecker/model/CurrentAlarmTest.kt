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

    private fun pre(id: Int, h: Int, m: Int = 0, min: Int = 10) = daily(id, h, m).copy(preAlertMinutes = min)

    @Test fun pre_alert_slot_before_window_is_null() {
        assertNull(preAlertSlotAlarmId(listOf(pre(1, 10)), at(9, 49, 59), zone))
    }

    @Test fun pre_alert_slot_starts_at_window_entry() {
        assertEquals(1, preAlertSlotAlarmId(listOf(pre(1, 10)), at(9, 50), zone))
        assertEquals(1, preAlertSlotAlarmId(listOf(pre(1, 10)), at(9, 59, 59), zone))
    }

    @Test fun pre_alert_slot_ends_at_alarm_time_and_hands_over_to_current_slot() {
        val list = listOf(pre(1, 10))
        assertNull(preAlertSlotAlarmId(list, at(10, 0), zone))
        assertEquals(1, currentSlotAlarmId(list, at(10, 0), zone))
    }

    @Test fun pre_alert_minutes_zero_is_ignored() {
        assertNull(preAlertSlotAlarmId(listOf(pre(1, 10, min = 0)), at(9, 59), zone))
    }

    @Test fun disabled_and_paused_alarms_are_excluded() {
        val off = pre(1, 10).copy(enabled = false)
        val paused = pre(2, 10).copy(pausedUntil = day.plusDays(3))
        assertNull(preAlertSlotAlarmId(listOf(off, paused), at(9, 55), zone))
    }

    @Test fun current_slot_alarm_is_excluded_from_pre_alert() {
        // 7시 알람은 이미 현재 구간, 그 알람 자체는 미리알림 대상이 될 수 없다
        val list = listOf(pre(1, 9, 55, min = 30), pre(2, 10, min = 10))
        assertEquals(1, currentSlotAlarmId(list, at(9, 56), zone))
        assertEquals(2, preAlertSlotAlarmId(list, at(9, 56), zone))
    }

    @Test fun earliest_alarm_then_smaller_id_wins() {
        val list = listOf(pre(3, 10, 5, min = 30), pre(2, 10, min = 30), pre(1, 10, min = 30))
        assertEquals(1, preAlertSlotAlarmId(list, at(9, 45), zone))
        assertEquals(2, preAlertSlotAlarmId(list.filter { it.id != 1 }, at(9, 45), zone))
        assertEquals(2, preAlertSlotAlarmId(listOf(pre(3, 10, 5, min = 30), pre(2, 10, min = 30)), at(9, 45), zone))
    }

    @Test fun window_crossing_midnight() {
        val list = listOf(pre(1, 0, 10, min = 30))
        // 12-22 23:50 → 알람은 12-23 00:10, 구간은 23:40부터
        assertEquals(1, preAlertSlotAlarmId(list, at(23, 50), zone))
        assertNull(preAlertSlotAlarmId(list, at(23, 39), zone))
    }
}
