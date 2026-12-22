package com.andik.wecker.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RingSettingsTest {
    @Test fun effective_seconds_fall_back_to_ring_minutes() {
        assertEquals(600, Settings().effectiveRingSeconds)          // Standard: 10 Minuten
        assertEquals(1200, Settings(ringMinutes = 20).effectiveRingSeconds)
        assertEquals(0, Settings(ringMinutes = 0).effectiveRingSeconds) // bis zum Beenden
        assertEquals(5, Settings(ringMinutes = 20, ringSeconds = 5).effectiveRingSeconds)
        assertEquals(0, Settings(ringMinutes = 10, ringSeconds = 0).effectiveRingSeconds)
    }

    @Test fun with_ring_seconds_keeps_ring_minutes_roughly_in_step() {
        assertEquals(1, Settings().withRingSeconds(1).ringMinutes)
        assertEquals(1, Settings().withRingSeconds(60).ringMinutes)
        assertEquals(2, Settings().withRingSeconds(61).ringMinutes)
        assertEquals(30, Settings().withRingSeconds(1800).ringMinutes)
        assertEquals(0, Settings().withRingSeconds(0).ringMinutes)
        assertEquals(15, Settings().withRingSeconds(15).ringSeconds)
    }

    @Test fun choices_cover_one_second_to_until_dismissed() {
        assertEquals(listOf(1, 3, 5, 10, 15, 30, 60, 300, 600, 900, 1200, 1800, 0), RING_SECONDS_CHOICES)
    }

    @Test fun ramp_never_exceeds_half_of_the_ring_time() {
        assertEquals(5, maxRampSeconds(10))
        assertEquals(0, maxRampSeconds(1))
        assertEquals(300, maxRampSeconds(600))
        assertEquals(Int.MAX_VALUE, maxRampSeconds(0))
        assertEquals(2, minOf(60, maxRampSeconds(5)))
    }

    @Test fun skip_only_when_phone_is_in_use_and_option_is_off() {
        val alarm = Alarm(id = 1, hour = 7, minute = 0)
        val off = Settings(notifyWhenActive = false)
        assertTrue(shouldSkipRing(alarm, off, interactive = true, keyguardLocked = false))
        assertFalse(shouldSkipRing(alarm, off, interactive = true, keyguardLocked = true))   // gesperrt: klingelt
        assertFalse(shouldSkipRing(alarm, off, interactive = false, keyguardLocked = false)) // Bildschirm aus: klingelt
        assertFalse(shouldSkipRing(alarm, Settings(), interactive = true, keyguardLocked = false)) // Option an (Standard)
        assertFalse(shouldSkipRing(alarm.copy(temporary = true), off, interactive = true, keyguardLocked = false)) // Probewecker
        assertTrue(Settings().notifyWhenActive)
    }

    @Test fun korean_durations() {
        Format.texts = XmlTexts("ko")
        assertEquals("1초", Format.duration(1))
        assertEquals("30초", Format.duration(30))
        assertEquals("1분", Format.duration(60))
        assertEquals("30분", Format.duration(1800))
        assertEquals("90초", Format.duration(90))
    }
}
