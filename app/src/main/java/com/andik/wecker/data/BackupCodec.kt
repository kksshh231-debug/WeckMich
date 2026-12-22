package com.andik.wecker.data

import com.andik.wecker.model.Alarm
import com.andik.wecker.model.OVERLAY_COLOR_DEFAULT
import com.andik.wecker.model.isValidAudioOutput
import com.andik.wecker.model.isValidOverlayColor
import com.andik.wecker.model.LAST_ORDINAL
import com.andik.wecker.model.LIST_FONT_RANGE
import com.andik.wecker.model.Settings
import org.json.JSONArray
import org.json.JSONObject

/** Inhalt einer Sicherungsdatei. */
class Backup(val alarms: List<Alarm>, val settings: Settings)

/**
 * Sicherungsdatei (Profil) als JSON: `{ "backupVersion": 1, "exportedAt": "...", "alarms": [...], "settings": {...} }`.
 * Rein JVM-basiert, damit sich Lesen, Prüfen und Schreiben ohne Android testen lassen.
 */
object BackupCodec {
    const val VERSION = 1
    private const val MAX_ALARMS = 500

    fun encode(alarms: List<Alarm>, settings: Settings, exportedAt: String): String = JSONObject().apply {
        put("backupVersion", VERSION)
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
            put("audioOutput", settings.audioOutput)
            settings.defaultRingtone?.let { put("defaultRingtone", it) }
            settings.defaultRingtoneName?.let { put("defaultRingtoneName", it) }
            settings.headsetRingtone?.let { put("headsetRingtone", it) }
            settings.headsetRingtoneName?.let { put("headsetRingtoneName", it) }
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
            defaultRingtone = so.strOrNull("defaultRingtone"),
            defaultRingtoneName = so.strOrNull("defaultRingtoneName"),
            headsetRingtone = so.strOrNull("headsetRingtone"),
            headsetRingtoneName = so.strOrNull("headsetRingtoneName"),
            audioOutput = so.strOrNull("audioOutput") ?: d.audioOutput,
            ringSeconds = if (so.has("ringSeconds") && !so.isNull("ringSeconds")) so.getInt("ringSeconds") else null,
            notifyWhenActive = so.optBoolean("notifyWhenActive", d.notifyWhenActive),
        )
        require(settings.snoozeMinutes in 1..24 * 60) { "invalid snoozeMinutes" }
        require(settings.ringMinutes in 0..24 * 60) { "invalid ringMinutes" }
        require(isValidOverlayColor(settings.overlayColor))
        require(isValidAudioOutput(settings.audioOutput)) { "invalid audioOutput" }
        require(settings.ringSeconds == null || settings.ringSeconds in 0..24 * 3600) { "invalid ringSeconds" }
        require(settings.rampSeconds in 0..24 * 3600) { "invalid rampSeconds" }
        require(settings.listTimeFontSize in LIST_FONT_RANGE) { "invalid listTimeFontSize" }
        Backup(alarms, settings)
    }

    private fun validate(a: Alarm) {
        require(a.id > 0) { "invalid id ${a.id}" }
        require(a.hour in 0..23 && a.minute in 0..59) { "invalid time ${a.hour}:${a.minute}" }
        require(a.snoozeMinutes == null || a.snoozeMinutes in 1..24 * 60) { "invalid snoozeMinutes" }
        require(a.rampSeconds == null || a.rampSeconds in 0..24 * 3600) { "invalid rampSeconds" }
        val r = a.recurrence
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

    /** Standard- und Kopfhörer-Ton, den dieses Gerät nicht öffnen kann, fallen auf „System-Standard“ zurück. */
    fun sanitizeSettingsForImport(s: Settings, soundUsable: (String) -> Boolean): Settings {
        fun ok(u: String?) = u == null || runCatching { soundUsable(u) }.getOrDefault(false)
        return s.copy(
            defaultRingtone = s.defaultRingtone.takeIf { ok(it) },
            defaultRingtoneName = s.defaultRingtoneName.takeIf { ok(s.defaultRingtone) },
            headsetRingtone = s.headsetRingtone.takeIf { ok(it) },
            headsetRingtoneName = s.headsetRingtoneName.takeIf { ok(s.headsetRingtone) },
        )
    }

    fun sanitizeForImport(a: Alarm, soundUsable: (String) -> Boolean): Alarm {
        val usable = a.ringtone == null || runCatching { soundUsable(a.ringtone) }.getOrDefault(false)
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
