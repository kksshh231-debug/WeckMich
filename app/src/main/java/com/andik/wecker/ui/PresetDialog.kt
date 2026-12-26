package com.andik.wecker.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import com.andik.wecker.model.DEFAULT_PROFILE_NAME
import java.io.File
import androidx.compose.ui.window.DialogProperties
import com.andik.wecker.R
import com.andik.wecker.alarm.Alarms
import com.andik.wecker.data.AlarmStore
import com.andik.wecker.data.PresetRepository
import com.andik.wecker.data.RefreshOutcome
import com.andik.wecker.model.Format
import com.andik.wecker.model.PresetAlarm
import com.andik.wecker.model.PresetCatalog
import com.andik.wecker.model.WorkPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** Arbeitszeit-Presets durchsuchen und als neue Wecker übernehmen – ohne vorhandene Wecker zu verändern. */
@Composable
fun PresetDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var all by remember { mutableStateOf(emptyList<WorkPreset>()) }
    var query by remember { mutableStateOf("") }
    var company by remember { mutableStateOf<String?>(null) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }

    suspend fun reload() {
        all = withContext(Dispatchers.IO) { PresetRepository.loadAll(context) }
    }
    LaunchedEffect(Unit) { reload() }

    val companies = remember(all) { PresetCatalog.companies(all) }
    // Eine nach dem Neuladen verschwundene Firma nicht als Filter hängen lassen.
    val activeCompany = company?.takeIf { it in companies }
    val shown = remember(all, query, activeCompany) { PresetCatalog.filter(all, query, activeCompany) }
    val selected = shown.firstOrNull { it.id == selectedId }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val count = withContext(Dispatchers.IO) {
                runCatching {
                    val text = context.contentResolver.openInputStream(uri)!!.use { PresetRepository.readLimited(it, PresetRepository.MAX_IMPORT_BYTES) }
                    text?.let { PresetRepository.importUser(context, it) }
                }.getOrNull()
            }
            if (count == null) {
                Toast.makeText(context, R.string.preset_import_failed, Toast.LENGTH_LONG).show()
            } else {
                reload()
                Toast.makeText(context, context.getString(R.string.preset_import_done, count), Toast.LENGTH_LONG).show()
            }
        }
    }

    fun addSelected(toNewProfile: Boolean) {
        val preset = selected ?: return
        val profileId = if (toNewProfile) {
            AlarmStore.addProfile(PresetCatalog.profileNameFor(preset))?.id
        } else {
            AlarmStore.activeProfileId.value
        }
        if (profileId == null) {
            Toast.makeText(context, R.string.preset_add_failed_profiles, Toast.LENGTH_LONG).show()
            return
        }
        val alarms = PresetCatalog.toAlarms(preset, profileId, LocalDate.now()) { AlarmStore.nextId() }
        alarms.forEach { Alarms.save(context, it) }
        val target = AlarmStore.profiles.value.firstOrNull { it.id == profileId }?.name.orEmpty()
        Toast.makeText(context, context.getString(R.string.preset_added, alarms.size, target), Toast.LENGTH_LONG).show()
        onDismiss()
    }

    var showSubmitChoice by remember { mutableStateOf(false) }
    var pickFor by remember { mutableStateOf<ProfileAction?>(null) }

    fun openSubmitPage() {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PresetRepository.SUBMIT_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, R.string.preset_open_failed, Toast.LENGTH_LONG).show()
        }
    }

    /** JSON des Profils oder `null` (mit Hinweis), wenn es nichts Darstellbares enthält. */
    fun exportJson(profileId: String): String? {
        val name = AlarmStore.profiles.value.firstOrNull { it.id == profileId }?.name ?: DEFAULT_PROFILE_NAME
        val alarms = AlarmStore.alarms.value.filter { it.profileId == profileId }
        val json = PresetRepository.exportProfileAsPresetJson(name, alarms)
        if (PresetCatalog.parse(json).isNullOrEmpty()) {
            Toast.makeText(context, R.string.preset_export_empty, Toast.LENGTH_LONG).show()
            return null
        }
        return json
    }

    fun shareProfile(profileId: String) {
        val json = exportJson(profileId) ?: return
        val name = AlarmStore.profiles.value.firstOrNull { it.id == profileId }?.name.orEmpty()
        scope.launch {
            val uri = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(context.cacheDir, "shared_presets").apply { mkdirs() }
                    val file = File(dir, safeFileName(name))
                    file.writeText(json, Charsets.UTF_8)
                    FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
                }.getOrNull()
            }
            if (uri == null) {
                Toast.makeText(context, R.string.preset_share_failed, Toast.LENGTH_LONG).show()
                return@launch
            }
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri("", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            try {
                context.startActivity(Intent.createChooser(send, context.getString(R.string.preset_share)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: ActivityNotFoundException) {
                Toast.makeText(context, R.string.preset_share_failed, Toast.LENGTH_LONG).show()
            }
        }
    }

    fun copyAndSubmit(profileId: String) {
        val json = exportJson(profileId) ?: return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("preset", json))
        Toast.makeText(context, R.string.preset_copied, Toast.LENGTH_LONG).show()
        openSubmitPage()
    }

    fun runProfileAction(action: ProfileAction, profileId: String) {
        if (action == ProfileAction.SHARE) shareProfile(profileId) else copyAndSubmit(profileId)
    }

    /** Bei mehreren Profilen zuerst auswählen lassen, bei genau einem direkt dieses nehmen. */
    fun startProfileAction(action: ProfileAction) {
        val profiles = AlarmStore.profiles.value
        if (profiles.size >= 2) pickFor = action
        else runProfileAction(action, profiles.firstOrNull()?.id ?: AlarmStore.activeProfileId.value)
    }

    pickFor?.let { action ->
        val profiles = AlarmStore.profiles.value
        val active = AlarmStore.activeProfileId.value
        AlertDialog(
            onDismissRequest = { pickFor = null },
            title = { Text(stringResource(R.string.preset_pick_profile)) },
            text = {
                Column {
                    profiles.forEach { p ->
                        TextButton(
                            onClick = { pickFor = null; runProfileAction(action, p.id) },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(if (p.id == active) p.name + " \u2713" else p.name, modifier = Modifier.fillMaxWidth()) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { pickFor = null }) { Text(stringResource(R.string.preset_cancel)) } },
        )
    }

    if (showSubmitChoice) {
        AlertDialog(
            onDismissRequest = { showSubmitChoice = false },
            title = { Text(stringResource(R.string.preset_submit_profile)) },
            text = {
                Column {
                    TextButton(onClick = { showSubmitChoice = false; startProfileAction(ProfileAction.COPY_SUBMIT) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.preset_submit_copy_open), modifier = Modifier.fillMaxWidth())
                    }
                    TextButton(onClick = { showSubmitChoice = false; openSubmitPage() }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.preset_submit_open_only), modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { showSubmitChoice = false }) { Text(stringResource(R.string.preset_cancel)) } },
        )
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.92f).padding(12.dp).imePadding(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.preset_title), style = MaterialTheme.typography.titleLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        shape = RoundedCornerShape(28.dp),
                        placeholder = { Text(stringResource(R.string.preset_search)) },
                        modifier = Modifier.weight(1f),
                    )
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(selected = activeCompany == null, onClick = { company = null }, label = { Text(stringResource(R.string.preset_all)) })
                    }
                    items(companies) { c ->
                        FilterChip(selected = activeCompany == c, onClick = { company = c }, label = { Text(c) })
                    }
                }
                OutlinedButton(
                    enabled = !refreshing,
                    onClick = {
                        refreshing = true
                        scope.launch {
                            val outcome = withContext(Dispatchers.IO) { PresetRepository.refreshRemote(context) }
                            refreshing = false
                            val msg = when (outcome) {
                                is RefreshOutcome.Ok -> { reload(); context.getString(R.string.preset_refresh_done, outcome.count) }
                                RefreshOutcome.NetworkError -> context.getString(R.string.preset_refresh_failed_network)
                                RefreshOutcome.InvalidData -> context.getString(R.string.preset_refresh_failed_invalid)
                            }
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(if (refreshing) R.string.preset_refreshing else R.string.preset_refresh)) }

                if (shown.isEmpty()) {
                    Text(
                        stringResource(R.string.preset_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f).padding(8.dp),
                    )
                } else {
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(shown, key = { it.id }) { p ->
                            PresetCard(p, expanded = p.id == selectedId, onClick = { selectedId = if (p.id == selectedId) null else p.id })
                        }
                    }
                }

                Button(enabled = selected != null, onClick = { addSelected(true) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.preset_add_new_profile))
                }
                OutlinedButton(enabled = selected != null, onClick = { addSelected(false) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.preset_add_current))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                        modifier = Modifier.weight(1f),
                    ) { Text(stringResource(R.string.preset_import_file)) }
                    OutlinedButton(
                        onClick = { startProfileAction(ProfileAction.SHARE) },
                        modifier = Modifier.weight(1f),
                    ) { Text(stringResource(R.string.preset_share)) }
                }
                OutlinedButton(onClick = { showSubmitChoice = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.preset_submit_profile))
                }
                TextButton(onClick = onDismiss, modifier = Modifier.align(androidx.compose.ui.Alignment.End)) { Text(stringResource(R.string.preset_close)) }
            }
        }
    }
}

@Composable
private fun PresetCard(p: WorkPreset, expanded: Boolean, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (expanded) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(p.title, style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.preset_company_count, p.company, p.alarms.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (expanded) {
                if (p.description.isNotBlank()) Text(p.description, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(4.dp))
                p.alarms.forEach { a -> Text(previewLine(a), style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}

private fun previewLine(a: PresetAlarm): String {
    val days = if (a.days.isEmpty()) "" else a.days.sorted().joinToString("") { DayOfWeek.of(it).getDisplayName(TextStyle.NARROW, Locale.getDefault()) }
    val cycle = if (a.intervalWeeks > 1) " · ${a.intervalWeeks}w" else ""
    val label = a.label.takeIf { it.isNotBlank() }?.let { "  $it" }.orEmpty()
    return "${Format.time(a.hour, a.minute)}$label  ${days}$cycle".trimEnd()
}

private enum class ProfileAction { SHARE, COPY_SUBMIT }

/** Dateiname aus dem Profilnamen: nur Buchstaben/Ziffern/`_`/`-`, höchstens 40 Zeichen. */
internal fun safeFileName(profileName: String): String {
    val base = profileName.replace(Regex("[^\\p{L}\\p{N}_-]+"), "_").trim('_').take(40).ifEmpty { "profile" }
    return "weckmich-preset-$base.json"
}
