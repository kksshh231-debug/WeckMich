package com.andik.wecker.alarm

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent

/**
 * Medien-Sitzung samt lautlosem Medien-[AudioTrack] für den Kopfhörer-Doppeltipp (wie im [AlarmService],
 * hier für die Vorab-Meldung). [onDismiss] kommt beim Doppeltippen bzw. „nächster Titel“/Stopp.
 */
class MediaButtonSession(private val context: Context, private val onDismiss: () -> Unit) {
    private var session: MediaSession? = null
    private var track: AudioTrack? = null
    private val detector = DoubleTapDetector()

    private fun keyEvent(intent: Intent): KeyEvent? =
        if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
        }

    fun start() {
        stop()
        runCatching {
            val s = MediaSession(context, "WeckMichPreAlert")
            @Suppress("DEPRECATION")
            s.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
            s.setPlaybackState(
                PlaybackState.Builder()
                    .setActions(
                        PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_STOP,
                    )
                    .setState(PlaybackState.STATE_PLAYING, 0L, 1f)
                    .build(),
            )
            s.setCallback(
                object : MediaSession.Callback() {
                    override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                        val e = keyEvent(mediaButtonIntent)
                        if (e != null && DoubleTapDetector.handles(e.keyCode)) {
                            if (detector.onKeyEvent(e.keyCode, e.action, e.repeatCount, System.currentTimeMillis())) onDismiss()
                            return true
                        }
                        return super.onMediaButtonEvent(mediaButtonIntent)
                    }

                    override fun onPlay() = tap()
                    override fun onPause() = tap()
                    override fun onSkipToNext() = onDismiss()
                    override fun onStop() = onDismiss()
                },
                Handler(Looper.getMainLooper()),
            )
            s.isActive = true
            session = s
        }
        runCatching {
            val rate = 8_000
            val bytes = rate * 2
            val t = AudioTrack.Builder()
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
            t.write(ByteArray(bytes), 0, bytes)
            t.setLoopPoints(0, rate, -1)
            t.setVolume(0f)
            t.play()
            track = t
        }
    }

    private fun tap() {
        if (detector.onTransportAction(System.currentTimeMillis())) onDismiss()
    }

    fun stop() {
        track?.let { t ->
            runCatching { t.stop() }
            runCatching { t.release() }
        }
        track = null
        session?.let { s ->
            runCatching { s.isActive = false }
            runCatching { s.release() }
        }
        session = null
        detector.reset()
    }
}
