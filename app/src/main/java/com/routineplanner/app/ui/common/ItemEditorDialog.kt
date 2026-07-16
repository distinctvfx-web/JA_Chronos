package com.routineplanner.app.ui.common

import androidx.compose.foundation.background
import com.routineplanner.app.util.toBitmapSafe
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.withContext
import androidx.compose.runtime.produceState
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.Icons
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.routineplanner.app.data.*
import com.routineplanner.app.data.entity.PlannerItem
import com.routineplanner.app.data.entity.TagEntity
import com.routineplanner.app.util.DateUtil
import com.routineplanner.app.util.TimeUtil
import java.time.LocalDate

/**
 * Unified create/edit dialog for PlannerItem with the 3-way type switch
 * (Routine / Reminder / To-Do), flexible recurrence dropdown, optional
 * duration/finish, and up to 3 lead-time reminders.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemEditorDialog(
    initial: PlannerItem?,
    tags: List<TagEntity>,
    defaultType: String = "ROUTINE",
    defaultStartMinute: Int? = 480,
    defaultDate: LocalDate = DateUtil.today(),
    forceDate: Boolean = false,
    occurrenceDate: LocalDate? = null,           // the specific date this was opened from
    onDismiss: () -> Unit,
    onSave: (PlannerItem) -> Unit,
    onDelete: ((PlannerItem) -> Unit)? = null,
    onDeleteInstance: ((PlannerItem, LocalDate) -> Unit)? = null,
    onAddTag: () -> Unit
) {
    var title by remember { mutableStateOf(initial?.title ?: "") }
    var type by remember { mutableStateOf(initial?.type ?: defaultType) }
    // Default to NO tag for new items so the auto-tagger can infer one from the
    // title. Editing keeps the item's existing tag.
    var tagId by remember { mutableStateOf(initial?.tagId) }
    var priority by remember { mutableStateOf(initial?.priority ?: 0) }
    var startMinute by remember { mutableStateOf(initial?.startMinute ?: defaultStartMinute ?: 480) }
    var duration by remember { mutableStateOf(initial?.durationMinutes ?: 30) }
    var useFinish by remember { mutableStateOf(initial?.finishMinute != null) }
    var finishMinute by remember { mutableStateOf(initial?.finishMinute ?: (startMinute + 60)) }
    var date by remember { mutableStateOf(initial?.date ?: DateUtil.format(defaultDate)) }
    var hasDate by remember { mutableStateOf(
        initial?.date != null || forceDate) }   // new tasks default to NO day
    // Routine items can have their time removed (then they show in Tasks).
    var hasTime by remember { mutableStateOf(
        if (initial != null) initial.startMinute != null
        else defaultType == "ROUTINE") }

    var preset by remember { mutableStateOf(RecurrencePreset.fromName(initial?.recurrence)) }
    var customUnit by remember { mutableStateOf(initial?.customUnit?.let { RecurrenceUnit.valueOf(it) } ?: RecurrenceUnit.DAY) }
    var customInterval by remember { mutableStateOf(initial?.customInterval ?: 1) }
    var weekdayMask by remember { mutableStateOf(initial?.weekdayMask ?: 0) }

    var reminderOffsets by remember {
        mutableStateOf(ReminderOffset.parseList(initial?.reminderOffsets ?: ""))
    }
    // Habit tracking opt-in (shows the item on the Habits page).
    var trackHabit by remember { mutableStateOf(initial?.trackHabit ?: false) }

    var showDatePicker by remember { mutableStateOf(false) }
    var showCustomDialog by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    var showFinishPicker by remember { mutableStateOf(false) }
    var showLengthPicker by remember { mutableStateOf(false) }
    var showFinishDatePicker by remember { mutableStateOf(false) }
    var showDeleteChoice by remember { mutableStateOf(false) }
    var showRemoveDateWarning by remember { mutableStateOf(false) }
    var showDurationSheet by remember { mutableStateOf(false) }
    var finishDate by remember { mutableStateOf(initial?.finishDate ?: DateUtil.format(defaultDate)) }

    // Link attachment (file / app / URL).
    var linkType by remember { mutableStateOf(initial?.linkType) }
    var linkUri by remember { mutableStateOf(initial?.linkUri) }
    var linkLabel by remember { mutableStateOf(initial?.linkLabel) }
    var showAppPicker by remember { mutableStateOf(false) }
    var showUrlDialog by remember { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // File picker via Storage Access Framework; we persist read permission so the
    // link keeps working after a reboot.
    val filePicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val name = runCatching {
                ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                    val i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (i >= 0 && c.moveToFirst()) c.getString(i) else null
                }
            }.getOrNull()
            linkType = "FILE"; linkUri = uri.toString(); linkLabel = name ?: "File"
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp) {
            Column(
                Modifier.padding(18.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(if (initial == null) "New item" else "Edit item",
                    style = MaterialTheme.typography.titleLarge)

                // 3-way type switch
                TypeSwitch(type) { type = it }

                OutlinedTextField(
                    value = title, onValueChange = { title = it },
                    label = { Text("Title") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // Tag — dropdown picker with removable chip (scales to many tags).
                EditorSection(title = "Tag", accent = MaterialTheme.colorScheme.tertiary) {
                    com.routineplanner.app.ui.common.TagPickerRow(
                        tags = tags, selectedId = tagId, onSelect = { tagId = it })
                }

                // Date — one line. Click the field to set/edit; the x removes it
                // (and warns that a routine/reminder becomes a to-do without a date).
                val dateActive = hasDate || type == "REMINDER"
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { if (dateActive) showDatePicker = true else { hasDate = true } },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = if (dateActive) MaterialTheme.colorScheme.onSurface
                                           else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
                    ) {
                        Icon(Icons.Default.CalendarMonth, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (dateActive) DateUtil.prettyDate(date) else "No date — tap to add")
                    }
                    if (dateActive && type != "REMINDER") {
                        IconButton(onClick = { showRemoveDateWarning = true }) {
                            Icon(Icons.Default.Close, "Remove date")
                        }
                    }
                }

                // Time — one line for ROUTINE: [start] [length/end] [x to remove].
                // Removing the time keeps the item but it shows in the Tasks
                // section instead of a timed slot.
                if (type == "ROUTINE") {
                    if (hasTime) {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TimeChip(label = TimeUtil.label(startMinute), onClick = { showTimePicker = true },
                                modifier = Modifier.weight(1f))
                            TimeChip(
                                label = if (useFinish) "→ ${TimeUtil.label(finishMinute)}" else lengthLabel(duration),
                                onClick = { showDurationSheet = true },
                                modifier = Modifier.weight(1f))
                            IconButton(onClick = { hasTime = false }) {
                                Icon(Icons.Default.Close, "Remove time")
                            }
                        }
                        Text(DaySection.fromMinute(startMinute).label + " section",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        OutlinedButton(onClick = { hasTime = true }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("No time — tap to add (otherwise shows in Tasks)")
                        }
                    }
                } else {
                    // TODO / REMINDER: optional start time (no length/section).
                    if (hasTime) {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TimeChip(label = TimeUtil.label(startMinute), onClick = { showTimePicker = true },
                                modifier = Modifier.weight(1f))
                            IconButton(onClick = { hasTime = false }) {
                                Icon(Icons.Default.Close, "Remove time")
                            }
                        }
                    } else {
                        OutlinedButton(onClick = { hasTime = true }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Add a time (optional)")
                        }
                    }
                }

                // Repeat — framed section
                EditorSection(title = "Repeat", accent = MaterialTheme.colorScheme.secondary) {
                    RecurrenceDropdown(
                        preset = preset,
                        customDescription = RecurrenceEngine.describe(preset, customUnit, customInterval, weekdayMask),
                        onSelect = { p ->
                            preset = p
                            if (p == RecurrencePreset.CUSTOM) showCustomDialog = true
                        }
                    )
                    if (preset == RecurrencePreset.WEEKLY_DAYS) {
                        WeekdayToggleRow(weekdayMask) { idx -> weekdayMask = Weekdays.toggle(weekdayMask, idx) }
                    }
                    if (preset == RecurrencePreset.CUSTOM) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(RecurrenceEngine.describe(preset, customUnit, customInterval, weekdayMask),
                                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            TextButton(onClick = { showCustomDialog = true }) { Text("Edit") }
                        }
                    }
                }

                // Priority (to-do / reminder only).
                if (type != "ROUTINE") {
                    Text("Priority", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0 to "None", 1 to "Low", 2 to "Med", 3 to "High").forEach { (lvl, label) ->
                            val sel = priority == lvl
                            val c = when (lvl) {
                                3 -> Color(0xFFEF4444); 2 -> Color(0xFFEA7A26); 1 -> Color(0xFFCA9C10)
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            Box(Modifier.clip(RoundedCornerShape(50))
                                .background(if (sel) c.copy(alpha = 0.20f) else Color.Transparent)
                                .border(1.dp, if (sel) c else MaterialTheme.colorScheme.outline, RoundedCornerShape(50))
                                .clickable { priority = lvl }
                                .padding(horizontal = 12.dp, vertical = 6.dp)) {
                                Text(label, style = MaterialTheme.typography.labelMedium,
                                    color = if (sel) c else MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }

                // Reminders (up to 3) — framed section
                EditorSection(
                    title = "Reminders", accent = MaterialTheme.colorScheme.primary,
                    action = {
                        if (reminderOffsets.size < 3) {
                            FilledTonalIconButton(onClick = {
                                reminderOffsets = (reminderOffsets + ReminderOffset(1, OffsetUnit.DAY)).take(3)
                            }, modifier = Modifier.size(32.dp)) { Text("+") }
                        }
                    }
                ) {
                    if (reminderOffsets.isEmpty()) {
                        Text("No reminders", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    reminderOffsets.forEachIndexed { i, off ->
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Stepper(off.value, 1, 60) { v ->
                                reminderOffsets = reminderOffsets.toMutableList().also { it[i] = off.copy(value = v) }
                            }
                            OffsetUnitDropdown(off.unit) { u ->
                                reminderOffsets = reminderOffsets.toMutableList().also { it[i] = off.copy(unit = u) }
                            }
                            Text("before", style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.weight(1f))
                            FilledTonalIconButton(onClick = {
                                reminderOffsets = reminderOffsets.toMutableList().also { it.removeAt(i) }
                            }, modifier = Modifier.size(32.dp)) { Text("−") }
                        }
                    }
                }

                // Track as habit — surfaces the item on the Habits page.
                EditorSection(title = "Habit", accent = MaterialTheme.colorScheme.tertiary) {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { trackHabit = !trackHabit }) {
                        Column(Modifier.weight(1f)) {
                            Text("Track as habit", style = MaterialTheme.typography.bodyLarge)
                            Text("Show this on the Habits page and track done/missed days.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = trackHabit, onCheckedChange = { trackHabit = it })
                    }
                }

                // Link attachment — open a file, app, or URL from the task/notification.
                EditorSection(title = "Link", accent = MaterialTheme.colorScheme.tertiary) {
                    if (linkType != null) {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()) {
                            Icon(
                                when (linkType) {
                                    "FILE" -> Icons.AutoMirrored.Filled.InsertDriveFile
                                    "APP" -> Icons.Default.Apps
                                    else -> Icons.Default.Link
                                }, null, modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.tertiary)
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(linkLabel ?: linkUri ?: "", style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                                Text(linkType!!.lowercase(), style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = { linkType = null; linkUri = null; linkLabel = null }) {
                                Text("Remove")
                            }
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = { filePicker.launch(arrayOf("*/*")) },
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
                                Icon(Icons.AutoMirrored.Filled.InsertDriveFile, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp)); Text("File")
                            }
                            FilledTonalButton(onClick = { showAppPicker = true },
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
                                Icon(Icons.Default.Apps, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp)); Text("App")
                            }
                            FilledTonalButton(onClick = { showUrlDialog = true },
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
                                Icon(Icons.Default.Link, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp)); Text("URL")
                            }
                        }
                    }
                }

                // Actions
                val isRecurring = preset != RecurrencePreset.NONE
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (initial != null && onDelete != null) {
                        if (isRecurring && occurrenceDate != null && onDeleteInstance != null) {
                            TextButton(onClick = { showDeleteChoice = true }) {
                                Text("Delete", color = MaterialTheme.colorScheme.error)
                            }
                        } else {
                            TextButton(onClick = { onDelete(initial) }) {
                                Text("Delete", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Button(enabled = title.isNotBlank(), onClick = {
                        val routineTimed = type == "ROUTINE" && hasTime
                        val otherTimed = type != "ROUTINE" && hasTime
                        val item = (initial ?: PlannerItem(title = "")).copy(
                            title = title.trim(),
                            type = type,
                            tagId = tagId,
                            startMinute = if (routineTimed || otherTimed) startMinute else null,
                            durationMinutes = duration,
                            finishMinute = if (routineTimed && useFinish) finishMinute else null,
                            finishDate = if (routineTimed && useFinish) finishDate else null,
                            date = if (type == "ROUTINE") {
                                if (preset != RecurrencePreset.NONE) null else if (hasDate) date else null
                            } else if (hasDate || type == "REMINDER" || preset != RecurrencePreset.NONE) date else null,
                            recurrence = preset.name,
                            customUnit = if (preset == RecurrencePreset.CUSTOM) customUnit.name else null,
                            customInterval = customInterval,
                            weekdayMask = weekdayMask,
                            anchorDate = if (preset != RecurrencePreset.NONE && preset != RecurrencePreset.WEEKLY_DAYS) date else null,
                            sectionOverride = if (initial?.sectionOverride == "DAILY") "DAILY"
                                else if (routineTimed) DaySection.fromMinute(startMinute).name else null,
                            reminderOffsets = ReminderOffset.encodeList(reminderOffsets),
                            priority = priority,
                            linkType = linkType,
                            linkUri = linkUri,
                            linkLabel = linkLabel,
                            trackHabit = trackHabit
                        )
                        onSave(item)
                    }) { Text("Save") }
                }
            }
        }
    }

    if (showUrlDialog) {
        var urlText by remember { mutableStateOf(if (linkType == "URL") linkUri ?: "" else "") }
        Dialog(onDismissRequest = { showUrlDialog = false }) {
            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Link a URL", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(value = urlText, onValueChange = { urlText = it },
                        label = { Text("https:// or app deep link") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { showUrlDialog = false }) { Text("Cancel") }
                        Spacer(Modifier.width(8.dp))
                        Button(enabled = urlText.isNotBlank(), onClick = {
                            linkType = "URL"; linkUri = urlText.trim(); linkLabel = urlText.trim()
                            showUrlDialog = false
                        }) { Text("Link") }
                    }
                }
            }
        }
    }

    if (showAppPicker) {
        // Launchable apps with their real icons. We enumerate installed apps and
        // keep those that have a launch intent -- more reliable than only querying
        // CATEGORY_LAUNCHER activities, which some launchers and OEMs under-report.
        val apps by produceState(initialValue = AppListCache.cached ?: emptyList()) {
            if (AppListCache.cached == null) {
                value = withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val pm = ctx.packageManager
                    val seen = HashSet<String>()
                    val out = ArrayList<AppInfo>()
                    fun add(pkg: String, label: String?) {
                        if (pkg in seen) return
                        if (pm.getLaunchIntentForPackage(pkg) == null) return
                        seen.add(pkg)
                        val icon = runCatching {
                            pm.getApplicationIcon(pkg).toBitmapSafe()?.asImageBitmap()
                        }.getOrNull()
                        out.add(AppInfo(label ?: pkg, pkg, icon))
                    }
                    val main = android.content.Intent(android.content.Intent.ACTION_MAIN)
                        .addCategory(android.content.Intent.CATEGORY_LAUNCHER)
                    pm.queryIntentActivities(main, 0).forEach {
                        add(it.activityInfo.packageName, it.loadLabel(pm)?.toString())
                    }
                    runCatching {
                        pm.getInstalledApplications(0).forEach {
                            add(it.packageName, pm.getApplicationLabel(it).toString())
                        }
                    }
                    out.sortedBy { it.label.lowercase() }.also { AppListCache.cached = it }
                }
            }
        }
        var appQuery by remember { mutableStateOf("") }
        Dialog(onDismissRequest = { showAppPicker = false }) {
            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.padding(16.dp).fillMaxWidth()) {
                    Text("Link an app", style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(bottom = 8.dp))
                    OutlinedTextField(value = appQuery, onValueChange = { appQuery = it },
                        label = { Text("Search") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    if (apps.isEmpty()) {
                        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                        }
                    }
                    androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(apps.filter { it.label.contains(appQuery, ignoreCase = true) }, key = { it.pkg }) { app ->
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    linkType = "APP"; linkUri = app.pkg; linkLabel = app.label
                                    showAppPicker = false
                                }.padding(vertical = 8.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                if (app.icon != null) {
                                    androidx.compose.foundation.Image(
                                        bitmap = app.icon, contentDescription = null,
                                        modifier = Modifier.size(28.dp))
                                } else {
                                    Icon(Icons.Default.Apps, null, modifier = Modifier.size(28.dp),
                                        tint = MaterialTheme.colorScheme.tertiary)
                                }
                                Spacer(Modifier.width(12.dp))
                                Text(app.label, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { showAppPicker = false }) { Text("Cancel") }
                    }
                }
            }
        }
    }

    if (showDatePicker) {
        DatePickerPopup(
            initialIso = date,
            onPick = { date = it; showDatePicker = false },
            onDismiss = { showDatePicker = false }
        )
    }
    if (showCustomDialog) {
        CustomRecurrenceDialog(
            unit = customUnit, interval = customInterval,
            onConfirm = { u, n -> customUnit = u; customInterval = n; showCustomDialog = false },
            onDismiss = { showCustomDialog = false }
        )
    }
    if (showTimePicker) {
        TimeWheelDialog(initialMinute = startMinute,
            onConfirm = { startMinute = it; if (finishMinute <= it) finishMinute = (it + 60).coerceAtMost(1439); showTimePicker = false },
            onDismiss = { showTimePicker = false })
    }
    if (showFinishPicker) {
        TimeWheelDialog(initialMinute = finishMinute,
            onConfirm = { finishMinute = it.coerceAtLeast(startMinute + 5); showFinishPicker = false },
            onDismiss = { showFinishPicker = false })
    }
    if (showLengthPicker) {
        LengthWheelDialog(initialMinutes = duration,
            onConfirm = { duration = it; showLengthPicker = false },
            onDismiss = { showLengthPicker = false })
    }
    if (showFinishDatePicker) {
        DatePickerPopup(initialIso = finishDate,
            onPick = { finishDate = it; showFinishDatePicker = false },
            onDismiss = { showFinishDatePicker = false })
    }
    // Duration sheet: toggle between Length and End time, then pick.
    if (showDurationSheet) {
        Dialog(onDismissRequest = { showDurationSheet = false }) {
            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // Toggle at the top.
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.surfaceVariant).padding(3.dp)) {
                        listOf(false to "Length", true to "End time").forEach { (endMode, label) ->
                            val sel = useFinish == endMode
                            Box(Modifier.weight(1f).clip(RoundedCornerShape(50))
                                .background(if (sel) MaterialTheme.colorScheme.primary else Color.Transparent)
                                .clickable { useFinish = endMode }.padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center) {
                                Text(label, color = if (sel) MaterialTheme.colorScheme.onPrimary
                                                    else MaterialTheme.colorScheme.onSurface,
                                    style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                    if (!useFinish) {
                        Text("Length", style = MaterialTheme.typography.labelMedium)
                        OutlinedButton(onClick = { showLengthPicker = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(lengthLabel(duration))
                        }
                    } else {
                        Text("Ends at", style = MaterialTheme.typography.labelMedium)
                        OutlinedButton(onClick = { showFinishPicker = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(TimeUtil.label(finishMinute))
                        }
                        OutlinedButton(onClick = { showFinishDatePicker = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("Ends: ${DateUtil.prettyDate(finishDate)}")
                        }
                    }
                    Row { Spacer(Modifier.weight(1f))
                        TextButton(onClick = { showDurationSheet = false }) { Text("Done") } }
                }
            }
        }
    }
    // Remove-date warning.
    if (showRemoveDateWarning) {
        Dialog(onDismissRequest = { showRemoveDateWarning = false }) {
            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Remove date?", style = MaterialTheme.typography.titleLarge)
                    Text("Without a date, this item moves to your To-Do list. You can add a date again any time.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row {
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { showRemoveDateWarning = false }) { Text("Cancel") }
                        Button(onClick = { hasDate = false; showRemoveDateWarning = false }) { Text("Remove") }
                    }
                }
            }
        }
    }
    if (showDeleteChoice && initial != null && occurrenceDate != null) {
        Dialog(onDismissRequest = { showDeleteChoice = false }) {
            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Delete repeating item", style = MaterialTheme.typography.titleLarge)
                    Text("This affects a repeating item. What would you like to delete?",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(4.dp))
                    Button(onClick = { onDeleteInstance?.invoke(initial, occurrenceDate); showDeleteChoice = false },
                        modifier = Modifier.fillMaxWidth()) { Text("Just this occurrence") }
                    OutlinedButton(onClick = { onDelete?.invoke(initial); showDeleteChoice = false },
                        modifier = Modifier.fillMaxWidth()) { Text("All occurrences") }
                    TextButton(onClick = { showDeleteChoice = false },
                        modifier = Modifier.align(Alignment.End)) { Text("Cancel") }
                }
            }
        }
    }
}

@Composable
private fun EditorSection(
    title: String,
    accent: Color,
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    // Borderless labeled group: a small caption header over the content, which
    // reads cleaner and more native than a colored framed box.
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title.uppercase(), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            action?.invoke()
        }
        content()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeChip(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(onClick = onClick, shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant, modifier = modifier) {
        Text(label, modifier = Modifier.padding(vertical = 12.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            style = MaterialTheme.typography.titleSmall)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun TagWrapGrid(
    tags: List<com.routineplanner.app.data.entity.TagEntity>,
    selectedId: Long?,
    onSelect: (Long?) -> Unit,
    onAdd: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    // Two lines of chips fit ~6; show all when expanded.
    val collapsedCount = 6
    // Grocery aisle tags are excluded from manual selection (see TagPickerRow).
    val nonGrocery = tags.filter {
        com.routineplanner.app.data.AutoCategorize.groceryRank(it.label) >= 900
    }
    val visible = if (expanded) nonGrocery else nonGrocery.take(collapsedCount)
    androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        visible.forEach { t ->
            TagChip(t.label, Color(t.colorArgb), selected = t.id == selectedId, onClick = { onSelect(t.id) })
        }
        Surface(onClick = onAdd, shape = RoundedCornerShape(50),
            color = Color.Transparent,
            border = androidx.compose.foundation.BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline)) {
            Text("+", Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelLarge)
        }
        if (tags.size > collapsedCount) {
            Surface(onClick = { expanded = !expanded }, shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surfaceVariant) {
                Text(if (expanded) "Less" else "More…",
                    Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun TypeSwitch(selected: String, onChange: (String) -> Unit) {
    val options = listOf("ROUTINE" to "Routine", "REMINDER" to "Reminder", "TODO" to "To-Do")
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceVariant).padding(3.dp)
    ) {
        options.forEach { (value, label) ->
            val sel = value == selected
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(50))
                    .background(if (sel) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .clickable { onChange(value) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge,
                    color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecurrenceDropdown(
    preset: RecurrencePreset,
    customDescription: String,
    onSelect: (RecurrencePreset) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val display = when (preset) {
        RecurrencePreset.CUSTOM, RecurrencePreset.WEEKLY_DAYS -> customDescription
        else -> preset.label
    }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = display, onValueChange = {}, readOnly = true,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.menuAnchor().fillMaxWidth()
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            RecurrencePreset.entries.forEach { p ->
                DropdownMenuItem(text = { Text(p.label) }, onClick = { onSelect(p); expanded = false })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OffsetUnitDropdown(unit: OffsetUnit, onSelect: (OffsetUnit) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = unit.label, onValueChange = {}, readOnly = true,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.menuAnchor().width(130.dp)
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            OffsetUnit.entries.forEach { u ->
                DropdownMenuItem(text = { Text(u.label) }, onClick = { onSelect(u); expanded = false })
            }
        }
    }
}

@Composable
fun WeekdayToggleRow(mask: Int, onToggle: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Weekdays.NAMES.forEachIndexed { i, name ->
            val on = Weekdays.isSet(mask, i)
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                    .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { onToggle(i) }.padding(vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(name.take(1),
                    color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
fun Stepper(value: Int, min: Int, max: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        FilledTonalButton(onClick = { if (value > min) onChange(value - 1) },
            contentPadding = PaddingValues(0.dp),
            modifier = Modifier.size(36.dp)) { Text("−") }
        Text("$value", modifier = Modifier.padding(horizontal = 12.dp).widthIn(min = 24.dp),
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        FilledTonalButton(onClick = { if (value < max) onChange(value + 1) },
            contentPadding = PaddingValues(0.dp),
            modifier = Modifier.size(36.dp)) { Text("+") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomRecurrenceDialog(
    unit: RecurrenceUnit, interval: Int,
    onConfirm: (RecurrenceUnit, Int) -> Unit,
    onDismiss: () -> Unit
) {
    var u by remember { mutableStateOf(unit) }
    var n by remember { mutableStateOf(interval.coerceIn(1, 32)) }
    var expanded by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Custom repeat", style = MaterialTheme.typography.titleLarge)
                Text("Every", style = MaterialTheme.typography.labelLarge)
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Stepper(n, 1, 32) { n = it }
                    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                        OutlinedTextField(
                            value = u.name.lowercase() + if (n > 1) "s" else "",
                            onValueChange = {}, readOnly = true,
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                            modifier = Modifier.menuAnchor().width(150.dp)
                        )
                        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            RecurrenceUnit.entries.forEach { unitOpt ->
                                DropdownMenuItem(
                                    text = { Text(unitOpt.name.lowercase().replaceFirstChar { it.uppercase() }) },
                                    onClick = { u = unitOpt; expanded = false })
                            }
                        }
                    }
                }
                Row {
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Button(onClick = { onConfirm(u, n) }) { Text("Done") }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePickerPopup(initialIso: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = DateUtil.parseOrNull(initialIso)
            ?.atStartOfDay(java.time.ZoneOffset.UTC)?.toInstant()?.toEpochMilli()
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { millis ->
                    val d = java.time.Instant.ofEpochMilli(millis)
                        .atZone(java.time.ZoneOffset.UTC).toLocalDate()
                    onPick(DateUtil.format(d))
                }
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    ) { DatePicker(state = state) }
}

/** Process-level cache of the launchable app list so it builds once per session. */
data class AppInfo(val label: String, val pkg: String, val icon: androidx.compose.ui.graphics.ImageBitmap?)
object AppListCache { @Volatile var cached: List<AppInfo>? = null }
