package com.andik.wecker.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate

class PresetCatalogTest {
    private fun alarm(extra: String = "") =
        """{"hour":7,"minute":30,"label":"기상","preAlertMinutes":0,"days":[1,2,3,4,5],"intervalWeeks":1$extra}"""

    private fun preset(id: String, title: String = "제목 $id", company: String = "일반", alarms: String = alarm()) =
        """{"id":"$id","company":"$company","title":"$title","description":"설명","alarms":[$alarms]}"""

    private fun file(vararg presets: String, version: Int = 1) =
        """{"presetVersion":$version,"updatedAt":"2026-12-26","presets":[${presets.joinToString(",")}]}"""

    @Test fun parses_valid_file() {
        val list = PresetCatalog.parse(file(preset("a")))!!
        assertEquals(1, list.size)
        val p = list[0]
        assertEquals("a", p.id)
        assertEquals("일반", p.company)
        assertEquals(setOf(1, 2, 3, 4, 5), p.alarms[0].days)
        assertEquals(7, p.alarms[0].hour)
        assertEquals("기상", p.alarms[0].label)
    }

    @Test fun builtin_asset_and_root_file_are_valid_and_identical() {
        val root = File("../presets/work_time_presets.json").readText()
        val asset = File("src/main/assets/presets/work_time_presets.json").readText()
        assertEquals(root, asset)
        val list = PresetCatalog.parse(asset)!!
        assertEquals(listOf("general-day-weekday", "general-two-shift"), list.map { it.id })
        assertTrue(list.all { it.company == "일반" })
    }

    @Test fun unusable_files_are_rejected_as_a_whole() {
        assertNull(PresetCatalog.parse("not json"))
        assertNull(PresetCatalog.parse(file(preset("a"), version = 2)))
        assertNull(PresetCatalog.parse("""{"presetVersion":1}"""))
        assertEquals(emptyList<WorkPreset>(), PresetCatalog.parseOrEmpty("garbage"))
        assertEquals(emptyList<WorkPreset>(), PresetCatalog.parseOrEmpty(null))
    }

    @Test fun invalid_items_and_times_are_skipped() {
        val bad = listOf(
            preset("h", alarms = """{"hour":24,"minute":0,"days":[1]}"""),
            preset("m", alarms = """{"hour":7,"minute":60,"days":[1]}"""),
            preset("d", alarms = """{"hour":7,"minute":0,"days":[0]}"""),
            preset("d2", alarms = """{"hour":7,"minute":0,"days":[8]}"""),
            preset("s", alarms = """{"hour":"7","minute":0,"days":[1]}"""),
            preset("i", alarms = """{"hour":7,"minute":0,"days":[1],"intervalWeeks":0}"""),
            preset("o", alarms = """{"hour":7,"minute":0,"days":[1],"intervalWeeks":2,"weekOffset":2}"""),
            """{"id":"","title":"x","alarms":[${alarm()}]}""",
            """{"id":"noTitle","alarms":[${alarm()}]}""",
            "123",
        )
        val list = PresetCatalog.parse(file(*bad.toTypedArray(), preset("ok")))!!
        assertEquals(listOf("ok"), list.map { it.id })
    }

    @Test fun bad_alarm_is_dropped_but_valid_ones_stay() {
        val mixed = preset("p", alarms = alarm() + """,{"hour":99,"minute":0}""")
        assertEquals(1, PresetCatalog.parse(file(mixed))!![0].alarms.size)
    }

    @Test fun pre_alert_outside_choices_becomes_zero_and_days_optional() {
        val p = PresetCatalog.parse(file(preset("p", alarms = """{"hour":6,"minute":0,"preAlertMinutes":7}""")))!![0]
        assertEquals(0, p.alarms[0].preAlertMinutes)
        assertTrue(p.alarms[0].days.isEmpty())
        val q = PresetCatalog.parse(file(preset("q", alarms = alarm().replace("\"preAlertMinutes\":0", "\"preAlertMinutes\":10"))))!![0]
        assertEquals(10, q.alarms[0].preAlertMinutes)
    }

    @Test fun merge_later_layer_wins_and_keeps_position() {
        val builtin = PresetCatalog.parse(file(preset("a", title = "내장 A"), preset("b", title = "내장 B")))!!
        val remote = PresetCatalog.parse(file(preset("b", title = "원격 B"), preset("c", title = "원격 C")))!!
        val user = PresetCatalog.parse(file(preset("c", title = "사용자 C"), preset("d", title = "사용자 D")))!!
        val merged = PresetCatalog.merge(builtin, remote, user)
        assertEquals(listOf("a", "b", "c", "d"), merged.map { it.id })
        assertEquals(listOf("내장 A", "원격 B", "사용자 C", "사용자 D"), merged.map { it.title })
    }

    @Test fun corrupt_remote_or_user_layer_is_ignored() {
        val builtin = PresetCatalog.parse(file(preset("a")))!!
        val merged = PresetCatalog.merge(builtin, PresetCatalog.parseOrEmpty("{broken"), PresetCatalog.parseOrEmpty(file(preset("x"), version = 9)))
        assertEquals(listOf("a"), merged.map { it.id })
    }

    @Test fun company_and_search_filters() {
        val list = PresetCatalog.parse(
            file(
                preset("a", title = "주간 근무", company = "일반"),
                preset("b", title = "3교대 A조", company = "ABC병원", alarms = alarm().replace("기상", "야간 출근")),
                preset("c", title = "2교대", company = "ABC병원"),
            ),
        )!!
        assertEquals(listOf("ABC병원", "일반"), PresetCatalog.companies(list))
        assertEquals(3, PresetCatalog.filter(list, "", null).size)
        assertEquals(listOf("b", "c"), PresetCatalog.filter(list, "", "ABC병원").map { it.id })
        assertEquals(listOf("a"), PresetCatalog.filter(list, "  주간 ", null).map { it.id })
        assertEquals(listOf("b"), PresetCatalog.filter(list, "야간", null).map { it.id })
        assertEquals(listOf("b"), PresetCatalog.filter(list, "abc", "ABC병원").filter { it.id == "b" }.map { it.id }.take(1))
        assertTrue(PresetCatalog.filter(list, "주간", "ABC병원").isEmpty())
    }

    @Test fun converts_to_new_alarms_without_touching_others() {
        val p = PresetCatalog.parse(
            file(
                preset(
                    "two",
                    alarms = alarm().replace("\"intervalWeeks\":1", "\"intervalWeeks\":2,\"weekOffset\":0") + "," +
                        alarm().replace("\"intervalWeeks\":1", "\"intervalWeeks\":2,\"weekOffset\":1"),
                ),
            ),
        )!![0]
        var n = 100
        val wed = LocalDate.of(2026, 12, 23)
        val alarms = PresetCatalog.toAlarms(p, "p1", wed) { ++n }
        assertEquals(listOf(101, 102), alarms.map { it.id })
        assertTrue(alarms.all { it.profileId == "p1" && it.enabled && it.recurrence.type == RepeatType.WEEKLY })
        assertEquals(LocalDate.of(2026, 12, 21), alarms[0].recurrence.startDate)
        assertEquals(LocalDate.of(2026, 12, 28), alarms[1].recurrence.startDate)
        assertEquals(2, alarms[0].recurrence.interval)
        assertEquals(setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), alarms[0].recurrence.weekdays.intersect(setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY)))
        // 이번 주(오프셋 0)는 수요일에 첫 알람이 울리고, 오프셋 1은 다음 주에만 울린다
        assertTrue(alarms[0].recurrence.occursOn(wed))
        assertTrue(!alarms[1].recurrence.occursOn(wed))
        assertTrue(alarms[1].recurrence.occursOn(LocalDate.of(2026, 12, 30)))
    }

    @Test fun alarms_without_days_ring_daily() {
        val p = PresetCatalog.parse(file(preset("p", alarms = """{"hour":6,"minute":0}""")))!![0]
        val a = PresetCatalog.toAlarms(p, "x", LocalDate.of(2026, 12, 26)) { 1 }[0]
        assertEquals(RepeatType.DAILY, a.recurrence.type)
        assertNotNull(a.recurrence.startDate)
    }

    @Test fun profile_name_is_clamped() {
        val p = PresetCatalog.parse(file(preset("p", title = "가".repeat(60), company = "회사")))!![0]
        assertTrue(PresetCatalog.profileNameFor(p).length <= MAX_PROFILE_NAME)
        assertTrue(PresetCatalog.profileNameFor(p).startsWith("회사 "))
    }
}
