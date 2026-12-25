package com.andik.wecker.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayColorTest {
    @Test fun presets_are_valid_and_start_with_default() {
        assertEquals(OVERLAY_COLOR_DEFAULT, OVERLAY_COLOR_CHOICES.first())
        assertEquals(7, OVERLAY_COLOR_CHOICES.size)
        assertTrue(OVERLAY_COLOR_CHOICES.all { isValidOverlayColor(it) })
    }

    @Test fun parsing() {
        assertEquals(0xE8202124.toInt(), overlayColorArgb("#E8202124"))
        assertEquals(0xFF112233.toInt(), overlayColorArgb("#112233"))
        assertEquals(0xE8202124.toInt(), overlayColorArgb("nonsense"))
        assertFalse(isValidOverlayColor("#12345"))
    }

    @Test fun only_the_white_preset_is_light() {
        val light = OVERLAY_COLOR_CHOICES.filter { isLightColor(overlayColorArgb(it)) }
        assertEquals(listOf("#F2F8FAFC"), light)
    }

    @Test fun pre_alert_time_color_defaults_and_is_independent() {
        val s = Settings()
        assertEquals(TIME_COLOR_DEFAULT, s.timeColor)
        assertEquals(TIME_COLOR_DEFAULT, s.preAlertTimeColor)
        val c = s.copy(timeColor = TIME_COLOR_CHOICES[2], preAlertTimeColor = TIME_COLOR_CHOICES[5])
        assertEquals("#10B981", c.timeColor)
        assertEquals("#EF4444", c.preAlertTimeColor)
        assertEquals(0xFFEF4444.toInt(), timeColorArgb(c.preAlertTimeColor))
    }

    @Test fun theme_mode_keys_and_parsing() {
        assertEquals(listOf("system", "light", "dark_gray", "amoled"), AppThemeMode.entries.map { it.key })
        assertEquals(AppThemeMode.SYSTEM, Settings().themeMode)
        assertEquals(AppThemeMode.DARK_GRAY, parseThemeMode("dark_gray"))
        assertEquals(AppThemeMode.SYSTEM, parseThemeMode(null))
        assertEquals(AppThemeMode.SYSTEM, parseThemeMode("x"))
    }

    @Test fun time_color_presets() {
        assertEquals(7, TIME_COLOR_CHOICES.size)
        assertEquals(TIME_COLOR_CHOICES[0], TIME_COLOR_DEFAULT)
        assertTrue(TIME_COLOR_CHOICES.all { isValidOverlayColor(it) })
        assertEquals(0xFF3B82F6.toInt(), timeColorArgb("#3B82F6"))
        assertEquals(0xFF3B82F6.toInt(), timeColorArgb("nonsense"))
        assertEquals(0xFFEF4444.toInt(), timeColorArgb("#EF4444"))
    }
}
