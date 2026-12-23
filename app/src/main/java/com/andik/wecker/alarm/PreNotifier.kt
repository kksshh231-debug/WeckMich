package com.andik.wecker.alarm

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.andik.wecker.R
import com.andik.wecker.data.AlarmStore
import com.andik.wecker.data.SoundFiles
import com.andik.wecker.model.Alarm
import com.andik.wecker.model.Format
import com.andik.wecker.model.SILENT_SOUND_URI
import com.andik.wecker.model.soundCandidateUris
import com.andik.wecker.ui.MainActivity

/** Vorab-Benachrichtigung („gleich klingelt ein Wecker“) mit dem Weckton des Weckers (einmal) und Vibration – eigener Alarm, Kanal und Request-Code. */
object PreNotifier {
    const val ACTION_PRE_ALERT = "com.andik.wecker.PRE_ALERT"
    /** Kanal nur für Banner und Vibration; der Ton wird in [show] selbst gespielt (pro Wecker verschieden). */
    const val CHANNEL_ID = "pre_alert_visual"
    /** Frühere Kanäle: Android merkt sich ihren Ton, daher neue ID und Löschen. */
    private val OLD_CHANNEL_IDS = listOf("pre_alert", "pre_alert_sound")
    private const val MAX_SOUND_MILLIS = 15_000L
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
        if (playingId == id) stopSound()
        if (currentPreId == id) dismissPill()
    }

    // --- Pille: nur die zuletzt gezeigte Vorab-Meldung hat eine; cancelShown(id) schließt nur die eigene ---
    private var currentPreId: Int? = null
    private val pillTimeout = Runnable { dismissPill() }

    /** Schließt Pille und Zeitlimit (z. B. beim Öffnen der App); die Benachrichtigung bleibt. */
    fun dismissPill() {
        handler.removeCallbacks(pillTimeout)
        currentPreId = null
        AlarmOverlay.dismissPreAlert()
    }

    private fun showPill(context: Context, a: Alarm) {
        handler.removeCallbacks(pillTimeout)
        currentPreId = a.id
        AlarmOverlay.showPreAlert(context, a, AlarmStore.settings.value.overlayColor)
        handler.postDelayed(pillTimeout, a.preAlertMinutes * 60_000L + 60_000L)
    }

    // --- Ton: einmalige Wiedergabe mit dem Weckton des Weckers (USAGE_ALARM) ---
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var playingId: Int? = null
    private var onSoundDone: (() -> Unit)? = null
    private val soundTimeout = Runnable { stopSound() }

    /** Beendet laufende Wiedergabe und meldet das dem Aufrufer (z. B. zum Freigeben des Wakelocks). */
    fun stopSound() {
        handler.removeCallbacks(soundTimeout)
        player?.let { p ->
            runCatching { p.stop() }
            p.release()
        }
        player = null
        playingId = null
        val done = onSoundDone
        onSoundDone = null
        done?.invoke()
    }

    /** Spielt den Weckton einmal; `true`, wenn die Wiedergabe gestartet wurde ([onDone] kommt dann am Ende). */
    private fun playSound(context: Context, a: Alarm, onDone: (() -> Unit)?): Boolean {
        stopSound()
        if (a.ringtone == SILENT_SOUND_URI) return false
        val candidates = soundCandidateUris(
            alarmRingtone = a.ringtone,
            systemDefault = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)?.toString(),
            builtin = SoundFiles.builtinUri(context),
        ).map(Uri::parse)
        playingId = a.id
        onSoundDone = onDone
        handler.postDelayed(soundTimeout, MAX_SOUND_MILLIS)
        playCandidate(context.applicationContext, candidates, 0)
        return true
    }

    private fun playCandidate(context: Context, candidates: List<Uri>, index: Int) {
        if (index >= candidates.size) {
            stopSound()
            return
        }
        val mp = MediaPlayer()
        player?.let { runCatching { it.stop() }; it.release() }
        player = mp
        var failed = false
        fun next() {
            if (failed || player !== mp) return
            failed = true
            runCatching { mp.release() }
            if (player === mp) player = null
            playCandidate(context, candidates, index + 1)
        }
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            mp.isLooping = false
            mp.setDataSource(context, candidates[index])
            mp.setOnPreparedListener { if (player === mp) it.start() }
            mp.setOnCompletionListener { if (player === mp) stopSound() }
            mp.setOnErrorListener { _, _, _ -> next(); true }
            mp.prepareAsync()
        } catch (e: Exception) {
            next()
        }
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
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(context.getString(R.string.pre_alert_title))
            .setContentText(context.getString(R.string.pre_alert_text, what, Format.minutes(a.preAlertMinutes)))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_VIBRATE)
            .setAutoCancel(true)
            .setContentIntent(open)
            // Bleibt bis zum Klingeln (+1 Min. Puffer); onFired räumt sie dann ab.
            .setTimeoutAfter(a.preAlertMinutes * 60_000L + 60_000L)
            .build()
        nm.notify(TAG, id, n)
        showPill(context, a)
        return playSound(context, a, onSoundDone)
    }

    /** Legt den Kanal an (idempotent); beim App-Start aufgerufen, damit er sofort in den Systemeinstellungen steht. */
    fun ensureChannel(context: Context) = createChannel(context)

    private fun createChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        OLD_CHANNEL_IDS.forEach { nm.deleteNotificationChannel(it) }
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.channel_pre_alert), NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(true)
            },
        )
    }
}
