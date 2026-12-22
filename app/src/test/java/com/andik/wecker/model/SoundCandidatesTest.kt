package com.andik.wecker.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundCandidatesTest {
    @Test fun order_is_alarm_system_builtin() {
        assertEquals(listOf("own", "sys", "built"), soundCandidateUris("own", "sys", "built"))
    }

    @Test fun missing_entries_are_skipped_and_duplicates_removed() {
        assertEquals(listOf("sys", "built"), soundCandidateUris(null, "sys", "built"))
        assertEquals(listOf("built"), soundCandidateUris(null, null, "built"))
        assertEquals(listOf("sys", "built"), soundCandidateUris("sys", "sys", "built"))
    }

    @Test fun routing_only_when_headset_only_and_connected() {
        val only = Settings(audioOutput = AUDIO_OUTPUT_HEADSET_ONLY)
        assertTrue(routeToHeadsetOnly(only, true))
        assertFalse(routeToHeadsetOnly(only, false))
        assertFalse(routeToHeadsetOnly(Settings(), true))
        assertTrue(isValidAudioOutput("system") && isValidAudioOutput("headset_only") && !isValidAudioOutput("x"))
    }
}
