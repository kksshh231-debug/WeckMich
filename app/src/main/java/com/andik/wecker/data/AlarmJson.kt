package com.andik.wecker.data

import com.andik.wecker.model.Alarm
import com.andik.wecker.model.DEFAULT_PROFILE_ID
import com.andik.wecker.model.PauseUnit
import com.andik.wecker.model.Recurrence
import com.andik.wecker.model.RepeatType
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate

/** JSON-Form eines Weckers – gemeinsam für den Speicher in den SharedPreferences und die Sicherungsdatei. */
object AlarmJson {
    fun toJson(a: Alarm) = JSONObject().apply {
        put("id", a.id)
        put("hour", a.hour)
        put("minute", a.minute)
        put("enabled", a.enabled)
        put("label", a.label)
        put("ringtone", a.ringtone)
        put("ringtoneName", a.ringtoneName)
        put("snoozeMinutes", a.snoozeMinutes)
        put("rampSeconds", a.rampSeconds)
        put("vibrate", a.vibrate)
        put("snoozeUntil", a.snoozeUntil)
        put("temporary", a.temporary)
        put("scheduledAt", a.scheduledAt)
        put("pausedUntil", a.pausedUntil?.toString())
        put("lastPauseAmount", a.lastPauseAmount)
        put("lastPauseUnit", a.lastPauseUnit.name)
        put("lastRung", a.lastRung?.toString())
        put("lastRungZone", a.lastRungZone)
        put("preAlertMinutes", a.preAlertMinutes)
        put("profileId", a.profileId)
        val r = a.recurrence
        put("recurrence", JSONObject().apply {
            put("type", r.type.name)
            put("interval", r.interval)
            put("start", r.startDate?.toString())
            put("end", r.endDate?.toString())
            put("weekdays", JSONArray(r.weekdays.map { it.value }))
            put("dayOfMonth", r.dayOfMonth)
            put("ordinals", JSONArray(r.ordinals.toList()))
        })
    }

    private fun JSONObject.stringOrNull(key: String): String? = if (has(key) && !isNull(key)) getString(key) else null
    private fun JSONArray.ints(): List<Int> = (0 until length()).map { getInt(it) }

    fun fromJson(o: JSONObject): Alarm {
        val r = o.optJSONObject("recurrence") ?: JSONObject()
        return Alarm(
            id = o.getInt("id"),
            hour = o.getInt("hour"),
            minute = o.getInt("minute"),
            enabled = o.optBoolean("enabled", true),
            label = o.optString("label", ""),
            ringtone = o.stringOrNull("ringtone"),
            ringtoneName = o.stringOrNull("ringtoneName"),
            rampSeconds = if (o.has("rampSeconds") && !o.isNull("rampSeconds")) o.getInt("rampSeconds") else null,
            snoozeMinutes = if (o.has("snoozeMinutes") && !o.isNull("snoozeMinutes")) o.getInt("snoozeMinutes") else null,
            vibrate = o.optBoolean("vibrate", true),
            temporary = o.optBoolean("temporary", false),
            scheduledAt = if (o.has("scheduledAt") && !o.isNull("scheduledAt")) o.getLong("scheduledAt") else null,
            pausedUntil = o.stringOrNull("pausedUntil")?.let(LocalDate::parse),
            lastPauseAmount = o.optInt("lastPauseAmount", 2),
            lastRung = o.stringOrNull("lastRung")?.let(java.time.LocalDateTime::parse),
            lastRungZone = o.stringOrNull("lastRungZone"),
            preAlertMinutes = o.optInt("preAlertMinutes", 0),
            profileId = o.stringOrNull("profileId") ?: DEFAULT_PROFILE_ID,
            lastPauseUnit = runCatching { PauseUnit.valueOf(o.optString("lastPauseUnit")) }.getOrDefault(PauseUnit.WEEKS),
            snoozeUntil = if (o.has("snoozeUntil") && !o.isNull("snoozeUntil")) o.getLong("snoozeUntil") else null,
            recurrence = Recurrence(
                type = runCatching { RepeatType.valueOf(r.optString("type")) }.getOrDefault(RepeatType.ONCE),
                interval = r.optInt("interval", 1),
                startDate = r.stringOrNull("start")?.let(LocalDate::parse),
                endDate = r.stringOrNull("end")?.let(LocalDate::parse),
                weekdays = (r.optJSONArray("weekdays")?.ints() ?: emptyList()).map(DayOfWeek::of).toSet(),
                dayOfMonth = r.optInt("dayOfMonth", 1),
                ordinals = (r.optJSONArray("ordinals")?.ints() ?: listOf(1)).toSet(),
            ),
        )
    }
}
