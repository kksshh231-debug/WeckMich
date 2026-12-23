package com.andik.wecker.model

import java.text.Collator
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * Sortierung der Weckerliste: nach Datum (erster Termin, heutige Wecker bleiben oben), „aktuelle Zeit“
 * (Wecker der laufenden Zeitspanne zuerst) oder nach Name.
 */
enum class AlarmSort { DATE, CURRENT_TIME, NAME }

/** Liest einen gespeicherten Wert; alte „TIME“, unbekannte oder leere Werte werden zu [AlarmSort.DATE]. */
fun parseAlarmSort(value: String?): AlarmSort =
    AlarmSort.entries.firstOrNull { it.name == value } ?: AlarmSort.DATE

/** Nächster Klingelzeitpunkt (regulär oder Schlummern) in Epoch-Millis; `null` bei ausgeschaltet/pausiert/ohne Termin. */
fun nextRingMillis(a: Alarm, nowMillis: Long, zoneId: ZoneId): Long? {
    if (!a.enabled) return null
    val regular = a.nextRegularInstant(Instant.ofEpochMilli(nowMillis), zoneId, a.lastRung, a.lastRungZone)?.toEpochMilli()
    val snooze = a.snoozeUntil?.takeIf { it > nowMillis }
    return listOfNotNull(regular, snooze).minOrNull()
}

private val byTime = compareBy<Alarm>({ it.hour }, { it.minute }, { it.id })

/** Anzeigereihenfolge; die gespeicherte Reihenfolge (Uhrzeit) bleibt unberührt. */
fun sortAlarms(
    alarms: List<Alarm>,
    sort: AlarmSort,
    nowMillis: Long,
    zoneId: ZoneId = ZoneId.systemDefault(),
): List<Alarm> = when (sort) {
    AlarmSort.DATE -> {
        val today = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
        // Heute klingelnde Wecker zählen als „heute“, auch wenn ihre Uhrzeit schon vorbei ist.
        val sortDate = alarms.associate { a ->
            a.id to when {
                a.ringsToday(today) -> today
                a.enabled && !a.isPaused(today) ->
                    nextRingMillis(a, nowMillis, zoneId)?.let { Instant.ofEpochMilli(it).atZone(zoneId).toLocalDate() }
                else -> null
            }
        }
        val (dated, undated) = alarms.partition { sortDate[it.id] != null }
        dated.sortedWith(compareBy<Alarm> { sortDate[it.id] }.then(byTime)) + undated.sortedWith(byTime)
    }
    AlarmSort.CURRENT_TIME -> {
        val today = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
        val slotId = currentSlotAlarmId(alarms, nowMillis, zoneId)
        val slot = alarms.firstOrNull { it.id == slotId }
        val next = alarms.associate { it.id to if (it.isPaused(today)) null else nextRingMillis(it, nowMillis, zoneId) }
        val rest = alarms.filter { it.id != slotId }
        val (dated, undated) = rest.partition { next[it.id] != null }
        listOfNotNull(slot) + dated.sortedWith(compareBy<Alarm> { next[it.id] }.then(byTime)) + undated.sortedWith(byTime)
    }
    AlarmSort.NAME -> {
        val collator = Collator.getInstance(Locale.KOREAN).apply { strength = Collator.PRIMARY }
        val (named, unnamed) = alarms.partition { it.label.trim().isNotEmpty() }
        named.sortedWith(Comparator<Alarm> { x, y -> collator.compare(x.label.trim(), y.label.trim()) }.then(byTime)) +
            unnamed.sortedWith(byTime)
    }
}
