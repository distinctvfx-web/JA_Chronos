package com.routineplanner.app.ui.habits

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.routineplanner.app.util.DateUtil
import com.routineplanner.app.data.Habit
import com.routineplanner.app.data.HabitDay
import com.routineplanner.app.data.HabitDayState
import com.routineplanner.app.ui.PlannerViewModel

@Composable
fun HabitsScreen(vm: PlannerViewModel) {
    val habits by vm.habits.collectAsState()
    val doneToday = habits.count { it.doneToday }
    val scheduledToday = habits.count { it.scheduledToday }

    var showPauseDialog by remember { mutableStateOf(false) }
    val pauseCsv by vm.habitPause.collectAsState()
    val paused = pauseCsv.contains(",")

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("Habits", style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            // Pause / holiday mode: paused days are gray and can't break streaks.
            IconButton(onClick = { showPauseDialog = true }) {
                Icon(if (paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                    if (paused) "Resume habits" else "Pause habits",
                    tint = if (paused) MaterialTheme.colorScheme.error
                           else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box(Modifier.clip(RoundedCornerShape(50))
                .border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(50))
                .padding(horizontal = 12.dp, vertical = 4.dp)) {
                Text("$doneToday/$scheduledToday",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary)
            }
        }
        if (paused) {
            val parts = pauseCsv.split(",")
            Text("Paused ${DateUtil.prettyDate(parts[0])} – ${DateUtil.prettyDate(parts[1])} (days won't break streaks)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(bottom = 4.dp))
        }

        if (showPauseDialog) {
            HabitPauseDialog(vm, paused) { showPauseDialog = false }
        }
        if (habits.isEmpty()) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                Icon(Icons.Default.TaskAlt, null, modifier = Modifier.size(48.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Text("No habits yet", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text("Daily to-dos are tracked automatically. Enable workout tracking " +
                    "in Settings, or tick \"Track as habit\" on any item.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(habits, key = { it.key }) { habit ->
                    HabitCard(habit, vm)
                }
            }
        }
    }
}

private fun iconFor(kind: Habit.Kind): ImageVector = when (kind) {
    Habit.Kind.CARDIO -> Icons.Default.DirectionsRun
    Habit.Kind.STRENGTH -> Icons.Default.FitnessCenter
    else -> Icons.Default.TaskAlt
}

@Composable
private fun HabitCard(habit: Habit, vm: com.routineplanner.app.ui.PlannerViewModel) {
    val accent = Color(habit.colorArgb)
    // Tap the card to expand a Mon–Sun calendar of the whole window (~5 weeks).
    var expanded by rememberSaveable(habit.key) { mutableStateOf(false) }
    Surface(shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }) {
        Column(Modifier.padding(14.dp)) {
            // Header: icon tile + name. (Ticking happens elsewhere in the app;
            // this page is purely informational.)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(accent),
                    contentAlignment = Alignment.Center) {
                    Icon(iconFor(habit.kind), null, tint = Color.White,
                        modifier = Modifier.size(26.dp))
                }
                Spacer(Modifier.width(12.dp))
                Text(habit.name, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                // Small "done today" indicator dot (green) when completed.
                if (habit.doneToday) {
                    Icon(Icons.Default.Check, null, tint = Color(0xFF66BB6A),
                        modifier = Modifier.size(24.dp))
                }
            }
            Spacer(Modifier.height(12.dp))
            // Stats row.
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatChip(Icons.Default.LocalFireDepartment, habit.streak.toString(), "Streak",
                    Color(0xFFFF7043))
                Spacer(Modifier.width(16.dp))
                StatChip(Icons.Default.EmojiEvents, habit.best.toString(), "Best",
                    Color(0xFFEC407A))
                Spacer(Modifier.width(16.dp))
                StatChip(Icons.Default.Check, habit.total.toString(), "Total",
                    Color(0xFF66BB6A))
                Spacer(Modifier.weight(1f))
                // Weekly success ring: done/scheduled for the current Mon–Sun week.
                if (habit.thisWeekScheduled > 0) {
                    Box(contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            progress = { habit.thisWeekDone.toFloat() / habit.thisWeekScheduled },
                            modifier = Modifier.size(40.dp),
                            color = accent, strokeWidth = 4.dp,
                            trackColor = accent.copy(alpha = 0.2f))
                        Text("${habit.thisWeekDone}/${habit.thisWeekScheduled}",
                            style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            // Milestone badge for meaningful streaks.
            val milestone = when {
                habit.streak >= 100 -> "\uD83D\uDCAF 100-day streak!"
                habit.streak >= 30 -> "\uD83C\uDFC6 30-day streak!"
                habit.streak >= 7 -> "\uD83D\uDD25 ${habit.streak}-day streak — keep the chain going!"
                else -> null
            }
            if (milestone != null) {
                Spacer(Modifier.height(6.dp))
                Text(milestone, style = MaterialTheme.typography.labelMedium, color = accent)
            }
            Spacer(Modifier.height(12.dp))
            if (!expanded) {
                // Compact strip: the last two weeks.
                DayStrip(habit, habit.days.takeLast(14))
            } else {
                // Expanded: full window as a Mon–Sun calendar with day numbers.
                MonthGrid(habit)
                Spacer(Modifier.height(10.dp))
                // "Don't break the chain": weekly success rate across the window.
                ChainSparkline(habit)
                Spacer(Modifier.height(8.dp))
                ReminderRow(habit, vm)
            }
        }
    }
}

/** Expanded Mon–Sun calendar of the habit's whole window (~5 weeks). */
@Composable
private fun MonthGrid(habit: Habit) {
    val weeks = habit.days.chunked(7)   // window is Monday-aligned by the engine
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("M", "T", "W", "T", "F", "S", "S").forEach { d ->
                Text(d, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.weight(1f))
            }
        }
        weeks.forEach { week ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                week.forEach { day ->
                    val color = when (day.state) {
                        HabitDayState.DONE -> Color(0xFF66BB6A)
                        HabitDayState.MISSED -> Color(0xFFE53935)
                        HabitDayState.UPCOMING -> Color(0xFFFFCA28)
                        HabitDayState.NOT_SCHEDULED ->
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.15f)
                    }
                    Box(Modifier.weight(1f).height(34.dp).clip(RoundedCornerShape(8.dp))
                        .background(color), contentAlignment = Alignment.Center) {
                        Text(day.date.dayOfMonth.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (day.state == HabitDayState.NOT_SCHEDULED)
                                MaterialTheme.colorScheme.onSurfaceVariant
                            else Color.White)
                    }
                }
                // Pad the final partial week so cells stay 1/7 wide.
                repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun StatChip(icon: ImageVector, value: String, label: String, tint: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(28.dp).clip(RoundedCornerShape(8.dp))
            .background(tint.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.width(6.dp))
        Column {
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DayStrip(habit: Habit, daysToShow: List<HabitDay> = habit.days) {
    // Group the day cells into weeks (Mon-started) with a thin divider between
    // weeks. Scheduled days are full-width; non-scheduled days are 1/3 width and
    // gray. Done = green (✓), missed = red, upcoming = yellow.
    val weeks = remember(daysToShow) {
        val groups = ArrayList<MutableList<HabitDay>>()
        daysToShow.forEach { day ->
            val mondayIdx = com.routineplanner.app.util.DateUtil.mondayIndex(day.date)
            if (groups.isEmpty() || mondayIdx == 0) groups.add(mutableListOf(day))
            else groups.last().add(day)
        }
        groups
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        weeks.forEachIndexed { wi, week ->
            if (wi > 0) {
                // Week divider line.
                Box(Modifier.width(1.5.dp).height(22.dp).padding(horizontal = 0.dp)
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)))
                Spacer(Modifier.width(3.dp))
            }
            Row(Modifier.weight(week.size.toFloat()),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically) {
                week.forEach { day ->
                    val scheduled = day.state != HabitDayState.NOT_SCHEDULED
                    val color = when (day.state) {
                        HabitDayState.DONE -> Color(0xFF66BB6A)
                        HabitDayState.MISSED -> Color(0xFFE53935)
                        HabitDayState.UPCOMING -> Color(0xFFFFCA28)
                        HabitDayState.NOT_SCHEDULED ->
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.22f)
                    }
                    Box(
                        Modifier.weight(if (scheduled) 1f else 0.34f)
                            .height(26.dp).clip(RoundedCornerShape(6.dp)).background(color),
                        contentAlignment = Alignment.Center
                    ) {
                        if (day.state == HabitDayState.DONE) {
                            Icon(Icons.Default.Check, null, tint = Color.White,
                                modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }
            if (wi < weeks.lastIndex) Spacer(Modifier.width(3.dp))
        }
    }
}


/** Weekly success-rate sparkline over the habit's window ("don't break the chain"). */
@Composable
private fun ChainSparkline(habit: Habit) {
    val accent = Color(habit.colorArgb)
    // One point per week: done / scheduled (weeks with nothing scheduled are skipped).
    val ratios = habit.days.chunked(7).mapNotNull { week ->
        val sched = week.count { it.state == HabitDayState.DONE || it.state == HabitDayState.MISSED }
        if (sched == 0) null
        else week.count { it.state == HabitDayState.DONE }.toFloat() / sched
    }
    if (ratios.size < 2) return
    Column {
        Text("Weekly success", style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(2.dp))
        val track = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
        androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(36.dp)) {
            val w = size.width; val h = size.height
            val stepX = w / (ratios.size - 1)
            // Baseline + 100% guide.
            drawLine(track, androidx.compose.ui.geometry.Offset(0f, h),
                androidx.compose.ui.geometry.Offset(w, h), strokeWidth = 2f)
            drawLine(track.copy(alpha = 0.12f), androidx.compose.ui.geometry.Offset(0f, 2f),
                androidx.compose.ui.geometry.Offset(w, 2f), strokeWidth = 2f)
            val pts = ratios.mapIndexed { i, r ->
                androidx.compose.ui.geometry.Offset(i * stepX, (1f - r) * (h - 6f) + 3f)
            }
            for (i in 0 until pts.size - 1) {
                drawLine(accent, pts[i], pts[i + 1], strokeWidth = 5f,
                    cap = androidx.compose.ui.graphics.StrokeCap.Round)
            }
            pts.forEach { drawCircle(accent, radius = 6f, center = it) }
        }
    }
}

/** Per-habit reminder: pick a time; an exact alarm fires on scheduled days. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReminderRow(habit: Habit, vm: com.routineplanner.app.ui.PlannerViewModel) {
    val reminders by vm.habitReminders.collectAsState()
    val minute = reminders[habit.key]
    var showPicker by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { showPicker = true }
            .padding(horizontal = 8.dp, vertical = 6.dp)) {
        Icon(Icons.Default.Notifications, null, modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Text(
            if (minute == null) "Add reminder"
            else "Reminder at %d:%02d".format(minute / 60, minute % 60),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f))
        if (minute != null) {
            Icon(Icons.Default.Close, "Remove reminder",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
                    .clickable { vm.clearHabitReminder(habit.key) })
        }
    }
    if (showPicker) {
        val state = rememberTimePickerState(
            initialHour = (minute ?: 9 * 60) / 60,
            initialMinute = (minute ?: 0) % 60)
        AlertDialog(onDismissRequest = { showPicker = false },
            title = { Text("Remind me at") },
            text = { TimePicker(state = state) },
            confirmButton = {
                TextButton(onClick = {
                    vm.setHabitReminder(habit.key, state.hour * 60 + state.minute)
                    showPicker = false
                }) { Text("Set") }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) { Text("Cancel") }
            })
    }
}

/** Pause / holiday dialog: quick ranges starting today, or clear. */
@Composable
internal fun HabitPauseDialog(vm: com.routineplanner.app.ui.PlannerViewModel,
                              paused: Boolean, onClose: () -> Unit) {
    AlertDialog(onDismissRequest = onClose,
        title = { Text("Pause habits") },
        text = {
            Column {
                Text("Paused days show gray and can't break a streak. Reminders pause too.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                listOf("3 days" to 2L, "1 week" to 6L, "2 weeks" to 13L).forEach { (label, span) ->
                    TextButton(onClick = {
                        val start = DateUtil.today()
                        vm.setHabitPause(DateUtil.format(start),
                            DateUtil.format(start.plusDays(span)))
                        onClose()
                    }) { Text("Pause for $label (from today)") }
                }
                if (paused) TextButton(onClick = { vm.setHabitPause(null, null); onClose() }) {
                    Text("Resume now", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } })
}
