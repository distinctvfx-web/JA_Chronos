package com.routineplanner.app.ui.reminders

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.automirrored.filled.ArrowRight
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.routineplanner.app.data.entity.BigReminder
import com.routineplanner.app.ui.PlannerViewModel
import com.routineplanner.app.ui.common.countdownColor
import com.routineplanner.app.ui.common.countdownLabel
import com.routineplanner.app.util.DateUtil
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

@Composable
fun RemindersScreen(vm: PlannerViewModel) {
    val reminders by vm.reminders.collectAsState()
    val tags by vm.tags.collectAsState()
    var visibleMonth by remember { mutableStateOf(YearMonth.now()) }
    var selectedDay by remember { mutableStateOf<LocalDate?>(null) }
    var editing by remember { mutableStateOf<BigReminder?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var completedExpanded by remember { mutableStateOf(false) }
    var filterTagId by remember { mutableStateOf<Long?>(null) }   // null = all
    var showCalendar by remember { mutableStateOf(false) }

    val byDate = remember(reminders) {
        reminders.groupBy { DateUtil.parseOrNull(it.dueDate) }.filterKeys { it != null }
            .mapKeys { it.key!! }
    }
    val filtered = if (filterTagId == null) reminders else reminders.filter { it.tagId == filterTagId }
    val active = filtered.filter { !it.completed }.sortedBy { it.dueDate }
    val completed = filtered.filter { it.completed }.sortedBy { it.dueDate }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(onClick = { editing = null; showEditor = true }) {
                Icon(Icons.Default.Add, "Add reminder")
            }
        }
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 96.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)) {
                    Text("Big Reminders", style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.weight(1f))
                    IconButton(onClick = { showCalendar = !showCalendar }) {
                        Icon(Icons.Default.CalendarMonth, "Toggle calendar",
                            tint = if (showCalendar) MaterialTheme.colorScheme.primary
                                   else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (showCalendar) {
                item {
                    MonthCalendar(visibleMonth, byDate.keys, selectedDay,
                        onPrev = { visibleMonth = visibleMonth.minusMonths(1) },
                        onNext = { visibleMonth = visibleMonth.plusMonths(1) },
                        onPickDay = { selectedDay = if (selectedDay == it) null else it },
                        dotColorFor = { d -> byDate[d]?.firstOrNull()?.let { vm.tagColor(it.tagId) } })
                }
            }
            // Tag filter row
            item {
                var filterExpanded by remember { mutableStateOf(false) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Filter:", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                    Box {
                        val label = filterTagId?.let { id -> vm.tagLabel(id) } ?: "All tags"
                        val labelColor = filterTagId?.let { vm.tagColor(it) } ?: MaterialTheme.colorScheme.onSurface
                        Row(Modifier.clip(RoundedCornerShape(50))
                            .background(labelColor.copy(alpha = 0.15f))
                            .clickable { filterExpanded = true }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(label, style = MaterialTheme.typography.labelMedium, color = labelColor)
                            Icon(Icons.Default.ArrowDropDown, null, tint = labelColor)
                        }
                        DropdownMenu(expanded = filterExpanded, onDismissRequest = { filterExpanded = false }) {
                            DropdownMenuItem(text = { Text("All tags") },
                                onClick = { filterTagId = null; filterExpanded = false })
                            tags.forEach { t ->
                                DropdownMenuItem(
                                    text = { Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.size(12.dp).clip(CircleShape).background(Color(t.colorArgb)))
                                        Spacer(Modifier.width(8.dp)); Text(t.label) } },
                                    onClick = { filterTagId = t.id; filterExpanded = false })
                            }
                        }
                    }
                }
            }
            // Day detail when a calendar day is tapped
            selectedDay?.let { day ->
                val due = byDate[day].orEmpty()
                item {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant).padding(12.dp)) {
                        Text(DateUtil.prettyDate(DateUtil.format(day)),
                            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        if (due.isEmpty()) Text("Nothing due", style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else due.forEach { Text("• ${it.title}", style = MaterialTheme.typography.bodyMedium) }
                    }
                }
            }
            // Active reminders grouped into time buckets.
            val today = DateUtil.today()
            fun bucket(r: com.routineplanner.app.data.entity.BigReminder): Int {
                val d = DateUtil.parseOrNull(r.dueDate) ?: return 5
                return when {
                    d.isBefore(today) -> 0                                   // Overdue
                    d == today -> 1                                          // Today
                    !d.isAfter(today.plusDays((7 - today.dayOfWeek.value).toLong())) -> 2  // This week
                    d.month == today.month && d.year == today.year -> 3      // This month
                    d.year == today.year -> 4                                // This year
                    else -> 5                                                // Later
                }
            }
            val groups = active.groupBy { bucket(it) }
            val labels = mapOf(0 to "Overdue", 1 to "Today", 2 to "This week",
                3 to "This month", 4 to "This year", 5 to "Later")
            listOf(0, 1, 2, 3, 4, 5).forEach { b ->
                val list = groups[b].orEmpty()
                if (list.isNotEmpty()) {
                    item(key = "hdr_$b") {
                        Text(labels[b]!!, style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                    }
                    items(list, key = { it.id }) { r -> ReminderRow(r, vm, onClick = { editing = r; showEditor = true }) }
                }
            }
            if (active.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(top = 40.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("\uD83D\uDD14", style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.height(8.dp))
                    Text("Nothing on the horizon", style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface)
                    Text("Tap + to add a reminder for something big.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            // Completed collapsible at the BOTTOM (like To-Do).
            if (completed.isNotEmpty()) {
                item(key = "completed_hdr") {
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp)
                        .clickable { completedExpanded = !completedExpanded },
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (completedExpanded) Icons.Default.ArrowDropDown else Icons.AutoMirrored.Filled.ArrowRight, null)
                        Text("Completed (${completed.size})", style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold)
                    }
                }
                if (completedExpanded) items(completed, key = { it.id }) { r ->
                    ReminderRow(r, vm, onClick = { editing = r; showEditor = true })
                }
            }
        }
    }

    if (showEditor) {
        ReminderEditorDialog(initial = editing, tags = tags,
            onDismiss = { showEditor = false },
            onSave = { vm.saveReminder(it); showEditor = false },
            onDelete = { vm.deleteReminder(it); showEditor = false })
    }
}

@Composable
private fun ReminderRow(r: BigReminder, vm: PlannerViewModel, onClick: () -> Unit) {
    val color = vm.tagColor(r.tagId)
    val days = DateUtil.daysUntil(r.dueDate)

    var pendingComplete by remember(r.id) { mutableStateOf(false) }
    var showCopyDialog by remember(r.id) { mutableStateOf(false) }
    val showStrike = r.completed || pendingComplete
    LaunchedEffect(pendingComplete) {
        if (pendingComplete) {
            kotlinx.coroutines.delay(340)
            vm.updateReminder(r.copy(completed = true))
            pendingComplete = false
        }
    }
    fun tick() {
        if (r.completed) vm.updateReminder(r.copy(completed = false))  // un-complete: immediate
        else showCopyDialog = true   // checking → ask whether to copy to a new date
    }

    if (showCopyDialog) {
        CopyReminderDialog(
            reminder = r,
            onDismiss = { showCopyDialog = false },
            onConfirm = { newDate ->
                // Create a duplicate at the new date, then mark THIS cycle complete.
                vm.copyReminderToDate(r, newDate)
                showCopyDialog = false
                pendingComplete = true
            },
            onNoNewTask = {
                // Just complete this one, no copy.
                showCopyDialog = false
                pendingComplete = true
            })
    }
    val tickScale by androidx.compose.animation.core.animateFloatAsState(
        if (pendingComplete) 1.03f else 1f,
        androidx.compose.animation.core.spring(
            dampingRatio = androidx.compose.animation.core.Spring.DampingRatioMediumBouncy,
            stiffness = androidx.compose.animation.core.Spring.StiffnessMedium),
        label = "remTickScale")
    val flash by androidx.compose.animation.core.animateFloatAsState(
        if (pendingComplete) 1f else 0f, androidx.compose.animation.core.tween(300), label = "remFlash")

    Row(Modifier.fillMaxWidth().padding(vertical = 1.dp)
        .graphicsLayer { scaleX = tickScale; scaleY = tickScale }
        .shadow(1.dp, RoundedCornerShape(14.dp), clip = false)
        .clip(RoundedCornerShape(14.dp))
        // Panel fill: gray (color in the left swatch) by default, or fully tinted
        // when the "Colored cards" setting is on. Brief flash toward color on tick.
        .background(androidx.compose.ui.graphics.lerp(
            if (vm.coloredCards.collectAsState().value) color.copy(alpha = 0.20f)
            else MaterialTheme.colorScheme.surface,
            color.copy(alpha = 0.28f), flash))
        .clickable { onClick() }.padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        // Left: tag swatch right next to the edge (the row's color cue).
        Box(Modifier.width(5.dp).height(38.dp).clip(RoundedCornerShape(50)).background(color))
        Spacer(Modifier.width(10.dp))
        // Car brand badge, if the title names a manufacturer (e.g. "Toyota WoF").
        val brand = remember(r.title) { com.routineplanner.app.util.CarBrand.detect(r.title) }
        if (brand != null) {
            CarBrandBadge(brand)
            Spacer(Modifier.width(10.dp))
        }
        // Middle: title + date.
        Column(Modifier.weight(1f)) {
            val strikeProgress by androidx.compose.animation.core.animateFloatAsState(
                targetValue = if (showStrike) 1f else 0f,
                animationSpec = androidx.compose.animation.core.tween(
                    durationMillis = if (r.completed && !pendingComplete) 0 else 280),
                label = "remStrike")
            Box(contentAlignment = Alignment.CenterStart) {
                Text(r.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.alpha(if (showStrike) 0.55f else 1f))
                if (strikeProgress > 0f) {
                    Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
                        Box(Modifier.fillMaxWidth(strikeProgress).height(1.5.dp)
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)))
                    }
                }
            }
            Text(buildString {
                append(DateUtil.prettyDate(r.dueDate))
                r.cost?.let { append(" · $%.2f".format(it)) }
            }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            vm.tagLabel(r.tagId)?.let { label ->
                Text(label, style = MaterialTheme.typography.labelSmall, color = color)
            }
        }
        // Right: countdown chip + checkbox.
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (!showStrike) {
                Box(Modifier.clip(RoundedCornerShape(50)).background(countdownColor(days).copy(alpha = 0.18f))
                    .padding(horizontal = 10.dp, vertical = 5.dp)) {
                    Text(countdownLabel(days), style = MaterialTheme.typography.labelSmall,
                        color = countdownColor(days), fontWeight = FontWeight.Bold)
                }
            }
            Checkbox(checked = showStrike, onCheckedChange = { tick() },
                colors = CheckboxDefaults.colors(checkedColor = color))
        }
    }
}

@Composable
private fun MonthCalendar(
    month: YearMonth, markedDates: Set<LocalDate>, selectedDay: LocalDate?,
    onPrev: () -> Unit, onNext: () -> Unit, onPickDay: (LocalDate) -> Unit,
    dotColorFor: (LocalDate) -> Color? = { null }
) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
        .background(MaterialTheme.colorScheme.surface)
        .pointerInput(month) {
            var acc = 0f
            detectHorizontalDragGestures(
                onDragEnd = { acc = 0f }, onDragCancel = { acc = 0f },
                onHorizontalDrag = { ch, d ->
                    ch.consume(); acc += d
                    if (acc < -60f) { onNext(); acc = 0f }
                    else if (acc > 60f) { onPrev(); acc = 0f }
                })
        }
        .padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPrev) { Icon(Icons.Default.ChevronLeft, "Previous month") }
            Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy")),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
            IconButton(onClick = onNext) { Icon(Icons.Default.ChevronRight, "Next month") }
        }
        Spacer(Modifier.height(6.dp))
        Row { DateUtil.weekDayNames().forEach {
            Text(it.take(1), Modifier.weight(1f), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
        Spacer(Modifier.height(4.dp))
        val firstDay = month.atDay(1)
        val leadingBlanks = DateUtil.leadingBlanks(firstDay)
        val daysInMonth = month.lengthOfMonth()
        val rows = ((leadingBlanks + daysInMonth) + 6) / 7
        val today = LocalDate.now()
        var dayCounter = 1
        for (r in 0 until rows) {
            Row {
                for (c in 0 until 7) {
                    val index = r * 7 + c
                    if (index < leadingBlanks || dayCounter > daysInMonth) {
                        Box(Modifier.weight(1f).aspectRatio(1f))
                    } else {
                        val date = month.atDay(dayCounter)
                        val marked = date in markedDates
                        val isToday = date == today
                        val isSel = date == selectedDay
                        Box(Modifier.weight(1f).aspectRatio(1f).padding(2.dp).clip(CircleShape)
                            .background(when {
                                isSel -> MaterialTheme.colorScheme.primary
                                isToday -> MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                else -> Color.Transparent
                            }).clickable { onPickDay(date) }, contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("$dayCounter", style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isSel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                                if (marked) Box(Modifier.size(5.dp).clip(CircleShape)
                                    .background(if (isSel) MaterialTheme.colorScheme.onPrimary
                                                else (dotColorFor(date) ?: Color(0xFFE25060))))
                            }
                        }
                        dayCounter++
                    }
                }
            }
        }
    }
}

/**
 * Shown when a Big Reminder is ticked: offers to copy it to a new date. The
 * +3/+6/+12 month buttons bump the date field without closing; you can also tap
 * the field for a custom date. Confirm creates the duplicate; No new task closes.
 */
@Composable
private fun CopyReminderDialog(
    reminder: BigReminder,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    onNoNewTask: () -> Unit
) {
    // Start from the reminder's recurrence if set, else its current due date.
    val start = DateUtil.parseOrNull(reminder.dueDate) ?: DateUtil.today()
    var newDate by remember { mutableStateOf(
        if (reminder.recurrenceMonths > 0) start.plusMonths(reminder.recurrenceMonths.toLong()) else start) }
    var showPicker by remember { mutableStateOf(false) }

    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Copy to a new date?", style = MaterialTheme.typography.titleLarge)
                Text("Create another \u201C${reminder.title}\u201D at a later date. This one will be marked done.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)

                // Quick add-month buttons.
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(3, 6, 12).forEach { m ->
                        OutlinedButton(onClick = { newDate = newDate.plusMonths(m.toLong()) },
                            modifier = Modifier.weight(1f),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 8.dp)) {
                            Text("+${m}mo", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }

                // Tappable date field for a custom date.
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { showPicker = true }
                    .padding(horizontal = 14.dp, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Event, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Text(DateUtil.prettyDate(DateUtil.format(newDate)),
                            style = MaterialTheme.typography.bodyLarge)
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onNoNewTask) { Text("No new task") }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = { onConfirm(DateUtil.format(newDate)) }) { Text("Confirm") }
                }
            }
        }
    }
    if (showPicker) {
        com.routineplanner.app.ui.common.DatePickerPopup(
            initialIso = DateUtil.format(newDate),
            onPick = { DateUtil.parseOrNull(it)?.let { d -> newDate = d }; showPicker = false },
            onDismiss = { showPicker = false })
    }
}

/**
 * Small manufacturer badge. If a drawable named like "car_toyota" has been added
 * to res/drawable it's shown; otherwise a coloured circle with the brand initial.
 */
@Composable
private fun CarBrandBadge(brand: com.routineplanner.app.util.CarBrand.Brand) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val resName = com.routineplanner.app.util.CarBrand.logoResName(brand)
    val resId = remember(resName) {
        context.resources.getIdentifier(resName, "drawable", context.packageName)
    }
    if (resId != 0) {
        androidx.compose.foundation.Image(
            painter = androidx.compose.ui.res.painterResource(resId),
            contentDescription = brand.name,
            modifier = Modifier.size(34.dp).clip(RoundedCornerShape(50)))
    } else {
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(50)).background(Color(brand.colorArgb)),
            contentAlignment = Alignment.Center) {
            Text(brand.name.first().uppercase(),
                style = MaterialTheme.typography.titleMedium,
                color = Color.White, fontWeight = FontWeight.Bold)
        }
    }
}
