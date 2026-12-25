package com.andik.wecker.data

import com.andik.wecker.model.AlarmSort
import com.andik.wecker.model.parseAlarmSort
import com.andik.wecker.model.TIME_COLOR_DEFAULT
import com.andik.wecker.model.parseThemeMode
import android.content.Context
import android.content.SharedPreferences
import com.andik.wecker.model.Alarm
import com.andik.wecker.model.AlarmProfile
import com.andik.wecker.model.DEFAULT_PROFILE_ID
import com.andik.wecker.model.defaultProfile
import com.andik.wecker.model.resolveActive
import com.andik.wecker.model.withAdded
import com.andik.wecker.model.withDeleted
import com.andik.wecker.model.withRenamed
import com.andik.wecker.model.AUDIO_OUTPUT_SYSTEM
import com.andik.wecker.model.OVERLAY_COLOR_DEFAULT
import com.andik.wecker.model.isValidAudioOutput
import com.andik.wecker.model.isValidOverlayColor
import com.andik.wecker.model.LIST_FONT_RANGE
import com.andik.wecker.model.PauseUnit
import com.andik.wecker.model.withEnabled
import com.andik.wecker.model.Recurrence
import com.andik.wecker.model.RepeatType
import com.andik.wecker.model.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate

/** Hält Wecker und Einstellungen im Speicher und schreibt sie als JSON in die SharedPreferences. */
object AlarmStore {
    private lateinit var prefs: SharedPreferences
    private val _alarms = MutableStateFlow<List<Alarm>>(emptyList())
    private val _settings = MutableStateFlow(Settings())
    val alarms: StateFlow<List<Alarm>> = _alarms.asStateFlow()
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    private val _profiles = MutableStateFlow(listOf(defaultProfile()))
    private val _activeProfileId = MutableStateFlow(DEFAULT_PROFILE_ID)
    val profiles: StateFlow<List<AlarmProfile>> = _profiles.asStateFlow()
    val activeProfileId: StateFlow<String> = _activeProfileId.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        com.andik.wecker.model.Format.init(context)
        if (::prefs.isInitialized) return
        // Geräteverschlüsselter Speicher: lesbar schon vor dem ersten Entsperren nach einem Neustart,
        // damit Wecker auch nach einem nächtlichen System-Update klingeln.
        prefs = context.applicationContext.createDeviceProtectedStorageContext()
            .getSharedPreferences("wecker", Context.MODE_PRIVATE)
        load()
    }

    /** Für Unit-Tests: lädt den Speicher aus beliebigen Preferences, auch mehrfach. */
    @Synchronized
    internal fun initForTest(preferences: SharedPreferences) {
        prefs = preferences
        loadProblem = false
        _writeFailed.value = false
        load()
    }

    private fun load() {
        val raw = prefs.getString("alarms", "[]") ?: "[]"
        unreadableIds = prefs.getStringSet("unreadableIds", emptySet()).orEmpty().mapNotNull { it.toIntOrNull() }.toSet()
        val arr = runCatching { JSONArray(raw) }.getOrNull()
        // Fehlerhafte Daten werden gesichert und in der App gemeldet (siehe [loadProblem]); geplante
        // Auslösungen klingeln dann trotzdem (AlarmReceiver), statt still verworfen zu werden.
        if (arr == null) loadProblem = true
        if (arr == null) {
            // Unlesbare Daten nicht beim nächsten Speichern stillschweigend überschreiben, sondern sichern.
            prefs.edit().putString("alarms_unlesbar_${System.currentTimeMillis()}", raw).commit()
        }
        val lostIds = mutableSetOf<Int>()
        _alarms.value = arr?.let { a ->
            // Einzelne kaputte Einträge überspringen statt alle Wecker zu verlieren – ihre IDs werden
            // gemerkt, damit noch geplante Auslösungen weiter klingeln (siehe AlarmReceiver).
            (0 until a.length()).mapNotNull { i ->
                runCatching { AlarmJson.fromJson(a.getJSONObject(i)) }.getOrNull().also {
                    if (it == null) {
                        loadProblem = true
                        runCatching { a.getJSONObject(i).optInt("id", -1) }.getOrNull()?.takeIf { id -> id >= 0 }?.let(lostIds::add)
                    }
                }
            }
        } ?: emptyList()
        if (loadProblem) {
            if (arr != null) prefs.edit().putString("alarms_unlesbar_${System.currentTimeMillis()}", raw).commit()
            unreadableIds = unreadableIds + lostIds
            prefs.edit().putStringSet("unreadableIds", unreadableIds.map { it.toString() }.toSet()).commit()
        }
        loadProfiles()
        maxIdEver = maxOf(prefs.getInt("maxIdEver", 0), _alarms.value.maxOfOrNull { it.id } ?: 0, unreadableIds.maxOrNull() ?: 0)
        val mainTimeColor = prefs.getString("timeColor", null)?.takeIf { isValidOverlayColor(it) } ?: TIME_COLOR_DEFAULT
        _settings.value = Settings(
            snoozeMinutes = prefs.getInt("snoozeMinutes", 10),
            ringMinutes = prefs.getInt("ringMinutes", 10),
            rampSeconds = prefs.getInt("rampSeconds", 0),
            flipToSnooze = prefs.getBoolean("flipToSnooze", true),
            listTimeFontSize = prefs.getInt("listTimeFontSize", Settings().listTimeFontSize).coerceIn(LIST_FONT_RANGE),
            bannerOnly = prefs.getBoolean("bannerOnly", false),
            compactOverlay = prefs.getBoolean("compactOverlay", true),
            overlayColor = prefs.getString("overlayColor", null)?.takeIf { isValidOverlayColor(it) } ?: OVERLAY_COLOR_DEFAULT,
            timeColorEnabled = prefs.getBoolean("timeColorEnabled", false),
            alarmSort = parseAlarmSort(prefs.getString("alarmSort", null)),
            headsetDoubleTapDismiss = prefs.getBoolean("headsetDoubleTapDismiss", true),
            timeColor = mainTimeColor,
            // Ältere Stände kennen den Schlüssel nicht: dann gilt die Zeitfarbe des Hauptweckers.
            preAlertTimeColor = prefs.getString("preAlertTimeColor", null)?.takeIf { isValidOverlayColor(it) } ?: mainTimeColor,
            themeMode = parseThemeMode(prefs.getString("theme_mode", null)),
            audioOutput = prefs.getString("audioOutput", null)?.takeIf { isValidAudioOutput(it) } ?: AUDIO_OUTPUT_SYSTEM,
            ringSeconds = prefs.getInt("ringSeconds", -1).takeIf { it >= 0 },
            notifyWhenActive = prefs.getBoolean("notifyWhenActive", true),
        )
    }

    private fun loadProfiles() {
        val loaded = runCatching {
            val arr = JSONArray(prefs.getString("profiles", null) ?: "[]")
            (0 until arr.length()).map { i -> arr.getJSONObject(i).let { AlarmProfile(it.getString("id"), it.getString("name")) } }
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: listOf(defaultProfile())
        _profiles.value = loaded
        _activeProfileId.value = loaded.resolveActive(prefs.getString("activeProfileId", null))
        // Wecker mit unbekanntem Profil (z. B. nach einem Fehler) gehören zum ersten Profil.
        val ids = loaded.map { it.id }.toSet()
        if (_alarms.value.any { it.profileId !in ids }) {
            _alarms.value = _alarms.value.map { if (it.profileId in ids) it else it.copy(profileId = loaded.first().id) }
        }
    }

    private fun profilesJson(list: List<AlarmProfile>): String =
        JSONArray().also { arr -> list.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name)) } }.toString()

    fun newProfileId(): String = "p" + java.util.UUID.randomUUID().toString().replace("-", "").take(8)

    /** Legt ein Profil an und wählt es aus; null bei ungültigem Namen oder zu vielen Profilen. */
    @Synchronized
    fun addProfile(name: String, id: String = newProfileId()): AlarmProfile? {
        val list = _profiles.value.withAdded(name, id) ?: return null
        _profiles.value = list
        _activeProfileId.value = id
        prefs.edit().putString("profiles", profilesJson(list)).putString("activeProfileId", id).commit()
        return list.last()
    }

    @Synchronized
    fun renameProfile(id: String, newName: String): Boolean {
        val list = _profiles.value.withRenamed(id, newName) ?: return false
        _profiles.value = list
        prefs.edit().putString("profiles", profilesJson(list)).commit()
        return true
    }

    /**
     * Entfernt ein Profil samt seinen Weckern (die System-Planung muss vorher abgemeldet sein, siehe
     * [com.andik.wecker.alarm.Alarms.deleteProfile]). Das letzte Profil bleibt immer erhalten.
     */
    @Synchronized
    fun deleteProfile(id: String): Boolean {
        val list = _profiles.value.withDeleted(id) ?: return false
        persist(_alarms.value.filterNot { it.profileId == id })
        _profiles.value = list
        val active = list.resolveActive(_activeProfileId.value.takeIf { it != id })
        _activeProfileId.value = active
        prefs.edit().putString("profiles", profilesJson(list)).putString("activeProfileId", active).commit()
        return true
    }

    @Synchronized
    fun selectProfile(id: String) {
        if (_profiles.value.none { it.id == id }) return
        _activeProfileId.value = id
        prefs.edit().putString("activeProfileId", id).apply()
    }

    /** Gespeicherte Wecker waren (teilweise) unlesbar. */
    @Volatile var loadProblem = false
        private set

    /** IDs von Weckern, die beim Laden unlesbar waren (dauerhaft gemerkt). */
    @Volatile var unreadableIds: Set<Int> = emptySet()
        private set

    /** Höchste je vergebene ID – neue Wecker bekommen nie die ID eines alten, noch geplanten. */
    private var maxIdEver = 0

    /** Letzter Schreibversuch fehlgeschlagen (z. B. Speicher voll) – die App zeigt einen Hinweis. */
    private val _writeFailed = MutableStateFlow(false)
    val writeFailed: StateFlow<Boolean> = _writeFailed.asStateFlow()

    fun get(id: Int): Alarm? = _alarms.value.firstOrNull { it.id == id }

    @Synchronized
    fun nextId(): Int {
        maxIdEver = maxOf(maxIdEver, _alarms.value.maxOfOrNull { it.id } ?: 0) + 1
        prefs.edit().putInt("maxIdEver", maxIdEver).commit()
        return maxIdEver
    }

    @Synchronized
    fun upsert(alarm: Alarm) {
        val list = _alarms.value.toMutableList()
        val i = list.indexOfFirst { it.id == alarm.id }
        if (i >= 0) list[i] = alarm else list += alarm
        persist(list)
    }

    @Synchronized
    fun replaceAll(list: List<Alarm>) = persist(list)

    @Synchronized
    fun delete(id: Int) = persist(_alarms.value.filterNot { it.id == id })

    fun snoozeMinutesFor(alarm: Alarm?): Int = alarm?.snoozeMinutes ?: _settings.value.snoozeMinutes

    fun rampSecondsFor(alarm: Alarm): Int = alarm.rampSeconds ?: _settings.value.rampSeconds

    fun updateSettings(s: Settings) {
        _settings.value = s
        prefs.edit()
            .putInt("snoozeMinutes", s.snoozeMinutes)
            .putInt("ringMinutes", s.ringMinutes)
            .putInt("rampSeconds", s.rampSeconds)
            .putBoolean("flipToSnooze", s.flipToSnooze)
            .putInt("listTimeFontSize", s.listTimeFontSize)
            .putBoolean("bannerOnly", s.bannerOnly)
            .putBoolean("compactOverlay", s.compactOverlay)
            .putString("overlayColor", s.overlayColor)
                        .putBoolean("timeColorEnabled", s.timeColorEnabled)
            .putString("alarmSort", s.alarmSort.name)
            .putBoolean("headsetDoubleTapDismiss", s.headsetDoubleTapDismiss)
            .putString("timeColor", s.timeColor)
            .putString("preAlertTimeColor", s.preAlertTimeColor)
            .putString("audioOutput", s.audioOutput)
            .putString("theme_mode", s.themeMode.key)
            .putBoolean("notifyWhenActive", s.notifyWhenActive)
            .let { e -> if (s.ringSeconds != null) e.putInt("ringSeconds", s.ringSeconds) else e.remove("ringSeconds") }
            .apply()
    }

    private fun persist(list: List<Alarm>) {
        val sorted = list.sortedWith(compareBy({ it.hour }, { it.minute }, { it.id }))
        if (sorted == _alarms.value && !_writeFailed.value) return // nichts geändert – nicht schreiben
        _alarms.value = sorted
        val arr = JSONArray()
        sorted.forEach { arr.put(AlarmJson.toJson(it)) }
        // commit statt apply: Empfänger laufen nur kurz, die Änderung muss sicher auf der Platte landen.
        _writeFailed.value = !prefs.edit().putString("alarms", arr.toString()).commit()
    }

    private const val ALL_SWITCH_KEY = "allSwitchSavedIds"

    /** Merkt sich, welche Wecker vor „Alle aus“ an waren („1,2,5“). Leere Mengen werden nicht gespeichert. */
    @Synchronized
    fun saveAllSwitchSnapshot(ids: Set<Int>) {
        if (ids.isEmpty()) return
        prefs.edit().putString(ALL_SWITCH_KEY, ids.sorted().joinToString(",")).apply()
    }

    /** Liefert den gemerkten Stand und löscht ihn; `null`, wenn keiner gespeichert ist. */
    @Synchronized
    fun consumeAllSwitchSnapshot(): Set<Int>? {
        val raw = prefs.getString(ALL_SWITCH_KEY, null) ?: return null
        prefs.edit().remove(ALL_SWITCH_KEY).apply()
        return raw.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
    }

    /**
     * Berechnet, welche Wecker beim Umschalten von „Alle“ zu speichern sind (Probewecker bleiben außen vor).
     * Ausschalten merkt sich die bisher eingeschalteten; Einschalten stellt genau diese wieder her –
     * gibt es keinen passenden Stand, werden alle eingeschaltet.
     */
    @Synchronized
    fun planAllEnabled(enable: Boolean): List<Alarm> {
        val real = _alarms.value.filterNot { it.temporary }
        if (!enable) {
            saveAllSwitchSnapshot(real.filter { it.enabled }.map { it.id }.toSet())
            return real.map { it.withEnabled(false) }
        }
        val restore = consumeAllSwitchSnapshot()?.takeIf { saved -> real.any { it.id in saved } }
        return real.filter { restore == null || it.id in restore }.map { it.withEnabled(true) }
    }

    /** Alle Wecker (ohne Probewecker) und Einstellungen als Sicherungs-JSON. */
    fun exportBackupJson(): String = BackupCodec.encode(
        _alarms.value.filterNot { it.temporary },
        _settings.value,
        java.time.Instant.now().toString(),
        _profiles.value,
        _activeProfileId.value,
    )

    /**
     * Ersetzt Wecker und Einstellungen durch den Inhalt einer Sicherung und liefert die Zahl der
     * übernommenen Wecker. Zuerst wird alles geprüft; bei jedem Fehler bleiben die bisherigen Daten
     * unberührt. Das System-Scheduling übernimmt [com.andik.wecker.alarm.Alarms.importBackup].
     * [soundUsable] sagt, ob dieses Gerät einen Weckton öffnen kann – sonst gilt der Standard-Weckton.
     */
    @Synchronized
    fun importBackupJson(raw: String, soundUsable: (String) -> Boolean = { true }): Result<Int> {
        val backup = BackupCodec.decode(raw).getOrElse { return Result.failure(it) }
        val imported = backup.alarms.filterNot { it.temporary }
            .map { BackupCodec.sanitizeForImport(it, soundUsable) }
            .sortedWith(compareBy({ it.hour }, { it.minute }, { it.id }))
        val arr = JSONArray()
        imported.forEach { arr.put(AlarmJson.toJson(it)) }
        val newMax = maxOf(maxIdEver, imported.maxOfOrNull { it.id } ?: 0)
        val s = backup.settings
        // Ein einziger commit: Wecker und Einstellungen werden zusammen oder gar nicht übernommen.
        val ok = prefs.edit()
            .putString("alarms", arr.toString())
            .putString("profiles", profilesJson(backup.profiles))
            .putString("activeProfileId", backup.activeProfileId)
            .putInt("maxIdEver", newMax)
            .putStringSet("unreadableIds", emptySet())
            .putInt("snoozeMinutes", s.snoozeMinutes)
            .putInt("ringMinutes", s.ringMinutes)
            .putInt("rampSeconds", s.rampSeconds)
            .putBoolean("flipToSnooze", s.flipToSnooze)
            .putInt("listTimeFontSize", s.listTimeFontSize)
            .putBoolean("bannerOnly", s.bannerOnly)
            .putBoolean("compactOverlay", s.compactOverlay)
            .putString("overlayColor", s.overlayColor)
                        .putBoolean("timeColorEnabled", s.timeColorEnabled)
            .putString("alarmSort", s.alarmSort.name)
            .putBoolean("headsetDoubleTapDismiss", s.headsetDoubleTapDismiss)
            .putString("timeColor", s.timeColor)
            .putString("preAlertTimeColor", s.preAlertTimeColor)
            .putString("audioOutput", s.audioOutput)
            .putString("theme_mode", s.themeMode.key)
            .putBoolean("notifyWhenActive", s.notifyWhenActive)
            .let { e -> if (s.ringSeconds != null) e.putInt("ringSeconds", s.ringSeconds) else e.remove("ringSeconds") }
            .commit()
        if (!ok) {
            _writeFailed.value = true
            return Result.failure(java.io.IOException("write failed"))
        }
        maxIdEver = newMax
        unreadableIds = emptySet()
        loadProblem = false
        _alarms.value = imported
        _settings.value = s
        _profiles.value = backup.profiles
        _activeProfileId.value = backup.activeProfileId
        _writeFailed.value = false
        return Result.success(imported.size)
    }
}
