package com.andik.wecker.alarm

import android.view.KeyEvent

/**
 * Erkennt „zweimal tippen“ auf eine Kopfhörer-Taste. Viele Bluetooth-Kopfhörer senden für Doppeltippen
 * „nächster Titel“ – das gilt sofort; bei Play/Pause und Hörertaste zählt der zweite Tipp innerhalb von
 * [windowMillis]. Rein JVM-basiert und damit testbar.
 */
class DoubleTapDetector(private val windowMillis: Long = DEFAULT_WINDOW_MILLIS) {
    private var lastTapMillis: Long? = null

    /** `true`, wenn dieses Ereignis den Wecker beenden soll. */
    fun onKeyEvent(keyCode: Int, action: Int, repeatCount: Int, nowMillis: Long): Boolean {
        if (action != KeyEvent.ACTION_DOWN || repeatCount != 0) return false
        return when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                reset()
                true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_HEADSETHOOK,
            KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_CALL -> registerTap(nowMillis)
            else -> false
        }
    }

    /**
     * Für `MediaSession.Callback.onPlay()`/`onPause()`: ein Tipp, der als Transportaktion statt als Taste
     * ankommt. Zählt wie ein Tipp auf Play/Pause; `true` = zweiter Tipp im Zeitfenster.
     */
    fun onTransportAction(nowMillis: Long): Boolean = registerTap(nowMillis)

    private fun registerTap(nowMillis: Long): Boolean {
        val last = lastTapMillis
        return if (last != null && nowMillis - last in 0..windowMillis) {
            reset()
            true
        } else {
            lastTapMillis = nowMillis
            false
        }
    }

    fun reset() {
        lastTapMillis = null
    }

    companion object {
        const val DEFAULT_WINDOW_MILLIS = 1200L

        /** Tasten, die [onKeyEvent] selbst auswertet; der Dienst „verbraucht“ sie, damit onPlay/onPause nicht doppelt zählen. */
        fun handles(keyCode: Int): Boolean = when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_NEXT,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_HEADSETHOOK,
            KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_CALL -> true
            else -> false
        }
    }
}
