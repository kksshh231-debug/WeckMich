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

    private val baseIds = listOf("general-day-weekday", "general-two-shift")

    @Test fun builtin_asset_is_valid_with_the_two_default_presets() {
        val list = PresetCatalog.parse(File("src/main/assets/presets/work_time_presets.json").readText())!!
        assertEquals(baseIds, list.map { it.id })
        assertTrue(list.all { it.company == "일반" })
    }

    @Test fun shared_root_file_is_valid_and_contains_the_defaults() {
        val list = PresetCatalog.parse(File("../presets/work_time_presets.json").readText())!!
        assertTrue(list.isNotEmpty())
        assertTrue(list.map { it.id }.containsAll(baseIds))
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

    @Test fun parses_file_with_utf8_bom_and_whitespace() {
        val text = "\uFEFF  \n" + file(preset("a"))
        assertEquals(listOf("a"), PresetCatalog.parse(text)!!.map { it.id })
        assertEquals(listOf("a"), PresetCatalog.parseOrEmpty(text).map { it.id })
    }

    private fun backupAlarm(id: Int, profile: String, rec: Recurrence, label: String = "", h: Int = 6, extra: (Alarm) -> Alarm = { it }) =
        extra(Alarm(id = id, hour = h, minute = 0, label = label, recurrence = rec, profileId = profile))

    @Test fun from_backup_preserves_biweekly_phase_and_splits_profiles() {
        val today = LocalDate.of(2026, 12, 23) // 수요일, 이번 주 월요일 = 12-21
        val thisWeek = Recurrence(type = RepeatType.WEEKLY, interval = 2, startDate = LocalDate.of(2026, 12, 22), weekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY))
        val nextWeek = thisWeek.copy(startDate = LocalDate.of(2026, 12, 29))
        val farWeek = thisWeek.copy(startDate = LocalDate.of(2027, 1, 12)) // 3주 뒤 → 위상 1
        val past = thisWeek.copy(startDate = LocalDate.of(2026, 12, 8)) // 2주 전 → 위상 0
        val original = listOf(
            backupAlarm(1, "default", thisWeek, "A"),
            backupAlarm(2, "default", nextWeek, "B"),
            backupAlarm(3, "p2", farWeek, "C"),
            backupAlarm(4, "p2", past, "D"),
            backupAlarm(5, "p2", Recurrence(type = RepeatType.DAILY), "E") { it.copy(preAlertMinutes = 10) },
            backupAlarm(6, "p2", Recurrence(), "F"),
            backupAlarm(7, "empty", Recurrence(type = RepeatType.MONTHLY_DAY), "skip"),
        )
        val backup = com.andik.wecker.data.Backup(
            alarms = original, settings = Settings(),
            profiles = listOf(AlarmProfile("default", "기본"), AlarmProfile("p2", "야간조"), AlarmProfile("empty", "빈 프로필"), AlarmProfile("none", "알람 없음")),
        )
        val presets = PresetCatalog.fromBackup(backup, today, "ab12cd34")
        assertEquals(listOf("backup-ab12cd34-default", "backup-ab12cd34-p2"), presets.map { it.id })
        assertTrue(presets.all { it.company == PresetCatalog.BACKUP_COMPANY })
        assertEquals(listOf("기본", "야간조"), presets.map { it.title })
        assertEquals("백업 파일에서 가져온 알람 2개", presets[0].description)
        val a = presets[0].alarms
        assertEquals(listOf(0, 1), a.map { it.weekOffset })
        assertEquals(setOf(1, 5), a[0].days)
        assertEquals(2, a[0].intervalWeeks)
        val b = presets[1].alarms
        assertEquals(listOf(1, 0), b.take(2).map { it.weekOffset })
        assertEquals(emptySet<Int>(), b[2].days)
        assertEquals(10, b[2].preAlertMinutes)
        assertEquals(1, b[2].intervalWeeks)
        assertEquals(4, b.size) // 월간 규칙(빈 프로필)·알람 없는 프로필은 제외, 비반복은 매일로
        // 원본 알람은 변경되지 않는다
        assertEquals(7, backup.alarms.size)
        assertEquals(LocalDate.of(2026, 12, 22), backup.alarms[0].recurrence.startDate)
        // 변환 결과를 다시 알람으로 만들면 같은 주 위상이 유지된다
        val again = PresetCatalog.toAlarms(presets[0], "x", today) { 1 }
        assertTrue(again[0].recurrence.occursOn(LocalDate.of(2026, 12, 25)))
        assertTrue(!again[1].recurrence.occursOn(LocalDate.of(2026, 12, 25)))
    }

    @Test fun from_backup_id_is_deterministic_safe_and_short() {
        val backup = com.andik.wecker.data.Backup(
            alarms = listOf(backupAlarm(1, "한글 id/with:chars" + "x".repeat(80), Recurrence(type = RepeatType.DAILY))),
            settings = Settings(),
            profiles = listOf(defaultProfile()),
        )
        val today = LocalDate.of(2026, 12, 26)
        val one = PresetCatalog.fromBackup(backup, today, "00ff00ff")
        val two = PresetCatalog.fromBackup(backup, today, "00ff00ff")
        assertEquals(one.map { it.id }, two.map { it.id })
        assertTrue(one[0].id.length <= 64)
        assertTrue(one[0].id.matches(Regex("[A-Za-z0-9_-]+")))
        assertEquals("가져온 알람", one[0].title)
    }

    @Test fun from_backup_caps_alarms_per_preset() {
        val many = (1..45).map { backupAlarm(it, "default", Recurrence(type = RepeatType.DAILY), h = it % 24) }
        val presets = PresetCatalog.fromBackup(com.andik.wecker.data.Backup(many, Settings()), LocalDate.of(2026, 12, 26), "x")
        assertEquals(PresetCatalog.MAX_ALARMS_PER_PRESET, presets[0].alarms.size)
    }

    @Test fun export_profile_round_trips_through_parse() {
        val today = LocalDate.of(2026, 12, 23)
        val biweekly = Recurrence(type = RepeatType.WEEKLY, interval = 2, startDate = LocalDate.of(2026, 12, 29), weekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY))
        val alarms = listOf(
            backupAlarm(1, "default", biweekly, "격주 알람", h = 5) { it.copy(preAlertMinutes = 5) },
            backupAlarm(2, "default", Recurrence(type = RepeatType.DAILY), "매일", h = 22),
            backupAlarm(3, "default", Recurrence(type = RepeatType.MONTHLY_DAY), "제외", h = 9),
        )
        val json = com.andik.wecker.data.PresetRepository.exportProfileAsPresetJson("야간조", alarms, today)
        assertTrue(!json.startsWith("\uFEFF"))
        val back = PresetCatalog.parse(json)!!
        assertEquals(1, back.size)
        val p = back[0]
        assertEquals("야간조", p.title)
        assertEquals(PresetCatalog.DEFAULT_COMPANY, p.company)
        assertEquals(2, p.alarms.size)
        assertEquals(PresetAlarm(5, 0, "격주 알람", 5, setOf(1, 5), 2, 1), p.alarms[0])
        assertEquals(PresetAlarm(22, 0, "매일", 0, emptySet(), 1, 0), p.alarms[1])
        // 같은 내용은 같은 id (재공유 시 덮어쓰기)
        assertEquals(p.id, PresetCatalog.parse(com.andik.wecker.data.PresetRepository.exportProfileAsPresetJson("야간조", alarms, today))!![0].id)
        // 원본 알람은 그대로
        assertEquals("default", alarms[0].profileId)
    }

    @Test fun export_without_representable_alarms_has_no_presets() {
        val json = com.andik.wecker.data.PresetRepository.exportProfileAsPresetJson(
            "월간", listOf(backupAlarm(1, "default", Recurrence(type = RepeatType.YEARLY))), LocalDate.of(2026, 12, 26),
        )
        assertEquals(emptyList<WorkPreset>(), PresetCatalog.parse(json))
    }
}
