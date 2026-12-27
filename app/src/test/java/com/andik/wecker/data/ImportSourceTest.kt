package com.andik.wecker.data

import com.andik.wecker.model.Alarm
import com.andik.wecker.model.AlarmProfile
import com.andik.wecker.model.PresetCatalog
import com.andik.wecker.model.Recurrence
import com.andik.wecker.model.RepeatType
import com.andik.wecker.model.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class ImportSourceTest {
    private val today = LocalDate.of(2026, 12, 23) // 수요일, 이번 주 월요일 = 12-21

    private val presetFile = """{"presetVersion":1,"presets":[
        {"id":"a","company":"일반","title":"주간","alarms":[{"hour":7,"minute":0,"label":"기상","days":[1,2,3,4,5]}]},
        {"id":"b","company":"일반","title":"야간","alarms":[{"hour":22,"minute":0,"intervalWeeks":2,"weekOffset":1,"days":[1]}]}]}"""

    private fun backupJson(): String {
        val biweekly = Recurrence(type = RepeatType.WEEKLY, interval = 2, startDate = LocalDate.of(2026, 12, 29), weekdays = setOf(DayOfWeek.MONDAY))
        val alarms = listOf(
            Alarm(id = 1, hour = 5, minute = 30, label = "격주", recurrence = biweekly, profileId = "default"),
            Alarm(id = 2, hour = 6, minute = 0, label = "매일", recurrence = Recurrence(type = RepeatType.DAILY), profileId = "p2"),
        )
        return BackupCodec.encode(
            alarms, Settings(snoozeMinutes = 15), "2026-12-28",
            profiles = listOf(AlarmProfile("default", "기본"), AlarmProfile("p2", "둘째")),
        )
    }

    @Test fun detects_kinds_with_and_without_bom() {
        assertEquals(ImportKind.PRESET, ImportSource.detect(presetFile))
        assertEquals(ImportKind.PRESET, ImportSource.detect("\uFEFF\n" + presetFile))
        assertEquals(ImportKind.BACKUP, ImportSource.detect(backupJson()))
        assertEquals(ImportKind.BACKUP, ImportSource.detect("\uFEFF" + backupJson()))
    }

    @Test fun rejects_unusable_files() {
        assertEquals(ImportKind.UNKNOWN, ImportSource.detect("nope"))
        assertEquals(ImportKind.UNKNOWN, ImportSource.detect("{}"))
        assertEquals(ImportKind.UNKNOWN, ImportSource.detect("""{"presetVersion":2,"presets":[]}"""))
        assertEquals(ImportKind.UNKNOWN, ImportSource.detect("""{"presetVersion":1,"presets":[]}"""))
        assertEquals(ImportKind.UNKNOWN, ImportSource.detect("""{"backupVersion":9,"alarms":[],"settings":{}}"""))
        assertTrue(ImportSource.alarmPresets("nope", today).isEmpty())
    }

    @Test fun step_flow_branches() {
        assertEquals(ImportStep.WHERE, ImportSource.firstStep(ImportKind.PRESET))
        assertEquals(ImportStep.WHAT, ImportSource.firstStep(ImportKind.BACKUP))
        assertEquals(ImportStep.NONE, ImportSource.firstStep(ImportKind.UNKNOWN))
        assertEquals(ImportStep.WHERE, ImportSource.afterWhat(alarmsOnly = true))
        assertEquals(ImportStep.CONFIRM_RESTORE, ImportSource.afterWhat(alarmsOnly = false))
    }

    @Test fun preset_file_gives_all_alarm_times() {
        val presets = ImportSource.alarmPresets(presetFile, today)
        assertEquals(listOf("a", "b"), presets.map { it.id })
        assertEquals("가져온 알람", ImportSource.suggestedProfileName(presets))
        assertEquals("주간", ImportSource.suggestedProfileName(presets.take(1)))
    }

    @Test fun backup_file_gives_only_alarm_times_keeping_biweekly_phase() {
        val presets = ImportSource.alarmPresets(backupJson(), today)
        assertEquals(listOf("기본", "둘째"), presets.map { it.title })
        assertEquals(1, presets[0].alarms[0].weekOffset)
        assertEquals(2, presets[0].alarms[0].intervalWeeks)
        assertEquals(emptySet<Int>(), presets[1].alarms[0].days)
    }

    @Test fun alarms_go_to_new_or_existing_profile_without_touching_others() {
        val presets = ImportSource.alarmPresets(presetFile, today)
        var n = 10
        val forExisting = PresetCatalog.toAlarms(presets, "existing", today) { ++n }
        assertEquals(listOf(11, 12), forExisting.map { it.id })
        assertTrue(forExisting.all { it.profileId == "existing" && it.enabled })
        val forNew = PresetCatalog.toAlarms(presets, "fresh", today) { ++n }
        assertTrue(forNew.all { it.profileId == "fresh" })
        assertEquals(setOf(13, 14), forNew.map { it.id }.toSet())
    }
}
