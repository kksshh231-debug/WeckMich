package com.andik.wecker.data

import com.andik.wecker.model.SILENT_SOUND_URI
import com.andik.wecker.model.AlarmSort
import com.andik.wecker.model.parseAlarmSort
import com.andik.wecker.model.Alarm
import com.andik.wecker.model.AlarmProfile
import com.andik.wecker.model.DEFAULT_PROFILE_ID
import com.andik.wecker.model.MAX_PROFILES
import com.andik.wecker.model.MAX_PROFILE_NAME
import com.andik.wecker.model.defaultProfile
import com.andik.wecker.model.resolveActive
import com.andik.wecker.model.OVERLAY_COLOR_DEFAULT
import com.andik.wecker.model.parseThemeMode
import com.andik.wecker.model.isValidAudioOutput
import com.andik.wecker.model.isValidOverlayColor
import com.andik.wecker.model.LAST_ORDINAL
import com.andik.wecker.model.LIST_FONT_RANGE
import com.andik.wecker.model.Settings
import org.json.JSONArray
import org.json.JSONObject

/** Inhalt einer Sicherungsdatei. */
class Backup(
    val alarms: List<Alarm>,
    val settings: Settings,
    val profiles: List<AlarmProfile> = listOf(defaultProfile()),
    val activeProfileId: String = DEFAULT_PROFILE_ID,
)

/**
 * Sicherungsdatei (Profil) als JSON: `{ "backupVersion": 1, "exportedAt": "...", "alarms": [...], "settings": {...} }`.
 * Rein JVM-basiert, damit sich Lesen, Prüfen und Schreiben ohne Android testen lassen.
 */
object BackupCodec {
    const val VERSION = 1
    private const val MAX_ALARMS = 500

    fun encode(
        alarms: List<Alarm>,
        settings: Settings,
        exportedAt: String,
        profiles: List<AlarmProfile> = listOf(defaultProfile()),
        activeProfileId: String = DEFAULT_PROFILE_ID,
    ): String = JSONObject().apply {
        put("backupVersion", VERSION)
        put("profiles", JSONArray().also { arr -> profiles.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name)) } })
        put("activeProfileId", activeProfileId)
        put("exportedAt", exportedAt)
        put("alarms", JSONArray().also { arr -> alarms.forEach { arr.put(AlarmJson.toJson(it)) } })
        put("settings", JSONObject().apply {
            put("snoozeMinutes", settings.snoozeMinutes)
            put("ringMinutes", settings.ringMinutes)
            put("rampSeconds", settings.rampSeconds)
            put("flipToSnooze", settings.flipToSnooze)
            put("listTimeFontSize", settings.listTimeFontSize)
            put("bannerOnly", settings.bannerOnly)
            put("compactOverlay", settings.compactOverlay)
            put("overlayColor", settings.overlayColor)
            put("timeColorEnabled", settings.timeColorEnabled)
            put("alarmSort", settings.alarmSort.name)
            put("headsetDoubleTapDismiss", settings.headsetDoubleTapDismiss)
            put("timeColor", settings.timeColor)
            put("preAlertTimeColor", settings.preAlertTimeColor)
            put("theme_mode", settings.themeMode.key)
            put("audioOutput", settings.audioOutput)
            put("notifyWhenActive", settings.notifyWhenActive)
            settings.ringSeconds?.let { put("ringSeconds", it) }
        })
    }.toString(2)

    /**
     * Prüft die ganze Datei und jeden Wecker. Ist irgendetwas ungültig, ist das Ergebnis ein Fehler –
     * es wird dann nichts übernommen (alles oder nichts).
     */
    fun decode(raw: String): Result<Backup> = runCatching {
        val root = JSONObject(raw)
        val version = root.getInt("backupVersion")
        require(version == VERSION) { "unsupported backupVersion $version" }
        val arr = root.getJSONArray("alarms")
        require(arr.length() <= MAX_ALARMS) { "too many alarms" }
        val alarms = (0 until arr.length()).map { i -> AlarmJson.fromJson(arr.getJSONObject(i)).also(::validate) }
        require(alarms.map { it.id }.toSet().size == alarms.size) { "duplicate alarm id" }
        val so = root.getJSONObject("settings")
        val d = Settings()
        val mainTimeColor = so.strOrNull("timeColor") ?: d.timeColor
        val settings = Settings(
            snoozeMinutes = so.optInt("snoozeMinutes", d.snoozeMinutes),
            ringMinutes = so.optInt("ringMinutes", d.ringMinutes),
            rampSeconds = so.optInt("rampSeconds", d.rampSeconds),
            flipToSnooze = so.optBoolean("flipToSnooze", d.flipToSnooze),
            // Ältere Sicherungen kennen den Schlüssel nicht: dann gilt der Standardwert.
            listTimeFontSize = so.optInt("listTimeFontSize", d.listTimeFontSize),
            bannerOnly = so.optBoolean("bannerOnly", d.bannerOnly),
            compactOverlay = so.optBoolean("compactOverlay", d.compactOverlay),
            overlayColor = if (so.has("overlayColor") && !so.isNull("overlayColor")) so.getString("overlayColor") else d.overlayColor,
            // Ältere Sicherungen haben weder ringSeconds noch notifyWhenActive: dann gilt ringMinutes bzw. der Standard.
            timeColorEnabled = so.optBoolean("timeColorEnabled", d.timeColorEnabled),
            alarmSort = parseAlarmSort(so.strOrNull("alarmSort")),
            headsetDoubleTapDismiss = so.optBoolean("headsetDoubleTapDismiss", d.headsetDoubleTapDismiss),
            timeColor = mainTimeColor,
            // Ältere Sicherungen kennen den Schlüssel nicht: dann gilt timeColor.
            preAlertTimeColor = so.strOrNull("preAlertTimeColor") ?: mainTimeColor,
            audioOutput = so.strOrNull("audioOutput") ?: d.audioOutput,
            themeMode = parseThemeMode(so.strOrNull("theme_mode")),
            ringSeconds = if (so.has("ringSeconds") && !so.isNull("ringSeconds")) so.getInt("ringSeconds") else null,
            notifyWhenActive = so.optBoolean("notifyWhenActive", d.notifyWhenActive),
        )
        require(settings.snoozeMinutes in 1..24 * 60) { "invalid snoozeMinutes" }
        require(settings.ringMinutes in 0..24 * 60) { "invalid ringMinutes" }
        require(isValidOverlayColor(settings.overlayColor))
        require(isValidOverlayColor(settings.timeColor)) { "invalid timeColor" }
        require(isValidOverlayColor(settings.preAlertTimeColor)) { "invalid preAlertTimeColor" }
        require(isValidAudioOutput(settings.audioOutput)) { "invalid audioOutput" }
        require(settings.ringSeconds == null || settings.ringSeconds in 0..24 * 3600) { "invalid ringSeconds" }
        require(settings.rampSeconds in 0..24 * 3600) { "invalid rampSeconds" }
        require(settings.listTimeFontSize in LIST_FONT_RANGE) { "invalid listTimeFontSize" }
        // Ältere Sicherungen haben keine Profile: dann gibt es nur das Profil „기본“.
        val profiles = root.optJSONArray("profiles")?.let { pa ->
            (0 until pa.length()).map { i ->
                val o = pa.getJSONObject(i)
                AlarmProfile(o.getString("id"), o.getString("name").trim())
            }
        }?.takeIf { it.isNotEmpty() } ?: listOf(defaultProfile())
        require(profiles.size <= MAX_PROFILES) { "too many profiles" }
        require(profiles.map { it.id }.toSet().size == profiles.size) { "duplicate profile id" }
        require(profiles.all { it.id.isNotBlank() && it.name.isNotEmpty() && it.name.length <= MAX_PROFILE_NAME }) { "invalid profile" }
        val ids = profiles.map { it.id }.toSet()
        // Wecker mit unbekanntem Profil landen im ersten Profil.
        val fixed = alarms.map { if (it.profileId in ids) it else it.copy(profileId = profiles.first().id) }
        val active = profiles.resolveActive(if (root.has("activeProfileId")) root.optString("activeProfileId") else null)
        Backup(fixed, settings, profiles, active)
    }

    private fun validate(a: Alarm) {
        require(a.id > 0) { "invalid id ${a.id}" }
        require(a.hour in 0..23 && a.minute in 0..59) { "invalid time ${a.hour}:${a.minute}" }
        require(a.snoozeMinutes == null || a.snoozeMinutes in 1..24 * 60) { "invalid snoozeMinutes" }
        require(a.rampSeconds == null || a.rampSeconds in 0..24 * 3600) { "invalid rampSeconds" }
        val r = a.recurrence
        require(a.preAlertMinutes in 0..24 * 60) { "invalid preAlertMinutes" }
        require(r.interval in 1..1000) { "invalid interval" }
        require(r.dayOfMonth in 0..31) { "invalid dayOfMonth" }
        require(r.ordinals.isNotEmpty() && r.ordinals.all { it == LAST_ORDINAL || it in 1..4 }) { "invalid ordinals" }
    }

    /**
     * Macht einen gelesenen Wecker für dieses Gerät brauchbar: Laufzeitzustand (geplanter Zeitpunkt,
     * Schlummern, zuletzt geklungen) stammt von einem anderen Gerät und wird verworfen; ein Weckton,
     * den dieses Gerät nicht öffnen kann, fällt auf den Standard-Weckton zurück.
     */
    private fun JSONObject.strOrNull(key: String): String? = if (has(key) && !isNull(key)) getString(key) else null

    fun sanitizeForImport(a: Alarm, soundUsable: (String) -> Boolean): Alarm {
        val usable = a.ringtone == null || a.ringtone == SILENT_SOUND_URI || runCatching { soundUsable(a.ringtone) }.getOrDefault(false)
        return a.copy(
            ringtone = if (usable) a.ringtone else null,
            ringtoneName = if (usable) a.ringtoneName else null,
            scheduledAt = null,
            snoozeUntil = null,
            lastRung = null,
            lastRungZone = null,
        )
    }
}
