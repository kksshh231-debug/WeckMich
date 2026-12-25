package com.andik.wecker.alarm

import com.andik.wecker.model.SILENT_SOUND_URI
import com.andik.wecker.model.MAIN_VIBRATION_PATTERN
import com.andik.wecker.model.PRE_ALERT_SOUND_MAX_MILLIS
import com.andik.wecker.model.PRE_ALERT_VIBRATION_PATTERN
import com.andik.wecker.model.inaudibleTonePcm
import com.andik.wecker.model.isPreAlertValid
import com.andik.wecker.model.preAlertTimeoutMillis
import android.view.KeyEvent
import android.media.session.PlaybackState
import android.media.session.MediaSession
import com.andik.wecker.data.SoundFiles
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.app.KeyguardManager
import android.media.AudioDeviceInfo
import com.andik.wecker.model.maxRampSeconds
import com.andik.wecker.model.routeToHeadsetOnly
import com.andik.wecker.model.soundCandidateUris
import com.andik.wecker.model.shouldSkipRing
import com.andik.wecker.model.timeColorArgb
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.andik.wecker.R
import com.andik.wecker.data.AlarmStore
import com.andik.wecker.model.Alarm
import com.andik.wecker.model.FaceDownDetector
import com.andik.wecker.model.Format
import com.andik.wecker.model.rampGain
import com.andik.wecker.ui.RingingActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Welcher Wecker gerade klingelt; der Klingelbildschirm schließt sich, sobald das wieder `null` ist. */
object RingingState {
    internal val current = MutableStateFlow<Alarm?>(null)
    val ringing: StateFlow<Alarm?> = current.asStateFlow()
    /** `true`, wenn [ringing] nur die Vorab-Meldung („gleich klingelt …“) ist und nicht der Wecker selbst. */
    internal val currentPreAlert = MutableStateFlow(false)
    val preAlert: StateFlow<Boolean> = currentPreAlert.asStateFlow()
}

/**
 * Vordergrunddienst, der den Weckton abspielt, vibriert und die Vollbild-Benachrichtigung zeigt.
 * Er wird aus dem [AlarmReceiver] gestartet; weil der Auslöser ein `setAlarmClock`-Wecker ist, darf
 * er das auch im Doze- und Stromsparmodus aus dem Hintergrund.
 */
class AlarmService : Service(), SensorEventListener {
    private val handler = Handler(Looper.getMainLooper())
    private var faceDown: FaceDownDetector? = null
    private var gravityZ = Float.NaN
    private var lastSensorNanos = 0L
    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var volume = 1f
    private var focusRequest: AudioFocusRequest? = null

    private var ringStartedAt = 0L
    private var rampMillis = 0L
    private var lastStartId = 0
    /** Zählt Ton-Startversuche hoch; Rückrufe eines überholten Versuchs werden ignoriert. */
    private var soundAttempt = 0
    private var prepareTimeout: Runnable? = null

    /** `true`, wenn der Dienst gerade nur eine Vorab-Meldung statt des Weckers abspielt. */
    private var ringPre = false

    /** Vorab-Meldung: nach höchstens 15 s nur den Ton beenden (Fokus zurückgeben); Pille und Benachrichtigung bleiben. */
    private val preSoundStop = Runnable { stopSoundOnly() }

    private val timeout = Runnable {
        val alarm = RingingState.ringing.value
        val pre = RingingState.preAlert.value
        finishRinging()
        if (!pre && alarm != null && !alarm.temporary) {
            val seconds = AlarmStore.settings.value.effectiveRingSeconds
            MissedNotifier.notify(this, alarm, ringStartedAt, getString(R.string.missed_timeout, Format.duration(seconds)))
        }
    }

    /** Lautstärke gleichmäßig in Dezibel anheben – so empfindet das Ohr den Anstieg als stetig. */
    private val ramp = object : Runnable {
        override fun run() {
            val progress = ((System.currentTimeMillis() - ringStartedAt).toFloat() / rampMillis).coerceIn(0f, 1f)
            volume = rampGain(progress)
            player?.setVolume(volume, volume)
            if (progress < 1f) handler.postDelayed(this, 250)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        AlarmStore.init(this)
        val id = intent?.getIntExtra(Alarms.EXTRA_ID, -1) ?: -1
        when (intent?.action) {
            Intent.ACTION_MEDIA_BUTTON -> {
                // Vom System über setMediaButtonReceiver zugestellt (Bluetooth-Taste).
                val event = mediaKeyEvent(intent)
                if (event != null && mediaSession != null && handleMediaKey(event)) finishRinging()
                if (RingingState.ringing.value == null) stopSelfResult(startId)
                return START_NOT_STICKY
            }
            ACTION_RING -> {
                // Unbekannte ID bei unlesbaren Daten: lieber mit Standardton klingeln als still bleiben.
                val pre = intent.getBooleanExtra(PreNotifier.EXTRA_PRE_ALERT, false)
                val alarm = AlarmStore.get(id)
                    ?: if (!pre && intent.getBooleanExtra(EXTRA_UNKNOWN, false)) unknownAlarm(id) else null
                // startForeground muss nach startForegroundService in jedem Fall folgen.
                // Klingelt schon ein anderer Wecker und dieser hier ist unbekannt (inzwischen gelöscht),
                // bleibt die laufende Benachrichtigung stehen.
                val current = RingingState.ringing.value
                val currentPre = RingingState.preAlert.value
                // Eine Vorab-Meldung verdrängt nie einen klingelnden Wecker.
                val ignorePre = pre && current != null && !currentPre
                try {
                    goForeground(if (ignorePre) current else alarm ?: current, if (ignorePre || alarm == null) currentPre else pre)
                } catch (e: Exception) {
                    // Darf der Dienst nicht in den Vordergrund (Hersteller, Neustart ohne Freigabe):
                    // Notfall-Klingeln statt Stille.
                    WakeBridge.release()
                    if (!pre) alarm?.let { EmergencyAlarm.ring(this, it) }
                    if (current == null) stopSelfResult(startId)
                    return START_NOT_STICKY
                }
                val ringMillis = AlarmStore.settings.value.effectiveRingSeconds * 1_000L
                // „Alarm bei Handynutzung“ aus: Wird das Handy gerade benutzt, bleibt der Wecker still.
                val skipRing = alarm != null && shouldSkipRing(
                    alarm, AlarmStore.settings.value,
                    getSystemService(PowerManager::class.java).isInteractive,
                    getSystemService(KeyguardManager::class.java).isKeyguardLocked,
                )
                val redelivered = flags and START_FLAG_REDELIVERY != 0
                val elapsed = (System.currentTimeMillis() - intent.getLongExtra(EXTRA_FIRED_AT, System.currentTimeMillis()))
                    .coerceAtLeast(0)
                when {
                    ignorePre -> WakeBridge.release()
                    pre -> {
                        // Restzeit der Vorab-Meldung (nach Neuzustellung abzüglich der vergangenen Zeit).
                        val remaining = preAlertTimeoutMillis(alarm?.preAlertMinutes ?: 0) - (if (redelivered) elapsed else 0)
                        if (!isPreAlertValid(alarm) || alarm == null || remaining <= 0) {
                            WakeBridge.release()
                            if (current == null) finishRinging()
                        } else {
                            ring(alarm, timeoutMillis = remaining, pre = true)
                        }
                    }
                    alarm == null -> if (current == null) finishRinging()
                    skipRing -> {
                        WakeBridge.release()
                        // Eine laufende Vorab-Meldung dieses Weckers endet mit dem (übersprungenen) Klingeln.
                        if (current == null || (currentPre && current.id == alarm.id)) finishRinging()
                    }
                    // Neu zugestellt, nachdem das System den Prozess beendet hatte: nur die Restdauer
                    // klingeln; war die Klingeldauer schon um, nur als verpasst melden.
                    redelivered && ringMillis > 0 && elapsed >= ringMillis -> {
                        if (!alarm.temporary) {
                            MissedNotifier.notify(this, alarm, System.currentTimeMillis() - elapsed, getString(R.string.missed_interrupted))
                        }
                        if (current == null) finishRinging()
                    }
                    else -> ring(alarm, timeoutMillis = if (ringMillis > 0) ringMillis - (if (redelivered) elapsed else 0) else 0)
                }
                // Beendet das System den Prozess während des Klingelns, wird der Dienst mit demselben
                // Intent neu gestartet und klingelt weiter, statt still zu verstummen.
                return START_REDELIVER_INTENT
            }
            ACTION_SNOOZE -> {
                val ringing = RingingState.ringing.value
                (ringing?.id ?: id.takeIf { it >= 0 })?.let { Alarms.snooze(this, it, fallback = ringing) }
                finishRinging(snoozed = true)
            }
            ACTION_DISMISS -> finishRinging()
            else -> if (RingingState.ringing.value == null) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun goForeground(alarm: Alarm?, pre: Boolean = false) {
        createChannel(this)
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, buildNotification(alarm, pre),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0,
        )
    }

    /** [timeoutMillis] > 0: verstummt danach von selbst (Restdauer nach einer Neuzustellung). */
    private fun ring(alarm: Alarm, timeoutMillis: Long, pre: Boolean = false) {
        // Ein noch klingelnder anderer Wecker wird abgelöst – mit Hinweis, statt spurlos zu verschwinden.
        // Eine abgelöste Vorab-Meldung hinterlässt dagegen nichts (kein „verpasst“).
        RingingState.ringing.value?.takeIf { it.id != alarm.id && !RingingState.preAlert.value }?.let { previous ->
            if (previous.temporary) Alarms.delete(this, previous.id)
            else MissedNotifier.notify(this, previous, ringStartedAt, getString(R.string.missed_replaced))
        }
        stopPlayback()
        ringPre = pre
        RingingState.current.value = alarm
        RingingState.currentPreAlert.value = pre
        val settings = AlarmStore.settings.value
        // Vorab-Meldung: Wakelock nur für die Tonphase (Dienst bleibt Vordergrunddienst, hält also den Prozess).
        val wakeMillis = if (pre) PRE_ALERT_WAKE_MILLIS else (if (timeoutMillis > 0) timeoutMillis else 60 * 60_000L) + 60_000L
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WeckMich:klingeln")
            .apply { acquire(wakeMillis) }
        WakeBridge.release() // eigener Wakelock hält jetzt
        ringStartedAt = System.currentTimeMillis()
        // Vibration zuerst: sie braucht nichts zu laden und meldet sich sofort.
        if (alarm.vibrate) startVibration(pre)
        // Der Anstieg darf höchstens die halbe Klingeldauer dauern – sonst verstummt der Wecker, bevor
        // er hörbar wird (z. B. „verstummt nach 1 Min.“ mit „lauter werden in 5 Min.“).
        val maxRamp = maxRampSeconds(settings.effectiveRingSeconds)
        startSound(alarm, if (pre) 0 else AlarmStore.rampSecondsFor(alarm).coerceAtMost(maxRamp))
        if (timeoutMillis > 0) handler.postDelayed(timeout, timeoutMillis)
        if (settings.flipToSnooze && !pre) startFlipDetection()
        if (settings.headsetDoubleTapDismiss) startMediaButtonSession()
        // Gesperrt oder Display aus: auch im Banner-Modus die durchsichtige Pillen-Aktivität (Vollbild-Absicht) statt Overlay.
        val locked = screenOffOrLocked()
        // Vollbild-Aktivität zusätzlich direkt starten; klappt nur, wenn das System es gerade zulässt
        // (sonst übernimmt die Vollbild-Benachrichtigung bzw. die Heads-up-Benachrichtigung).
        // Im Banner-Modus kein Vollbild: Der Wecker klingelt, die Benachrichtigung genügt.
        if (!settings.bannerOnly || locked) runCatching { startActivity(ringingIntent(this, alarm.id)) }
        // Banner-Modus: festes Overlay-Popup (One UI blendet Heads-up nach ~5 s aus). Ohne Berechtigung
        // bleibt es bei der normalen Benachrichtigung.
        if (settings.bannerOnly && !locked && android.provider.Settings.canDrawOverlays(this)) {
            if (pre) AlarmOverlay.showPreAlert(
                this, alarm, settings.overlayColor,
                timeColorArgb = if (settings.timeColorEnabled) timeColorArgb(settings.preAlertTimeColor) else null,
            )
            else AlarmOverlay.show(
                this, alarm, settings.compactOverlay, settings.overlayColor,
                timeColorArgb = if (settings.timeColorEnabled) timeColorArgb(settings.timeColor) else null,
            )
        }
    }

    private fun screenOffOrLocked(): Boolean =
        !getSystemService(PowerManager::class.java).isInteractive || getSystemService(KeyguardManager::class.java).isKeyguardLocked

    private fun startSound(alarm: Alarm, rampSeconds: Int) {
        if (ringPre) handler.postDelayed(preSoundStop, PRE_ALERT_SOUND_MAX_MILLIS)
        // „Keiner“: weder Audiofokus noch Wiedergabe (Vibration, Bildschirm und Benachrichtigung bleiben).
        if (alarm.ringtone == SILENT_SOUND_URI) {
            // Mit Kopfhörer-Doppeltipp den Audiofokus trotzdem halten (Medien-Attribute), damit die Tasten hier ankommen.
            if (AlarmStore.settings.value.headsetDoubleTapDismiss) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(MEDIA_AUDIO).build()
                getSystemService(AudioManager::class.java).requestAudioFocus(req)
                focusRequest = req
            }
            return
        }
        // Musik oder Podcasts pausieren, solange der Wecker klingelt.
        val audio = getSystemService(AudioManager::class.java)
        val settings = AlarmStore.settings.value
        val headset = headsetDevice(audio)
        // „Nur Kopfhörer“: als Medien-Ton über den Kopfhörer; sonst der normale Wecker-Audiokanal.
        val toHeadsetOnly = routeToHeadsetOnly(settings, headset != null)
        val attrs = if (toHeadsetOnly) MEDIA_AUDIO else ALARM_AUDIO
        playbackAttrs = attrs
        preferredDevice = headset.takeIf { toHeadsetOnly }
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attrs)
            .build()
        audio.requestAudioFocus(request)
        focusRequest = request

        val candidates = soundCandidateUris(
            alarmRingtone = alarm.ringtone,
            systemDefault = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)?.toString(),
            builtin = SoundFiles.builtinUri(this),
        ).map(Uri::parse)
        rampMillis = rampSeconds * 1000L
        volume = if (rampSeconds > 0) rampGain(0f) else 1f
        playCandidate(candidates, 0)
    }

    /**
     * Spielt den Ton [candidates] Nr. [index] – asynchron vorbereitet und mit Zeitlimit: ein langsam
     * ladender Ton (eigene Datei, Speicher noch gesperrt) darf das Klingeln weder blockieren noch
     * verhindern. Lädt er nicht rechtzeitig oder fällt er unterwegs aus, kommt der nächste Kandidat;
     * der letzte ist der eingebaute Ton.
     */
    private fun playCandidate(candidates: List<Uri>, index: Int) {
        if (index >= candidates.size) return
        val attempt = ++soundAttempt
        val mp = MediaPlayer()
        fun next() {
            if (attempt != soundAttempt) return
            prepareTimeout?.let(handler::removeCallbacks)
            if (player === mp) player = null
            mp.release()
            playCandidate(candidates, index + 1)
        }
        try {
            mp.setAudioAttributes(playbackAttrs)
            preferredDevice?.let { mp.setPreferredDevice(it) }
            mp.setDataSource(this, candidates[index])
            mp.isLooping = !ringPre
            // Hält die CPU wach, solange der Ton läuft – auch über das Zeitlimit des Wakelocks hinaus.
            mp.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK)
            mp.setOnPreparedListener { prepared ->
                if (attempt != soundAttempt) return@setOnPreparedListener
                prepareTimeout?.let(handler::removeCallbacks)
                prepared.setVolume(volume, volume)
                prepared.start()
                if (rampMillis > 0) handler.post(ramp)
            }
            mp.setOnErrorListener { _, _, _ -> next(); true }
            // Vorab-Meldung spielt einmal: danach Fokus zurückgeben, damit Musik weiterläuft.
            mp.setOnCompletionListener { if (attempt == soundAttempt && ringPre) stopSoundOnly() }
            player = mp
            prepareTimeout = Runnable { next() }.also { handler.postDelayed(it, PREPARE_TIMEOUT_MILLIS) }
            mp.prepareAsync()
        } catch (e: Exception) {
            next()
        }
    }

    private var playbackAttrs: AudioAttributes = ALARM_AUDIO
    private var preferredDevice: AudioDeviceInfo? = null

    /** Angeschlossener Kopfhörer (kabelgebunden, Bluetooth, USB, BLE) oder null. */
    private fun headsetDevice(audio: AudioManager): AudioDeviceInfo? = runCatching {
        audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type in HEADSET_TYPES }
    }.getOrNull()

    private fun startVibration(pre: Boolean) {
        val vib = if (Build.VERSION.SDK_INT >= 31) {
            getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Vibrator::class.java)
        }
        val effect = if (pre) VibrationEffect.createWaveform(PRE_ALERT_VIBRATION_PATTERN, -1)
        else VibrationEffect.createWaveform(MAIN_VIBRATION_PATTERN, 0)
        if (Build.VERSION.SDK_INT >= 33) {
            vib.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            @Suppress("DEPRECATION")
            vib.vibrate(effect, ALARM_AUDIO)
        }
        vibrator = vib
    }

    /**
     * Umdrehen zum Schlummern. Der Sensor läuft nur, solange der Wecker klingelt; der Wakelock des
     * Klingelns hält die CPU dafür wach. Ohne Sensor bleibt einfach der Schlummern-Knopf.
     */
    private fun startFlipDetection() {
        val sm = getSystemService(SensorManager::class.java) ?: return
        // Beschleunigungssensor, geglättet: Der kombinierte Schwerkraftsensor folgt einer schnellen
        // 180°-Drehung je nach Gerät nur verzögert oder gar nicht. Das Vibrieren mittelt die Glättung weg.
        val sensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        faceDown = FaceDownDetector()
        lastSensorNanos = 0L
        gravityZ = Float.NaN // mit dem ersten Messwert starten, sonst gälte „nicht umgedreht“
        sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI, handler)
    }

    private fun stopFlipDetection() {
        if (faceDown == null) return
        faceDown = null
        getSystemService(SensorManager::class.java)?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        val detector = faceDown ?: return
        val z = event.values[2]
        // Tiefpass mit Zeitkonstante 0,3 s, unabhängig davon, wie oft das Gerät Messwerte liefert.
        val dt = if (lastSensorNanos == 0L) 0f else (event.timestamp - lastSensorNanos) / 1e9f
        lastSensorNanos = event.timestamp
        val alpha = (dt / (0.3f + dt)).coerceIn(0f, 1f)
        gravityZ = if (gravityZ.isNaN()) z else gravityZ + alpha * (z - gravityZ)
        if (detector.onSample(gravityZ, System.currentTimeMillis())) {
            val ringing = RingingState.ringing.value ?: return
            Alarms.snooze(this, ringing.id, fallback = ringing)
            finishRinging(snoozed = true)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private var mediaSession: MediaSession? = null
    private var silentTrack: AudioTrack? = null
    private val doubleTapDetector = DoubleTapDetector()

    private fun mediaKeyEvent(intent: Intent): KeyEvent? =
        if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
        }

    /** `true`, wenn die Taste den Wecker beenden soll. */
    private fun handleMediaKey(event: KeyEvent): Boolean =
        doubleTapDetector.onKeyEvent(event.keyCode, event.action, event.repeatCount, System.currentTimeMillis())

    /**
     * Meldet während des Klingelns eine Medien-Sitzung an, damit Kopfhörer-Tasten hier ankommen:
     * Doppeltippen (oder „nächster Titel“) beendet den Wecker. Damit das System die Sitzung als aktive
     * Medien-App behandelt, läuft dazu ein lautloser Medien-[AudioTrack] und die Sitzung hat einen Media-Button-Empfänger.
     */
    private fun startMediaButtonSession() {
        stopMediaButtonSession()
        runCatching {
            val session = MediaSession(this, "WeckMichAlarm")
            @Suppress("DEPRECATION")
            session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
            runCatching {
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                session.setMediaButtonReceiver(
                    PendingIntent.getService(
                        this, 0,
                        Intent(Intent.ACTION_MEDIA_BUTTON).setClass(this, AlarmService::class.java),
                        flags,
                    ),
                )
            }
            session.setPlaybackState(
                PlaybackState.Builder()
                    .setActions(
                        PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_STOP,
                    )
                    .setState(PlaybackState.STATE_PLAYING, 0L, 1f)
                    .build(),
            )
            session.setCallback(
                object : MediaSession.Callback() {
                    override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                        val event = mediaKeyEvent(mediaButtonIntent)
                        if (event != null && DoubleTapDetector.handles(event.keyCode)) {
                            // Verbrauchen, damit dieselbe Taste nicht zusätzlich als onPlay/onPause gezählt wird.
                            if (handleMediaKey(event)) finishRinging()
                            return true
                        }
                        return super.onMediaButtonEvent(mediaButtonIntent)
                    }

                    override fun onPlay() = tapFromTransport()
                    override fun onPause() = tapFromTransport()
                    override fun onSkipToNext() = finishRinging()
                    override fun onStop() = finishRinging()
                },
                Handler(Looper.getMainLooper()),
            )
            session.isActive = true
            mediaSession = session
        }
        startSilentTrack()
    }

    private fun tapFromTransport() {
        if (doubleTapDetector.onTransportAction(System.currentTimeMillis())) finishRinging()
    }

    /** Unhörbarer Endlos-Medienton (`USAGE_MEDIA`, ≈ −66 dBFS bei 20 Hz): macht den Wecker zur „spielenden Medien-App“. */
    private fun startSilentTrack() {
        runCatching {
            val rate = 8_000
            val pcm = inaudibleTonePcm(rate)
            val bytes = pcm.size * 2 // 16 Bit mono
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(bytes)
                .build()
            track.write(pcm, 0, pcm.size)
            track.setLoopPoints(0, pcm.size, -1)
            track.setVolume(1f)
            track.play()
            silentTrack = track
        }
    }

    private fun stopMediaButtonSession() {
        silentTrack?.let { t ->
            runCatching { t.stop() }
            runCatching { t.release() }
        }
        silentTrack = null
        mediaSession?.let { s ->
            runCatching { s.isActive = false }
            runCatching { s.release() }
        }
        mediaSession = null
        doubleTapDetector.reset()
    }

    /** Beendet nur den Ton und gibt den Audiofokus zurück (laufende Musik darf weiterlaufen); Sitzung, Vibration und Anzeige bleiben. */
    private fun stopSoundOnly() {
        soundAttempt++ // laufende Ladeversuche verwerfen
        prepareTimeout?.let(handler::removeCallbacks)
        prepareTimeout = null
        handler.removeCallbacks(preSoundStop)
        handler.removeCallbacks(ramp)
        // Getrennt: stop() wirft im Zustand „Preparing“, release() muss trotzdem laufen.
        player?.let { p -> runCatching { p.stop() }; p.release() }
        player = null
        focusRequest?.let { getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }
        focusRequest = null
    }

    private fun stopPlayback() {
        stopMediaButtonSession()
        stopFlipDetection()
        handler.removeCallbacks(timeout)
        stopSoundOnly()
        vibrator?.cancel()
        vibrator = null
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    private fun finishRinging(snoozed: Boolean = false) {
        val alarm = RingingState.ringing.value
        val pre = RingingState.preAlert.value
        AlarmOverlay.dismiss()
        AlarmOverlay.dismissPreAlert()
        stopPlayback()
        if (!pre && alarm != null && alarm.temporary && !snoozed) Alarms.delete(this, alarm.id)
        RingingState.current.value = null
        RingingState.currentPreAlert.value = false
        ringPre = false
        WakeBridge.release()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        // Nur beenden, wenn seitdem kein neuer Auftrag kam – sonst würde ein direkt folgender zweiter
        // Wecker sofort wieder verstummen.
        stopSelfResult(lastStartId)
    }

    private fun unknownAlarm(id: Int): Alarm {
        val now = java.time.LocalTime.now()
        return Alarm(id = id, hour = now.hour, minute = now.minute)
    }

    override fun onDestroy() {
        AlarmOverlay.dismiss()
        AlarmOverlay.dismissPreAlert()
        stopPlayback()
        RingingState.current.value = null
        RingingState.currentPreAlert.value = false
        super.onDestroy()
    }

    private fun buildNotification(alarm: Alarm?, pre: Boolean = false): Notification {
        val id = alarm?.id ?: 0
        val full = PendingIntent.getActivity(
            this, id, ringingIntent(this, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        fun action(action: String) = PendingIntent.getService(
            this, id * 10 + action.length,
            Intent(this, AlarmService::class.java).setAction(action).putExtra(Alarms.EXTRA_ID, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val name = alarm?.label?.takeIf { it.isNotBlank() } ?: getString(R.string.alarm_default_label)
        val time = alarm?.let { Format.time(it.hour, it.minute) } ?: ""
        val bannerOnly = AlarmStore.settings.value.bannerOnly
        val locked = screenOffOrLocked()
        // Overlay-Popup aktiv: Dienst-Benachrichtigung leise und ohne Heads-up (kein doppeltes Banner).
        // Gesperrt oder Display aus: normale Wichtigkeit mit Vollbild-Absicht (durchsichtige Pillen-Aktivität).
        val quiet = bannerOnly && !locked && android.provider.Settings.canDrawOverlays(this)
        return NotificationCompat.Builder(this, if (quiet) CHANNEL_QUIET_ID else CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(if (pre) getString(R.string.pre_alert_title) else name)
            .setContentText(
                if (pre && alarm != null) {
                    getString(R.string.pre_alert_text, if (alarm.label.isBlank()) time else "${alarm.label} $time", Format.minutes(alarm.preAlertMinutes))
                } else {
                    time
                },
            )
            .setCategory(if (quiet) NotificationCompat.CATEGORY_SERVICE else NotificationCompat.CATEGORY_ALARM)
            .setPriority(if (quiet) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_MAX)
            .apply { if (quiet) setSilent(true) }
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            // Banner-Modus: keine Vollbild-Absicht; ein Tipp auf den Banner beendet den Wecker.
            .apply { if (alarm != null && (!bannerOnly || locked) && !quiet) setFullScreenIntent(full, true) }
            .setContentIntent(if (bannerOnly && !locked) action(ACTION_DISMISS) else full)
            .apply { if (!pre) addAction(0, getString(R.string.snooze), action(ACTION_SNOOZE)) }
            .addAction(0, getString(R.string.dismiss), action(ACTION_DISMISS))
            .build()
    }

    companion object {
        const val ACTION_RING = "com.andik.wecker.RING"
        const val ACTION_SNOOZE = "com.andik.wecker.SNOOZE"
        const val ACTION_DISMISS = "com.andik.wecker.DISMISS"
        const val CHANNEL_ID = "klingeln"
        const val CHANNEL_QUIET_ID = "klingeln_leise"
        const val EXTRA_UNKNOWN = "unknownAlarm"
        const val EXTRA_FIRED_AT = "firedAt"
        private const val PREPARE_TIMEOUT_MILLIS = 4_000L
        private const val PRE_ALERT_WAKE_MILLIS = PRE_ALERT_SOUND_MAX_MILLIS + 5_000L
        private val ALARM_AUDIO: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        private const val NOTIFICATION_ID = 1
        private val MEDIA_AUDIO: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        internal val HEADSET_TYPES: Set<Int> = buildSet {
            add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
            add(AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
            add(AudioDeviceInfo.TYPE_WIRED_HEADSET)
            add(AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
            add(AudioDeviceInfo.TYPE_USB_HEADSET)
            if (Build.VERSION.SDK_INT >= 31) {
                add(AudioDeviceInfo.TYPE_BLE_HEADSET)
                add(AudioDeviceInfo.TYPE_BLE_SPEAKER)
            }
        }

        fun ringingIntent(context: Context, id: Int): Intent =
            Intent(context, RingingActivity::class.java)
                .putExtra(Alarms.EXTRA_ID, id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)

        fun createChannel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            // Erneutes Anlegen ändert nur Name und Beschreibung (z. B. nach einem Sprachwechsel),
            // nie die Einstellungen, die der Nutzer am Kanal vorgenommen hat.
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, context.getString(R.string.channel_ringing), NotificationManager.IMPORTANCE_HIGH).apply {
                    description = context.getString(R.string.channel_ringing_desc)
                    setSound(null, null) // Der Ton kommt vom Dienst selbst über den Wecker-Audiokanal.
                    enableVibration(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                },
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_QUIET_ID, context.getString(R.string.channel_ringing_quiet), NotificationManager.IMPORTANCE_LOW).apply {
                    setSound(null, null)
                    enableVibration(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                },
            )
        }

        fun send(context: Context, action: String) {
            context.startService(Intent(context, AlarmService::class.java).setAction(action))
        }
    }
}
