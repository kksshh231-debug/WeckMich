package com.andik.wecker.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PreAlertTest {
    private val base = Alarm(id = 1, hour = 7, minute = 0, preAlertMinutes = 10)

    @Test fun valid_only_when_exists_enabled_with_lead_time_and_not_snoozing() {
        assertTrue(isPreAlertValid(base))
        assertFalse(isPreAlertValid(null))
        assertFalse(isPreAlertValid(base.copy(enabled = false)))
        assertFalse(isPreAlertValid(base.copy(preAlertMinutes = 0)))
        assertFalse(isPreAlertValid(base.copy(snoozeUntil = 123L)))
    }

    @Test fun timeout_is_lead_time_plus_one_minute() {
        assertEquals(11 * 60_000L, preAlertTimeoutMillis(10))
        assertEquals(2 * 60_000L, preAlertTimeoutMillis(1))
    }

    @Test fun vibration_patterns_and_sound_limit() {
        assertEquals(listOf(0L, 700L, 700L), MAIN_VIBRATION_PATTERN.toList())
        assertEquals(listOf(0L, 500L, 300L, 500L, 300L, 500L), PRE_ALERT_VIBRATION_PATTERN.toList())
        assertEquals(15_000L, PRE_ALERT_SOUND_MAX_MILLIS)
    }

    @Test fun inaudible_tone_is_tiny_nonzero_and_loops_seamlessly() {
        val pcm = inaudibleTonePcm()
        assertEquals(8_000, pcm.size)
        val peak = pcm.maxOf { abs(it.toInt()) }
        assertTrue("nicht nur Nullen", peak >= 1)
        assertTrue("unhörbar leise (< 0,1 % Vollaussteuerung)", peak <= 33)
        assertEquals(0, pcm[0].toInt()) // beginnt und endet im Nulldurchgang: nahtlose Schleife
        assertEquals(pcm[0], pcm[400]) // genau eine Periode = 400 Abtastwerte bei 20 Hz
    }

    @Test fun pre_alert_never_touches_schedule_fields() {
        // Die Vorab-Prüfung ist reine Funktion: sie verändert den Wecker nicht.
        val before = base.copy()
        isPreAlertValid(base)
        assertEquals(before, base)
        assertNull(base.snoozeUntil)
    }
}
