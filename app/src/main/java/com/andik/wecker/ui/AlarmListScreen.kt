package com.andik.wecker.ui

import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.filled.Check
import com.andik.wecker.model.sortAlarms
import com.andik.wecker.model.AlarmSort
import androidx.compose.material.icons.filled.ArrowDropDown
import com.andik.wecker.model.currentSlotAlarmId
import com.andik.wecker.model.preAlertSlotAlarmId
import com.andik.wecker.model.timeColorArgb
import com.andik.wecker.model.cleanProfileName
import com.andik.wecker.model.PRE_ALERT_CHOICES
import com.andik.wecker.model.MAX_PROFILE_NAME
import com.andik.wecker.model.DEFAULT_PROFILE_NAME
import com.andik.wecker.model.DEFAULT_PROFILE_ID
import com.andik.wecker.model.AlarmProfile
import androidx.compose.material3.FilterChip
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import com.andik.wecker.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import com.andik.wecker.alarm.RingingState
import com.andik.wecker.alarm.AlarmService
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.andik.wecker.alarm.Alarms
import com.andik.wecker.alarm.Issue
import com.andik.wecker.alarm.Reliability
import com.andik.wecker.data.AlarmStore
import com.andik.wecker.model.Alarm
import com.andik.wecker.model.Format
import com.andik.wecker.model.rearmed
import com.andik.wecker.model.listCardVerticalPaddingDp
import com.andik.wecker.model.listItemSpacingDp
import com.andik.wecker.model.Recurrence
import com.andik.wecker.model.RepeatType
import com.andik.wecker.model.RAMP_CHOICES
import com.andik.wecker.model.SNOOZE_CHOICES
import kotlinx.coroutines.delay
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Speichert und meldet wie die Android-Uhr, wann der Wecker klingelt. */
fun saveAndAnnounce(context: Context, alarm: Alarm) {
    val at = Alarms.save(context, alarm)
    val msg = when {
        !alarm.enabled -> return
        at == null -> context.getString(R.string.no_further_occurrence)
        else -> context.getString(R.string.alarm_rings_in, Format.until(at, System.currentTimeMillis()))
    }
    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
}

/** Tippen auf einen Wochentag in der Karte – wie bei der Android-Uhr. */
fun Recurrence.toggleDay(d: DayOfWeek, today: LocalDate = LocalDate.now()): Recurrence = when (type) {
    RepeatType.WEEKLY, RepeatType.MONTHLY_WEEKDAY -> {
        val s = if (d in effectiveWeekdays) effectiveWeekdays - d else effectiveWeekdays + d
        when {
            s.isNotEmpty() -> copy(weekdays = s)
            type == RepeatType.WEEKLY -> Recurrence()
            else -> this
        }
    }
    // Beim Umwandeln in „wöchentlich“ bleiben Start und Ende erhalten – vorher ging ein Enddatum
    // durch einen Tipp auf einen Wochentag still verloren.
    RepeatType.DAILY ->
        if (interval == 1) Recurrence(RepeatType.WEEKLY, startDate = startDate ?: today, weekdays = DayOfWeek.entries.toSet() - d, endDate = endDate)
        else Recurrence(RepeatType.WEEKLY, startDate = startDate ?: today, weekdays = setOf(d), endDate = endDate)
    RepeatType.ONCE -> Recurrence(RepeatType.WEEKLY, startDate = today, weekdays = setOf(d))
    else -> Recurrence(RepeatType.WEEKLY, startDate = startDate ?: today, weekdays = setOf(d), endDate = endDate)
}

fun Recurrence.selectedDays(): Set<DayOfWeek> = when (type) {
    RepeatType.WEEKLY, RepeatType.MONTHLY_WEEKDAY -> effectiveWeekdays
    RepeatType.DAILY -> if (interval == 1) DayOfWeek.entries.toSet() else emptySet()
    else -> emptySet()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlarmListScreen(onOpenSettings: () -> Unit, onOpenHelp: () -> Unit) {
    val context = LocalContext.current
    val allAlarms by AlarmStore.alarms.collectAsState()
    val profiles by AlarmStore.profiles.collectAsState()
    val activeProfileId by AlarmStore.activeProfileId.collectAsState()
    // Probewecker erscheinen in jedem Profil; die übrigen nur im gewählten.
    val alarms = allAlarms.filter { it.profileId == activeProfileId || it.temporary }
    val listFont = AlarmStore.settings.collectAsState().value.listTimeFontSize
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var issues by remember { mutableStateOf(emptyList<Issue>()) }
    var expandedId by rememberSaveable { mutableIntStateOf(-1) }
    var createNew by rememberSaveable { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { issues = Reliability.issues(context) }
    val writeFailed by AlarmStore.writeFailed.collectAsState()
    LaunchedEffect(writeFailed) { issues = Reliability.issues(context) }
    val ringingAlarm by RingingState.ringing.collectAsState()
    val ringingIsPre by RingingState.preAlert.collectAsState()
    // Die Vorab-Meldung ist noch kein Klingeln: kein „klingelt“-Banner.
    val ringing = ringingAlarm.takeIf { !ringingIsPre }
    // „in X Std.“ nur aktualisieren, solange die App sichtbar ist – und dann genau zum Minutenwechsel.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = System.currentTimeMillis()
                delay(60_000 - now % 60_000 + 50)
            }
        }
    }
    LaunchedEffect(alarms) { now = System.currentTimeMillis() }
    val sort = AlarmStore.settings.collectAsState().value.alarmSort
    val sortedAlarms = remember(alarms, sort, now) { sortAlarms(alarms, sort, now) }
    val currentSlotId = remember(alarms, now) { currentSlotAlarmId(alarms, now) }
    val preAlertSlotId = remember(alarms, now) { preAlertSlotAlarmId(alarms, now) }

    Scaffold(
        topBar = {
            TopAppBar(
                expandedHeight = 52.dp,
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.alarms_title))
                        val real = allAlarms.filterNot { it.temporary }
                        if (real.isNotEmpty()) {
                            val allSwitchLabel = stringResource(R.string.all_alarms_switch)
                            Spacer(Modifier.width(18.dp))
                            Text(
                                stringResource(R.string.all_alarms_label),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                            Switch(
                                modifier = Modifier.scale(0.85f).semantics { contentDescription = allSwitchLabel },
                                checked = real.any { it.enabled },
                                onCheckedChange = { enable ->
                                    Alarms.setAllEnabled(context, enable)
                                    Toast.makeText(context, if (enable) R.string.all_alarms_on else R.string.all_alarms_off, Toast.LENGTH_SHORT).show()
                                },
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { createNew = true }) { Icon(Icons.Filled.Add, stringResource(R.string.add_alarm)) }
                    IconButton(onClick = onOpenHelp) { Icon(Icons.AutoMirrored.Filled.HelpOutline, stringResource(R.string.help)) }
                    IconButton(onClick = onOpenSettings) { Icon(Icons.Filled.Settings, stringResource(R.string.settings)) }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
        ProfileBar(profiles, activeProfileId, sort)
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(listItemSpacingDp(listFont).dp),
        ) {
            // Klingelt gerade ein Wecker, lässt er sich hier immer beenden – auch wenn Benachrichtigungen
            // oder die Vollbildanzeige fehlen und sonst kein Knopf erreichbar wäre.
            ringing?.let { r -> item(key = "ringing") { RingingBanner(r) } }
            items(issues.filter { it.critical }, key = { "issue-" + it.title }) { IssueCard(it) }
            if (alarms.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(top = 96.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.no_alarms), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            items(sortedAlarms, key = { it.id }) { alarm ->
                AlarmCard(
                    alarm = alarm,
                    now = now,
                    isCurrentSlot = alarm.id == currentSlotId,
                    isPreAlertSlot = alarm.id == preAlertSlotId,
                    expanded = expandedId == alarm.id,
                    onToggleExpand = { expandedId = if (expandedId == alarm.id) -1 else alarm.id },
                    onDelete = {
                        Alarms.delete(context, alarm.id)
                        if (expandedId == alarm.id) expandedId = -1
                    },
                )
            }
        }
        }
    }

    if (createNew) {
        val t = java.time.LocalTime.now().plusHours(1)
        NewAlarmDialog(t.hour, 0, onDismiss = { createNew = false }) { h, m, name ->
            createNew = false
            val alarm = Alarm(id = AlarmStore.nextId(), hour = h, minute = m, label = name.trim(), profileId = activeProfileId)
            saveAndAnnounce(context, alarm)
            expandedId = alarm.id
        }
    }
}

@Composable
private fun RingingBanner(alarm: Alarm) {
    val context = LocalContext.current
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.ringing_banner, alarm.label.ifBlank { stringResource(R.string.alarm_default_label) }, Format.time(alarm.hour, alarm.minute)),
                Modifier.weight(1f), fontWeight = FontWeight.SemiBold,
            )
            TextButton(onClick = { AlarmService.send(context, AlarmService.ACTION_SNOOZE) }) { Text(stringResource(R.string.snooze)) }
            TextButton(onClick = { AlarmService.send(context, AlarmService.ACTION_DISMISS) }) { Text(stringResource(R.string.dismiss)) }
        }
    }
}

@Composable
fun IssueCard(issue: Issue) {
    val context = LocalContext.current
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (issue.critical) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
        ),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.WarningAmber, null)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(issue.title, fontWeight = FontWeight.SemiBold)
                Text(issue.text, style = MaterialTheme.typography.bodySmall)
            }
            if (issue.intent != null && issue.action != null) {
                TextButton(onClick = {
                    runCatching { context.startActivity(issue.intent) }.onFailure {
                        Toast.makeText(context, R.string.setting_open_failed, Toast.LENGTH_SHORT).show()
                    }
                }) { Text(issue.action) }
            }
        }
    }
}

@Composable
private fun AlarmCard(
    alarm: Alarm,
    now: Long,
    isCurrentSlot: Boolean,
    isPreAlertSlot: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    var editTime by rememberSaveable { mutableStateOf(false) }
    var editRecurrence by rememberSaveable { mutableStateOf(false) }
    var editLabel by rememberSaveable { mutableStateOf(false) }
    val active = alarm.enabled || alarm.snoozeUntil?.let { it > now } == true
    val today = LocalDate.now()

    var editSound by rememberSaveable { mutableStateOf(false) }
    var editSnooze by rememberSaveable { mutableStateOf(false) }
    var editPreAlert by rememberSaveable { mutableStateOf(false) }
    var editRamp by rememberSaveable { mutableStateOf(false) }
    var editPause by rememberSaveable { mutableStateOf(false) }
    val defaults by AlarmStore.settings.collectAsState()
    val switchLabel = stringResource(R.string.alarm_switch, Format.time(alarm.hour, alarm.minute))

    Card(
        modifier = Modifier.animateContentSize(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Column(Modifier.clickable(onClick = onToggleExpand).padding(horizontal = 20.dp, vertical = listCardVerticalPaddingDp(defaults.listTimeFontSize).dp)) {
            if (alarm.label.isNotBlank()) {
                Text(alarm.label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    Format.time(alarm.hour, alarm.minute),
                    fontSize = defaults.listTimeFontSize.sp,
                    fontWeight = FontWeight.Light,
                    color = when {
                        !active -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                        defaults.timeColorEnabled && isCurrentSlot -> androidx.compose.ui.graphics.Color(timeColorArgb(defaults.timeColor))
                        defaults.timeColorEnabled && isPreAlertSlot -> androidx.compose.ui.graphics.Color(timeColorArgb(defaults.preAlertTimeColor))
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier.clickable(onClickLabel = stringResource(R.string.change_time)) { editTime = true },
                )
                Spacer(Modifier.weight(1f))
                Switch(
                    modifier = Modifier.semantics { contentDescription = switchLabel },
                    checked = alarm.enabled, onCheckedChange = {
                    saveAndAnnounce(context, alarm.copy(enabled = it, snoozeUntil = null, temporary = false).let { a -> if (it) a.rearmed() else a })
                })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(Format.describe(alarm.recurrence, today), style = MaterialTheme.typography.bodyMedium)
                    pauseText(alarm, today)?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                    }
                    NextLine(alarm, now)
                }
                Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, stringResource(if (expanded) R.string.collapse else R.string.expand))
            }

            if (expanded) {
                Spacer(Modifier.size(12.dp))
                DayCircles(alarm.recurrence.selectedDays()) { d ->
                    alarm.recurrence.toggleDay(d, today).let { r ->
                        // Wird der Wecker dadurch einmalig, gilt eine alte Pause nicht mehr.
                        saveAndAnnounce(context, alarm.copy(enabled = true, recurrence = r, pausedUntil = alarm.pausedUntil.takeIf { r.isRepeating }))
                    }
                }
                Spacer(Modifier.size(4.dp))
                DetailRow(Icons.Filled.Repeat, stringResource(R.string.repeat), Format.describe(alarm.recurrence, today)) { editRecurrence = true }
                if (alarm.recurrence.isRepeating) {
                    DetailRow(Icons.Filled.PauseCircle, stringResource(R.string.pause), pauseText(alarm, today) ?: stringResource(R.string.pause_hint)) {
                        editPause = true
                    }
                }
                DetailRow(Icons.AutoMirrored.Filled.Label, stringResource(R.string.label), alarm.label.ifBlank { stringResource(R.string.label_add) }) { editLabel = true }
                DetailRow(Icons.Filled.MusicNote, stringResource(R.string.sound), soundName(context, alarm.ringtone, alarm.ringtoneName)) { editSound = true }
                DetailRow(Icons.Filled.Notifications, stringResource(R.string.pre_alert), Format.preAlert(alarm.preAlertMinutes)) { editPreAlert = true }
                DetailRow(
                    Icons.Filled.Snooze, stringResource(R.string.snooze),
                    alarm.snoozeMinutes?.let(Format::minutes) ?: stringResource(R.string.default_value, Format.minutes(defaults.snoozeMinutes)),
                ) { editSnooze = true }
                DetailRow(
                    Icons.AutoMirrored.Filled.VolumeUp, stringResource(R.string.ramp_title),
                    alarm.rampSeconds?.let(Format::ramp) ?: stringResource(R.string.default_value, Format.ramp(defaults.rampSeconds)),
                ) { editRamp = true }
                Row(
                    Modifier.fillMaxWidth().toggleable(alarm.vibrate, role = Role.Checkbox) { Alarms.save(context, alarm.copy(vibrate = it)) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Vibration, null, Modifier.padding(end = 16.dp))
                    Text(stringResource(R.string.vibrate), Modifier.weight(1f))
                    Checkbox(checked = alarm.vibrate, onCheckedChange = null)
                }
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = onDelete).padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Delete, null, Modifier.padding(end = 16.dp), tint = MaterialTheme.colorScheme.error)
                    Text(stringResource(R.string.delete), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    if (editTime) {
        TimePickDialog(alarm.hour, alarm.minute, onDismiss = { editTime = false }) { h, m ->
            editTime = false
            saveAndAnnounce(context, alarm.copy(hour = h, minute = m, enabled = true, snoozeUntil = null).rearmed())
        }
    }
    if (editRecurrence) {
        RecurrenceDialog(alarm.recurrence, alarm.time, alarm.pausedUntil, onDismiss = { editRecurrence = false }) {
            editRecurrence = false
            // Eine Pause gilt nur für wiederholende Wecker.
            saveAndAnnounce(context, alarm.copy(recurrence = it, enabled = true, pausedUntil = alarm.pausedUntil.takeIf { _ -> it.isRepeating }))
        }
    }
    if (editSound) {
        SoundPickerDialog(alarm.ringtone, alarm.ringtoneName, onDismiss = { editSound = false }) { sound ->
            editSound = false
            Alarms.save(context, alarm.copy(ringtone = sound.uri, ringtoneName = sound.uri?.let { sound.name }))
        }
    }
    if (editPreAlert) {
        OptionDialog(
            title = stringResource(R.string.pre_alert),
            options = PRE_ALERT_CHOICES,
            selected = alarm.preAlertMinutes,
            label = { v -> Format.preAlert(v) },
            onDismiss = { editPreAlert = false },
        ) { Alarms.save(context, alarm.copy(preAlertMinutes = it)) }
    }
    if (editSnooze) {
        val defaultLabel = stringResource(R.string.default_value, Format.minutes(defaults.snoozeMinutes))
        OptionDialog(
            title = stringResource(R.string.snooze_length),
            options = listOf<Int?>(null) + SNOOZE_CHOICES,
            selected = alarm.snoozeMinutes,
            label = { v -> v?.let(Format::minutes) ?: defaultLabel },
            onDismiss = { editSnooze = false },
        ) { Alarms.save(context, alarm.copy(snoozeMinutes = it)) }
    }
    if (editRamp) {
        val defaultLabel = stringResource(R.string.default_value, Format.ramp(defaults.rampSeconds))
        OptionDialog(
            title = stringResource(R.string.ramp_title),
            options = listOf<Int?>(null) + RAMP_CHOICES,
            selected = alarm.rampSeconds,
            label = { v -> v?.let(Format::ramp) ?: defaultLabel },
            onDismiss = { editRamp = false },
        ) { Alarms.save(context, alarm.copy(rampSeconds = it)) }
    }
    if (editPause) {
        PauseDialog(
            alarm = alarm,
            onDismiss = { editPause = false },
            onPause = { resume, amount, unit ->
                editPause = false
                saveAndAnnounce(
                    context,
                    alarm.copy(
                        pausedUntil = resume, enabled = true, snoozeUntil = null,
                        lastPauseAmount = amount, lastPauseUnit = unit,
                    ),
                )
            },
            onResume = {
                editPause = false
                saveAndAnnounce(context, alarm.copy(pausedUntil = null))
            },
        )
    }
    if (editLabel) {
        var text by rememberSaveable { mutableStateOf(alarm.label) }
        AlertDialog(
            onDismissRequest = { editLabel = false },
            title = { Text(stringResource(R.string.label)) },
            text = { OutlinedTextField(text, { text = it }, singleLine = true, placeholder = { Text(stringResource(R.string.label_placeholder)) }) },
            confirmButton = {
                TextButton(onClick = {
                    editLabel = false
                    Alarms.save(context, alarm.copy(label = text.trim()))
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { editLabel = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun NextLine(alarm: Alarm, now: Long) {
    val snooze = alarm.snoozeUntil?.takeIf { it > now }
    val next = remember(alarm, now) { Alarms.nextFireMillis(alarm, now) }
    val text = when {
        snooze != null && snooze == next -> {
            val t = Instant.ofEpochMilli(snooze).atZone(ZoneId.systemDefault())
            stringResource(R.string.snoozing_until, Format.time(t))
        }
        next == null && alarm.enabled -> stringResource(R.string.no_more_occurrences)
        next == null -> return
        else -> {
            val t = Instant.ofEpochMilli(next).atZone(ZoneId.systemDefault())
            "${Format.relativeDay(t.toLocalDate(), LocalDate.now())}, ${Format.time(t)} · ${Format.until(next, now)}"
        }
    }
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun DayCircles(selected: Set<DayOfWeek>, onToggle: (DayOfWeek) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        DayOfWeek.entries.forEach { d ->
            val on = d in selected
            Surface(
                shape = CircleShape,
                color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(38.dp).clip(CircleShape)
                    .toggleable(value = on, role = Role.Checkbox) { onToggle(d) }
                    .clearAndSetSemantics { contentDescription = Format.longDay(d) },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(Format.shortDay(d), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun DetailRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.padding(end = 16.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}


@Composable
private fun profileLabel(p: AlarmProfile): String =
    if (p.id == DEFAULT_PROFILE_ID && p.name == DEFAULT_PROFILE_NAME) stringResource(R.string.profile_default) else p.name

/** Eine Zeile unter der App-Leiste: links das Profil-Menü (wählen, anlegen, umbenennen, löschen), rechts die Sortierung. */
@Composable
private fun ProfileBar(profiles: List<AlarmProfile>, activeId: String, sort: AlarmSort) {
    val context = LocalContext.current
    var adding by rememberSaveable { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val active = profiles.firstOrNull { it.id == activeId } ?: profiles.first()

    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 0.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Box(Modifier.weight(1f, fill = false)) {
            FilterChip(
                selected = true,
                onClick = { menu = true },
                label = { Text(profileLabel(active), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                trailingIcon = { Icon(Icons.Filled.ArrowDropDown, stringResource(R.string.profile_menu)) },
            )
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                profiles.forEach { p ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                profileLabel(p),
                                fontWeight = if (p.id == active.id) FontWeight.Bold else FontWeight.Normal,
                            )
                        },
                        trailingIcon = if (p.id == active.id) ({ Icon(Icons.Filled.Check, null) }) else null,
                        onClick = {
                            menu = false
                            AlarmStore.selectProfile(p.id)
                        },
                    )
                }
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.profile_add)) },
                    onClick = { menu = false; adding = true },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.profile_rename)) },
                    onClick = { menu = false; renaming = true },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.profile_delete)) },
                    enabled = profiles.size > 1,
                    onClick = { menu = false; deleting = true },
                )
            }
        }
        SortButton(sort)
    }

    if (adding) {
        ProfileNameDialog(stringResource(R.string.profile_add), "", onDismiss = { adding = false }) {
            adding = false
            AlarmStore.addProfile(it)
        }
    }
    if (renaming) {
        ProfileNameDialog(stringResource(R.string.profile_rename), active.name, onDismiss = { renaming = false }) {
            renaming = false
            AlarmStore.renameProfile(active.id, it)
        }
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.profile_delete)) },
            text = { Text(stringResource(R.string.profile_delete_confirm, profileLabel(active))) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = false
                    Alarms.deleteProfile(context, active.id)
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun ProfileNameDialog(title: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(MAX_PROFILE_NAME) },
                singleLine = true,
                label = { Text(stringResource(R.string.profile_name)) },
            )
        },
        confirmButton = {
            TextButton(enabled = cleanProfileName(text) != null, onClick = { onConfirm(text) }) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}


/** Auswahl der Listenreihenfolge (Zeit / Datum / Name); bleibt über Neustarts erhalten. */
@Composable
private fun SortButton(current: AlarmSort) {
    var open by remember { mutableStateOf(false) }
    fun name(s: AlarmSort) = when (s) {
        AlarmSort.DATE -> R.string.sort_date
        AlarmSort.CURRENT_TIME -> R.string.sort_current_time
        AlarmSort.NAME -> R.string.sort_name
    }
    run {
        Box {
            TextButton(onClick = { open = true }) {
                Text(stringResource(R.string.sort_label) + ": " + stringResource(name(current)), style = MaterialTheme.typography.labelLarge)
                Icon(Icons.Filled.ArrowDropDown, null)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                AlarmSort.entries.forEach { s ->
                    DropdownMenuItem(
                        text = { Text(stringResource(name(s))) },
                        onClick = {
                            open = false
                            AlarmStore.updateSettings(AlarmStore.settings.value.copy(alarmSort = s))
                        },
                    )
                }
            }
        }
    }
}
