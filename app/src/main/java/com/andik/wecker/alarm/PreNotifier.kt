package com.andik.wecker.alarm

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.andik.wecker.ui.MainActivity

/**
 * Planung der Vorab-Meldung („gleich klingelt ein Wecker“). Ton, Vibration, Benachrichtigung, Medien-Sitzung
 * und Pille laufen im [AlarmService] – derselbe Weg wie beim Wecker, nur mit [EXTRA_PRE_ALERT].
 */
object PreNotifier {
    const val ACTION_PRE_ALERT = "com.andik.wecker.PRE_ALERT"
    const val EXTRA_PRE_ALERT = "preAlert"
    const val EXTRA_PRE_ALERT_MINUTES = "preAlertMinutes"
    /** Frühere Kanäle der Vorab-Meldung (jetzt nutzt sie die Kanäle des Klingeldienstes). */
    private val OBSOLETE_CHANNEL_IDS = listOf("pre_alert", "pre_alert_sound", "pre_alert_visual", "pre_alert_alarm")
    private const val REQUEST_OFFSET = 500_000_000
    private const val TAG = "pre_alert"

    private fun pendingIntent(context: Context, id: Int) = PendingIntent.getBroadcast(
        context, REQUEST_OFFSET + id,
        Intent(context, AlarmReceiver::class.java).setAction(ACTION_PRE_ALERT).putExtra(Alarms.EXTRA_ID, id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun cancelScheduled(context: Context, id: Int) {
        context.getSystemService(AlarmManager::class.java).cancel(pendingIntent(context, id))
    }

    /** Schließt die laufende Vorab-Meldung dieses Weckers (falls der Dienst sie gerade zeigt); der Wecker selbst bleibt geplant. */
    fun cancelShown(context: Context, id: Int) {
        context.getSystemService(NotificationManager::class.java).cancel(TAG, id)
        if (RingingState.preAlert.value && RingingState.ringing.value?.id == id) {
            runCatching { AlarmService.send(context, AlarmService.ACTION_DISMISS) }
        }
    }

    /** Schließt eine laufende Vorab-Meldung, egal welchen Weckers (z. B. beim Öffnen der App). */
    fun dismissActive(context: Context) {
        if (RingingState.preAlert.value) runCatching { AlarmService.send(context, AlarmService.ACTION_DISMISS) }
    }

    /** Plant die Vorab-Benachrichtigung auf [at] (Epoch-Millis) neu; `null` meldet sie ab. */
    fun schedule(context: Context, id: Int, at: Long?) {
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = pendingIntent(context, id)
        if (at == null) {
            am.cancel(pi)
            return
        }
        try {
            // setAlarmClock wird von Doze/Herstellern (z. B. One UI) wie ein echter Wecker behandelt und pünktlich ausgelöst.
            val show = PendingIntent.getActivity(
                context, REQUEST_OFFSET + id, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    /** Zeigt die Benachrichtigung, sofern der Wecker noch aktiv ist und eine Vorlaufzeit hat. */
    fun show(context: Context, id: Int, onSoundDone: (() -> Unit)? = null): Boolean {
        val a: Alarm = AlarmStore.get(id) ?: return false
        if (!a.enabled || a.preAlertMinutes <= 0 || a.snoozeUntil != null) return false
        val nm = context.getSystemService(NotificationManager::class.java)
        ensureChannel(context)
        val time = Format.time(a.hour, a.minute)
        val what = if (a.label.isBlank()) time else "${a.label} $time"
        val open = PendingIntent.getActivity(
            context, REQUEST_OFFSET + id, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val fullScreen = PendingIntent.getActivity(
            context, FULL_SCREEN_OFFSET + id,
            AlarmService.ringingIntent(context, id)
                .putExtra(EXTRA_PRE_ALERT, true)
                .putExtra(EXTRA_PRE_ALERT_MINUTES, a.preAlertMinutes),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(context.getString(R.string.pre_alert_title))
            .setContentText(context.getString(R.string.pre_alert_text, what, Format.minutes(a.preAlertMinutes)))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setFullScreenIntent(fullScreen, true)
            .setAutoCancel(true)
            .setContentIntent(open)
            // Bleibt bis zum Klingeln (+1 Min. Puffer); onFired räumt sie dann ab.
            .setTimeoutAfter(a.preAlertMinutes * 60_000L + 60_000L)
            .build()
        nm.notify(TAG, id, n)
        showPill(context, a)
        return playSound(context, a, onSoundDone)
    }

    /** Räumt die früheren eigenen Kanäle weg (idempotent); beim App-Start aufgerufen. */
    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        OBSOLETE_CHANNEL_IDS.forEach { nm.deleteNotificationChannel(it) }
    }
}
