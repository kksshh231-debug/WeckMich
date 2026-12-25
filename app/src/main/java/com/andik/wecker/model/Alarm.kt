package com.andik.wecker.model

import com.andik.wecker.R
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

data class Alarm(
    val id: Int,
    val hour: Int,
    val minute: Int,
    val enabled: Boolean = true,
    val label: String = "",
    val recurrence: Recurrence = Recurrence(),
    /** Weckton-URI; `null` = Standard-Weckton des Systems. */
    val ringtone: String? = null,
    /** Anzeigename des Wecktons. */
    val ringtoneName: String? = null,
    val vibrate: Boolean = true,
    /** Schlummerdauer dieses Weckers in Minuten; `null` = Standard aus den Einstellungen. */
    val snoozeMinutes: Int? = null,
    /** Sekunden bis zur vollen Lautstärke für diesen Wecker; `null` = Standard, 0 = sofort laut. */
    val rampSeconds: Int? = null,
    /** Epoch-Millis, bis zu denen der Wecker schlummert; `null` = kein Schlummern aktiv. */
    val snoozeUntil: Long? = null,
    /** Probewecker: wird nach dem Klingeln automatisch gelöscht. */
    val temporary: Boolean = false,
    /** Zuletzt beim System geplanter Klingelzeitpunkt (Epoch-Millis), um verpasste Wecker zu erkennen. */
    val scheduledAt: Long? = null,
    /** Ausgesetzt: erster Tag, an dem der Wecker wieder klingeln darf; `null` = nicht pausiert.
     * Nur für wiederholende Wecker – Termine davor werden übersprungen. */
    val pausedUntil: LocalDate? = null,
    /** Zuletzt im Aussetzen-Dialog gewählte Dauer – der Dialog startet beim nächsten Mal damit. */
    val lastPauseAmount: Int = 2,
    val lastPauseUnit: PauseUnit = PauseUnit.WEEKS,
    /** Ortszeit des zuletzt geklungenen regulären Termins – wird nie erneut geplant. */
    val lastRung: LocalDateTime? = null,
    /** Zeitzone, in der [lastRung] galt; in einer anderen Zone wird er ignoriert. */
    val lastRungZone: String? = null,
    /** Minuten vor dem Klingeln für eine stille Vorab-Benachrichtigung; 0 = aus. */
    val preAlertMinutes: Int = 0,
    /** Profil, zu dem der Wecker gehört. */
    val profileId: String = DEFAULT_PROFILE_ID,
) {
    val time: LocalTime get() = LocalTime.of(hour, minute)

    /** Pausiert am Tag [today]? (Eine abgelaufene Pause zählt nicht mehr.) */
    fun isPaused(today: LocalDate): Boolean =
        recurrence.isRepeating && pausedUntil != null && pausedUntil.isAfter(today)

    /** Erster Tag nach dem [count]-ten kommenden Termin – eine Pause bis dahin lässt genau die
     * nächsten [count] Termine ausfallen. Gibt es weniger Termine, ab dem Tag nach dem letzten. */
    fun resumeAfterSkipping(count: Int, now: LocalDateTime): LocalDate {
        var from = now
        var last: LocalDateTime? = null
        repeat(count) {
            val next = recurrence.nextOccurrence(time, from) ?: return@repeat
            last = next
            from = next
        }
        return (last?.toLocalDate() ?: now.toLocalDate()).plusDays(1)
    }

    /** Termine der Regel nach [now], die vor [resume] liegen – also durch eine Pause bis
     * ausschließlich [resume] ausfallen würden. Höchstens [limit] Stück. */
    fun occurrencesSkippedBy(resume: LocalDate, now: LocalDateTime, limit: Int = 1000): List<LocalDateTime> {
        val result = mutableListOf<LocalDateTime>()
        var from = now
        while (result.size < limit) {
            val next = recurrence.nextOccurrence(time, from) ?: break
            if (!next.toLocalDate().isBefore(resume)) break
            result += next
            from = next
        }
        return result
    }

    /**
     * Nächster regulärer Klingelzeitpunkt als Instant, echt nach [now] und nie für einen Termin bis
     * einschließlich [lastRung] (Ortszeit des zuletzt geklungenen Termins).
     *
     * Bei der Zeitumstellung im Herbst gibt es die Uhrzeiten zwischen 02:00 und 03:00 zweimal;
     * `LocalDateTime.atZone` nimmt dann die erste (Sommerzeit). Hatte ein Wecker um 02:30 schon
     * geklingelt, lag dieser Zeitpunkt in der zweiten Runde in der Vergangenheit – der AlarmManager
     * löste sofort aus, die Neuplanung fand wieder denselben Zeitpunkt: eine Klingelschleife bis
     * 02:30 Winterzeit. [lastRung] verhindert das (und ein zweites Klingeln um 02:30 Winterzeit),
     * und ein Termin, dessen erste Variante schon vorbei ist, bekommt die spätere.
     */
    fun nextRegularInstant(
        now: Instant,
        zone: ZoneId,
        lastRung: LocalDateTime? = null,
        lastRungZone: String? = zone.id,
    ): Instant? {
        val nowLocal = LocalDateTime.ofInstant(now, zone)
        // lastRung zählt nur in derselben Zone und höchstens etwas über jetzt hinaus (doppelte Stunde
        // im Herbst): Nach einem Zeitzonenwechsel nach Westen oder einer zurückgestellten Uhr fielen
        // sonst Termine bis zum alten lastRung still aus.
        val relevant = lastRung?.takeIf {
            (lastRungZone == null || lastRungZone == zone.id) &&
                it.isAfter(nowLocal) && !it.isAfter(nowLocal.plusHours(LAST_RUNG_HORIZON_HOURS))
        }
        var after = relevant ?: nowLocal
        repeat(4) {
            val local = nextRegularOccurrence(after) ?: return null
            val zoned = local.atZone(zone)
            if (zoned.toInstant().isAfter(now)) return zoned.toInstant()
            val later = zoned.withLaterOffsetAtOverlap().toInstant()
            if (later.isAfter(now)) return later
            after = local
        }
        return null
    }

    /** Nächster regulärer Termin nach [now] – ohne Schlummern, mit Berücksichtigung einer Pause. */
    fun nextRegularOccurrence(now: LocalDateTime): LocalDateTime? {
        if (!enabled) return null
        val resume = pausedUntil?.takeIf { isPaused(now.toLocalDate()) }?.atStartOfDay()
        // nextOccurrence liefert Termine echt nach "after" – eine Sekunde vor Mitternacht des
        // Wiederbeginn-Tags lässt auch einen Wecker um 00:00 an diesem Tag zu.
        val after = if (resume != null && resume.isAfter(now)) resume.minusSeconds(1) else now
        return recurrence.nextOccurrence(time, after)
    }

    /**
     * Zustand nach einem verpassten Klingeln (Gerät war aus): `this`, wenn nichts verpasst wurde,
     * sonst ein bereinigter Wecker – einmalige Wecker gehen aus, Schlummern verfällt – oder `null`,
     * wenn ein Probewecker verpasst wurde und gelöscht werden kann.
     */
    fun afterMissed(now: Long): Alarm? {
        val at = scheduledAt ?: return this
        if (at > now - MISSED_GRACE_MILLIS) return this
        if (temporary) return null
        return copy(
            enabled = enabled && recurrence.isRepeating,
            snoozeUntil = null,
            scheduledAt = null,
        )
    }

    companion object {
        private const val LAST_RUNG_HORIZON_HOURS = 2L

        /** Ein Wecker gilt erst als verpasst, wenn sein Zeitpunkt länger als das zurückliegt. */
        const val MISSED_GRACE_MILLIS = 60_000L
    }
}

/** [label] ist die Plural-Ressource für die Einheit („Woche“/„Wochen“). */
enum class PauseUnit(val label: Int, val max: Int) {
    DAYS(R.plurals.unit_days, 365),
    WEEKS(R.plurals.unit_weeks, 52),
    MONTHS(R.plurals.unit_months, 24),
    /** Die nächsten n Termine auslassen – kein Kalenderzeitraum, siehe [Alarm.resumeAfterSkipping]. */
    OCCURRENCES(R.plurals.unit_occurrences, 99);

    /** Wiederbeginn für einen Kalenderzeitraum ab [from]; nicht für [OCCURRENCES]. */
    fun plus(from: LocalDate, amount: Int): LocalDate = when (this) {
        DAYS -> from.plusDays(amount.toLong())
        WEEKS -> from.plusWeeks(amount.toLong())
        MONTHS -> from.plusMonths(amount.toLong())
        OCCURRENCES -> error("OCCURRENCES hat keinen festen Zeitraum")
    }
}

val SNOOZE_CHOICES = listOf(1, 3, 5, 10, 15, 20, 30, 45, 60)
val RAMP_CHOICES = listOf(0, 15, 30, 60, 120, 300)

data class Settings(
    val snoozeMinutes: Int = 10,
    /** Nach so vielen Minuten verstummt ein klingelnder Wecker von selbst; 0 = nie. */
    val ringMinutes: Int = 10,
    /** Sekunden, über die die Lautstärke ansteigt; 0 = sofort volle Lautstärke. */
    val rampSeconds: Int = 0,
    /** Display nach unten drehen schlummert einen klingelnden Wecker. */
    val flipToSnooze: Boolean = true,
    /** Schriftgröße (sp) der Uhrzeit in den Karten der Weckerliste. */
    val listTimeFontSize: Int = 52,
    /** Nur Banner-Benachrichtigung statt Vollbild: Tippen auf den Banner beendet den Wecker. */
    val bannerOnly: Boolean = false,
    /** true: kleine einzeilige Pille, false: große Karte (Overlay-Popup). */
    val compactOverlay: Boolean = true,
    /** Hintergrundfarbe des Overlay-Popups als #RRGGBB oder #AARRGGBB. */
    val overlayColor: String = OVERLAY_COLOR_DEFAULT,
    /** Reihenfolge der Liste auf dem Hauptbildschirm (nur Anzeige, gespeichert wird weiter nach Uhrzeit). */
    val alarmSort: AlarmSort = AlarmSort.DATE,
    /** Beim Klingeln: Doppeltipp auf die Kopfhörer-Taste (oder „nächster Titel“) beendet den Wecker. */
    val headsetDoubleTapDismiss: Boolean = true,
    /** Aktive Wecker in der Liste mit [timeColor] hervorheben (aus = Theme-Farbe). */
    val timeColorEnabled: Boolean = false,
    val timeColor: String = TIME_COLOR_DEFAULT,
    /** Zeitfarbe in Popup/Pille/Klingelschirm der Vorab-Meldung; ältere Stände übernehmen [timeColor]. */
    val preAlertTimeColor: String = TIME_COLOR_DEFAULT,
    /** Bildschirmthema der App (Standard: System folgen). */
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    /** [AUDIO_OUTPUT_SYSTEM] oder [AUDIO_OUTPUT_HEADSET_ONLY]. */
    val audioOutput: String = AUDIO_OUTPUT_SYSTEM,
    /** Klingeldauer in Sekunden; `null` = nicht gesetzt, dann gilt [ringMinutes] (ältere Daten und Sicherungen). 0 = bis zum Beenden. */
    val ringSeconds: Int? = null,
    /** Aus: Läuft das Handy gerade (Bildschirm an, entsperrt), klingelt der Wecker nicht. */
    val notifyWhenActive: Boolean = true,
) {
    /** Wirksame Klingeldauer in Sekunden (0 = bis zum Beenden). */
    val effectiveRingSeconds: Int get() = ringSeconds ?: (ringMinutes * 60)

    /** Setzt die Dauer in Sekunden und hält [ringMinutes] annähernd mit, damit ältere Versionen etwas Sinnvolles lesen. */
    fun withRingSeconds(seconds: Int): Settings =
        copy(ringSeconds = seconds, ringMinutes = if (seconds == 0) 0 else (seconds + 59) / 60)
}

/** Wählbare Klingeldauern in Sekunden; 0 = bis zum Beenden. */
val RING_SECONDS_CHOICES = listOf(1, 3, 5, 10, 15, 30, 60, 300, 600, 900, 1200, 1800, 0)

/** Längste Dauer des Lauterwerdens: höchstens die halbe Klingeldauer, sonst verstummt der Wecker, bevor er hörbar wird. */
fun maxRampSeconds(ringSeconds: Int): Int = if (ringSeconds > 0) ringSeconds / 2 else Int.MAX_VALUE

/**
 * Soll dieser Wecker still übersprungen werden? Nur wenn „Alarm bei Handynutzung“ aus ist, das Handy
 * gerade benutzt wird (Bildschirm an und entsperrt) und es kein Probewecker ist.
 */
fun shouldSkipRing(alarm: Alarm, settings: Settings, interactive: Boolean, keyguardLocked: Boolean): Boolean =
    !settings.notifyWhenActive && !alarm.temporary && interactive && !keyguardLocked

/** Ein einmaliger Wecker mit festem, schon vergangenem Datum würde beim Wiedereinschalten nie
 * klingeln – das Datum wird dann verworfen (nächstes Vorkommen der Uhrzeit, wie bei der Android-Uhr). */
fun Alarm.rearmed(): Alarm {
    val r = recurrence
    val stale = r.type == RepeatType.ONCE && r.startDate != null &&
        r.nextOccurrence(time, java.time.LocalDateTime.now()) == null
    return if (stale) copy(recurrence = r.copy(startDate = null)) else this
}

/** Schaltet einen Wecker ein oder aus (wie der Schalter in der Karte): Schlummern endet, beim Einschalten
 * wird ein vergangenes Einmal-Datum verworfen. */
fun Alarm.withEnabled(enable: Boolean): Alarm =
    copy(enabled = enable, snoozeUntil = null, temporary = false).let { if (enable) it.rearmed() else it }

/** Alle richtigen Wecker (ohne Probewecker) ein- oder ausschalten. */
fun List<Alarm>.withAllEnabled(enable: Boolean): List<Alarm> = map { if (it.temporary) it else it.withEnabled(enable) }

/** Wählbare Schriftgrößen der Listen-Uhrzeit (klein / mittel / groß) und der erlaubte Bereich (sp). */
val LIST_FONT_CHOICES = listOf(30, 40, 52)
val LIST_FONT_RANGE = 24..64

/** Vertikaler Innenabstand (dp) einer Weckerkarte – kleinere Schrift, niedrigere Karte. */
fun listCardVerticalPaddingDp(fontSizeSp: Int): Int = when {
    fontSizeSp <= 36 -> 8
    fontSizeSp <= 44 -> 11
    else -> 14
}

/** Abstand (dp) zwischen den Karten der Liste. */
fun listItemSpacingDp(fontSizeSp: Int): Int = when {
    fontSizeSp <= 36 -> 6
    fontSizeSp <= 44 -> 8
    else -> 10
}

const val OVERLAY_COLOR_DEFAULT = "#E8202124"
const val OVERLAY_TEXT_DARK = "#111827"

/** Farb-Voreinstellungen für das Overlay-Popup (Hex, Namens-Ressource ist in der UI). */
val OVERLAY_COLOR_CHOICES = listOf("#E8202124", "#EE10245E", "#EE3730A3", "#EE065F46", "#EE881337", "#EE334155", "#F2F8FAFC")

private val OVERLAY_COLOR_REGEX = Regex("^#([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})$")

fun isValidOverlayColor(hex: String): Boolean = OVERLAY_COLOR_REGEX.matches(hex)

/** #RRGGBB (opak) oder #AARRGGBB als ARGB-Int; ungültig → Standardfarbe. */
fun overlayColorArgb(hex: String): Int {
    val h = if (isValidOverlayColor(hex)) hex else OVERLAY_COLOR_DEFAULT
    val digits = h.substring(1)
    val v = digits.toLong(16).toInt()
    return if (digits.length == 6) v or (0xFF shl 24) else v
}

/** Relative Luminanz (0..1) der RGB-Anteile; > 0.6 gilt als hell → dunkle Schrift. */
fun isLightColor(argb: Int): Boolean {
    fun ch(shift: Int): Double {
        val c = ((argb shr shift) and 0xFF) / 255.0
        return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
    }
    return 0.2126 * ch(16) + 0.7152 * ch(8) + 0.0722 * ch(0) > 0.6
}

const val AUDIO_OUTPUT_SYSTEM = "system"
const val AUDIO_OUTPUT_HEADSET_ONLY = "headset_only"

fun isValidAudioOutput(v: String): Boolean = v == AUDIO_OUTPUT_SYSTEM || v == AUDIO_OUTPUT_HEADSET_ONLY

/** Reihenfolge der Weckton-Kandidaten (URIs als Text): Ton des Weckers → System-Alarmton → eingebauter Ton. */
fun soundCandidateUris(alarmRingtone: String?, systemDefault: String?, builtin: String): List<String> =
    listOfNotNull(alarmRingtone, systemDefault, builtin).distinct()

/** Nur bei Einstellung „nur Kopfhörer“ und angeschlossenem Kopfhörer wird der Ton umgeleitet. */
fun routeToHeadsetOnly(settings: Settings, headsetConnected: Boolean): Boolean =
    headsetConnected && settings.audioOutput == AUDIO_OUTPUT_HEADSET_ONLY

/** Farben zur Hervorhebung der Uhrzeit aktiver Wecker: Blau, Violett, Smaragd, Bernstein, Orange, Rot, Cyan. */
val TIME_COLOR_CHOICES = listOf("#3B82F6", "#8B5CF6", "#10B981", "#F59E0B", "#F97316", "#EF4444", "#06B6D4")
val TIME_COLOR_DEFAULT = TIME_COLOR_CHOICES[0]

/** ARGB-Wert zu [hex]; ungültig → [TIME_COLOR_DEFAULT]. */
fun timeColorArgb(hex: String): Int = overlayColorArgb(if (isValidOverlayColor(hex)) hex else TIME_COLOR_DEFAULT)

/** Weckton „Keiner“: [Alarm.ringtone] == dieser Wert = kein Ton (null bleibt der System-Standardton). */
const val SILENT_SOUND_URI = "silent"

/** Auswählbares Bildschirmthema; [key] wird gespeichert („theme_mode“). */
enum class AppThemeMode(val key: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK_GRAY("dark_gray"),
    AMOLED("amoled"),
}

/** Liest einen gespeicherten Schlüssel; fehlend oder unbekannt → [AppThemeMode.SYSTEM]. */
fun parseThemeMode(key: String?): AppThemeMode = AppThemeMode.entries.firstOrNull { it.key == key } ?: AppThemeMode.SYSTEM
