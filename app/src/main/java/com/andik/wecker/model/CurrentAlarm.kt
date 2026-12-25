package com.andik.wecker.model

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/** Klingelt [alarm] heute überhaupt? (Datum und Wiederholung passen, nicht pausiert; Einmalwecker ohne Datum erst morgen.) */
internal fun Alarm.ringsToday(today: java.time.LocalDate): Boolean {
    if (temporary || !enabled || isPaused(today)) return false
    if (recurrence.type == RepeatType.ONCE && recurrence.startDate == null) return false
    return recurrence.occursOn(today)
}

/**
 * ID des Weckers der „aktuellen Zeitspanne“: unter den heute klingelnden, eingeschalteten Weckern der mit
 * der spätesten Uhrzeit, die schon erreicht ist (≤ jetzt). Bei gleicher Uhrzeit gewinnt die kleinere ID;
 * `null`, wenn heute noch kein aktiver Wecker an der Reihe war.
 */
fun currentSlotAlarmId(alarms: List<Alarm>, nowMillis: Long, zoneId: ZoneId = ZoneId.systemDefault()): Int? {
    val now = Instant.ofEpochMilli(nowMillis).atZone(zoneId)
    val today = now.toLocalDate()
    val time = now.toLocalTime().withSecond(0).withNano(0)
    return alarms
        .filter { it.ringsToday(today) && !LocalTime.of(it.hour, it.minute).isAfter(time) }
        .sortedWith(compareByDescending<Alarm> { it.hour * 60 + it.minute }.thenBy { it.id })
        .firstOrNull()?.id
}

/**
 * ID des Weckers, dessen Vorab-Meldung gerade läuft: heute (oder – über Mitternacht – morgen) klingelnder Wecker mit
 * `preAlertMinutes > 0`, dessen Vorab-Beginn erreicht (≤ jetzt, auf die Minute) und dessen Uhrzeit noch nicht erreicht ist.
 * Ausgenommen wird nur die Wecker-Ausführung, die schon erreicht ist (heutige Zeit ≤ jetzt, also die der
 * aktuellen Zeitspanne [currentSlotAlarmId]); dieselbe ID kann über Mitternacht für morgen wieder in der Vorab-Phase sein. Bei mehreren gewinnt die früheste Uhrzeit,
 * bei gleicher die kleinere ID; sonst `null`.
 */
fun preAlertSlotAlarmId(alarms: List<Alarm>, nowMillis: Long, zoneId: ZoneId = ZoneId.systemDefault()): Int? {
    val now = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDateTime().withSecond(0).withNano(0)
    val today = now.toLocalDate()
    return alarms
        .filter { it.preAlertMinutes > 0 }
        .mapNotNull { a ->
            listOf(today, today.plusDays(1))
                .filter { a.ringsToday(it) }
                .map { it.atTime(a.hour, a.minute) }
                .firstOrNull { dt -> !now.isBefore(dt.minusMinutes(a.preAlertMinutes.toLong())) && now.isBefore(dt) }
                ?.let { a to it }
        }
        .sortedWith(compareBy({ it.second }, { it.first.id }))
        .firstOrNull()?.first?.id
}
