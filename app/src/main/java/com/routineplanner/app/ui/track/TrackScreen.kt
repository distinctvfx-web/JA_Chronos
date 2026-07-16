package com.routineplanner.app.ui.track

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.routineplanner.app.data.TrackPrefs
import com.routineplanner.app.data.entity.PostureEvent
import com.routineplanner.app.data.entity.WorkBreak
import com.routineplanner.app.data.entity.WorkSession
import com.routineplanner.app.ui.PlannerViewModel
import com.routineplanner.app.util.DateUtil
import com.routineplanner.app.util.TimeUtil
import java.time.LocalDate
import java.time.ZoneId
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/** "Track" page: Time tracking | Habits. */
@Composable
fun TrackScreen(vm: PlannerViewModel) {
    var tab by rememberSaveable { mutableStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SegButton("Time tracking", tab == 0) { tab = 0 }
            SegButton("Habits", tab == 1) { tab = 1 }
        }
        if (tab == 1) com.routineplanner.app.ui.habits.HabitsScreen(vm)
        else TimeTrackingSection(vm)
    }
}

@Composable
private fun SegButton(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(shape = RoundedCornerShape(50),
        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier.clip(RoundedCornerShape(50)).clickable { onClick() }) {
        Text(label, style = MaterialTheme.typography.titleSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    }
}

// ───────────────────────── Time tracking ─────────────────────────

private fun fmtClock(ms: Long): String {
    val t = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d:%02d".format(t / 3600, (t % 3600) / 60, t % 60)
}

private fun fmtDur(ms: Long): String {
    val m = (ms / 60000L).coerceAtLeast(0)
    return if (m < 60) "${m}m" else "${m / 60}h ${m % 60}m"
}

private fun dayMillis(dateIso: String, hour: Int, minute: Int): Long =
    LocalDate.parse(dateIso).atTime(hour, minute)
        .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

// Duration maths lives in data/TrackStats.kt so it can be unit-tested.
private fun workedNet(s: WorkSession, breaks: List<WorkBreak>, now: Long): Long =
    com.routineplanner.app.data.TrackStats.workedNet(s, breaks, now)

private fun standingMs(s: WorkSession, events: List<PostureEvent>, now: Long): Long =
    com.routineplanner.app.data.TrackStats.standingMs(s, events, now)

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun TimeTrackingSection(vm: PlannerViewModel) {
    val sessions by vm.workSessions.collectAsState()
    val breaks by vm.workBreaks.collectAsState()
    val tasks by vm.trackTasks.collectAsState()
    val entries by vm.taskEntries.collectAsState()
    val posture by vm.postureEvents.collectAsState()
    val prefs by vm.trackPrefs.collectAsState()
    val stale by vm.staleSession.collectAsState()
    val habits by vm.habits.collectAsState()

    val todayIso = DateUtil.format(DateUtil.today())
    val openSession = sessions.lastOrNull { it.endMillis == null && it.date == todayIso }
    val openBreak = breaks.lastOrNull { it.endMillis == null }
    val runningEntry = entries.lastOrNull { it.endMillis == null }

    // 1s ticker for live readouts — only runs while this page is composed AND
    // a session is open (no background work; the shade uses the chronometer).
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(openSession?.id, openBreak?.id, runningEntry?.id) {
        // Re-key on break/stint changes too: keyed on the session alone, the
        // coroutine kept an old `openSession` capture and the clock froze after
        // starting or ending a break.
        while (openSession != null) { now = System.currentTimeMillis(); delay(1.seconds) }
    }

    var showSettings by remember { mutableStateOf(false) }
    var editingSession by remember { mutableStateOf<WorkSession?>(null) }
    var editingTask by remember { mutableStateOf<com.routineplanner.app.data.entity.TrackTask?>(null) }
    // Default to today's log when there's something to show.
    var selectedDay by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(sessions.isNotEmpty()) {
        if (selectedDay == null && sessions.any { it.date == DateUtil.format(DateUtil.today()) })
            selectedDay = DateUtil.format(DateUtil.today())
    }
    var dayMenuFor by remember { mutableStateOf<String?>(null) }
    var weekOffset by rememberSaveable { mutableStateOf(0) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {

        // ── Work card: state-tinted with a big live clock ──
        val workTint = when {
            openBreak != null -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f)
            openSession != null -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
            else -> null
        }
        TrackCard(tint = workTint) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (openSession == null) "Not clocked in"
                     else if (openBreak != null) "On a break \u2615"
                     else "Working", style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
                    color = if (openBreak != null) MaterialTheme.colorScheme.tertiary
                            else if (openSession != null) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface)
                IconButton(onClick = { showSettings = true }) {
                    Icon(Icons.Default.Settings, "Reminder settings",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (openBreak != null) {
                Text("Break: ${fmtDur(now - openBreak.startMillis)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
            if (openSession != null) {
                Text(fmtClock(workedNet(openSession, breaks, now)),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Text("started ${TimeUtil.label(minuteOfDay(openSession.startMillis))}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
            Spacer(Modifier.height(8.dp))
            if (openSession == null) {
                Button(onClick = { vm.startWork() }, modifier = Modifier.fillMaxWidth()) {
                    Text("Start work")
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (openBreak == null) {
                        OutlinedButton(onClick = { vm.startWorkBreak("LUNCH") },
                            modifier = Modifier.weight(1f)) { Text("Lunch") }
                        OutlinedButton(onClick = { vm.startWorkBreak("MISC") },
                            modifier = Modifier.weight(1f)) { Text("Break") }
                    } else {
                        Button(onClick = { vm.endWorkBreak() },
                            modifier = Modifier.weight(1f)) { Text("Resume work") }
                    }
                    Button(onClick = { vm.endWork() }, modifier = Modifier.weight(1f),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error)) {
                        Text("End day")
                    }
                }
            }
        }

        // ── Posture card (sit/stand) ──
        if (prefs.sitStandOn && openSession != null) {
            val standing = posture.lastOrNull { it.sessionId == openSession.id }?.standing ?: false
            TrackCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (standing) "Standing \uD83E\uDDCD" else "Sitting \uD83D\uDCBA",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold)
                        Text("Standing today: ${fmtDur(standingMs(openSession, posture, now))} · " +
                            "cycle ${prefs.sitMin}/${prefs.standMin} min",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlinedButton(onClick = { vm.switchPosture() }) {
                        Text(if (standing) "Sit down" else "Stand up")
                    }
                }
            }
        }

        // ── Tasks card ──
        TrackCard {
            Text("Tasks", style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold)
            var newTask by remember { mutableStateOf("") }
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(value = newTask, onValueChange = { newTask = it },
                    singleLine = true, placeholder = { Text("New task…") },
                    modifier = Modifier.weight(1f))
                IconButton(onClick = {
                    if (newTask.isNotBlank()) { vm.addTrackTask(newTask.trim()); newTask = "" }
                }) { Icon(Icons.Default.Add, "Add task") }
            }
            val dayStart = dayMillis(todayIso, 0, 0)
            if (tasks.isEmpty()) {
                Text("No tasks yet — add one to log time against it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            tasks.forEach { t ->
                val todayMs = entries.filter {
                    it.taskId == t.id && it.startMillis >= dayStart
                }.sumOf { (it.endMillis ?: now) - it.startMillis }
                val running = runningEntry?.taskId == t.id
                // Each task as its own tile: running ones glow in primary.
                Surface(shape = RoundedCornerShape(12.dp),
                    color = if (running) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                            else MaterialTheme.colorScheme.surface.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(t.name, style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (running) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1)
                            Text(if (running) "running · ${fmtClock(todayMs)}"
                                 else if (todayMs > 0) "today ${fmtDur(todayMs)}" else "not started",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (running) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { editingTask = t },
                            modifier = Modifier.size(32.dp).minimumInteractiveComponentSize()) {
                            Icon(Icons.Default.Edit, "Edit task",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp))
                        }
                        IconButton(onClick = {
                            if (running) vm.stopTrackTask() else vm.startTrackTask(t.id)
                        }, modifier = Modifier.size(38.dp)) {
                            Icon(if (running) Icons.Default.Stop else Icons.Default.PlayArrow,
                                if (running) "Stop" else "Start",
                                tint = if (running) MaterialTheme.colorScheme.error
                                       else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp))
                        }
                    }
                }
            }
        }

        // ── Week strip + report (feature D) ──
        val weekStart = remember(weekOffset) {
            DateUtil.today().minusDays(DateUtil.mondayIndex(DateUtil.today()).toLong())
                .plusDays(7L * weekOffset)
        }
        val weekDates = (0..6).map { weekStart.plusDays(it.toLong()) }
        val weekSessions = sessions.filter { s ->
            DateUtil.parseOrNull(s.date)?.let { d -> !d.isBefore(weekStart) &&
                !d.isAfter(weekStart.plusDays(6)) } == true
        }
        TrackCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { weekOffset-- }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Previous week")
                }
                Text(if (weekOffset == 0) "This week"
                     else DateUtil.prettyDate(DateUtil.format(weekStart)) + " week",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                IconButton(onClick = { weekOffset++ }, enabled = weekOffset < 0) {
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, "Next week")
                }
            }
            Row(Modifier.fillMaxWidth()) {
                weekDates.forEach { d ->
                    val iso = DateUtil.format(d)
                    val ms = weekSessions.filter { it.date == iso }
                        .sumOf { workedNet(it, breaks, now) }
                    val isSel = selectedDay == iso
                    // Tap a day to see its log below; long-press for day actions.
                    Column(horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .then(if (isSel) Modifier.background(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                                else Modifier)
                            .combinedClickable(
                                onClick = { selectedDay = if (isSel) null else iso },
                                onLongClick = { dayMenuFor = iso })
                            .padding(vertical = 4.dp)) {
                        Text(d.dayOfWeek.name.take(1),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (iso == todayIso) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = if (iso == todayIso) FontWeight.Bold else FontWeight.Normal)
                        // Bar: height ∝ hours (8h = full).
                        val frac = (ms / 3600000.0 / 8.0).coerceIn(0.05, 1.0)
                        Box(Modifier.padding(vertical = 4.dp).width(12.dp)
                            .height((34 * frac).dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(
                                if (ms == 0L) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.14f)
                                else MaterialTheme.colorScheme.primary.copy(
                                    alpha = if (iso == todayIso) 0.95f else 0.5f)))
                        Text(if (ms == 0L) "–" else "%.1f".format(ms / 3600000.0),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (iso == todayIso || isSel) FontWeight.Bold
                                         else FontWeight.Normal)
                    }
                }
            }
            // ── Week summary (totals only — no per-task duplication here) ──
            val totalMs = weekSessions.sumOf { workedNet(it, breaks, now) }
            val standMs = weekSessions.sumOf { standingMs(it, posture, now) }
            val breakCount = breaks.count { b -> weekSessions.any { it.id == b.sessionId } }
            // Average of each DAY'S FIRST start. Averaging every session counted a
            // day twice when work was split (e.g. morning + evening), dragging the
            // "typical start time" later than it really is.
            val avgStartMin = weekSessions
                .groupBy { it.date }
                .mapNotNull { (_, sess) -> sess.minByOrNull { it.startMillis } }
                .map { minuteOfDay(it.startMillis) }
                .takeIf { it.isNotEmpty() }?.average()?.toInt()
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                StatCell("Total", fmtDur(totalMs), true)
                StatCell("Avg start", avgStartMin?.let { TimeUtil.label(it) } ?: "–", false)
                StatCell("Standing",
                    if (totalMs > 0) "${standMs * 100 / totalMs}%" else "–", false)
                StatCell("Breaks", breakCount.toString(), false)
            }

            // ── One honest observation, not another chart. ──
            val insight = weeklyInsight(
                totalMs = totalMs, standMs = standMs, breakCount = breakCount,
                daysWorked = weekSessions.map { it.date }.distinct().size,
                prefs = prefs)
            if (insight != null) {
                Spacer(Modifier.height(8.dp))
                Surface(shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                    modifier = Modifier.fillMaxWidth()) {
                    Text(insight, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp))
                }
            }
        }

        // First-run hint: the page is otherwise a lot of empty cards.
        if (sessions.isEmpty() && tasks.isEmpty()) {
            Text("Hit Start work to begin logging. Add tasks to split your time, " +
                "and Chronos will nudge you to move, stand and drink water — " +
                "all adjustable in the gear.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        // ── Selected day's log ──
        val dayIso = selectedDay
        if (dayIso == null) {
            Text("Tap a day for its log · long-press for day actions",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        } else {
            DayLogCard(dayIso, sessions.filter { it.date == dayIso }, breaks, entries, tasks,
                posture, now, onEditSession = { editingSession = it })
        }
        Spacer(Modifier.height(96.dp))
    }

    // ── Task rename / delete ──
    editingTask?.let { t ->
        var name by remember(t.id) { mutableStateOf(t.name) }
        AlertDialog(onDismissRequest = { editingTask = null },
            title = { Text("Edit task") },
            text = {
                OutlinedTextField(value = name, onValueChange = { name = it },
                    singleLine = true, label = { Text("Task name") })
            },
            confirmButton = {
                Button(enabled = name.isNotBlank(), onClick = {
                    vm.renameTrackTask(t, name.trim()); editingTask = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { vm.deleteTrackTask(t); editingTask = null }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            })
    }

    // ── Long-press day actions ──
    dayMenuFor?.let { iso ->
        AlertDialog(onDismissRequest = { dayMenuFor = null },
            title = { Text(DateUtil.prettyDate(iso)) },
            text = { Text("Reset this day? Its sessions, breaks and logged task time will be deleted.") },
            confirmButton = {
                Button(onClick = {
                    vm.resetTrackDay(iso)
                    if (selectedDay == iso) selectedDay = null
                    dayMenuFor = null
                }, colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error)) { Text("Reset day") }
            },
            dismissButton = { TextButton(onClick = { dayMenuFor = null }) { Text("Cancel") } })
    }

    // ── Stale session guard (feature A) ──
    stale?.let { s -> StaleSessionDialog(s, vm) }
    if (showSettings) TrackSettingsDialog(prefs, habits.map { it.key to it.name },
        onSave = { vm.setTrackPrefs(it); showSettings = false },
        onDismiss = { showSettings = false })
    editingSession?.let { s ->
        EditSessionDialog(s, breaks.filter { it.sessionId == s.id },
            entries, tasks, posture, vm) { editingSession = null }
    }
}

private fun minuteOfDay(millis: Long): Int {
    val t = java.time.Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalTime()
    return t.hour * 60 + t.minute
}

@Composable
private fun TrackCard(
    tint: androidx.compose.ui.graphics.Color? = null,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    Surface(shape = RoundedCornerShape(18.dp),
        color = tint ?: MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), content = content)
    }
}

// ── Feature A dialog ──
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StaleSessionDialog(s: WorkSession, vm: PlannerViewModel) {
    val defEnd = minuteOfDay(s.startMillis + 8 * 3600_000L)
    val state = rememberTimePickerState(initialHour = defEnd / 60, initialMinute = defEnd % 60)
    AlertDialog(onDismissRequest = { },
        title = { Text("Still clocked in from ${DateUtil.prettyDate(s.date)}") },
        text = {
            Column {
                Text("You never ended that work day. Pick when you finished, or discard it.",
                    style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                TimePicker(state = state)
            }
        },
        confirmButton = {
            Button(onClick = {
                vm.resolveStaleSession(
                    dayMillis(s.date, state.hour, state.minute), discard = false)
            }) { Text("End it then") }
        },
        dismissButton = {
            TextButton(onClick = { vm.resolveStaleSession(null, discard = true) }) {
                Text("Discard", color = MaterialTheme.colorScheme.error)
            }
        })
}

// ── Feature B dialog ──
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditSessionDialog(
    s: WorkSession,
    sessionBreaks: List<WorkBreak>,
    allEntries: List<com.routineplanner.app.data.entity.TaskEntry>,
    allTasks: List<com.routineplanner.app.data.entity.TrackTask>,
    posture: List<PostureEvent>,
    vm: PlannerViewModel,
    onClose: () -> Unit
) {
    var picking by remember { mutableStateOf<String?>(null) }   // "start" | "end"
    val nowMs = System.currentTimeMillis()
    val sEnd = s.endMillis ?: nowMs
    val sessionEntries = allEntries.filter {
        it.sessionId == s.id || (it.sessionId == null && it.startMillis in s.startMillis..sEnd)
    }
    fun taskName(id: Long) = allTasks.firstOrNull { it.id == id }?.name ?: "Task"
    AlertDialog(onDismissRequest = onClose,
        title = { Text(DateUtil.prettyDate(s.date)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // ── Day stats ──
                val worked = workedNet(s, sessionBreaks, nowMs)
                val breakMs = sessionBreaks.sumOf { (it.endMillis ?: nowMs) - it.startMillis }
                val standMs2 = standingMs(s, posture, nowMs)
                Text("Worked ${fmtDur(worked)} · breaks ${fmtDur(breakMs)}" +
                    (if (standMs2 > 0) " · standing ${fmtDur(standMs2)}" else ""),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary)
                // Per-task totals for the day.
                sessionEntries.groupBy { it.taskId }
                    .mapValues { (_, es) -> es.sumOf { (it.endMillis ?: nowMs) - it.startMillis } }
                    .entries.sortedByDescending { it.value }
                    .forEach { (taskId, ms) ->
                        Row(Modifier.fillMaxWidth()) {
                            Text(taskName(taskId), style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f))
                            Text(fmtDur(ms), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary)
                        }
                    }
                HorizontalDivider(Modifier.padding(vertical = 2.dp))
                // ── Chronological splits ──
                data class Split(val at: Long, val label: String, val dur: Long?)
                val splits = buildList {
                    add(Split(s.startMillis, "Started", null))
                    sessionBreaks.forEach {
                        add(Split(it.startMillis,
                            if (it.type == "LUNCH") "Lunch break" else "Break",
                            (it.endMillis ?: nowMs) - it.startMillis))
                    }
                    sessionEntries.forEach {
                        add(Split(it.startMillis, taskName(it.taskId),
                            (it.endMillis ?: nowMs) - it.startMillis))
                    }
                    s.endMillis?.let { add(Split(it, "Ended", null)) }
                }.sortedBy { it.at }
                splits.forEach { sp ->
                    Row(Modifier.fillMaxWidth()) {
                        Text(TimeUtil.label(minuteOfDay(sp.at)),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(56.dp))
                        Text(sp.label, style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f))
                        sp.dur?.let {
                            Text(fmtDur(it), style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Start", modifier = Modifier.weight(1f))
                    TextButton(onClick = { picking = "start" }) {
                        Text(TimeUtil.label(minuteOfDay(s.startMillis)))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("End", modifier = Modifier.weight(1f))
                    TextButton(onClick = { picking = "end" }) {
                        Text(s.endMillis?.let { TimeUtil.label(minuteOfDay(it)) } ?: "—")
                    }
                }
                if (sessionBreaks.isNotEmpty()) {
                    HorizontalDivider()
                    Text("Breaks", style = MaterialTheme.typography.labelMedium)
                    sessionBreaks.forEach { b ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${b.type.lowercase().replaceFirstChar { it.uppercase() }}: " +
                                TimeUtil.label(minuteOfDay(b.startMillis)) + " – " +
                                (b.endMillis?.let { TimeUtil.label(minuteOfDay(it)) } ?: "…"),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f))
                            IconButton(onClick = { vm.deleteWorkBreak(b) },
                                modifier = Modifier.size(30.dp)
                                    .minimumInteractiveComponentSize()) {
                                Icon(Icons.Default.Close, "Delete break",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
                TextButton(onClick = { vm.deleteWorkSession(s); onClose() }) {
                    Text("Delete this day", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Done") } })

    picking?.let { which ->
        val cur = if (which == "start") minuteOfDay(s.startMillis)
                  else minuteOfDay(s.endMillis ?: s.startMillis)
        val state = rememberTimePickerState(initialHour = cur / 60, initialMinute = cur % 60)
        AlertDialog(onDismissRequest = { picking = null },
            title = { Text(if (which == "start") "Start time" else "End time") },
            text = { TimePicker(state = state) },
            confirmButton = {
                TextButton(onClick = {
                    val ms = dayMillis(s.date, state.hour, state.minute)
                    vm.updateWorkSession(
                        if (which == "start") s.copy(startMillis = ms) else s.copy(endMillis = ms))
                    picking = null
                }) { Text("Set") }
            },
            dismissButton = { TextButton(onClick = { picking = null }) { Text("Cancel") } })
    }
}

// ── Settings dialog: every nudge is toggleable + interval-adjustable ──
@Composable
private fun TrackSettingsDialog(
    initial: TrackPrefs,
    habitOptions: List<Pair<String, String>>,
    onSave: (TrackPrefs) -> Unit,
    onDismiss: () -> Unit
) {
    var p by remember { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text("Work reminders") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                ToggleRow("Sit / stand cycle", p.sitStandOn) { p = p.copy(sitStandOn = it) }
                if (p.sitStandOn) {
                    Stepper("Sit (min)", p.sitMin, 20, 90) { p = p.copy(sitMin = it) }
                    Stepper("Stand (min)", p.standMin, 10, 60) { p = p.copy(standMin = it) }
                }
                ToggleRow("Movement breaks", p.moveOn) { p = p.copy(moveOn = it) }
                if (p.moveOn) Stepper("Every (min)", p.moveMin, 20, 120) { p = p.copy(moveMin = it) }
                ToggleRow("Water reminders", p.waterOn) { p = p.copy(waterOn = it) }
                if (p.waterOn) Stepper("Every (min)", p.waterMin, 20, 120) { p = p.copy(waterMin = it) }
                ToggleRow("Exercise snacks", p.snackOn) { p = p.copy(snackOn = it) }
                if (p.snackOn) {
                    Stepper("Every (min)", p.snackMin, 60, 240) { p = p.copy(snackMin = it) }
                    Text("Exercises you'll actually do:",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    listOf("pushups", "squats", "curls", "stretch", "walk", "lunges").forEach { ex ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = p.exercises.contains(ex), onCheckedChange = { on ->
                                p = p.copy(exercises =
                                    if (on) p.exercises + ex else p.exercises - ex)
                            })
                            Text(ex.replaceFirstChar { it.uppercase() },
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    // Feature G: tick a linked habit when a snack nudge is completed.
                    if (habitOptions.isNotEmpty()) {
                        Text("Link to habit (Complete on the notification ticks it):",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        var open by remember { mutableStateOf(false) }
                        Box {
                            OutlinedButton(onClick = { open = true }) {
                                Text(habitOptions.firstOrNull { it.first == p.habitLink }?.second
                                    ?: "None")
                            }
                            androidx.compose.material3.DropdownMenu(expanded = open,
                                onDismissRequest = { open = false }) {
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text("None") },
                                    onClick = { p = p.copy(habitLink = ""); open = false })
                                habitOptions.filter {
                                    it.first.startsWith("daily:") || it.first.startsWith("item:")
                                }.forEach { (key, name) ->
                                    androidx.compose.material3.DropdownMenuItem(
                                        text = { Text(name) },
                                        onClick = { p = p.copy(habitLink = key); open = false })
                                }
                            }
                        }
                    }
                }
                ToggleRow("20-20-20 eye rule", p.eyeOn) { p = p.copy(eyeOn = it) }
            }
        },
        confirmButton = { Button(onClick = { onSave(p) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun Stepper(label: String, value: Int, min: Int, max: Int, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        TextButton(onClick = { if (value - 5 >= min) onChange(value - 5) }) { Text("−5") }
        Text("$value", style = MaterialTheme.typography.titleSmall)
        TextButton(onClick = { if (value + 5 <= max) onChange(value + 5) }) { Text("+5") }
    }
}


@Composable
private fun StatCell(label: String, value: String, primary: Boolean) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = if (primary) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurface)
        Text(label, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * One day's log: a big summary header (full date + hours worked), then every
 * segment in ascending time order — duration first, with start–end times and
 * break/lunch lines called out. Tap the header to edit the session's times.
 */
@Composable
private fun DayLogCard(
    dateIso: String,
    daySessions: List<WorkSession>,
    breaks: List<WorkBreak>,
    entries: List<com.routineplanner.app.data.entity.TaskEntry>,
    tasks: List<com.routineplanner.app.data.entity.TrackTask>,
    posture: List<PostureEvent>,
    now: Long,
    onEditSession: (WorkSession) -> Unit
) {
    val worked = daySessions.sumOf { workedNet(it, breaks, now) }
    val dayBreaks = breaks.filter { b -> daySessions.any { it.id == b.sessionId } }
    val breakMs = dayBreaks.sumOf { (it.endMillis ?: now) - it.startMillis }
    val standMs = daySessions.sumOf { standingMs(it, posture, now) }
    fun taskName(id: Long) = tasks.firstOrNull { it.id == id }?.name ?: "Task"

    TrackCard {
        // Summary header.
        Text(DateUtil.prettyDate(dateIso), style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold)
        Text(fmtDur(worked), style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Text("worked" +
            (if (breakMs > 0) " · ${fmtDur(breakMs)} on breaks" else "") +
            (if (standMs > 0) " · ${fmtDur(standMs)} standing" else ""),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)

        if (daySessions.isEmpty()) {
            Text("Nothing logged this day.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@TrackCard
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp))

        // Segments, ascending. Duration is the headline; times are secondary.
        data class Seg(val at: Long, val end: Long?, val label: String,
                       val kind: Int)   // 0 = work span, 1 = break, 2 = task
        val segs = buildList {
            daySessions.forEach { sess ->
                add(Seg(sess.startMillis, sess.endMillis, "Work session", 0))
                breaks.filter { it.sessionId == sess.id }.forEach {
                    add(Seg(it.startMillis, it.endMillis,
                        if (it.type == "LUNCH") "Lunch break" else "Break", 1))
                }
                entries.filter {
                    it.sessionId == sess.id || (it.sessionId == null &&
                        it.startMillis in sess.startMillis..(sess.endMillis ?: now))
                }.forEach { add(Seg(it.startMillis, it.endMillis, taskName(it.taskId), 2)) }
            }
        }.sortedBy { it.at }

        segs.forEach { sg ->
            val dur = (sg.end ?: now) - sg.at
            val accent = when (sg.kind) {
                1 -> MaterialTheme.colorScheme.tertiary
                2 -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            Row(Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .then(if (sg.kind == 0) Modifier.clickable {
                    daySessions.firstOrNull { it.startMillis == sg.at }?.let(onEditSession)
                } else Modifier)
                .padding(vertical = 5.dp, horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(3.dp).height(26.dp)
                    .clip(RoundedCornerShape(50)).background(accent.copy(alpha = 0.7f)))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(fmtDur(dur), style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold, color = accent)
                    Text(sg.label, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                Text(TimeUtil.label(minuteOfDay(sg.at)) + " – " +
                    (sg.end?.let { TimeUtil.label(minuteOfDay(it)) } ?: "now"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}


/**
 * A single, specific observation about the week — the kind a person would
 * actually act on. Deliberately returns ONE thing: a wall of stats gets ignored.
 * Ordered by how actionable the finding is, most useful first.
 */
private fun weeklyInsight(
    totalMs: Long,
    standMs: Long,
    breakCount: Int,
    daysWorked: Int,
    prefs: TrackPrefs
): String? {
    if (totalMs <= 0) return null
    val hours = totalMs / 3600000.0
    val standPct = (standMs * 100.0 / totalMs)
    // What the user's OWN sit/stand cycle implies they were aiming for.
    val targetPct = if (prefs.sitStandOn && (prefs.sitMin + prefs.standMin) > 0)
        prefs.standMin * 100.0 / (prefs.sitMin + prefs.standMin) else 0.0

    // Breaks per worked hour — well under one is the sedentary-risk signal.
    val breaksPerHour = breakCount / hours

    return when {
        prefs.sitStandOn && standPct < targetPct * 0.5 && hours >= 4 ->
            "You stood %.0f%% of the time; your %d/%d cycle implies about %.0f%%. Standing is the habit that slips first — the Switch button on the posture card is one tap."
                .format(standPct, prefs.sitMin, prefs.standMin, targetPct)
        hours >= 8 && breaksPerHour < 0.25 ->
            "%.1f hours worked and only %d breaks. Breaking up sitting matters more for health than the total hours do."
                .format(hours, breakCount)
        daysWorked >= 6 ->
            "You logged work on %d days this week. Worth checking that's deliberate."
                .format(daysWorked)
        prefs.sitStandOn && standPct >= targetPct ->
            "Standing %.0f%% of the time — at or above your own target. That's the hard one, and you're doing it."
                .format(standPct)
        hours >= 1 ->
            "%.1f hours across %d %s, averaging %.1f a day."
                .format(hours, daysWorked, if (daysWorked == 1) "day" else "days",
                    hours / daysWorked.coerceAtLeast(1))
        else -> null
    }
}
