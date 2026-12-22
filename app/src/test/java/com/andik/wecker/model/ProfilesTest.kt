package com.andik.wecker.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProfilesTest {
    private val base = listOf(defaultProfile())
    private val alarm = Alarm(id = 1, hour = 7, minute = 0, preAlertMinutes = 10)
    private val fire = 10_000_000L

    @Test fun defaults() {
        assertEquals(AlarmProfile("default", "기본"), defaultProfile())
        assertEquals(0, Alarm(id = 1, hour = 1, minute = 1).preAlertMinutes)
        assertEquals("default", Alarm(id = 1, hour = 1, minute = 1).profileId)
        assertEquals(listOf(0, 1, 3, 5, 10, 15, 30, 60), PRE_ALERT_CHOICES)
    }

    @Test fun add_rename_delete() {
        assertNull(base.withAdded("  ", "x"))
        assertNull(base.withAdded("a", "default"))
        val two = base.withAdded(" 회사 ", "p1")!!
        assertEquals(listOf("기본", "회사"), two.map { it.name })
        assertEquals("집", two.withRenamed("p1", "집")!!.last().name)
        assertNull(two.withRenamed("p1", ""))
        assertNull(two.withRenamed("zz", "x"))
        assertEquals(base, two.withDeleted("p1"))
        assertNull(base.withDeleted("default")) // last profile stays
        assertNull(two.withDeleted("zz"))
        assertEquals(MAX_PROFILE_NAME, cleanProfileName("a".repeat(100))!!.length)
    }

    @Test fun resolve_active() {
        val two = base.withAdded("b", "p1")!!
        assertEquals("p1", two.resolveActive("p1"))
        assertEquals("default", two.resolveActive("gone"))
        assertEquals("default", two.resolveActive(null))
    }

    @Test fun pre_alert_time() {
        assertEquals(fire - 600_000L, preAlertAt(alarm, fire, now = 0))
        assertNull(preAlertAt(alarm, fire, now = fire - 600_000L)) // already passed
        assertNull(preAlertAt(alarm, fire, now = fire - 60_000L))
        assertNull(preAlertAt(alarm.copy(preAlertMinutes = 0), fire, 0))
        assertNull(preAlertAt(alarm.copy(enabled = false), fire, 0))
        assertNull(preAlertAt(alarm.copy(snoozeUntil = fire), fire, 0))
        assertNull(preAlertAt(alarm, null, 0))
    }

    @Test fun pre_alert_labels_ko() {
        Format.texts = XmlTexts("ko")
        assertEquals("끔", Format.preAlert(0))
        assertEquals("5분 전", Format.preAlert(5))
        assertEquals("1시간 전", Format.preAlert(60))
    }
}
