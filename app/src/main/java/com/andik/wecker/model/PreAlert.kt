package com.andik.wecker.model

import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/** Wie lange der Vorab-Ton höchstens läuft; Pille und Benachrichtigung bleiben bis zum Schließen/Zeitlimit. */
const val PRE_ALERT_SOUND_MAX_MILLIS = 15_000L

/** Vibrationsmuster: Wecker wiederholt (ab Index 0), Vorab-Meldung einmal. */
val MAIN_VIBRATION_PATTERN = longArrayOf(0, 700, 700)
val PRE_ALERT_VIBRATION_PATTERN = longArrayOf(0, 500, 300, 500, 300, 500)

/** Nach dieser Zeit endet die Vorab-Meldung von selbst: Vorlaufzeit plus 1 Minute Puffer. */
fun preAlertTimeoutMillis(preAlertMinutes: Int): Long = preAlertMinutes * 60_000L + 60_000L

/** Darf für diesen Wecker jetzt eine Vorab-Meldung starten? (vorhanden, an, mit Vorlaufzeit, nicht im Schlummern) */
fun isPreAlertValid(a: Alarm?): Boolean = a != null && a.enabled && a.preAlertMinutes > 0 && a.snoozeUntil == null

/**
 * Unhörbarer Dauerton für die Medien-Sitzung: ein 20-Hz-Sinus mit Amplitude 0,0005 (≈ −66 dBFS), bei
 * 8 kHz genau 20 volle Perioden pro Sekunde, also nahtlos wiederholbar. Anders als reine Nullen gilt er
 * dem System (z. B. One UI) als wirklich spielende Medien-App.
 */
fun inaudibleTonePcm(sampleRate: Int = 8_000, frequencyHz: Int = 20, amplitude: Float = 0.0005f): ShortArray {
    val peak = (amplitude * Short.MAX_VALUE).roundToInt().coerceAtLeast(1)
    return ShortArray(sampleRate) { i -> (peak * sin(2.0 * PI * frequencyHz * i / sampleRate)).roundToInt().toShort() }
}
