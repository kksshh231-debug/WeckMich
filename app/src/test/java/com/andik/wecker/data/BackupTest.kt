package com.andik.wecker.data

import com.andik.wecker.model.SILENT_SOUND_URI
import com.andik.wecker.model.AlarmSort
import android.content.SharedPreferences
import com.andik.wecker.model.Alarm
import com.andik.wecker.model.AlarmProfile
import com.andik.wecker.model.LAST_ORDINAL
import com.andik.wecker.model.LIST_FONT_CHOICES
import com.andik.wecker.model.PauseUnit
import com.andik.wecker.model.Recurrence
import com.andik.wecker.model.RepeatType
import com.andik.wecker.model.AppThemeMode
import com.andik.wecker.model.Settings
import com.andik.wecker.model.listCardVerticalPaddingDp
import com.andik.wecker.model.listItemSpacingDp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** In-Memory-Ersatz für SharedPreferences, damit der echte AlarmStore ohne Android getestet wird. */
internal class FakePrefs : SharedPreferences {
    val map = mutableMapOf<String, Any?>()
    override fun getAll(): MutableMap<String, *> = map.toMutableMap()
    override fun getString(key: String?, defValue: String?) = map[key] as String? ?: defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = (map[key] as Set<String>?)?.toMutableSet() ?: defValues
    override fun getInt(key: String?, defValue: Int) = map[key] as Int? ?: defValue
    override fun getLong(key: String?, defValue: Long) = map[key] as Long? ?: defValue
    override fun getFloat(key: String?, defValue: Float) = map[key] as Float? ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean) = map[key] as Boolean? ?: defValue
    override fun contains(key: String?) = map.containsKey(key)
    override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val pending = mutableMapOf<String, Any?>()
        override fun putString(key: String, value: String?): SharedPreferences.Editor { pending[key] = value; return this }
        override fun putStringSet(key: String, values: MutableSet<String>?): SharedPreferences.Editor { pending[key] = values?.toSet(); return this }
        override fun putInt(key: String, value: Int): SharedPreferences.Editor { pending[key] = value; return this }
        override fun putLong(key: String, value: Long): SharedPreferences.Editor { pending[key] = value; return this }
        override fun putFloat(key: String, value: Float): SharedPreferences.Editor { pending[key] = value; return this }
        override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor { pending[key] = value; return this }
        override fun remove(key: String): SharedPreferences.Editor { pending[key] = null; return this }
        override fun clear(): SharedPreferences.Editor { map.clear(); return this }
        override fun commit(): Boolean { map.putAll(pending); return true }
        override fun apply() { commit() }
    }
}

class BackupTest {
    private val monday7 = Alarm(
        id = 3, hour = 7, minute = 30, label = "Arbeit",
        recurrence = Recurrence(RepeatType.WEEKLY, interval = 2, startDate = LocalDate.of(2026, 10, 5), weekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY)),
        ringtone = "file:///data/sounds/abc", ringtoneName = "Mein Ton", snoozeMinutes = 5, rampSeconds = 30, vibrate = false,
        pausedUntil = LocalDate.of(2027, 1, 10), lastPauseAmount = 3, lastPauseUnit = PauseUnit.MONTHS,
    )
    private val monthly = Alarm(
        id = 8, hour = 6, minute = 0,
        recurrence = Recurrence(RepeatType.MONTHLY_WEEKDAY, startDate = LocalDate.of(2026, 10, 1), weekdays = setOf(DayOfWeek.FRIDAY),
            ordinals = setOf(1, LAST_ORDINAL), endDate = LocalDate.of(2027, 12, 31)),
    )
    private val disabled = Alarm(id = 9, hour = 23, minute = 59, enabled = false)
    private val settings = Settings(snoozeMinutes = 15, ringMinutes = 0, rampSeconds = 60, flipToSnooze = false, listTimeFontSize = 30, bannerOnly = true)

    @Before fun fresh() = AlarmStore.initForTest(FakePrefs())

    private fun seed() {
        AlarmStore.updateSettings(settings)
        listOf(monday7, monthly, disabled).forEach(AlarmStore::upsert)
    }

    @Test fun codec_roundtrip_keeps_every_field() {
        val json = BackupCodec.encode(listOf(monday7, monthly, disabled), settings, "2026-12-19T00:00:00Z")
        val root = JSONObject(json)
        assertEquals(1, root.getInt("backupVersion"))
        assertEquals("2026-12-19T00:00:00Z", root.getString("exportedAt"))
        val back = BackupCodec.decode(json).getOrThrow()
        assertEquals(listOf(monday7, monthly, disabled), back.alarms)
        assertEquals(settings, back.settings)
    }

    @Test fun store_roundtrip_export_then_import_on_another_device() {
        seed()
        AlarmStore.upsert(Alarm(id = 50, hour = 1, minute = 1, temporary = true)) // Probewecker gehören nicht in die Sicherung
        val json = AlarmStore.exportBackupJson()

        val other = FakePrefs()
        AlarmStore.initForTest(other)
        AlarmStore.upsert(Alarm(id = 1, hour = 12, minute = 0, label = "alt"))
        val result = AlarmStore.importBackupJson(json)

        assertEquals(3, result.getOrThrow())
        assertEquals(listOf(monthly, monday7, disabled).sortedWith(compareBy({ it.hour }, { it.minute }, { it.id })), AlarmStore.alarms.value)
        assertEquals(settings, AlarmStore.settings.value)

        // Dauerhaft gespeichert: ein Neustart (erneutes Laden) liefert dasselbe.
        AlarmStore.initForTest(other)
        assertEquals(listOf(monthly.id, monday7.id, disabled.id), AlarmStore.alarms.value.map { it.id })
        assertEquals(settings, AlarmStore.settings.value)
        assertTrue(!AlarmStore.loadProblem)
    }

    @Test fun import_drops_runtime_state_of_the_other_device() {
        val running = monday7.copy(scheduledAt = 1L, snoozeUntil = 2L, lastRung = LocalDateTime.of(2026, 10, 5, 7, 30), lastRungZone = "Europe/Berlin")
        val json = BackupCodec.encode(listOf(running), settings, "x")
        AlarmStore.importBackupJson(json).getOrThrow()
        val a = AlarmStore.alarms.value.single()
        assertNull(a.scheduledAt); assertNull(a.snoozeUntil); assertNull(a.lastRung); assertNull(a.lastRungZone)
        assertEquals(monday7, a)
    }

    @Test fun unreachable_sound_falls_back_to_default_without_breaking_the_alarm() {
        val json = BackupCodec.encode(listOf(monday7, monthly), settings, "x")
        AlarmStore.importBackupJson(json) { false }.getOrThrow()
        val a = AlarmStore.get(monday7.id)!!
        assertNull(a.ringtone); assertNull(a.ringtoneName)
        assertEquals(monday7.copy(ringtone = null, ringtoneName = null), a)

        AlarmStore.initForTest(FakePrefs())
        AlarmStore.importBackupJson(json) { it.startsWith("file:") }.getOrThrow()
        assertEquals("file:///data/sounds/abc", AlarmStore.get(monday7.id)!!.ringtone)

        // Wirft die Prüfung selbst, gilt der Ton als nicht nutzbar.
        AlarmStore.initForTest(FakePrefs())
        AlarmStore.importBackupJson(json) { error("boom") }.getOrThrow()
        assertNull(AlarmStore.get(monday7.id)!!.ringtone)
    }

    private fun validJson() = BackupCodec.encode(listOf(monday7, monthly), settings, "x")

    private fun broken(): Map<String, String> {
        val valid = JSONObject(validJson())
        fun mutate(f: (JSONObject) -> Unit) = JSONObject(valid.toString()).also(f).toString()
        return mapOf(
            "empty" to "",
            "not json" to "das ist kein JSON",
            "truncated" to validJson().dropLast(20),
            "json array" to "[]",
            "no version" to mutate { it.remove("backupVersion") },
            "future version" to mutate { it.put("backupVersion", 2) },
            "no alarms" to mutate { it.remove("alarms") },
            "no settings" to mutate { it.remove("settings") },
            "alarms not array" to mutate { it.put("alarms", "x") },
            "alarm without id" to mutate { it.getJSONArray("alarms").getJSONObject(1).remove("id") },
            "hour out of range" to mutate { it.getJSONArray("alarms").getJSONObject(1).put("hour", 25) },
            "minute out of range" to mutate { it.getJSONArray("alarms").getJSONObject(0).put("minute", -1) },
            "bad date" to mutate { it.getJSONArray("alarms").getJSONObject(1).getJSONObject("recurrence").put("start", "gestern") },
            "bad weekday" to mutate { it.getJSONArray("alarms").getJSONObject(0).getJSONObject("recurrence").put("weekdays", org.json.JSONArray(listOf(9))) },
            "duplicate id" to mutate { it.getJSONArray("alarms").getJSONObject(1).put("id", monday7.id) },
            "alarm is not an object" to mutate { it.getJSONArray("alarms").put(1, "x") },
            "invalid setting" to mutate { it.getJSONObject("settings").put("snoozeMinutes", 0) },
            "negative ringSeconds" to mutate { it.getJSONObject("settings").put("ringSeconds", -1) },
            "huge ringSeconds" to mutate { it.getJSONObject("settings").put("ringSeconds", 90_000) },
            "font size too small" to mutate { it.getJSONObject("settings").put("listTimeFontSize", 23) },
            "font size too large" to mutate { it.getJSONObject("settings").put("listTimeFontSize", 65) },
        )
    }

    @Test fun broken_files_are_rejected_and_existing_data_stays_untouched() {
        val prefs = FakePrefs()
        AlarmStore.initForTest(prefs)
        seed()
        val alarmsBefore = AlarmStore.alarms.value
        val settingsBefore = AlarmStore.settings.value
        val storedBefore = prefs.map.toMap()

        for ((name, raw) in broken()) {
            assertTrue("$name must be rejected", AlarmStore.importBackupJson(raw).isFailure)
            assertEquals(name, alarmsBefore, AlarmStore.alarms.value)
            assertEquals(name, settingsBefore, AlarmStore.settings.value)
            assertEquals(name, storedBefore, prefs.map)
        }
        // Nach den Fehlversuchen lässt sich eine gültige Datei weiterhin importieren.
        assertEquals(2, AlarmStore.importBackupJson(validJson()).getOrThrow())
    }

    @Test fun list_font_size_survives_export_and_import() {
        for (size in listOf(24, 30, 40, 52, 64)) {
            AlarmStore.updateSettings(Settings(listTimeFontSize = size))
            val json = AlarmStore.exportBackupJson()
            assertEquals(size, JSONObject(json).getJSONObject("settings").getInt("listTimeFontSize"))
            AlarmStore.updateSettings(Settings(listTimeFontSize = 52))
            AlarmStore.importBackupJson(json).getOrThrow()
            assertEquals(size, AlarmStore.settings.value.listTimeFontSize)
        }
    }

    @Test fun backup_without_font_size_key_uses_default() {
        val old = JSONObject(validJson()).also { it.getJSONObject("settings").remove("listTimeFontSize") }.toString()
        assertEquals(52, BackupCodec.decode(old).getOrThrow().settings.listTimeFontSize)
        AlarmStore.updateSettings(Settings(listTimeFontSize = 30))
        AlarmStore.importBackupJson(old).getOrThrow()
        assertEquals(52, AlarmStore.settings.value.listTimeFontSize)
    }

    @Test fun pre_alert_time_color_round_trips_in_backup() {
        val s = Settings(timeColor = "#10B981", preAlertTimeColor = "#EF4444")
        val json = BackupCodec.encode(listOf(monday7), s, "x")
        val back = BackupCodec.decode(json).getOrThrow().settings
        assertEquals("#10B981", back.timeColor)
        assertEquals("#EF4444", back.preAlertTimeColor)
    }

    @Test fun backup_without_pre_alert_time_color_falls_back_to_time_color() {
        val json = BackupCodec.encode(listOf(monday7), Settings(timeColor = "#F59E0B"), "x")
        val old = JSONObject(json).also { it.getJSONObject("settings").remove("preAlertTimeColor") }.toString()
        assertEquals("#F59E0B", BackupCodec.decode(old).getOrThrow().settings.preAlertTimeColor)
    }

    @Test fun invalid_pre_alert_time_color_is_rejected() {
        val bad = JSONObject(validJson()).also { it.getJSONObject("settings").put("preAlertTimeColor", "red") }.toString()
        assertTrue(BackupCodec.decode(bad).isFailure)
    }

    @Test fun pre_alert_time_color_is_persisted_and_falls_back_to_time_color() {
        val prefs = FakePrefs()
        AlarmStore.initForTest(prefs)
        AlarmStore.updateSettings(Settings(timeColor = "#10B981", preAlertTimeColor = "#EF4444"))
        AlarmStore.initForTest(prefs)
        assertEquals("#EF4444", AlarmStore.settings.value.preAlertTimeColor)
        prefs.map.remove("preAlertTimeColor")
        AlarmStore.initForTest(prefs)
        assertEquals("#10B981", AlarmStore.settings.value.preAlertTimeColor)
    }

    @Test fun theme_mode_round_trips_in_backup() {
        AppThemeMode.entries.forEach { mode ->
            val json = BackupCodec.encode(listOf(monday7), Settings(themeMode = mode), "x")
            assertEquals(mode.key, JSONObject(json).getJSONObject("settings").getString("theme_mode"))
            assertEquals(mode, BackupCodec.decode(json).getOrThrow().settings.themeMode)
        }
    }

    @Test fun backup_without_or_with_unknown_theme_mode_falls_back_to_system() {
        val old = JSONObject(validJson()).also { it.getJSONObject("settings").remove("theme_mode") }.toString()
        assertEquals(AppThemeMode.SYSTEM, BackupCodec.decode(old).getOrThrow().settings.themeMode)
        val odd = JSONObject(validJson()).also { it.getJSONObject("settings").put("theme_mode", "neon") }.toString()
        assertEquals(AppThemeMode.SYSTEM, BackupCodec.decode(odd).getOrThrow().settings.themeMode)
    }

    @Test fun theme_mode_is_persisted_and_unknown_value_falls_back() {
        val prefs = FakePrefs()
        AlarmStore.initForTest(prefs)
        assertEquals(AppThemeMode.SYSTEM, AlarmStore.settings.value.themeMode)
        AlarmStore.updateSettings(Settings(themeMode = AppThemeMode.AMOLED))
        AlarmStore.initForTest(prefs)
        assertEquals(AppThemeMode.AMOLED, AlarmStore.settings.value.themeMode)
        prefs.map["theme_mode"] = "bogus"
        AlarmStore.initForTest(prefs)
        assertEquals(AppThemeMode.SYSTEM, AlarmStore.settings.value.themeMode)
    }

    @Test fun stored_font_size_is_persisted_and_clamped_on_load() {
        val prefs = FakePrefs()
        AlarmStore.initForTest(prefs)
        AlarmStore.updateSettings(Settings(listTimeFontSize = 40))
        AlarmStore.initForTest(prefs)
        assertEquals(40, AlarmStore.settings.value.listTimeFontSize)
        prefs.map["listTimeFontSize"] = 500
        AlarmStore.initForTest(prefs)
        assertEquals(64, AlarmStore.settings.value.listTimeFontSize)
    }

    @Test fun card_padding_and_spacing_follow_font_size() {
        assertEquals(listOf(8, 11, 14), LIST_FONT_CHOICES.map(::listCardVerticalPaddingDp))
        assertEquals(listOf(6, 8, 10), LIST_FONT_CHOICES.map(::listItemSpacingDp))
        assertEquals(8, listCardVerticalPaddingDp(36))
        assertEquals(52, Settings().listTimeFontSize)
    }

    @Test fun banner_only_survives_export_and_import() {
        for (value in listOf(true, false)) {
            AlarmStore.updateSettings(Settings(bannerOnly = value))
            val json = AlarmStore.exportBackupJson()
            assertEquals(value, JSONObject(json).getJSONObject("settings").getBoolean("bannerOnly"))
            AlarmStore.updateSettings(Settings(bannerOnly = !value))
            AlarmStore.importBackupJson(json).getOrThrow()
            assertEquals(value, AlarmStore.settings.value.bannerOnly)
        }
    }

    @Test fun backup_without_banner_key_defaults_to_full_screen() {
        val old = JSONObject(validJson()).also { it.getJSONObject("settings").remove("bannerOnly") }.toString()
        assertEquals(false, BackupCodec.decode(old).getOrThrow().settings.bannerOnly)
        AlarmStore.updateSettings(Settings(bannerOnly = true))
        AlarmStore.importBackupJson(old).getOrThrow()
        assertEquals(false, AlarmStore.settings.value.bannerOnly)
    }

    @Test fun banner_only_is_persisted_across_reload() {
        val prefs = FakePrefs()
        AlarmStore.initForTest(prefs)
        assertEquals(false, AlarmStore.settings.value.bannerOnly)
        AlarmStore.updateSettings(Settings(bannerOnly = true))
        AlarmStore.initForTest(prefs)
        assertEquals(true, AlarmStore.settings.value.bannerOnly)
    }

    @Test fun ring_seconds_and_notify_when_active_roundtrip() {
        val custom = Settings(ringMinutes = 1, ringSeconds = 30, notifyWhenActive = false)
        AlarmStore.updateSettings(custom)
        val json = AlarmStore.exportBackupJson()
        assertEquals(30, JSONObject(json).getJSONObject("settings").getInt("ringSeconds"))
        assertEquals(false, JSONObject(json).getJSONObject("settings").getBoolean("notifyWhenActive"))
        AlarmStore.updateSettings(Settings())
        AlarmStore.importBackupJson(json).getOrThrow()
        assertEquals(custom, AlarmStore.settings.value)
        assertEquals(30, AlarmStore.settings.value.effectiveRingSeconds)
    }

    @Test fun old_backup_without_new_keys_is_compatible() {
        val old = JSONObject(validJson()).also {
            it.getJSONObject("settings").remove("ringSeconds")
            it.getJSONObject("settings").remove("notifyWhenActive")
            it.getJSONObject("settings").put("ringMinutes", 15)
        }.toString()
        val s = BackupCodec.decode(old).getOrThrow().settings
        assertNull(s.ringSeconds)
        assertEquals(900, s.effectiveRingSeconds)
        assertEquals(true, s.notifyWhenActive)
        AlarmStore.updateSettings(Settings(ringSeconds = 5, notifyWhenActive = false))
        AlarmStore.importBackupJson(old).getOrThrow()
        assertNull(AlarmStore.settings.value.ringSeconds)
        assertEquals(900, AlarmStore.settings.value.effectiveRingSeconds)
        assertEquals(true, AlarmStore.settings.value.notifyWhenActive)
    }

    @Test fun ring_seconds_persist_and_can_be_cleared() {
        val prefs = FakePrefs()
        AlarmStore.initForTest(prefs)
        assertNull(AlarmStore.settings.value.ringSeconds)
        AlarmStore.updateSettings(Settings().withRingSeconds(3))
        AlarmStore.initForTest(prefs)
        assertEquals(3, AlarmStore.settings.value.ringSeconds)
        assertEquals(true, AlarmStore.settings.value.notifyWhenActive)
        AlarmStore.updateSettings(Settings(ringSeconds = null, notifyWhenActive = false))
        AlarmStore.initForTest(prefs)
        assertNull(AlarmStore.settings.value.ringSeconds)
        assertEquals(false, AlarmStore.settings.value.notifyWhenActive)
    }

    @Test fun compact_overlay_defaults_true_and_roundtrips() {
        assertEquals(true, Settings().compactOverlay)
        AlarmStore.updateSettings(Settings(compactOverlay = false))
        val json = AlarmStore.exportBackupJson()
        assertEquals(false, JSONObject(json).getJSONObject("settings").getBoolean("compactOverlay"))
        AlarmStore.updateSettings(Settings())
        AlarmStore.importBackupJson(json).getOrThrow()
        assertEquals(false, AlarmStore.settings.value.compactOverlay)
    }

    @Test fun old_backup_without_compact_overlay_defaults_true() {
        val old = JSONObject(validJson()).also { it.getJSONObject("settings").remove("compactOverlay") }.toString()
        assertEquals(true, BackupCodec.decode(old).getOrThrow().settings.compactOverlay)
        AlarmStore.updateSettings(Settings(compactOverlay = false))
        AlarmStore.importBackupJson(old).getOrThrow()
        assertEquals(true, AlarmStore.settings.value.compactOverlay)
    }

    @Test fun compact_overlay_persists() {
        val prefs = FakePrefs()
        AlarmStore.initForTest(prefs)
        assertEquals(true, AlarmStore.settings.value.compactOverlay)
        AlarmStore.updateSettings(Settings(compactOverlay = false))
        AlarmStore.initForTest(prefs)
        assertEquals(false, AlarmStore.settings.value.compactOverlay)
    }

    @Test fun overlay_color_default_and_roundtrip() {
        assertEquals("#E8202124", Settings().overlayColor)
        AlarmStore.updateSettings(Settings(overlayColor = "#EE065F46"))
        val json = AlarmStore.exportBackupJson()
        assertEquals("#EE065F46", JSONObject(json).getJSONObject("settings").getString("overlayColor"))
        AlarmStore.updateSettings(Settings())
        AlarmStore.importBackupJson(json).getOrThrow()
        assertEquals("#EE065F46", AlarmStore.settings.value.overlayColor)
    }

    @Test fun old_backup_without_overlay_color_uses_default() {
        val old = JSONObject(validJson()).also { it.getJSONObject("settings").remove("overlayColor") }.toString()
        assertEquals("#E8202124", BackupCodec.decode(old).getOrThrow().settings.overlayColor)
        AlarmStore.updateSettings(Settings(overlayColor = "#EE881337"))
        AlarmStore.importBackupJson(old).getOrThrow()
        assertEquals("#E8202124", AlarmStore.settings.value.overlayColor)
    }

    @Test fun invalid_overlay_color_in_backup_is_rejected() {
        val bad = JSONObject(validJson()).also { it.getJSONObject("settings").put("overlayColor", "red") }.toString()
        assertTrue(BackupCodec.decode(bad).isFailure)
    }

    @Test fun overlay_color_persists_and_bad_stored_value_falls_back() {
        val prefs = FakePrefs()
        AlarmStore.initForTest(prefs)
        AlarmStore.updateSettings(Settings(overlayColor = "#EE334155"))
        AlarmStore.initForTest(prefs)
        assertEquals("#EE334155", AlarmStore.settings.value.overlayColor)
        prefs.edit().putString("overlayColor", "garbage").apply()
        AlarmStore.initForTest(prefs)
        assertEquals("#E8202124", AlarmStore.settings.value.overlayColor)
    }

    @Test fun audio_output_default_roundtrip_and_old_backup() {
        assertEquals("system", Settings().audioOutput)
        AlarmStore.updateSettings(Settings(audioOutput = "headset_only"))
        val json = AlarmStore.exportBackupJson()
        AlarmStore.updateSettings(Settings())
        AlarmStore.importBackupJson(json).getOrThrow()
        assertEquals("headset_only", AlarmStore.settings.value.audioOutput)
        val old = JSONObject(validJson()).also { it.getJSONObject("settings").remove("audioOutput") }.toString()
        AlarmStore.importBackupJson(old).getOrThrow()
        assertEquals("system", AlarmStore.settings.value.audioOutput)
    }

    @Test fun removed_ringtone_keys_in_old_backup_are_ignored() {
        val old = JSONObject(validJson()).also {
            it.getJSONObject("settings")
                .put("defaultRingtone", "content://x/1").put("defaultRingtoneName", "A")
                .put("headsetRingtone", "content://x/2").put("headsetRingtoneName", "B")
        }.toString()
        val decoded = BackupCodec.decode(old).getOrThrow().settings
        assertEquals("system", decoded.audioOutput)
        AlarmStore.updateSettings(Settings(audioOutput = "headset_only"))
        AlarmStore.importBackupJson(old).getOrThrow()
        assertEquals("system", AlarmStore.settings.value.audioOutput)
        assertFalse(AlarmStore.exportBackupJson().contains("headsetRingtone"))
    }

    @Test fun bad_audio_output_is_rejected() {
        val bad = JSONObject(validJson()).also { it.getJSONObject("settings").put("audioOutput", "loud") }.toString()
        assertTrue(BackupCodec.decode(bad).isFailure)
    }

    @Test fun audio_output_persists_and_bad_stored_value_falls_back() {
        val prefs = FakePrefs()
        AlarmStore.initForTest(prefs)
        AlarmStore.updateSettings(Settings(audioOutput = "headset_only"))
        AlarmStore.initForTest(prefs)
        assertEquals("headset_only", AlarmStore.settings.value.audioOutput)
        prefs.edit().putString("audioOutput", "x").apply()
        AlarmStore.initForTest(prefs)
        assertEquals("system", AlarmStore.settings.value.audioOutput)
    }

    @Test fun pre_alert_and_profile_defaults_for_old_alarm_json() {
        val o = AlarmJson.toJson(monday7).also { it.remove("preAlertMinutes"); it.remove("profileId") }
        val a = AlarmJson.fromJson(o)
        assertEquals(0, a.preAlertMinutes)
        assertEquals("default", a.profileId)
        val b = AlarmJson.fromJson(AlarmJson.toJson(monday7.copy(preAlertMinutes = 15, profileId = "p1")))
        assertEquals(15, b.preAlertMinutes)
        assertEquals("p1", b.profileId)
    }

    @Test fun old_backup_without_profiles_restores_default_profile() {
        val old = JSONObject(validJson()).also { o ->
            o.remove("profiles"); o.remove("activeProfileId")
            val arr = o.getJSONArray("alarms")
            for (i in 0 until arr.length()) arr.getJSONObject(i).remove("profileId").also { arr.getJSONObject(i).remove("preAlertMinutes") }
        }.toString()
        val b = BackupCodec.decode(old).getOrThrow()
        assertEquals(listOf(AlarmProfile("default", "기본")), b.profiles)
        assertEquals("default", b.activeProfileId)
        assertTrue(b.alarms.all { it.profileId == "default" && it.preAlertMinutes == 0 })
        AlarmStore.addProfile("Extra", "px")
        AlarmStore.importBackupJson(old).getOrThrow()
        assertEquals(listOf("default"), AlarmStore.profiles.value.map { it.id })
        assertEquals("default", AlarmStore.activeProfileId.value)
    }

    @Test fun profiles_and_pre_alert_roundtrip_in_backup() {
        val profiles = listOf(AlarmProfile("default", "기본"), AlarmProfile("p1", "회사"))
        val json = BackupCodec.encode(listOf(monday7.copy(preAlertMinutes = 10, profileId = "p1")), settings, "x", profiles, "p1")
        val b = BackupCodec.decode(json).getOrThrow()
        assertEquals(profiles, b.profiles)
        assertEquals("p1", b.activeProfileId)
        assertEquals(10, b.alarms.single().preAlertMinutes)
        assertEquals("p1", b.alarms.single().profileId)
    }

    @Test fun backup_with_unknown_profile_references_is_repaired_and_bad_data_rejected() {
        val json = BackupCodec.encode(listOf(monday7.copy(profileId = "ghost")), settings, "x", listOf(AlarmProfile("a", "A")), "zzz")
        val b = BackupCodec.decode(json).getOrThrow()
        assertEquals("a", b.alarms.single().profileId)
        assertEquals("a", b.activeProfileId)
        val dup = JSONObject(json).also { it.getJSONArray("profiles").put(JSONObject().put("id", "a").put("name", "B")) }.toString()
        assertTrue(BackupCodec.decode(dup).isFailure)
        val badPre = JSONObject(validJson()).also { it.getJSONArray("alarms").getJSONObject(0).put("preAlertMinutes", -5) }.toString()
        assertTrue(BackupCodec.decode(badPre).isFailure)
    }

    @Test fun store_profile_add_rename_delete_select() {
        val prefs = FakePrefs()
        AlarmStore.initForTest(prefs)
        assertEquals(listOf("default"), AlarmStore.profiles.value.map { it.id })
        val p = AlarmStore.addProfile("  회사  ", "p1")!!
        assertEquals("회사", p.name)
        assertEquals("p1", AlarmStore.activeProfileId.value)
        assertNull(AlarmStore.addProfile("   ", "p2"))
        assertNull(AlarmStore.addProfile("dup", "p1"))
        assertTrue(AlarmStore.renameProfile("p1", "직장"))
        assertEquals(false, AlarmStore.renameProfile("nope", "x"))
        AlarmStore.upsert(monday7.copy(id = 1, profileId = "p1"))
        AlarmStore.upsert(monday7.copy(id = 2, profileId = "default"))
        AlarmStore.initForTest(prefs) // persisted
        assertEquals(listOf("기본", "직장"), AlarmStore.profiles.value.map { it.name })
        assertEquals("p1", AlarmStore.activeProfileId.value)
        AlarmStore.selectProfile("default")
        assertEquals("default", AlarmStore.activeProfileId.value)
        AlarmStore.selectProfile("ghost")
        assertEquals("default", AlarmStore.activeProfileId.value)
        AlarmStore.selectProfile("p1")
        assertTrue(AlarmStore.deleteProfile("p1"))
        assertEquals(listOf(2), AlarmStore.alarms.value.map { it.id })
        assertEquals("default", AlarmStore.activeProfileId.value)
        assertEquals(false, AlarmStore.deleteProfile("default")) // last one stays
        assertEquals(1, AlarmStore.profiles.value.size)
    }

    @Test fun time_color_defaults_roundtrip_and_old_backup() {
        assertEquals(false, Settings().timeColorEnabled)
        assertEquals("#3B82F6", Settings().timeColor)
        AlarmStore.updateSettings(Settings(timeColorEnabled = true, timeColor = "#EF4444"))
        val json = AlarmStore.exportBackupJson()
        assertEquals(true, JSONObject(json).getJSONObject("settings").getBoolean("timeColorEnabled"))
        AlarmStore.updateSettings(Settings())
        AlarmStore.importBackupJson(json).getOrThrow()
        assertEquals(true, AlarmStore.settings.value.timeColorEnabled)
        assertEquals("#EF4444", AlarmStore.settings.value.timeColor)
        val old = JSONObject(validJson()).also { o -> o.getJSONObject("settings").remove("timeColorEnabled"); o.getJSONObject("settings").remove("timeColor") }.toString()
        AlarmStore.importBackupJson(old).getOrThrow()
        assertEquals(false, AlarmStore.settings.value.timeColorEnabled)
        assertEquals("#3B82F6", AlarmStore.settings.value.timeColor)
    }

    @Test fun invalid_time_color_in_backup_rejected_and_bad_stored_value_falls_back() {
        val bad = JSONObject(validJson()).also { it.getJSONObject("settings").put("timeColor", "blue") }.toString()
        assertTrue(BackupCodec.decode(bad).isFailure)
        val prefs = FakePrefs()
        AlarmStore.initForTest(prefs)
        AlarmStore.updateSettings(Settings(timeColorEnabled = true, timeColor = "#10B981"))
        AlarmStore.initForTest(prefs)
        assertEquals("#10B981", AlarmStore.settings.value.timeColor)
        prefs.edit().putString("timeColor", "junk").apply()
        AlarmStore.initForTest(prefs)
        assertEquals("#3B82F6", AlarmStore.settings.value.timeColor)
    }

    @Test fun headset_double_tap_default_roundtrip_and_old_backup() {
        assertEquals(true, Settings().headsetDoubleTapDismiss)
        AlarmStore.updateSettings(Settings(headsetDoubleTapDismiss = false))
        val json = AlarmStore.exportBackupJson()
        assertEquals(false, JSONObject(json).getJSONObject("settings").getBoolean("headsetDoubleTapDismiss"))
        AlarmStore.updateSettings(Settings())
        AlarmStore.importBackupJson(json).getOrThrow()
        assertEquals(false, AlarmStore.settings.value.headsetDoubleTapDismiss)
        val old = JSONObject(validJson()).also { it.getJSONObject("settings").remove("headsetDoubleTapDismiss") }.toString()
        AlarmStore.importBackupJson(old).getOrThrow()
        assertEquals(true, AlarmStore.settings.value.headsetDoubleTapDismiss)
    }

    @Test fun headset_double_tap_persists() {
        val prefs = FakePrefs()
        AlarmStore.initForTest(prefs)
        assertEquals(true, AlarmStore.settings.value.headsetDoubleTapDismiss)
        AlarmStore.updateSettings(Settings(headsetDoubleTapDismiss = false))
        AlarmStore.initForTest(prefs)
        assertEquals(false, AlarmStore.settings.value.headsetDoubleTapDismiss)
    }

    @Test fun alarm_sort_default_roundtrip_and_old_backup() {
        assertEquals(AlarmSort.DATE, Settings().alarmSort)
        AlarmStore.updateSettings(Settings(alarmSort = AlarmSort.NAME))
        val json = AlarmStore.exportBackupJson()
        assertEquals("NAME", JSONObject(json).getJSONObject("settings").getString("alarmSort"))
        AlarmStore.updateSettings(Settings())
        AlarmStore.importBackupJson(json).getOrThrow()
        assertEquals(AlarmSort.NAME, AlarmStore.settings.value.alarmSort)
        val old = JSONObject(validJson()).also { it.getJSONObject("settings").remove("alarmSort") }.toString()
        AlarmStore.importBackupJson(old).getOrThrow()
        assertEquals(AlarmSort.DATE, AlarmStore.settings.value.alarmSort)
        val odd = JSONObject(validJson()).also { it.getJSONObject("settings").put("alarmSort", "WHATEVER") }.toString()
        assertEquals(AlarmSort.DATE, BackupCodec.decode(odd).getOrThrow().settings.alarmSort)
        // Altes „TIME“ (vor ko28) wird zu DATE
        val legacy = JSONObject(validJson()).also { it.getJSONObject("settings").put("alarmSort", "TIME") }.toString()
        assertEquals(AlarmSort.DATE, BackupCodec.decode(legacy).getOrThrow().settings.alarmSort)
    }

    @Test fun alarm_sort_persists_and_unknown_value_falls_back() {
        val prefs = FakePrefs()
        AlarmStore.initForTest(prefs)
        AlarmStore.updateSettings(Settings(alarmSort = AlarmSort.DATE))
        AlarmStore.initForTest(prefs)
        assertEquals(AlarmSort.DATE, AlarmStore.settings.value.alarmSort)
        prefs.edit().putString("alarmSort", "junk").apply()
        AlarmStore.initForTest(prefs)
        assertEquals(AlarmSort.DATE, AlarmStore.settings.value.alarmSort)
        prefs.edit().putString("alarmSort", "TIME").apply()
        AlarmStore.initForTest(prefs)
        assertEquals(AlarmSort.DATE, AlarmStore.settings.value.alarmSort)
    }

    @Test fun silent_sound_survives_backup_roundtrip_and_import_sanitizing() {
        assertEquals("silent", SILENT_SOUND_URI)
        val a = monday7.copy(ringtone = SILENT_SOUND_URI, ringtoneName = "없음")
        val json = BackupCodec.encode(listOf(a), settings, "x")
        val decoded = BackupCodec.decode(json).getOrThrow().alarms.single()
        assertEquals(SILENT_SOUND_URI, decoded.ringtone)
        // Ein nicht lesbarer Ton fällt auf null zurück – „Keiner“ aber bleibt erhalten.
        assertEquals(SILENT_SOUND_URI, BackupCodec.sanitizeForImport(decoded) { false }.ringtone)
        assertNull(BackupCodec.sanitizeForImport(monday7.copy(ringtone = "content://gone"), { false }).ringtone)
    }
}
