package com.andik.wecker.alarm

import android.view.KeyEvent

/**
 * Erkennt „zweimal tippen“ auf eine Kopfhörer-Taste. Viele Bluetooth-Kopfhörer senden für Doppeltippen
 * „nächster Titel“ – das gilt sofort; bei Play/Pause und Hörertaste zählt der zweite Tipp innerhalb von
 * [windowMillis]. Rein JVM-basiert und damit testbar.
 */
class DoubleTapDetector(private val windowMillis: Long = 800L) {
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
            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                val last = lastTapMillis
                if (last != null && nowMillis - last in 0..windowMillis) {
                    reset()
                    true
                } else {
                    lastTapMillis = nowMillis
                    false
                }
            }
            else -> false
        }
    }

    fun reset() {
        lastTapMillis = null
    }
}
