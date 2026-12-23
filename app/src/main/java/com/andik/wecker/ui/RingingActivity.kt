package com.andik.wecker.ui

import androidx.compose.ui.res.pluralStringResource
import com.andik.wecker.R
import androidx.compose.ui.res.stringResource
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.core.app.NotificationManagerCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AlarmOff
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import com.andik.wecker.model.OVERLAY_TEXT_DARK
import com.andik.wecker.model.isLightColor
import com.andik.wecker.model.overlayColorArgb
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andik.wecker.alarm.AlarmService
import com.andik.wecker.alarm.Alarms
import com.andik.wecker.alarm.PreNotifier
import com.andik.wecker.alarm.RingingState
import com.andik.wecker.data.AlarmStore
import com.andik.wecker.model.Format
import kotlinx.coroutines.delay
import java.time.LocalTime

/** Vollbild über dem Sperrbildschirm, solange ein Wecker klingelt. */
class RingingActivity : ComponentActivity() {
    companion object {
        const val EXTRA_EMERGENCY_NOTIFICATION = "emergencyNotification"
        const val EXTRA_EMERGENCY_LABEL = "emergencyLabel"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        AlarmStore.init(this)
        if (intent.getBooleanExtra(PreNotifier.EXTRA_PRE_ALERT, false)) {
            // Vorab-Meldung: gleiche Vollbild-Optik, aber nur sie wird geschlossen – der Wecker bleibt geplant.
            val preId = intent.getIntExtra(Alarms.EXTRA_ID, -1)
            val minutes = intent.getIntExtra(PreNotifier.EXTRA_PRE_ALERT_MINUTES, 0)
            val label = AlarmStore.get(preId)?.label.orEmpty()
            setContent {
                WeckerTheme {
                    val active by PreNotifier.activeId.collectAsState()
                    LaunchedEffect(active) { if (active != preId) finish() }
                    BackHandler { }
                    RingingScreen(
                        label = label,
                        snoozeMinutes = 0,
                        onSnooze = null,
                        badge = stringResource(R.string.pre_alert_badge, Format.minutes(minutes)),
                        alarmTime = AlarmStore.get(preId)?.let { Format.time(it.hour, it.minute) },
                        onDismiss = { PreNotifier.cancelShown(this, preId); finish() },
                    )
                }
            }
            return
        }
        val emergencyId = intent.getIntExtra(EXTRA_EMERGENCY_NOTIFICATION, -1)
        if (emergencyId >= 0) {
            // Notfall-Klingeln (Benachrichtigung mit wiederholtem Ton): „Beenden“ entfernt sie.
            val label = intent.getStringExtra(EXTRA_EMERGENCY_LABEL).orEmpty()
            setContent {
                WeckerTheme {
                    BackHandler { }
                    RingingScreen(label = label, snoozeMinutes = 0, onSnooze = null, onDismiss = {
                        NotificationManagerCompat.from(this).cancel(emergencyId)
                        finish()
                    })
                }
            }
            return
        }
        setContent {
            WeckerTheme {
                val alarm by RingingState.ringing.collectAsState()
                LaunchedEffect(alarm) { if (alarm == null) finish() }
                BackHandler { /* Zurück beendet den Wecker nicht versehentlich. */ }
                RingingScreen(
                    label = alarm?.label.orEmpty(),
                    snoozeMinutes = AlarmStore.snoozeMinutesFor(alarm),
                    onSnooze = { AlarmService.send(this, AlarmService.ACTION_SNOOZE); finish() },
                    onDismiss = { AlarmService.send(this, AlarmService.ACTION_DISMISS); finish() },
                    alarmTime = alarm?.let { Format.time(it.hour, it.minute) },
                )
            }
        }
    }
}

/** Kompakte Pillen-Karte oben (wie [com.andik.wecker.alarm.AlarmOverlay]); der durchsichtige Rest nimmt Berührungen entgegen, löst aber nichts aus. */
@Composable
private fun RingingScreen(
    label: String,
    snoozeMinutes: Int,
    onSnooze: (() -> Unit)?,
    onDismiss: () -> Unit,
    badge: String? = null,
    alarmTime: String? = null,
) {
    val now by produceState(LocalTime.now()) {
        while (true) {
            value = LocalTime.now()
            delay(60_000 - System.currentTimeMillis() % 60_000 + 50)
        }
    }
    val bgArgb = overlayColorArgb(AlarmStore.settings.value.overlayColor)
    val bg = Color(bgArgb)
    val fg = if (isLightColor(bgArgb)) Color(android.graphics.Color.parseColor(OVERLAY_TEXT_DARK)) else Color.White
    val timeText = alarmTime ?: Format.time(now.hour, now.minute)
    Box(
        modifier = Modifier.fillMaxSize().background(Color.Transparent).statusBarsPadding()
            .padding(top = 12.dp, start = 12.dp, end = 12.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        Surface(
            color = bg,
            shape = RoundedCornerShape(28.dp),
            shadowElevation = 10.dp,
        ) {
            Row(
                modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Alarm, null, tint = fg, modifier = Modifier.size(22.dp))
                Spacer(Modifier.size(10.dp))
                Column(modifier = Modifier.weight(1f, fill = false)) {
                    badge?.let {
                        Text(it, color = fg, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(timeText, color = fg, style = MaterialTheme.typography.titleLarge, maxLines = 1)
                        Spacer(Modifier.size(8.dp))
                        Text(
                            label.ifBlank { stringResource(R.string.alarm_default_label) },
                            color = fg.copy(alpha = 0.85f),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 140.dp),
                        )
                    }
                }
                Spacer(Modifier.size(8.dp))
                if (onSnooze != null) {
                    IconButton(onClick = onSnooze) {
                        Icon(
                            Icons.Filled.Snooze,
                            pluralStringResource(R.plurals.minutes_short, snoozeMinutes, snoozeMinutes),
                            tint = fg,
                        )
                    }
                }
                Button(
                    onClick = onDismiss,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = fg, contentColor = Color(bgArgb or 0xFF000000.toInt())),
                    modifier = Modifier.height(36.dp),
                ) {
                    Text(stringResource(R.string.dismiss), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
