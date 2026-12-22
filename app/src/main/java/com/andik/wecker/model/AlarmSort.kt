package com.andik.wecker.model

import java.text.Collator
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** Sortierung der Weckerliste: nach Uhrzeit, nach nächstem Klingeltermin (Datum) oder nach Name. */
enum class AlarmSort { TIME, DATE, NAME }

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
    AlarmSort.TIME -> alarms.sortedWith(byTime)
    AlarmSort.DATE -> {
        val next = alarms.associate { it.id to nextRingMillis(it, nowMillis, zoneId) }
        val (dated, undated) = alarms.partition { next[it.id] != null }
        dated.sortedWith(compareBy<Alarm> { next[it.id] }.then(byTime)) + undated.sortedWith(byTime)
    }
    AlarmSort.NAME -> {
        val collator = Collator.getInstance(Locale.KOREAN).apply { strength = Collator.PRIMARY }
        val (named, unnamed) = alarms.partition { it.label.trim().isNotEmpty() }
        named.sortedWith(Comparator<Alarm> { x, y -> collator.compare(x.label.trim(), y.label.trim()) }.then(byTime)) +
            unnamed.sortedWith(byTime)
    }
}
