package com.andik.wecker.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundCandidatesTest {
    private val s = Settings(defaultRingtone = "def", headsetRingtone = "head")

    @Test fun with_headset_order() {
        assertEquals(listOf("head", "own", "def", "sys", "built"), soundCandidateUris("own", s, true, "sys", "built"))
    }

    @Test fun without_headset_order() {
        assertEquals(listOf("own", "def", "sys", "built"), soundCandidateUris("own", s, false, "sys", "built"))
    }

    @Test fun missing_entries_are_skipped_and_duplicates_removed() {
        assertEquals(listOf("sys", "built"), soundCandidateUris(null, Settings(), true, "sys", "built"))
        assertEquals(listOf("built"), soundCandidateUris(null, Settings(), false, null, "built"))
        assertEquals(listOf("def", "built"), soundCandidateUris("def", s, false, "def", "built"))
    }

    @Test fun routing_only_when_headset_only_and_connected() {
        val only = Settings(audioOutput = AUDIO_OUTPUT_HEADSET_ONLY)
        assertTrue(routeToHeadsetOnly(only, true))
        assertFalse(routeToHeadsetOnly(only, false))
        assertFalse(routeToHeadsetOnly(Settings(), true))
        assertTrue(isValidAudioOutput("system") && isValidAudioOutput("headset_only") && !isValidAudioOutput("x"))
    }
}
