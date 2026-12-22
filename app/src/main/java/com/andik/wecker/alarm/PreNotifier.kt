package com.andik.wecker.alarm

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.core.app.NotificationCompat
import com.andik.wecker.R
import com.andik.wecker.data.AlarmStore
import com.andik.wecker.model.Alarm
import com.andik.wecker.model.Format
import com.andik.wecker.ui.MainActivity

/** Vorab-Benachrichtigung („gleich klingelt ein Wecker“) mit Benachrichtigungston und Vibration – eigener Alarm, Kanal und Request-Code. */
object PreNotifier {
    const val ACTION_PRE_ALERT = "com.andik.wecker.PRE_ALERT"
    const val CHANNEL_ID = "pre_alert_sound"
    /** Früherer, stummer Kanal: Android merkt sich dessen Einstellungen, daher neue ID und Löschen. */
    private const val OLD_CHANNEL_ID = "pre_alert"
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

    fun cancelShown(context: Context, id: Int) {
        context.getSystemService(NotificationManager::class.java).cancel(TAG, id)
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
    fun show(context: Context, id: Int) {
        val a: Alarm = AlarmStore.get(id) ?: return
        if (!a.enabled || a.preAlertMinutes <= 0 || a.snoozeUntil != null) return
        val nm = context.getSystemService(NotificationManager::class.java)
        ensureChannel(context)
        val time = Format.time(a.hour, a.minute)
        val what = if (a.label.isBlank()) time else "${a.label} $time"
        val open = PendingIntent.getActivity(
            context, REQUEST_OFFSET + id, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(context.getString(R.string.pre_alert_title))
            .setContentText(context.getString(R.string.pre_alert_text, what, Format.minutes(a.preAlertMinutes)))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE)
            .setAutoCancel(true)
            .setContentIntent(open)
            // Bleibt bis zum Klingeln (+1 Min. Puffer); onFired räumt sie dann ab.
            .setTimeoutAfter(a.preAlertMinutes * 60_000L + 60_000L)
            .build()
        nm.notify(TAG, id, n)
    }

    /** Legt den Kanal an (idempotent); beim App-Start aufgerufen, damit er sofort in den Systemeinstellungen steht. */
    fun ensureChannel(context: Context) = createChannel(context)

    private fun createChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.deleteNotificationChannel(OLD_CHANNEL_ID)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.channel_pre_alert), NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                enableVibration(true)
            },
        )
    }
}
