package com.andik.wecker.model

import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Ein Wecker innerhalb eines Presets. [days] = ISO-Wochentage 1 (Mo) … 7 (So); leer = täglich. */
data class PresetAlarm(
    val hour: Int,
    val minute: Int,
    val label: String,
    val preAlertMinutes: Int,
    val days: Set<Int>,
    val intervalWeeks: Int,
    /** 0 … intervalWeeks-1: in welcher Woche des Zyklus der erste Termin liegt (0 = diese Woche). */
    val weekOffset: Int,
)

data class WorkPreset(
    val id: String,
    val company: String,
    val title: String,
    val description: String,
    val alarms: List<PresetAlarm>,
)

/**
 * Arbeitszeit-Presets: Parsen, Prüfen, Zusammenführen (eingebaut ← Remote-Cache ← Benutzer) und Filtern.
 * Reine Kotlin-Logik ohne Android-Abhängigkeit (nur org.json), damit sie sich ohne Gerät testen lässt.
 */
object PresetCatalog {
    const val PRESET_VERSION = 1
    const val DEFAULT_COMPANY = "기타"
    const val MAX_PRESETS = 300
    const val MAX_ALARMS_PER_PRESET = 100
    const val MAX_FILE_BYTES = 512 * 1024
    private const val MAX_ID = 64
    private const val MAX_TEXT = 80
    private const val MAX_DESCRIPTION = 200
    private const val MAX_LABEL = 40
    const val MAX_INTERVAL_WEEKS = 8
    const val BACKUP_COMPANY = "내 백업"
    private const val BACKUP_DEFAULT_TITLE = "가져온 알람"

    /**
     * Liest eine Preset-Datei. `null`, wenn sie als Ganzes unbrauchbar ist (kein JSON, falsche Version,
     * kein `presets`-Array); fehlerhafte Einträge und Zeiten werden einzeln übersprungen.
     */
    fun parse(text: String): List<WorkPreset>? {
        val root = runCatching { JSONObject(stripBom(text)) }.getOrNull() ?: return null
        if (root.optInt("presetVersion", -1) != PRESET_VERSION) return null
        val arr = root.optJSONArray("presets") ?: return null
        val out = LinkedHashMap<String, WorkPreset>()
        for (i in 0 until minOf(arr.length(), MAX_PRESETS)) {
            val p = parsePreset(arr.optJSONObject(i)) ?: continue
            out[p.id] = p // doppelte ID innerhalb einer Datei: der spätere Eintrag gewinnt
        }
        return out.values.toList()
    }

    /** Entfernt ein führendes UTF-8-BOM (z. B. von Windows-Editoren) und umgebende Leerzeichen. */
    fun stripBom(text: String): String = text.removePrefix("\uFEFF").trim()

    /**
     * Wandelt eine Sicherung (`backupVersion: 1`) in Presets um – je Profil eines (Profile ohne Wecker entfallen).
     * Die ID ist deterministisch (`backup-<Präfix>-<Profil>`), ein erneuter Import derselben Datei überschreibt also.
     * Wochenregeln behalten ihre Zweiwochen-Phase relativ zur Woche von [today]; tägliche und einmalige Wecker
     * werden täglich. Monats-/Jahresregeln lassen sich im Preset-Format nicht ausdrücken und werden übersprungen,
     * ebenso Probewecker.
     */
    fun fromBackup(backup: com.andik.wecker.data.Backup, today: LocalDate, sourceIdPrefix: String): List<WorkPreset> {
        val monday = today.with(DayOfWeek.MONDAY)
        val names = backup.profiles.associate { it.id to it.name }
        val byProfile = backup.alarms.filter { !it.temporary }.groupBy { it.profileId }
        val order = (backup.profiles.map { it.id } + byProfile.keys).distinct()
        return order.mapNotNull { pid ->
            val alarms = byProfile[pid].orEmpty().mapNotNull { toPresetAlarm(it, monday) }.take(MAX_ALARMS_PER_PRESET)
            if (alarms.isEmpty()) return@mapNotNull null
            val id = "backup-$sourceIdPrefix-$pid".replace(Regex("[^A-Za-z0-9_-]"), "_").take(MAX_ID)
            WorkPreset(
                id = id,
                company = BACKUP_COMPANY,
                title = (names[pid] ?: BACKUP_DEFAULT_TITLE).take(MAX_TEXT).ifBlank { BACKUP_DEFAULT_TITLE },
                description = "백업 파일에서 가져온 알람 ${alarms.size}개",
                alarms = alarms,
            )
        }
    }

    private fun toPresetAlarm(a: Alarm, monday: LocalDate): PresetAlarm? {
        val r = a.recurrence
        val pre = a.preAlertMinutes.takeIf { it in PRE_ALERT_CHOICES } ?: 0
        val label = a.label.take(MAX_LABEL)
        return when (r.type) {
            RepeatType.WEEKLY -> {
                val interval = r.interval.coerceIn(1, MAX_INTERVAL_WEEKS)
                val offset = r.startDate?.let {
                    val diff = ChronoUnit.WEEKS.between(monday, it.with(DayOfWeek.MONDAY))
                    (((diff % interval) + interval) % interval).toInt()
                } ?: 0
                PresetAlarm(a.hour, a.minute, label, pre, r.effectiveWeekdays.map { it.value }.toSet(), interval, offset)
            }
            RepeatType.DAILY, RepeatType.ONCE -> PresetAlarm(a.hour, a.minute, label, pre, emptySet(), 1, 0)
            else -> null
        }
    }

    /** Wie [parse], aber unbrauchbare Dateien liefern eine leere Liste (für zusammengeführte Schichten). */
    fun parseOrEmpty(text: String?): List<WorkPreset> = text?.let { parse(it) } ?: emptyList()

    private fun parsePreset(o: JSONObject?): WorkPreset? {
        o ?: return null
        val id = o.optStr("id")?.take(MAX_ID)?.takeIf { it.isNotBlank() } ?: return null
        val title = o.optStr("title")?.take(MAX_TEXT)?.takeIf { it.isNotBlank() } ?: return null
        val company = o.optStr("company")?.take(MAX_TEXT)?.takeIf { it.isNotBlank() } ?: DEFAULT_COMPANY
        val description = o.optStr("description")?.take(MAX_DESCRIPTION).orEmpty()
        val arr = o.optJSONArray("alarms") ?: return null
        val alarms = (0 until minOf(arr.length(), MAX_ALARMS_PER_PRESET)).mapNotNull { parseAlarm(arr.optJSONObject(it)) }
        if (alarms.isEmpty()) return null
        return WorkPreset(id, company, title, description, alarms)
    }

    private fun parseAlarm(o: JSONObject?): PresetAlarm? {
        o ?: return null
        val hour = o.optIntStrict("hour") ?: return null
        val minute = o.optIntStrict("minute") ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        val days = when (val raw = o.opt("days")) {
            null, JSONObject.NULL -> emptySet()
            is JSONArray -> (0 until raw.length()).map { raw.opt(it) as? Int ?: return null }.toSet()
            else -> return null
        }
        if (days.any { it !in 1..7 }) return null
        val interval = (o.optIntStrict("intervalWeeks") ?: 1).takeIf { it in 1..MAX_INTERVAL_WEEKS } ?: return null
        val offset = (o.optIntStrict("weekOffset") ?: 0).takeIf { it in 0 until interval } ?: return null
        val pre = (o.optIntStrict("preAlertMinutes") ?: 0).takeIf { it in PRE_ALERT_CHOICES } ?: 0
        return PresetAlarm(hour, minute, (o.optStr("label") ?: "").take(MAX_LABEL), pre, days, interval, offset)
    }

    private fun JSONObject.optStr(key: String): String? = if (has(key) && !isNull(key)) opt(key) as? String else null
    private fun JSONObject.optIntStrict(key: String): Int? = if (has(key) && !isNull(key)) opt(key) as? Int else null

    /** Schichten zusammenführen; bei gleicher ID gewinnt die spätere Schicht (Position der ersten bleibt). */
    fun merge(vararg layers: List<WorkPreset>): List<WorkPreset> {
        val out = LinkedHashMap<String, WorkPreset>()
        layers.forEach { layer -> layer.forEach { out[it.id] = it } }
        return out.values.toList()
    }

    fun companies(list: List<WorkPreset>): List<String> = list.map { it.company }.distinct().sorted()

    /** Filter nach Firma (`null` = alle) und Suchtext (Titel, Firma, Beschreibung, Wecker-Labels; ohne Groß-/Kleinschreibung). */
    fun filter(list: List<WorkPreset>, query: String, company: String?): List<WorkPreset> {
        val q = query.trim().lowercase()
        return list.filter { p ->
            (company == null || p.company == company) &&
                (q.isEmpty() || p.title.lowercase().contains(q) || p.company.lowercase().contains(q) ||
                    p.description.lowercase().contains(q) || p.alarms.any { it.label.lowercase().contains(q) })
        }
    }

    /**
     * Wandelt ein Preset in neue Wecker um (nichts Vorhandenes wird verändert). Wochenregel ab dem Montag der
     * aktuellen Woche (+ [PresetAlarm.weekOffset]); ohne Wochentage täglich.
     */
    fun toAlarms(preset: WorkPreset, profileId: String, today: LocalDate, nextId: () -> Int): List<Alarm> {
        val monday = today.with(DayOfWeek.MONDAY)
        return preset.alarms.map { a ->
            val recurrence = if (a.days.isEmpty()) {
                Recurrence(type = RepeatType.DAILY, startDate = today)
            } else {
                Recurrence(
                    type = RepeatType.WEEKLY,
                    interval = a.intervalWeeks,
                    startDate = monday.plusWeeks(a.weekOffset.toLong()),
                    weekdays = a.days.map { DayOfWeek.of(it) }.toSet(),
                )
            }
            Alarm(
                id = nextId(), hour = a.hour, minute = a.minute, label = a.label,
                recurrence = recurrence, preAlertMinutes = a.preAlertMinutes, profileId = profileId,
            )
        }
    }

    /** Alle Wecker mehrerer Presets als neue Wecker eines Profils (nichts Vorhandenes wird verändert). */
    fun toAlarms(presets: List<WorkPreset>, profileId: String, today: LocalDate, nextId: () -> Int): List<Alarm> =
        presets.flatMap { toAlarms(it, profileId, today, nextId) }

    /** Anzeigename für ein neues Profil aus einem Preset (Firma + Titel, auf Profilnamen-Länge gekürzt). */
    fun profileNameFor(preset: WorkPreset): String =
        cleanProfileName("${preset.company} ${preset.title}") ?: preset.title.take(MAX_PROFILE_NAME)
}
