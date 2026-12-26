package com.andik.wecker.data

import android.content.Context
import com.andik.wecker.model.Alarm
import com.andik.wecker.model.AlarmProfile
import com.andik.wecker.model.PresetCatalog
import com.andik.wecker.model.Settings
import com.andik.wecker.model.WorkPreset
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate

/** Ergebnis einer manuellen Remote-Aktualisierung. */
sealed class RefreshOutcome {
    data class Ok(val count: Int) : RefreshOutcome()
    object NetworkError : RefreshOutcome()
    object InvalidData : RefreshOutcome()
}

/**
 * Presets aus drei Schichten: eingebaute Assets ← Remote-Cache (nur auf Wunsch geladen) ← eigene Importe.
 * Alle Funktionen blockieren und gehören auf einen Hintergrund-Thread.
 */
object PresetRepository {
    const val REMOTE_URL = "https://raw.githubusercontent.com/kksshh231-debug/WeckMich/main/presets/work_time_presets.json"
    const val SUBMIT_URL = "https://kksshh231-debug.github.io/WeckMich/submit.html"
    private const val ASSET = "presets/work_time_presets.json"
    private const val REMOTE_FILE = "remote_presets.json"
    private const val USER_FILE = "imported_presets.json"
    private const val TIMEOUT_MS = 8_000

    /** Obergrenze für vom Benutzer gewählte Dateien (Sicherungen dürfen bis 2 MB groß sein). */
    const val MAX_IMPORT_BYTES = 2 * 1024 * 1024

    fun loadAll(context: Context): List<WorkPreset> = PresetCatalog.merge(
        builtin(context), PresetCatalog.parseOrEmpty(readFile(context, REMOTE_FILE)), PresetCatalog.parseOrEmpty(readFile(context, USER_FILE)),
    )

    private fun builtin(context: Context): List<WorkPreset> = PresetCatalog.parseOrEmpty(
        runCatching { context.assets.open(ASSET).use { String(it.readBytes(), Charsets.UTF_8) } }.getOrNull(),
    )

    private fun readFile(context: Context, name: String): String? = runCatching {
        File(context.filesDir, name).takeIf { it.isFile && it.length() <= PresetCatalog.MAX_FILE_BYTES }?.readText(Charsets.UTF_8)
    }.getOrNull()

    /** Lädt die Remote-Liste; nur eine gültige, nicht leere Datei ersetzt den Cache. */
    fun refreshRemote(context: Context): RefreshOutcome {
        val text = try {
            val conn = (URL(REMOTE_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                instanceFollowRedirects = true
                requestMethod = "GET"
            }
            try {
                if (conn.responseCode != HttpURLConnection.HTTP_OK) return RefreshOutcome.NetworkError
                readLimited(conn.inputStream) ?: return RefreshOutcome.InvalidData
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            return RefreshOutcome.NetworkError
        }
        val parsed = PresetCatalog.parse(text)
        if (parsed.isNullOrEmpty()) return RefreshOutcome.InvalidData
        return if (writeAtomic(context, REMOTE_FILE, text)) RefreshOutcome.Ok(parsed.size) else RefreshOutcome.NetworkError
    }

    /**
     * Übernimmt eine vom Benutzer gewählte Preset-Datei in den eigenen Bestand. Liefert die Zahl der gültigen
     * Presets der Datei oder `null`, wenn sie unbrauchbar ist (bestehender Bestand bleibt unverändert).
     */
    fun importUser(context: Context, text: String, today: LocalDate = LocalDate.now()): Int? {
        val parsed = PresetCatalog.parse(text)?.takeIf { it.isNotEmpty() }
            ?: fromBackupText(text, today)
            ?: return null
        val merged = PresetCatalog.merge(PresetCatalog.parseOrEmpty(readFile(context, USER_FILE)), parsed)
        val json = org.json.JSONObject()
            .put("presetVersion", PresetCatalog.PRESET_VERSION)
            .put("presets", org.json.JSONArray().also { arr -> merged.forEach { arr.put(toJson(it)) } })
        return if (writeAtomic(context, USER_FILE, json.toString())) parsed.size else null
    }

    /** Zweiter Versuch: eine normale Sicherung (`backupVersion: 1`) wird in Presets umgewandelt. */
    private fun fromBackupText(text: String, today: LocalDate): List<WorkPreset>? {
        val cleaned = PresetCatalog.stripBom(text)
        val backup = BackupCodec.decode(cleaned).getOrNull() ?: return null
        return PresetCatalog.fromBackup(backup, today, hashPrefix(cleaned)).takeIf { it.isNotEmpty() }
    }

    private fun hashPrefix(text: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .take(4).joinToString("") { "%02x".format(it) }

    /**
     * Serialisiert die Wecker eines Profils als `presetVersion: 1`-Datei (UTF-8 ohne BOM), die [PresetCatalog.parse]
     * wieder liest. Die Zweiwochen-Phase bleibt wie in [PresetCatalog.fromBackup] erhalten. Ohne darstellbare Wecker
     * (z. B. nur Monatsregeln) ist `presets` leer.
     */
    fun exportProfileAsPresetJson(profileName: String, alarms: List<Alarm>, today: LocalDate = LocalDate.now()): String {
        val pid = "export"
        val backup = Backup(
            alarms = alarms.map { it.copy(profileId = pid) },
            settings = Settings(),
            profiles = listOf(AlarmProfile(pid, profileName)),
        )
        val presets = PresetCatalog.fromBackup(backup, today, "share").map {
            it.copy(id = "profile-" + hashPrefix(profileName + "|" + it.alarms.joinToString(";")), company = PresetCatalog.DEFAULT_COMPANY, description = "")
        }
        return org.json.JSONObject()
            .put("presetVersion", PresetCatalog.PRESET_VERSION)
            .put("updatedAt", today.toString())
            .put("presets", org.json.JSONArray().also { arr -> presets.forEach { arr.put(toJson(it)) } })
            .toString(2)
    }

    private fun toJson(p: WorkPreset) = org.json.JSONObject()
        .put("id", p.id).put("company", p.company).put("title", p.title).put("description", p.description)
        .put("alarms", org.json.JSONArray().also { arr ->
            p.alarms.forEach { a ->
                arr.put(
                    org.json.JSONObject().put("hour", a.hour).put("minute", a.minute).put("label", a.label)
                        .put("preAlertMinutes", a.preAlertMinutes).put("days", org.json.JSONArray(a.days.sorted()))
                        .put("intervalWeeks", a.intervalWeeks).put("weekOffset", a.weekOffset),
                )
            }
        })

    /** Liest höchstens [limit] Bytes; `null`, wenn die Quelle größer ist. */
    fun readLimited(input: java.io.InputStream, limit: Int = PresetCatalog.MAX_FILE_BYTES): String? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        input.use {
            while (true) {
                val n = it.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > limit) return null
            }
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    private fun writeAtomic(context: Context, name: String, text: String): Boolean = runCatching {
        val tmp = File(context.filesDir, "$name.tmp")
        tmp.writeText(text, Charsets.UTF_8)
        val target = File(context.filesDir, name)
        if (!tmp.renameTo(target)) { target.delete(); check(tmp.renameTo(target)) }
    }.isSuccess
}
