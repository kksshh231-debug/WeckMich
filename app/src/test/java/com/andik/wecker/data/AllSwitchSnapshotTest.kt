package com.andik.wecker.data

import com.andik.wecker.model.Alarm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AllSwitchSnapshotTest {
    private val prefs = FakePrefs()

    @Before fun fresh() {
        AlarmStore.initForTest(prefs)
        listOf(
            Alarm(id = 1, hour = 6, minute = 0, enabled = true),
            Alarm(id = 2, hour = 7, minute = 0, enabled = false),
            Alarm(id = 3, hour = 8, minute = 0, enabled = true),
            Alarm(id = 4, hour = 9, minute = 0, enabled = true, temporary = true),
        ).forEach(AlarmStore::upsert)
    }

    /** Wendet das Ergebnis von planAllEnabled an, wie es Alarms.setAllEnabled über save() tut. */
    private fun toggle(enable: Boolean) = AlarmStore.planAllEnabled(enable).forEach(AlarmStore::upsert)

    private fun enabled() = AlarmStore.alarms.value.filter { it.enabled && !it.temporary }.map { it.id }

    @Test fun all_off_then_on_restores_only_previously_enabled_alarms() {
        toggle(false)
        assertTrue(enabled().isEmpty())
        assertEquals("1,3", prefs.map["allSwitchSavedIds"])
        assertTrue(AlarmStore.get(4)!!.enabled) // Probewecker bleibt unberührt

        toggle(true)
        assertEquals(listOf(1, 3), enabled())
        assertEquals(false, AlarmStore.get(2)!!.enabled)
        assertNull(prefs.map["allSwitchSavedIds"]) // Stand ist verbraucht
    }

    @Test fun all_on_without_snapshot_enables_every_real_alarm() {
        assertEquals(listOf(1, 3), enabled())
        toggle(true)
        assertEquals(listOf(1, 2, 3), enabled())
        assertTrue(AlarmStore.get(4)!!.temporary)
    }

    @Test fun snapshot_that_matches_no_alarm_falls_back_to_all_on() {
        AlarmStore.saveAllSwitchSnapshot(setOf(90, 91))
        toggle(false)            // überschreibt den alten Stand mit „1,3“
        AlarmStore.saveAllSwitchSnapshot(setOf(90, 91))
        toggle(true)
        assertEquals(listOf(1, 2, 3), enabled())
        assertNull(AlarmStore.consumeAllSwitchSnapshot())
    }

    @Test fun snapshot_is_consumed_once_and_empty_sets_are_not_stored() {
        AlarmStore.saveAllSwitchSnapshot(emptySet())
        assertNull(AlarmStore.consumeAllSwitchSnapshot())
        AlarmStore.saveAllSwitchSnapshot(setOf(5, 2, 9))
        assertEquals("2,5,9", prefs.map["allSwitchSavedIds"])
        assertEquals(setOf(2, 5, 9), AlarmStore.consumeAllSwitchSnapshot())
        assertNull(AlarmStore.consumeAllSwitchSnapshot())
    }

    @Test fun upsert_and_reload_leave_the_snapshot_alone() {
        AlarmStore.saveAllSwitchSnapshot(setOf(1, 3))
        AlarmStore.upsert(Alarm(id = 7, hour = 5, minute = 5))
        AlarmStore.initForTest(prefs)
        assertEquals("1,3", prefs.map["allSwitchSavedIds"])
        assertEquals(setOf(1, 3), AlarmStore.consumeAllSwitchSnapshot())
    }

    @Test fun second_all_off_overwrites_an_old_snapshot() {
        toggle(false)                                  // Stand „1,3“
        AlarmStore.upsert(AlarmStore.get(2)!!.copy(enabled = true)) // nur 2 wird einzeln eingeschaltet
        toggle(false)
        assertEquals("2", prefs.map["allSwitchSavedIds"])
        toggle(true)
        assertEquals(listOf(2), enabled())
    }
}
