package com.andik.wecker.model

const val DEFAULT_PROFILE_ID = "default"
const val DEFAULT_PROFILE_NAME = "기본"
const val MAX_PROFILE_NAME = 30
const val MAX_PROFILES = 30

/** Auswahl für die Vorab-Benachrichtigung in Minuten (0 = aus). */
val PRE_ALERT_CHOICES = listOf(0, 1, 3, 5, 10, 15, 30, 60)

data class AlarmProfile(val id: String, val name: String)

fun defaultProfile() = AlarmProfile(DEFAULT_PROFILE_ID, DEFAULT_PROFILE_NAME)

/** Bereinigter Name (getrimmt, gekürzt) oder null, wenn leer. */
fun cleanProfileName(raw: String): String? = raw.trim().take(MAX_PROFILE_NAME).trim().takeIf { it.isNotEmpty() }

/** Neues Profil anhängen; null bei leerem Namen, zu vielen Profilen oder doppelter ID. */
fun List<AlarmProfile>.withAdded(name: String, id: String): List<AlarmProfile>? {
    val n = cleanProfileName(name) ?: return null
    if (size >= MAX_PROFILES || any { it.id == id }) return null
    return this + AlarmProfile(id, n)
}

/** Profil umbenennen; null bei leerem Namen oder unbekannter ID. */
fun List<AlarmProfile>.withRenamed(id: String, name: String): List<AlarmProfile>? {
    val n = cleanProfileName(name) ?: return null
    if (none { it.id == id }) return null
    return map { if (it.id == id) it.copy(name = n) else it }
}

/** Profil entfernen; null, wenn es das letzte ist oder unbekannt. */
fun List<AlarmProfile>.withDeleted(id: String): List<AlarmProfile>? {
    if (size <= 1 || none { it.id == id }) return null
    return filterNot { it.id == id }
}

/** Gültiges aktives Profil: [wanted], sonst das erste vorhandene. */
fun List<AlarmProfile>.resolveActive(wanted: String?): String =
    firstOrNull { it.id == wanted }?.id ?: first().id

/**
 * Zeitpunkt der Vorab-Benachrichtigung zu einem Klingelzeitpunkt [fireAt] – oder null, wenn keine
 * nötig ist (aus, Wecker aus, schlummert, Zeitpunkt schon verstrichen).
 */
fun preAlertAt(alarm: Alarm, fireAt: Long?, now: Long): Long? {
    if (fireAt == null || !alarm.enabled || alarm.preAlertMinutes <= 0 || alarm.snoozeUntil != null) return null
    return (fireAt - alarm.preAlertMinutes * 60_000L).takeIf { it > now }
}
