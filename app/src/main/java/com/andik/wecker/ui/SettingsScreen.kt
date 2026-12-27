package com.andik.wecker.ui

import com.andik.wecker.model.timeColorArgb
import com.andik.wecker.model.TIME_COLOR_CHOICES
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.ui.semantics.Role
import com.andik.wecker.R
import java.time.LocalDate
import com.andik.wecker.model.PresetCatalog
import com.andik.wecker.data.ImportStep
import com.andik.wecker.data.ImportSource
import androidx.compose.ui.res.stringResource
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.andik.wecker.alarm.Alarms
import com.andik.wecker.alarm.Issue
import com.andik.wecker.alarm.Reliability
import com.andik.wecker.data.AlarmStore
import com.andik.wecker.model.Alarm
import com.andik.wecker.model.AppThemeMode
import com.andik.wecker.model.Recurrence
import com.andik.wecker.model.Format
import com.andik.wecker.model.RAMP_CHOICES
import com.andik.wecker.model.LIST_FONT_CHOICES
import com.andik.wecker.model.AUDIO_OUTPUT_HEADSET_ONLY
import com.andik.wecker.model.AUDIO_OUTPUT_SYSTEM
import com.andik.wecker.model.OVERLAY_COLOR_CHOICES
import com.andik.wecker.model.RING_SECONDS_CHOICES
import com.andik.wecker.model.overlayColorArgb
import com.andik.wecker.model.SNOOZE_CHOICES
import java.time.LocalTime

private const val MAX_BACKUP_BYTES = 2 * 1024 * 1024

private data class Choice(val title: String, val options: List<Pair<Int, String>>, val current: Int, val apply: (Int) -> Unit)

private val overlayColorNames = listOf(
    R.string.overlay_color_dark, R.string.overlay_color_blue, R.string.overlay_color_indigo,
    R.string.overlay_color_emerald, R.string.overlay_color_burgundy, R.string.overlay_color_slate,
    R.string.overlay_color_white,
)

private val timeColorNames = listOf(
    R.string.time_color_blue, R.string.time_color_purple, R.string.time_color_emerald,
    R.string.time_color_amber, R.string.time_color_orange, R.string.time_color_red, R.string.time_color_cyan,
)

/** Runder Farbmuster-Punkt mit dünnem Rand. */
@Composable
private fun Swatch(argb: Int) {
    Box(
        Modifier.size(20.dp)
            .background(androidx.compose.ui.graphics.Color(argb), CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
    )
}

/** Auswahlfeld als Dropdown-Menü ([ExposedDropdownMenuBox]); [fallbackLabel] erscheint, wenn der Wert nicht in der Liste steht. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DropdownSetting(
    title: String,
    options: List<Pair<Int, String>>,
    selected: Int,
    fallbackLabel: String,
    onSelect: (Int) -> Unit,
    enabled: Boolean = true,
    swatches: List<Int>? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { if (enabled) expanded = it },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        OutlinedTextField(
            value = options.firstOrNull { it.first == selected }?.second ?: fallbackLabel,
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
            label = { Text(title) },
            leadingIcon = swatches?.getOrNull(selected)?.let { c -> { Swatch(c) } },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = RoundedCornerShape(16.dp),
        ) {
            options.forEach { (value, label) ->
                DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            swatches?.getOrNull(value)?.let {
                                Swatch(it)
                                Spacer(Modifier.width(12.dp))
                            }
                            Text(label)
                        }
                    },
                    trailingIcon = if (value == selected) ({ Text("\u2713") }) else null,
                    onClick = {
                        onSelect(value)
                        expanded = false
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val settings by AlarmStore.settings.collectAsState()
    var choice by remember { mutableStateOf<Choice?>(null) }
    var issues by remember { mutableStateOf(emptyList<Issue>()) }
    var canOverlay by remember { mutableStateOf(android.provider.Settings.canDrawOverlays(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        issues = Reliability.issues(context)
        canOverlay = android.provider.Settings.canDrawOverlays(context)
    }

    val snoozeOptions = SNOOZE_CHOICES.map { it to Format.minutes(it) }
    val untilDismissed = stringResource(R.string.ring_until_dismissed)
    val ringOptions = RING_SECONDS_CHOICES.map { it to if (it == 0) untilDismissed else Format.duration(it) }
    val fontSmall = stringResource(R.string.list_font_small)
    val fontMedium = stringResource(R.string.list_font_medium)
    val fontLarge = stringResource(R.string.list_font_large)
    val fontOptions = LIST_FONT_CHOICES.map { it to when (it) { LIST_FONT_CHOICES.first() -> fontSmall; LIST_FONT_CHOICES.last() -> fontLarge; else -> fontMedium } }
    val rampOptions = RAMP_CHOICES.map { it to Format.ramp(it) }
    val snoozeTitle = stringResource(R.string.snooze_length)
    val rampTitle = stringResource(R.string.ramp_dialog_title)
    val testLabel = stringResource(R.string.test_alarm_label)
    val scope = rememberCoroutineScope()
    // Gelesener Inhalt der gewählten Sicherungsdatei, bis das Überschreiben bestätigt ist.
    var pendingImport by remember { mutableStateOf<String?>(null) }
    var importStep by remember { mutableStateOf(ImportStep.NONE) }
    fun cancelImport() { pendingImport = null; importStep = ImportStep.NONE }
    var showPresets by remember { mutableStateOf(false) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val json = AlarmStore.exportBackupJson()
                    context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                }.isSuccess
            }
            Toast.makeText(context, if (ok) R.string.backup_export_done else R.string.backup_export_failed, Toast.LENGTH_LONG).show()
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)!!.use { input ->
                        val bytes = input.readBytes()
                        require(bytes.size <= MAX_BACKUP_BYTES)
                        String(bytes, Charsets.UTF_8)
                    }
                }.getOrNull()
            }
            if (text == null) {
                Toast.makeText(context, R.string.backup_read_failed, Toast.LENGTH_LONG).show()
            } else {
                val cleaned = PresetCatalog.stripBom(text)
                val step = ImportSource.firstStep(ImportSource.detect(cleaned))
                if (step == ImportStep.NONE) {
                    Toast.makeText(context, R.string.backup_import_failed, Toast.LENGTH_LONG).show()
                } else {
                    pendingImport = cleaned
                    importStep = step
                }
            }
        }
    }
    if (showPresets) PresetDialog(onDismiss = { showPresets = false })
    fun label(options: List<Pair<Int, String>>, v: Int) = options.firstOrNull { it.first == v }?.second ?: "$v"

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            ListItem(
                headlineContent = { Text(stringResource(R.string.default_snooze)) },
                supportingContent = { Text(stringResource(R.string.default_snooze_sub, label(snoozeOptions, settings.snoozeMinutes))) },
                modifier = Modifier.clickable {
                    choice = Choice(snoozeTitle, snoozeOptions, settings.snoozeMinutes) {
                        AlarmStore.updateSettings(AlarmStore.settings.value.copy(snoozeMinutes = it))
                    }
                },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.default_ramp)) },
                supportingContent = { Text(stringResource(R.string.default_ramp_sub, label(rampOptions, settings.rampSeconds))) },
                modifier = Modifier.clickable {
                    choice = Choice(rampTitle, rampOptions, settings.rampSeconds) {
                        AlarmStore.updateSettings(AlarmStore.settings.value.copy(rampSeconds = it))
                    }
                },
            )

            ListItem(
                headlineContent = { Text(stringResource(R.string.flip_to_snooze)) },
                supportingContent = { Text(stringResource(R.string.flip_to_snooze_sub)) },
                trailingContent = { Switch(checked = settings.flipToSnooze, onCheckedChange = null) },
                modifier = Modifier.toggleable(settings.flipToSnooze, role = Role.Switch) {
                    AlarmStore.updateSettings(AlarmStore.settings.value.copy(flipToSnooze = it))
                },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.headset_double_tap)) },
                supportingContent = { Text(stringResource(R.string.headset_double_tap_sub)) },
                trailingContent = { Switch(checked = settings.headsetDoubleTapDismiss, onCheckedChange = null) },
                modifier = Modifier.toggleable(settings.headsetDoubleTapDismiss, role = Role.Switch) {
                    AlarmStore.updateSettings(AlarmStore.settings.value.copy(headsetDoubleTapDismiss = it))
                },
            )

            Text(
                stringResource(R.string.notification_display),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 4.dp),
            )
            DropdownSetting(
                title = stringResource(R.string.ring_for),
                options = ringOptions,
                selected = settings.effectiveRingSeconds,
                fallbackLabel = Format.duration(settings.effectiveRingSeconds),
                onSelect = { AlarmStore.updateSettings(AlarmStore.settings.value.withRingSeconds(it)) },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.banner_only)) },
                supportingContent = { Text(stringResource(R.string.banner_only_sub)) },
                trailingContent = { Switch(checked = settings.bannerOnly, onCheckedChange = null) },
                modifier = Modifier.toggleable(settings.bannerOnly, role = Role.Switch) {
                    AlarmStore.updateSettings(AlarmStore.settings.value.copy(bannerOnly = it))
                },
            )
            if (settings.bannerOnly && !canOverlay) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.overlay_permission_needed)) },
                    supportingContent = {
                        OutlinedButton(onClick = {
                            runCatching {
                                context.startActivity(
                                    android.content.Intent(
                                        android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        android.net.Uri.parse("package:${context.packageName}"),
                                    ),
                                )
                            }
                        }) { Text(stringResource(R.string.overlay_permission_button)) }
                    },
                )
            }
            DropdownSetting(
                title = stringResource(R.string.overlay_size),
                options = listOf(1 to stringResource(R.string.overlay_size_compact), 0 to stringResource(R.string.overlay_size_large)),
                selected = if (settings.compactOverlay) 1 else 0,
                fallbackLabel = "",
                enabled = settings.bannerOnly,
                onSelect = { AlarmStore.updateSettings(AlarmStore.settings.value.copy(compactOverlay = it == 1)) },
            )
            DropdownSetting(
                title = stringResource(R.string.overlay_color_display),
                options = OVERLAY_COLOR_CHOICES.mapIndexed { i, hex -> i to stringResource(overlayColorNames[i]) },
                selected = OVERLAY_COLOR_CHOICES.indexOf(settings.overlayColor).let { if (it < 0) 0 else it },
                fallbackLabel = "",
                enabled = true,
                swatches = OVERLAY_COLOR_CHOICES.map { overlayColorArgb(it) },
                onSelect = { AlarmStore.updateSettings(AlarmStore.settings.value.copy(overlayColor = OVERLAY_COLOR_CHOICES[it])) },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.notify_when_active)) },
                supportingContent = { Text(stringResource(R.string.notify_when_active_sub)) },
                trailingContent = { Switch(checked = settings.notifyWhenActive, onCheckedChange = null) },
                modifier = Modifier.toggleable(settings.notifyWhenActive, role = Role.Switch) {
                    AlarmStore.updateSettings(AlarmStore.settings.value.copy(notifyWhenActive = it))
                },
            )
            DropdownSetting(
                title = stringResource(R.string.list_font_size),
                options = fontOptions,
                selected = settings.listTimeFontSize,
                fallbackLabel = "${settings.listTimeFontSize}sp",
                onSelect = { AlarmStore.updateSettings(AlarmStore.settings.value.copy(listTimeFontSize = it)) },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.time_color_enabled)) },
                supportingContent = { Text(stringResource(R.string.time_color_enabled_sub)) },
                trailingContent = { Switch(checked = settings.timeColorEnabled, onCheckedChange = null) },
                modifier = Modifier.toggleable(settings.timeColorEnabled, role = Role.Switch) {
                    AlarmStore.updateSettings(AlarmStore.settings.value.copy(timeColorEnabled = it))
                },
            )
            DropdownSetting(
                title = stringResource(R.string.time_color_main),
                options = TIME_COLOR_CHOICES.mapIndexed { i, _ -> i to stringResource(timeColorNames[i]) },
                selected = TIME_COLOR_CHOICES.indexOf(settings.timeColor).let { if (it < 0) 0 else it },
                fallbackLabel = "",
                enabled = settings.timeColorEnabled,
                swatches = TIME_COLOR_CHOICES.map { timeColorArgb(it) },
                onSelect = { AlarmStore.updateSettings(AlarmStore.settings.value.copy(timeColor = TIME_COLOR_CHOICES[it])) },
            )
            DropdownSetting(
                title = stringResource(R.string.time_color_pre),
                options = TIME_COLOR_CHOICES.mapIndexed { i, _ -> i to stringResource(timeColorNames[i]) },
                selected = TIME_COLOR_CHOICES.indexOf(settings.preAlertTimeColor).let { if (it < 0) 0 else it },
                fallbackLabel = "",
                enabled = settings.timeColorEnabled,
                swatches = TIME_COLOR_CHOICES.map { timeColorArgb(it) },
                onSelect = { AlarmStore.updateSettings(AlarmStore.settings.value.copy(preAlertTimeColor = TIME_COLOR_CHOICES[it])) },
            )

            DropdownSetting(
                title = stringResource(R.string.theme_mode),
                options = listOf(
                    0 to stringResource(R.string.theme_system), 1 to stringResource(R.string.theme_light),
                    2 to stringResource(R.string.theme_dark_gray), 3 to stringResource(R.string.theme_amoled),
                ),
                selected = settings.themeMode.ordinal,
                fallbackLabel = "",
                onSelect = { AlarmStore.updateSettings(AlarmStore.settings.value.copy(themeMode = AppThemeMode.entries[it])) },
            )
            DropdownSetting(
                title = stringResource(R.string.audio_output),
                options = listOf(0 to stringResource(R.string.audio_output_system), 1 to stringResource(R.string.audio_output_headset_only)),
                selected = if (settings.audioOutput == AUDIO_OUTPUT_HEADSET_ONLY) 1 else 0,
                fallbackLabel = "",
                onSelect = {
                    AlarmStore.updateSettings(
                        AlarmStore.settings.value.copy(audioOutput = if (it == 1) AUDIO_OUTPUT_HEADSET_ONLY else AUDIO_OUTPUT_SYSTEM),
                    )
                },
            )
            if (settings.audioOutput == AUDIO_OUTPUT_HEADSET_ONLY) {
                Text(
                    stringResource(R.string.audio_output_headset_only_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }

            Text(
                stringResource(R.string.preset_section),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 8.dp),
            )
            Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.preset_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(4.dp),
                )
                OutlinedButton(onClick = { showPresets = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.preset_menu))
                }
            }

            Text(
                stringResource(R.string.backup_section),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 8.dp),
            )
            Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.backup_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(4.dp),
                )
                OutlinedButton(onClick = { exportLauncher.launch("weckmich-profile.json") }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.backup_export))
                }
                OutlinedButton(
                    onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.backup_import)) }
            }

            Text(
                stringResource(R.string.reliability),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 8.dp),
            )
            Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (issues.isEmpty()) {
                    Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                        Text(stringResource(R.string.all_set), Modifier.padding(start = 12.dp))
                    }
                }
                issues.forEach { IssueCard(it) }
                Text(
                    stringResource(R.string.test_advice),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(4.dp),
                )
                OutlinedButton(
                    onClick = {
                        val t = LocalTime.now()
                        Alarms.save(
                            context,
                            Alarm(
                                id = AlarmStore.nextId(), hour = t.hour, minute = t.minute, enabled = false,
                                label = testLabel, recurrence = Recurrence(), temporary = true,
                                snoozeUntil = System.currentTimeMillis() + 60_000L,
                            ),
                        )
                        Toast.makeText(context, R.string.test_alarm_toast, Toast.LENGTH_LONG).show()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.test_alarm_button)) }
            }
        }
    }

    pendingImport?.let { raw ->
        when (importStep) {
            ImportStep.WHAT -> AlertDialog(
                onDismissRequest = { cancelImport() },
                title = { Text(stringResource(R.string.import_what_title)) },
                text = {
                    Column {
                        TextButton(onClick = { importStep = ImportSource.afterWhat(alarmsOnly = true) }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.import_what_alarms), modifier = Modifier.fillMaxWidth())
                        }
                        TextButton(onClick = { importStep = ImportSource.afterWhat(alarmsOnly = false) }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.import_what_all), modifier = Modifier.fillMaxWidth())
                        }
                    }
                },
                confirmButton = {},
                dismissButton = { TextButton(onClick = { cancelImport() }) { Text(stringResource(R.string.cancel)) } },
            )
            ImportStep.WHERE -> {
                val profiles = AlarmStore.profiles.collectAsState().value
                val active = AlarmStore.activeProfileId.collectAsState().value
                fun addAlarmsTo(targetProfileId: String?) {
                    cancelImport()
                    val presets = ImportSource.alarmPresets(raw)
                    if (presets.isEmpty()) {
                        Toast.makeText(context, R.string.import_nothing, Toast.LENGTH_LONG).show()
                        return
                    }
                    val pid = targetProfileId ?: AlarmStore.addProfile(ImportSource.suggestedProfileName(presets))?.id
                    if (pid == null) {
                        Toast.makeText(context, R.string.preset_add_failed_profiles, Toast.LENGTH_LONG).show()
                        return
                    }
                    val alarms = PresetCatalog.toAlarms(presets, pid, LocalDate.now()) { AlarmStore.nextId() }
                    alarms.forEach { Alarms.save(context, it) }
                    val name = AlarmStore.profiles.value.firstOrNull { it.id == pid }?.name.orEmpty()
                    Toast.makeText(context, context.getString(R.string.preset_added, alarms.size, name), Toast.LENGTH_LONG).show()
                }
                AlertDialog(
                    onDismissRequest = { cancelImport() },
                    title = { Text(stringResource(R.string.import_where_title)) },
                    text = {
                        Column {
                            TextButton(onClick = { addAlarmsTo(null) }, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.preset_add_new_profile), modifier = Modifier.fillMaxWidth())
                            }
                            profiles.forEach { p ->
                                TextButton(onClick = { addAlarmsTo(p.id) }, modifier = Modifier.fillMaxWidth()) {
                                    Text(if (p.id == active) p.name + " \u2713" else p.name, modifier = Modifier.fillMaxWidth())
                                }
                            }
                        }
                    },
                    confirmButton = {},
                    dismissButton = { TextButton(onClick = { cancelImport() }) { Text(stringResource(R.string.cancel)) } },
                )
            }
            ImportStep.CONFIRM_RESTORE -> AlertDialog(
                onDismissRequest = { cancelImport() },
                title = { Text(stringResource(R.string.backup_import_title)) },
                text = { Text(stringResource(R.string.backup_import_confirm)) },
                confirmButton = {
                    TextButton(onClick = {
                        cancelImport()
                        val result = Alarms.importBackup(context, raw)
                        val msg = result.fold(
                            onSuccess = { context.getString(R.string.backup_import_done, it) },
                            onFailure = { context.getString(R.string.backup_import_failed) },
                        )
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    }) { Text(stringResource(R.string.backup_import_replace)) }
                },
                dismissButton = { TextButton(onClick = { cancelImport() }) { Text(stringResource(R.string.cancel)) } },
            )
            ImportStep.NONE -> Unit
        }
    }

    choice?.let { c ->
        OptionDialog(
            title = c.title,
            options = c.options.map { it.first },
            selected = c.current,
            label = { v -> c.options.first { it.first == v }.second },
            onDismiss = { choice = null },
            onSelect = c.apply,
        )
    }
}
