package com.andik.wecker.alarm

import android.view.KeyEvent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DoubleTapDetectorTest {
    private val down = KeyEvent.ACTION_DOWN
    private val pp = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
    private val hook = KeyEvent.KEYCODE_HEADSETHOOK

    @Test fun two_taps_within_window_dismiss() {
        val d = DoubleTapDetector()
        assertFalse(d.onKeyEvent(pp, down, 0, 1_000))
        assertTrue(d.onKeyEvent(pp, down, 0, 1_500))
        val h = DoubleTapDetector()
        assertFalse(h.onKeyEvent(hook, down, 0, 0))
        assertTrue(h.onKeyEvent(hook, down, 0, 800)) // genau am Fensterrand
    }

    @Test fun mixed_play_pause_and_hook_count_together() {
        val d = DoubleTapDetector()
        assertFalse(d.onKeyEvent(pp, down, 0, 0))
        assertTrue(d.onKeyEvent(hook, down, 0, 300))
    }

    @Test fun slow_taps_do_not_dismiss_but_restart_the_window() {
        val d = DoubleTapDetector()
        assertFalse(d.onKeyEvent(pp, down, 0, 0))
        assertFalse(d.onKeyEvent(pp, down, 0, 801))
        assertTrue(d.onKeyEvent(pp, down, 0, 1_000)) // 3. Tipp nah am 2.
    }

    @Test fun state_is_cleared_after_a_double_tap() {
        val d = DoubleTapDetector()
        d.onKeyEvent(pp, down, 0, 0)
        assertTrue(d.onKeyEvent(pp, down, 0, 100))
        assertFalse(d.onKeyEvent(pp, down, 0, 200)) // neuer erster Tipp
    }

    @Test fun media_next_dismisses_immediately() {
        val d = DoubleTapDetector()
        assertTrue(d.onKeyEvent(KeyEvent.KEYCODE_MEDIA_NEXT, down, 0, 0))
    }

    @Test fun key_up_and_repeats_are_ignored() {
        val d = DoubleTapDetector()
        assertFalse(d.onKeyEvent(KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.ACTION_UP, 0, 0))
        assertFalse(d.onKeyEvent(pp, down, 0, 0))
        assertFalse(d.onKeyEvent(pp, KeyEvent.ACTION_UP, 0, 100))
        assertFalse(d.onKeyEvent(pp, down, 1, 200)) // Wiederholung beim Halten
        assertTrue(d.onKeyEvent(pp, down, 0, 300)) // Ignoriertes hat den ersten Tipp nicht verändert
    }

    @Test fun other_keys_and_reset() {
        val d = DoubleTapDetector()
        assertFalse(d.onKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, down, 0, 0))
        d.onKeyEvent(pp, down, 0, 0)
        d.reset()
        assertFalse(d.onKeyEvent(pp, down, 0, 100))
    }
}
