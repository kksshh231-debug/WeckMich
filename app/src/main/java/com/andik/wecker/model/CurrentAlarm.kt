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
