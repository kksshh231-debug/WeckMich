package com.andik.wecker.data

import com.andik.wecker.model.PresetCatalog
import com.andik.wecker.model.WorkPreset
import com.andik.wecker.model.cleanProfileName
import org.json.JSONObject
import java.time.LocalDate

/** Art einer vom Benutzer gewählten JSON-Datei beim gemeinsamen „Importieren“. */
enum class ImportKind { PRESET, BACKUP, UNKNOWN }

/** Schritte des gemeinsamen Import-Ablaufs. */
enum class ImportStep { NONE, WHAT, WHERE, CONFIRM_RESTORE }

/**
 * Erkennt Preset-Dateien (`presetVersion: 1`) und Sicherungen (`backupVersion: 1`) und liefert daraus die Wecker-Zeiten
 * als Presets. Reine Logik ohne Android-Abhängigkeit, damit sie sich ohne Gerät testen lässt.
 */
object ImportSource {
    const val MAX_BYTES = 2 * 1024 * 1024
    const val DEFAULT_PROFILE_NAME = "가져온 알람"

    fun detect(raw: String): ImportKind {
        val text = PresetCatalog.stripBom(raw)
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return ImportKind.UNKNOWN
        return when {
            root.has("presetVersion") ->
                if (PresetCatalog.parse(text).isNullOrEmpty()) ImportKind.UNKNOWN else ImportKind.PRESET
            root.has("backupVersion") ->
                if (BackupCodec.decode(text).isSuccess) ImportKind.BACKUP else ImportKind.UNKNOWN
            else -> ImportKind.UNKNOWN
        }
    }

    /** Erster Dialog nach dem Dateiwahl: Preset → „Wohin?“, Sicherung → „Was importieren?“, sonst Fehler. */
    fun firstStep(kind: ImportKind): ImportStep = when (kind) {
        ImportKind.PRESET -> ImportStep.WHERE
        ImportKind.BACKUP -> ImportStep.WHAT
        ImportKind.UNKNOWN -> ImportStep.NONE
    }

    /** Nach „Was importieren?“: nur Zeiten → „Wohin?“, alles → bestehende Wiederherstellung mit Bestätigung. */
    fun afterWhat(alarmsOnly: Boolean): ImportStep = if (alarmsOnly) ImportStep.WHERE else ImportStep.CONFIRM_RESTORE

    /** Nur die Wecker-Zeiten der Datei (ohne App-Einstellungen); leer, wenn nichts übernommen werden kann. */
    fun alarmPresets(raw: String, today: LocalDate = LocalDate.now()): List<WorkPreset> {
        val text = PresetCatalog.stripBom(raw)
        return when (detect(text)) {
            ImportKind.PRESET -> PresetCatalog.parse(text).orEmpty()
            ImportKind.BACKUP -> BackupCodec.decode(text).getOrNull()
                ?.let { PresetCatalog.fromBackup(it, today, "import") }.orEmpty()
            ImportKind.UNKNOWN -> emptyList()
        }
    }

    /** Name für ein neues Profil: Titel bei genau einem Preset, sonst ein allgemeiner Name. */
    fun suggestedProfileName(presets: List<WorkPreset>): String =
        presets.singleOrNull()?.let { cleanProfileName(it.title) } ?: DEFAULT_PROFILE_NAME
}
