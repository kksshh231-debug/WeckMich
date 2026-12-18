package com.andik.wecker.model

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AllAlarmsToggleTest {
    private val on = Alarm(id = 1, hour = 7, minute = 0, snoozeUntil = 123L)
    private val off = Alarm(id = 2, hour = 8, minute = 0, enabled = false)
    private val staleOnce = Alarm(id = 3, hour = 9, minute = 0, enabled = false,
        recurrence = Recurrence(RepeatType.ONCE, startDate = LocalDate.of(2020, 1, 1)))
    private val test = Alarm(id = 4, hour = 1, minute = 1, enabled = false, temporary = true, snoozeUntil = 5L)

    @Test fun turning_all_off_disables_every_real_alarm_and_ends_snooze() {
        val result = listOf(on, off, staleOnce, test).withAllEnabled(false)
        assertTrue(result.filterNot { it.temporary }.none { it.enabled })
        assertNull(result[0].snoozeUntil)
        assertEquals(test, result[3]) // Probewecker bleiben unberührt
        assertEquals(listOf(1, 2, 3, 4), result.map { it.id })
    }

    @Test fun turning_all_on_enables_every_real_alarm() {
        val result = listOf(on, off, staleOnce, test).withAllEnabled(true)
        assertTrue(result.filterNot { it.temporary }.all { it.enabled })
        assertNull(result[0].snoozeUntil)
        assertFalse(result[3].enabled)
        assertEquals(5L, result[3].snoozeUntil)
    }

    @Test fun re_enabling_drops_a_past_one_time_date_so_it_rings_again() {
        val result = listOf(staleOnce).withAllEnabled(true).single()
        assertTrue(result.enabled)
        assertNull(result.recurrence.startDate)
    }

    @Test fun round_trip_off_then_on_keeps_settings() {
        val a = Alarm(id = 5, hour = 6, minute = 30, label = "x", ringtone = "r", snoozeMinutes = 3,
            recurrence = Recurrence(RepeatType.WEEKLY, startDate = LocalDate.of(2026, 10, 5), weekdays = setOf(java.time.DayOfWeek.MONDAY)))
        assertEquals(a, listOf(a).withAllEnabled(false).withAllEnabled(true).single())
    }
}
