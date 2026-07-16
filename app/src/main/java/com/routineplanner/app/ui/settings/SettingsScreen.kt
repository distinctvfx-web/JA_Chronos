package com.routineplanner.app.ui.settings

import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.background
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.routineplanner.app.data.entity.TagEntity
import com.routineplanner.app.ui.PlannerViewModel
import com.routineplanner.app.ui.common.TagAddDialog
import com.routineplanner.app.ui.common.ColorPickerDialog
import com.routineplanner.app.ui.theme.ThemeMode
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(vm: PlannerViewModel, themeMode: ThemeMode, onCycleTheme: () -> Unit) {
    val tags by vm.tags.collectAsState()
    var editingTag by remember { mutableStateOf<TagEntity?>(null) }
    var showTagDialog by remember { mutableStateOf(false) }
    var creatingTag by remember { mutableStateOf(false) }

    val sectionOpen = remember { mutableStateMapOf("Tags" to false, "Appearance" to false, "Sections" to false, "Quiet" to false, "Google" to false, "Sound" to false, "Backup" to false) }

    // ── Backup / restore ──
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var pendingImport by remember { mutableStateOf<android.net.Uri?>(null) }

    // ── Notification sound ──
    val notifSound by vm.notifSound.collectAsState()
    val soundLabel = remember(notifSound) {
        when {
            notifSound == com.routineplanner.app.notification.Notifier.SILENT -> "Silent"
            notifSound.isBlank() -> "System default"
            else -> runCatching {
                android.media.RingtoneManager.getRingtone(ctx, android.net.Uri.parse(notifSound))
                    ?.getTitle(ctx) ?: "Custom"
            }.getOrDefault("Custom")
        }
    }
    val soundPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == android.app.Activity.RESULT_OK) {
            val picked: android.net.Uri? = res.data?.getParcelableExtra(
                android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            // A null URI from the picker means the user chose "None".
            vm.setNotifSound(picked?.toString()
                ?: com.routineplanner.app.notification.Notifier.SILENT)
        }
    }

    val exportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            result = runCatching {
                val bytes = com.routineplanner.app.data.BackupManager.exportToUri(ctx, uri)
                "Backed up (${bytes / 1024} KB)."
            }.getOrElse { "Export failed: ${it.message}" }
            busy = false
        }
    }
    val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) pendingImport = uri }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 96.dp)) {
        item { Text("Settings", style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(vertical = 8.dp)) }

        // ── Tags (top) ──
        item {
            SettingsSection("Tags", sectionOpen["Tags"] == true,
                onToggle = { sectionOpen["Tags"] = !(sectionOpen["Tags"] ?: false) },
                action = {
                    FilledTonalIconButton(onClick = { creatingTag = true; editingTag = null; showTagDialog = true },
                        modifier = Modifier.size(32.dp)) { Icon(Icons.Default.Add, "Add tag") }
                }) {
                Text("Cardio (green), Strength (orange) and Meals (yellow) are the planner category colors. You can recolor them, but they're used to color planner items.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                tags.forEach { tag ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                        .clickable { creatingTag = false; editingTag = tag; showTagDialog = true }
                        .padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(24.dp).clip(CircleShape).background(Color(tag.colorArgb)))
                        Spacer(Modifier.width(12.dp))
                        Text(tag.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        if (tag.builtIn) Text("built-in", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }
        }

        // ── Appearance ──
        item {
            SettingsSection("Appearance", sectionOpen["Appearance"] == true,
                onToggle = { sectionOpen["Appearance"] = !(sectionOpen["Appearance"] ?: false) }) {
                ThemeMode.entries.forEach { mode ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                        .clickable { vm.setTheme(mode) }.padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = themeMode == mode, onClick = { vm.setTheme(mode) })
                        Text(when (mode) {
                            ThemeMode.SYSTEM -> "Follow system"
                            ThemeMode.LIGHT -> "Light"
                            ThemeMode.DARK -> "Dark"
                        })
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                val use24 by vm.use24Hour.collectAsState()
                Text("Time format", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                    .clickable { vm.setUse24Hour(true) }.padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = use24, onClick = { vm.setUse24Hour(true) })
                    Text("24-hour (13:30)")
                }
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                    .clickable { vm.setUse24Hour(false) }.padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = !use24, onClick = { vm.setUse24Hour(false) })
                    Text("am / pm (01:30pm)")
                }
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                val weekMon by vm.weekStartsMonday.collectAsState()
                Text("Week starts on", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                    .clickable { vm.setWeekStartsMonday(true) }.padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = weekMon, onClick = { vm.setWeekStartsMonday(true) })
                    Text("Monday")
                }
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                    .clickable { vm.setWeekStartsMonday(false) }.padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = !weekMon, onClick = { vm.setWeekStartsMonday(false) })
                    Text("Sunday")
                }
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                val southern by vm.southernHemisphere.collectAsState()
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                    .clickable { vm.setSouthernHemisphere(!southern) }
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Southern hemisphere")
                        Text("Sets seasonal colors (summer in Dec–Feb)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = southern, onCheckedChange = { vm.setSouthernHemisphere(it) })
                }

                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                val coloredCards by vm.coloredCards.collectAsState()
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Colored cards")
                        Text("Fill cards with the tag color (old look). Off = gray cards with colored accents.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = coloredCards, onCheckedChange = { vm.setColoredCards(it) })
                }

                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                val trackWorkouts by vm.trackWorkouts.collectAsState()
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Track workouts as habits")
                        Text("Show Cardio and Strength on the Habits page using your scheduled workout days.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = trackWorkouts, onCheckedChange = { vm.setTrackWorkouts(it) })
                }
            }
        }

        // ── Day sections (customizable times) ──
        item {
            SettingsSection("Day sections", sectionOpen["Sections"] == true,
                onToggle = { sectionOpen["Sections"] = !(sectionOpen["Sections"] ?: false) }) {
                DaySectionsSection(vm)
            }
        }

        // ── Quiet hours ──
        item {
            SettingsSection("Quiet hours", sectionOpen["Quiet"] == true,
                onToggle = { sectionOpen["Quiet"] = !(sectionOpen["Quiet"] ?: false) }) {
                QuietHoursSection(vm)
            }
        }

        // ── Google Calendar sync (last) ──
        item {
            SettingsSection("Google Calendar", sectionOpen["Google"] == true,
                onToggle = { sectionOpen["Google"] = !(sectionOpen["Google"] ?: false) }) {
                GoogleSyncSection(vm)
            }
        }
    
        // ── Notification sound ──
        item {
            SettingsSection("Sound", sectionOpen["Sound"] == true,
                onToggle = { sectionOpen["Sound"] = !(sectionOpen["Sound"] ?: false) }) {
                Text("Used for reminders, overdue tasks and work nudges. " +
                    "The ongoing 'clocked in' card stays silent either way.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)

                // Exact alarms can be denied on Android 12+. We fall back to
                // inexact ones (which Android may delay by many minutes), and the
                // user had no way of knowing why their 7:00 reminder arrived at
                // 7:14. Surface it, with a direct link to the toggle.
                val exactOk = remember {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                        ctx.getSystemService(android.app.AlarmManager::class.java)
                            ?.canScheduleExactAlarms() ?: true
                    } else true
                }
                if (!exactOk) {
                    Spacer(Modifier.height(8.dp))
                    Surface(shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp)) {
                            Text("Exact alarms are turned off",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onErrorContainer)
                            Text("Android may delay your reminders by several minutes. " +
                                "Allow exact alarms for on-time notifications.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer)
                            TextButton(onClick = {
                                runCatching {
                                    ctx.startActivity(android.content.Intent(
                                        android.provider.Settings
                                            .ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                        android.net.Uri.parse("package:" + ctx.packageName)))
                                }
                            }) { Text("Open setting") }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth().clickable {
                        val existing = if (notifSound.isBlank() ||
                            notifSound == com.routineplanner.app.notification.Notifier.SILENT) null
                            else android.net.Uri.parse(notifSound)
                        soundPicker.launch(
                            android.content.Intent(android.media.RingtoneManager.ACTION_RINGTONE_PICKER)
                                .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TYPE,
                                    android.media.RingtoneManager.TYPE_NOTIFICATION)
                                .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TITLE,
                                    "Chronos notification sound")
                                .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                                .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_EXISTING_URI,
                                    existing))
                    }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Notification sound",
                            style = MaterialTheme.typography.bodyMedium)
                        Text(soundLabel, style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary)
                    }
                    Text("Change", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary)
                }
                if (notifSound.isNotBlank()) {
                    TextButton(onClick = { vm.setNotifSound("") }) {
                        Text("Reset to system default")
                    }
                }
            }
        }

        // ── Backup & restore ──
        item {
            SettingsSection("Backup", sectionOpen["Backup"] == true,
                onToggle = { sectionOpen["Backup"] = !(sectionOpen["Backup"] ?: false) }) {
                Text("Everything — tasks, notes, habits, workouts and work logs — " +
                    "as one JSON file you keep.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !busy, modifier = Modifier.weight(1f), onClick = {
                        val stamp = com.routineplanner.app.util.DateUtil.format(
                            com.routineplanner.app.util.DateUtil.today())
                        exportLauncher.launch("chronos-backup-$stamp.json")
                    }) { Text("Export") }
                    OutlinedButton(enabled = !busy, modifier = Modifier.weight(1f), onClick = {
                        importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                    }) { Text("Import") }
                }
                if (busy) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                result?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary)
                }
            }
        }
}
    // Import replaces everything — always confirm.
    pendingImport?.let { uri ->
        AlertDialog(onDismissRequest = { pendingImport = null },
            title = { Text("Restore from backup?") },
            text = { Text("This REPLACES all current data in Chronos with the contents " +
                "of that file. Your current tasks, notes, habits and work logs will be lost.") },
            confirmButton = {
                Button(colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error), onClick = {
                    pendingImport = null
                    busy = true
                    scope.launch {
                        result = runCatching {
                            val rows = com.routineplanner.app.data.BackupManager.importFromUri(ctx, uri)
                            // The restored data has different ids, so every alarm we
                            // had scheduled now points at nothing. Re-arm from the
                            // new data before the user sees a "done" message.
                            vm.rescheduleAllAfterRestore()
                            "Restored $rows rows. Restart Chronos to be safe."
                        }.getOrElse { "Import failed: ${it.message}" }
                        busy = false
                    }
                }) { Text("Replace everything") }
            },
            dismissButton = {
                TextButton(onClick = { pendingImport = null }) { Text("Cancel") }
            })
    }

    if (showTagDialog) {
        TagAddDialog(existing = if (creatingTag) null else editingTag,
            onDismiss = { showTagDialog = false },
            onSave = { vm.saveTag(it); showTagDialog = false },
            onDelete = if (creatingTag) null else { t -> vm.deleteTag(t); showTagDialog = false })
    }
}

@Composable
private fun DaySectionsSection(vm: PlannerViewModel) {
    // Recompose when persisted starts change.
    val startsCsv by vm.sectionStarts.collectAsState()
    val dayStart by vm.dayStartMin.collectAsState()
    val dayEnd by vm.dayEndMin.collectAsState()
    var editing by remember { mutableStateOf<Pair<String, Int>?>(null) }  // (key, currentMinute)


    Text("Set when each part of the day begins. The day view shows from the day start to the day end.",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 6.dp))

    // Day window first.
    SectionTimeRow("Day starts", dayStart) { editing = "DAY_START" to dayStart }
    SectionTimeRow("Day ends", dayEnd) { editing = "DAY_END" to dayEnd }
    HorizontalDivider(Modifier.padding(vertical = 6.dp))
    com.routineplanner.app.data.DaySection.entries.forEach { sec ->
        val cur = sec.startMinute
        SectionTimeRow(sec.label, cur, swatch = sec.rail) { editing = sec.name to cur }
    }

    editing?.let { (key, cur) ->
        TimePickerDialog(initialMinute = cur, onDismiss = { editing = null }, onPick = { min ->
            when (key) {
                "DAY_START" -> vm.setDayWindow(min, dayEnd)
                "DAY_END" -> vm.setDayWindow(dayStart, min)
                else -> vm.setSectionStart(com.routineplanner.app.data.DaySection.valueOf(key), min)
            }
            editing = null
        })
    }
    // Touch startsCsv so this recomposes when persisted values load.
    startsCsv?.let { }
}

@Composable
private fun SectionTimeRow(label: String, minute: Int, swatch: Color? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (swatch != null) {
            Box(Modifier.size(12.dp).clip(RoundedCornerShape(50)).background(swatch))
            Spacer(Modifier.width(8.dp))
        }
        Text(label, Modifier.weight(1f))
        Text(com.routineplanner.app.util.TimeUtil.label(minute),
            color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun TimePickerDialog(initialMinute: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    var hour by remember { mutableStateOf(initialMinute / 60) }
    var minute by remember { mutableStateOf(initialMinute % 60) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Set time", style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(bottom = 12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NumberStepper(value = hour, range = 0..23, label = "Hour") { hour = it }
                    Text(":", style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(horizontal = 10.dp))
                    NumberStepper(value = minute, range = 0..59, step = 5, label = "Min") { minute = it }
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { onPick(hour * 60 + minute) }) { Text("Set") }
                }
            }
        }
    }
}

@Composable
private fun NumberStepper(value: Int, range: IntRange, step: Int = 1, label: String, onChange: (Int) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        IconButton(onClick = {
            val n = value + step; onChange(if (n > range.last) range.first else n)
        }) { Icon(Icons.Default.KeyboardArrowUp, "up") }
        Text("%02d".format(value), style = MaterialTheme.typography.headlineSmall)
        IconButton(onClick = {
            val n = value - step; onChange(if (n < range.first) range.last else n)
        }) { Icon(Icons.Default.KeyboardArrowDown, "down") }
    }
}

@Composable
private fun QuietHoursSection(vm: PlannerViewModel) {
    val enabled by vm.quietEnabled.collectAsState()
    val start by vm.quietStart.collectAsState()
    val end by vm.quietEnd.collectAsState()
    var editing by remember { mutableStateOf<String?>(null) }

    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Mute notifications overnight", Modifier.weight(1f))
        Switch(checked = enabled, onCheckedChange = { vm.setQuietEnabled(it) })
    }
    if (enabled) {
        Text("Silences overdue nags, work nudges and the weekly planning prompt. " +
            "Reminders you set for a specific time still fire — you asked for those.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 4.dp))
        SectionTimeRow("From", start) { editing = "START" }
        SectionTimeRow("Until", end) { editing = "END" }
    }
    editing?.let { which ->
        TimePickerDialog(initialMinute = if (which == "START") start else end,
            onDismiss = { editing = null }, onPick = { min ->
                if (which == "START") vm.setQuietHours(min, end) else vm.setQuietHours(start, min)
                editing = null
            })
    }
}

@Composable
private fun SettingsSection(
    title: String, expanded: Boolean, onToggle: () -> Unit,
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val rotation by androidx.compose.animation.core.animateFloatAsState(
        if (expanded) 90f else 0f, label = "chevron")
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    Column(Modifier.fillMaxWidth()
        .shadow(if (dark) 1.dp else 3.dp, RoundedCornerShape(18.dp), clip = false)
        .clip(RoundedCornerShape(18.dp))
        .background(MaterialTheme.colorScheme.surface)
        .then(if (dark) Modifier.border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), RoundedCornerShape(18.dp)) else Modifier)
        .padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clickable { onToggle() }) {
            Icon(Icons.Default.ChevronRight, null,
                modifier = Modifier.graphicsLayer { rotationZ = rotation })
            Spacer(Modifier.width(4.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f))
            action?.invoke()
        }
        androidx.compose.animation.AnimatedVisibility(visible = expanded) {
            Column {
                Spacer(Modifier.height(10.dp))
                content()
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GoogleSyncSection(vm: PlannerViewModel) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val syncMode by vm.syncMode.collectAsState()
    val syncStatus by vm.syncStatus.collectAsState()
    var connected by remember { mutableStateOf(com.routineplanner.app.sync.GoogleCalendarSync.isConnected(context)) }
    var signedIn by remember { mutableStateOf(com.routineplanner.app.sync.GoogleCalendarSync.isSignedIn(context)) }
    var email by remember { mutableStateOf(vm.syncConnectedEmail()) }
    var busy by remember { mutableStateOf(false) }

    fun refreshState() {
        connected = com.routineplanner.app.sync.GoogleCalendarSync.isConnected(context)
        signedIn = com.routineplanner.app.sync.GoogleCalendarSync.isSignedIn(context)
        email = vm.syncConnectedEmail()
    }

    // Scope-consent launcher: handles the result of requestPermissions so the
    // calendar grant actually completes (the old code dropped this result).
    val scopeLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { _ ->
        refreshState()
        busy = false
        vm.refreshExternalEvents()
        if (connected) scope.launch { vm.loadCalendars() }
    }

    // Sign-in launcher. We read the actual sign-in Task (not getLastSignedInAccount,
    // which can lag) so we know precisely whether sign-in succeeded, then trigger
    // the scope-consent screen if calendar access wasn't granted in one shot.
    val signInLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val task = com.google.android.gms.auth.api.signin.GoogleSignIn
            .getSignedInAccountFromIntent(result.data)
        val account = runCatching { task.getResult(com.google.android.gms.common.api.ApiException::class.java) }
            .getOrNull()
        refreshState()
        if (account != null && !com.routineplanner.app.sync.GoogleCalendarSync.isConnected(context)) {
            // Signed in but calendar scope still missing → ask for it explicitly,
            // routing the result through scopeLauncher.
            val intent = com.google.android.gms.auth.api.signin.GoogleSignIn.getClient(
                context, com.routineplanner.app.sync.GoogleCalendarSync.signInOptions()
            ).signInIntent
            // requestPermissions has no ActivityResult contract, so re-run sign-in
            // (options already include the calendar scope) and capture the result.
            scopeLauncher.launch(intent)
        } else {
            busy = false
            refreshState()
            vm.refreshExternalEvents()
            if (connected) scope.launch { vm.loadCalendars() }
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            when {
                connected -> "Connected${email?.let { " · $it" } ?: ""}"
                signedIn -> "Signed in${email?.let { " · $it" } ?: ""} — but calendar access not granted yet"
                else -> "Not connected. Sign in to show your Google Calendar events here."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        // Live status from the last sync attempt — shows the real reason if empty.
        syncStatus?.let {
            Text(it, style = MaterialTheme.typography.labelSmall,
                color = if (it.startsWith("Error") || it.contains("not granted"))
                    MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        }

        // Sync mode options
        @Composable
        fun modeRow(mode: com.routineplanner.app.sync.SyncMode, label: String, sub: String?) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                .clickable { vm.setSyncMode(mode) }.padding(vertical = 6.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = syncMode == mode, onClick = { vm.setSyncMode(mode) })
                Column {
                    Text(label, style = MaterialTheme.typography.bodyMedium)
                    if (sub != null) Text(sub, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        modeRow(com.routineplanner.app.sync.SyncMode.OFF, "Off", null)
        modeRow(com.routineplanner.app.sync.SyncMode.READ_ONLY, "Read-only",
            "Show Google events in this app (recommended)")
        modeRow(com.routineplanner.app.sync.SyncMode.TWO_WAY, "Two-way (coming soon)",
            "Import + export — not yet available")

        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (busy) {
                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(4.dp))
                Text("Connecting…", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (!signedIn) {
                Button(onClick = {
                    busy = true
                    val ok = runCatching {
                        val client = com.google.android.gms.auth.api.signin.GoogleSignIn.getClient(
                            context, com.routineplanner.app.sync.GoogleCalendarSync.signInOptions())
                        signInLauncher.launch(client.signInIntent)
                    }.isSuccess
                    if (!ok) busy = false
                }) { Text("Connect Google") }
            } else {
                if (!connected) {
                    Button(onClick = {
                        busy = true
                        val ok = runCatching {
                            val intent = com.google.android.gms.auth.api.signin.GoogleSignIn.getClient(
                                context, com.routineplanner.app.sync.GoogleCalendarSync.signInOptions()
                            ).signInIntent
                            scopeLauncher.launch(intent)
                        }.isSuccess
                        if (!ok) busy = false
                    }) { Text("Grant calendar access") }
                }
                OutlinedButton(onClick = {
                    runCatching {
                        com.google.android.gms.auth.api.signin.GoogleSignIn.getClient(
                            context, com.routineplanner.app.sync.GoogleCalendarSync.signInOptions()
                        ).signOut()
                    }
                    refreshState(); connected = false; signedIn = false; email = null
                    vm.refreshExternalEvents()
                }) { Text("Disconnect") }
            }
            TextButton(onClick = {
                busy = true
                refreshState()
                scope.launch {
                    if (connected) vm.loadCalendars()
                    vm.refreshExternalEvents()
                    busy = false
                }
            }) { Text("Refresh") }
        }

        // Calendar include/exclude picker (only meaningful once connected).
        if (connected) {
            val gcalNotify by vm.gcalNotifications.collectAsState()
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Notify for Google events")
                    Text("Get reminders for synced calendar events, so you can ignore the Google Calendar app.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = gcalNotify, onCheckedChange = { vm.setGcalNotifications(it) })
            }
            if (gcalNotify) {
                val lead by vm.gcalLeadMinutes.collectAsState()
                var leadMenu by remember { mutableStateOf(false) }
                val leadOptions = listOf(0 to "At start time", 15 to "15 min before",
                    30 to "30 min before", 60 to "1 hour before", 120 to "2 hours before",
                    1440 to "1 day before")
                val leadLabel = leadOptions.firstOrNull { it.first == lead }?.second ?: "$lead min before"
                Row(Modifier.fillMaxWidth().clickable { leadMenu = true }
                    .padding(vertical = 6.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("Notify", Modifier.weight(1f))
                    Text(leadLabel, color = MaterialTheme.colorScheme.primary)
                    Icon(Icons.Default.ArrowDropDown, null, tint = MaterialTheme.colorScheme.primary)
                    DropdownMenu(expanded = leadMenu, onDismissRequest = { leadMenu = false }) {
                        leadOptions.forEach { (mins, label) ->
                            DropdownMenuItem(text = { Text(label) },
                                onClick = { vm.setGcalLeadMinutes(mins); leadMenu = false })
                        }
                    }
                }
            }
            val calendars by vm.calendars.collectAsState()
            val included by vm.includedCalendars.collectAsState()
            val calColors by vm.calendarColors.collectAsState()
            LaunchedEffect(connected) { if (connected) vm.loadCalendars() }
            if (calendars.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Calendars to include", style = MaterialTheme.typography.labelLarge)
                // Basic, clearly-distinct preset palette + neutrals.
                val palette = listOf(
                    0xFFE53935L, // red
                    0xFFEA7A26L, // orange
                    0xFFF6BF26L, // amber
                    0xFF43A047L, // green
                    0xFF0E8B97L, // teal
                    0xFF4285F4L, // blue
                    0xFF1366E0L, // deep blue
                    0xFF7B61FFL, // purple
                    0xFFD81B60L, // pink
                    0xFF8D6E63L, // brown
                    0xFFFFFFFFL, // white
                    0xFF9E9E9EL, // grey
                    0xFF000000L  // black
                )
                var pickerFor by remember { mutableStateOf<String?>(null) }     // calendar name
                var pickerInitial by remember { mutableStateOf(0xFF4285F4L) }
                calendars.forEach { cal ->
                    // null included = include all by default.
                    val isOn = included?.contains(cal.id) ?: true
                    var colorMenu by remember(cal.id) { mutableStateOf(false) }
                    // Current display color: user override (by name) → blue default.
                    val current = calColors[cal.name]?.let { Color(it) } ?: Color(0xFF4285F4)
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                        .padding(vertical = 4.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = isOn, onCheckedChange = { vm.toggleCalendarIncluded(cal.id) })
                        Column(Modifier.weight(1f).clickable { vm.toggleCalendarIncluded(cal.id) }) {
                            Text(cal.name, style = MaterialTheme.typography.bodyMedium)
                            if (cal.primary) Text("Primary", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        // Color circle → dropdown to pick a display color.
                        Box {
                            Box(Modifier.size(24.dp).clip(RoundedCornerShape(50)).background(current)
                                .border(2.dp, MaterialTheme.colorScheme.surface, RoundedCornerShape(50))
                                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(50))
                                .clickable { colorMenu = true })
                            DropdownMenu(expanded = colorMenu, onDismissRequest = { colorMenu = false }) {
                                Text("  Display color", style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(8.dp))
                                androidx.compose.foundation.layout.FlowRow(
                                    Modifier.padding(horizontal = 8.dp).widthIn(max = 220.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    palette.forEach { argb ->
                                        val isSel = calColors[cal.name] == argb
                                        Box(Modifier.size(28.dp).clip(RoundedCornerShape(50))
                                            .background(Color(argb))
                                            .border(
                                                if (isSel) 3.dp else 1.dp,
                                                if (isSel) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.outline,
                                                RoundedCornerShape(50))
                                            .clickable {
                                                vm.setCalendarColor(cal.name, argb)
                                                colorMenu = false
                                            })
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                DropdownMenuItem(
                                    text = { Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.Colorize, null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp)); Text("Custom…") } },
                                    onClick = {
                                        pickerInitial = calColors[cal.name] ?: 0xFF4285F4L
                                        pickerFor = cal.name; colorMenu = false
                                    })
                            }
                        }
                    }
                }
                // Custom color picker for the calendar named in pickerFor.
                pickerFor?.let { name ->
                    ColorPickerDialog(
                        initial = Color(pickerInitial),
                        onDismiss = { pickerFor = null },
                        onPick = { argb -> vm.setCalendarColor(name, argb); pickerFor = null }
                    )
                }
            } else {
                TextButton(onClick = { vm.loadCalendars() }) { Text("Load my calendars") }
            }
        }

        Text("Tip: after connecting, make sure you tick the calendar permission on the Google consent screen. The status line above shows the real result of each sync.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
