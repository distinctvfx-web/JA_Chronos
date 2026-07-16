package com.routineplanner.app.ui.activities

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.ui.draw.shadow
import kotlinx.coroutines.launch
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.DinnerDining
import androidx.compose.material.icons.filled.LunchDining
import androidx.compose.material.icons.filled.FreeBreakfast
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.routineplanner.app.data.DaySection
import com.routineplanner.app.data.entity.MealKind
import com.routineplanner.app.data.Weekdays
import com.routineplanner.app.data.entity.CardioPlan
import com.routineplanner.app.data.entity.DayNames
import com.routineplanner.app.data.entity.MealPlan
import com.routineplanner.app.data.entity.StrengthPlan
import com.routineplanner.app.ui.PlannerViewModel
import com.routineplanner.app.ui.common.DatePickerPopup
import com.routineplanner.app.util.DateUtil
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val CARDIO_MACHINES = listOf("Run", "Rowing Machine", "Bike", "Swim", "Walk", "Elliptical")
private val CARDIO_INTENSITY = listOf("Easy", "Interval", "Tempo", "Long", "Recovery")
private val STRENGTH_WORKOUTS = listOf("Push", "Pull", "Upper Body", "Lower Body", "Legs", "Full Body", "Core & Glutes")
private val FitnessColor = Color(0xFFEA7A26)
private val CardioColor = Color(0xFF23A866)
private val MealColor = Color(0xFFCA9C10)

@Composable
private fun Dot(color: Color) {
    Box(Modifier.size(5.dp).clip(RoundedCornerShape(50)).background(color))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlannerScreen(vm: PlannerViewModel, onClose: () -> Unit = {}) {
    val weekStart by vm.weekStart.collectAsState()
    val cardio by vm.cardio.collectAsState()
    val strength by vm.strength.collectAsState()
    val meals by vm.meals.collectAsState()
    val presets by vm.presets.collectAsState()
    val appliedPreset by vm.appliedPreset.collectAsState()

    var showWeekPicker by remember { mutableStateOf(false) }
    var showSavePreset by remember { mutableStateOf(false) }
    val expanded = remember { mutableStateMapOf("Cardio" to true, "Strength" to false,
        "Breakfast Prep" to false, "Lunch Prep" to false, "Cook Dinner" to false,
        "Presets" to false) }

    Column(Modifier.fillMaxSize()) {
        // Header sits directly on the (textured) app background to match the
        // Routine / To-Do screens, rather than on a separate elevated bar.
        Surface(color = Color.Transparent) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to routine") }
                    Text("Planner", style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    val isThisWeek = weekStart == DateUtil.planWeekStart(DateUtil.today())
                    TextButton(onClick = { vm.setWeekStart(DateUtil.today()) },
                        enabled = !isThisWeek) {
                        Icon(Icons.Default.Today, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Today")
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { vm.shiftWeek(-1) }) { Icon(Icons.Default.ChevronLeft, "Prev week") }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Week ${DateUtil.weekOfYear(weekStart)}",
                                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            relativeWeekLabelP(weekStart)?.let {
                                val isThis = weekStart == DateUtil.planWeekStart(DateUtil.today())
                                Spacer(Modifier.width(8.dp))
                                Box(Modifier.clip(RoundedCornerShape(50))
                                    .background(if (isThis) CardioColor else MaterialTheme.colorScheme.surfaceVariant)
                                    .padding(horizontal = 8.dp, vertical = 2.dp)) {
                                    Text(it, style = MaterialTheme.typography.labelSmall,
                                        color = if (isThis) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontWeight = FontWeight.Bold)
                                }
                            }
                            appliedPreset?.let {
                                Spacer(Modifier.width(8.dp))
                                Text(it, style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        val end = weekStart.plusDays(6)
                        Text("${weekStart.format(DateTimeFormatter.ofPattern("d MMM"))} – ${end.format(DateTimeFormatter.ofPattern("d MMM"))}",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { showWeekPicker = true }) { Icon(Icons.Default.CalendarMonth, "Jump to week") }
                    IconButton(onClick = { vm.shiftWeek(1) }) { Icon(Icons.Default.ChevronRight, "Next week") }
                }
                // Day-of-week strip as a real sliding pager between weeks.
                val anchorMon = remember { DateUtil.planWeekStart(DateUtil.today()) }
                val center = 5000
                fun pageToMon(p: Int) = anchorMon.plusWeeks((p - center).toLong())
                fun monToPage(m: LocalDate) =
                    center + java.time.temporal.ChronoUnit.WEEKS.between(anchorMon, DateUtil.planWeekStart(m)).toInt()
                val weekPager = rememberPagerState(initialPage = monToPage(weekStart), pageCount = { 10000 })
                LaunchedEffect(weekPager.settledPage) {
                    val m = pageToMon(weekPager.settledPage)
                    if (m != weekStart) vm.setWeekStart(m)
                }
                LaunchedEffect(weekStart) {
                    val tp = monToPage(weekStart)
                    if (tp != weekPager.currentPage) weekPager.animateScrollToPage(tp)
                }
                HorizontalPager(state = weekPager, modifier = Modifier.fillMaxWidth()) { page ->
                    val pageMon = pageToMon(page)
                    // Visual column order. Data is keyed Monday-based (dayIndex 0=Mon),
                    // but when the user starts weeks on Sunday we draw Sunday first.
                    val order = if (DateUtil.weekStartsMonday) listOf(0,1,2,3,4,5,6)
                                else listOf(6,0,1,2,3,4,5)
                    Row(Modifier.fillMaxWidth().padding(start = 4.dp)) {
                        order.forEach { i ->
                            val day = pageMon.plusDays(i.toLong())
                            val isToday = day == DateUtil.today()
                            val hasCardio = cardio.any { it.enabled && it.dayIndex == i }
                            val hasStrength = strength.any { it.enabled && it.dayIndex == i }
                            val hasMeal = meals.any { it.enabled &&
                                com.routineplanner.app.data.entity.DayNames.nameFor(it.dayNames, i).isNotBlank() }
                            Column(Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                                .then(if (isToday) Modifier.border(2.dp, CardioColor, RoundedCornerShape(8.dp)) else Modifier)
                                .padding(vertical = 2.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(Weekdays.NAMES[i], style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("${day.dayOfMonth}", style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isToday) CardioColor else MaterialTheme.colorScheme.onSurface)
                                // Fixed-height dot row so weeks with no enabled
                                // items don't shrink the strip (no resize jump).
                                Row(Modifier.height(7.dp).padding(top = 2.dp),
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    if (hasCardio) Dot(CardioColor)
                                    if (hasStrength) Dot(FitnessColor)
                                    if (hasMeal) Dot(MealColor)
                                }
                            }
                        }
                    }
                }
            }
        }

        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(top = 10.dp, bottom = 96.dp)) {

            // Presets (at top)
            item {
                CollapsibleSection("Presets", MaterialTheme.colorScheme.primary, expanded["Presets"] == true,
                    onToggle = { expanded["Presets"] = !(expanded["Presets"] ?: false) },
                    onAdd = { showSavePreset = true }) {
                    if (presets.isEmpty()) EmptyHint("Save the current week's plan as a preset with +")
                    presets.forEach { preset ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(preset.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            TextButton(onClick = { vm.applyPreset(preset) }) { Text("Apply") }
                            IconButton(onClick = { vm.deletePreset(preset) }) {
                                Icon(Icons.Default.Delete, "Delete preset", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            // Cardio — swipe through 7 days
            item {
                CollapsibleSection("Cardio", CardioColor, expanded["Cardio"] == true,
                    onToggle = { expanded["Cardio"] = !(expanded["Cardio"] ?: false) },
                    onAdd = null, icon = Icons.AutoMirrored.Filled.DirectionsRun) {
                    DaySwipeEditor(accent = CardioColor,
                        enabledForDay = { d -> cardio.any { it.dayIndex == d && it.enabled } },
                        onToggleDay = { d ->
                            val plan = cardio.firstOrNull { it.dayIndex == d }
                                ?: CardioPlan(weekStart = DateUtil.format(weekStart), dayIndex = d)
                            vm.saveCardio(plan.copy(weekStart = DateUtil.format(weekStart), enabled = !plan.enabled))
                        }) { dayIndex ->
                        val plan = cardio.firstOrNull { it.dayIndex == dayIndex }
                            ?: CardioPlan(weekStart = DateUtil.format(weekStart), dayIndex = dayIndex)
                        CardioDayCard(plan, onChange = vm::saveCardio)
                    }
                }
            }
            // Strength — swipe through 7 days
            item {
                CollapsibleSection("Strength", FitnessColor, expanded["Strength"] == true,
                    onToggle = { expanded["Strength"] = !(expanded["Strength"] ?: false) },
                    onAdd = null, icon = Icons.Default.FitnessCenter) {
                    DaySwipeEditor(accent = FitnessColor,
                        enabledForDay = { d -> strength.any { it.dayIndex == d && it.enabled } },
                        onToggleDay = { d ->
                            val plan = strength.firstOrNull { it.dayIndex == d }
                                ?: StrengthPlan(weekStart = DateUtil.format(weekStart), dayIndex = d)
                            vm.saveStrength(plan.copy(weekStart = DateUtil.format(weekStart), enabled = !plan.enabled))
                        }) { dayIndex ->
                        val plan = strength.firstOrNull { it.dayIndex == dayIndex }
                            ?: StrengthPlan(weekStart = DateUtil.format(weekStart), dayIndex = dayIndex)
                        StrengthDayCard(plan, onChange = vm::saveStrength)
                    }
                }
            }
            // Meals (3 fixed kinds)
            MealKind.entries.forEach { kind ->
                item {
                    val plan = meals.firstOrNull { it.kind == kind.name } ?: MealPlan(kind = kind.name, section = kind.defaultSection)
                    CollapsibleSection(kind.label, MealColor, expanded[kind.label] == true,
                        onToggle = { expanded[kind.label] = !(expanded[kind.label] ?: false) },
                        onAdd = null, icon = mealIcon(kind)) {
                        MealCard(plan, onChange = vm::saveMeal)
                    }
                }
            }
            // Presets moved to top (see start of LazyColumn).
        }
    }

    if (showSavePreset) {
        var name by remember { mutableStateOf("") }
        androidx.compose.ui.window.Dialog(onDismissRequest = { showSavePreset = false }) {
            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("Save preset", style = MaterialTheme.typography.titleLarge)
                    OutlinedTextField(value = name, onValueChange = { name = it },
                        label = { Text("Preset name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row {
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { showSavePreset = false }) { Text("Cancel") }
                        Button(enabled = name.isNotBlank(), onClick = {
                            vm.saveCurrentAsPreset(name); showSavePreset = false
                        }) { Text("Save") }
                    }
                }
            }
        }
    }

    if (showWeekPicker) {
        com.routineplanner.app.ui.common.CalendarPopupDialog(
            initialMonth = java.time.YearMonth.from(weekStart),
            selected = weekStart,
            dotsFor = { emptyList() },
            onPickDay = { vm.setWeekStart(it); showWeekPicker = false },
            onDismiss = { showWeekPicker = false })
    }
}

@Composable
private fun CollapsibleSection(
    title: String, color: Color, expanded: Boolean,
    onToggle: () -> Unit, onAdd: (() -> Unit)?,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    // On the tinted header bar, the accent color is hard to read in dark mode;
    // use a high-contrast on-surface tone there (effectively white) instead.
    val headerText = if (dark) MaterialTheme.colorScheme.onSurface else color
    Column(Modifier.fillMaxWidth()
        .shadow(2.dp, RoundedCornerShape(16.dp), clip = false)
        .clip(RoundedCornerShape(16.dp))
        .background(MaterialTheme.colorScheme.surface)) {
        // Subtle header tint — the icon + dot carry the color, not a heavy fill.
        Row(Modifier.fillMaxWidth().background(color.copy(alpha = 0.12f))
            .clickable { onToggle() }.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, null, tint = headerText, modifier = Modifier.size(20.dp))
            } else {
                Box(Modifier.size(12.dp).clip(RoundedCornerShape(50)).background(color))
            }
            Spacer(Modifier.width(8.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                color = headerText, modifier = Modifier.weight(1f))
            if (onAdd != null) IconButton(onClick = onAdd) { Icon(Icons.Default.Add, "Add", tint = headerText) }
            Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = headerText)
        }
        if (expanded) Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp, top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
private fun EmptyHint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Icon for each meal kind: breakfast → coffee cup, lunch → lunch plate,
 *  dinner → dinner plate (Material's closest food glyphs). */
private fun mealIcon(kind: MealKind): androidx.compose.ui.graphics.vector.ImageVector = when (kind.name) {
    "BREAKFAST" -> Icons.Default.FreeBreakfast
    "LUNCH" -> Icons.Default.LunchDining
    "DINNER" -> Icons.Default.DinnerDining
    else -> Icons.Default.Restaurant
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SectionDropdown(section: String, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val current = DaySection.fromName(section)
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(value = current.label, onValueChange = {}, readOnly = true,
            label = { Text("Time of day") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.menuAnchor().fillMaxWidth())
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DaySection.entries.forEach { s ->
                DropdownMenuItem(text = { Text(s.label) }, onClick = { onSelect(s.name); expanded = false })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Chips(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { opt ->
            FilterChip(selected = opt == selected, onClick = { onSelect(opt) }, label = { Text(label(opt)) })
        }
    }
}

@Composable
private fun DayToggles(days: Int, onToggle: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Weekdays.NAMES.forEachIndexed { i, name ->
            val on = Weekdays.isSet(days, i)
            Box(Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                .clickable { onToggle(i) }.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                Text(name.take(1), color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun CardCol(onDelete: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        content()
        if (onDelete != null) Row {
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp)); Text("Remove")
            }
        }
    }
}

/**
 * Day editor for a planner category. The day-name strip toggles a day on/off on
 * tap; the content area swipes between ENABLED days only (disabled days are
 * skipped). The currently-shown day gets a white border. The [dayContent]
 * renders that day's editor.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DaySwipeEditor(
    accent: Color,
    enabledForDay: (Int) -> Boolean,
    onToggleDay: (Int) -> Unit,
    dayContent: @Composable (Int) -> Unit
) {
    // Strip order honors the week-start preference; data dayIndex stays
    // Monday-based (0=Mon).
    val order = if (DateUtil.weekStartsMonday) listOf(0,1,2,3,4,5,6) else listOf(6,0,1,2,3,4,5)
    val today = DateUtil.today().dayOfWeek.value - 1

    // Swiping moves only between enabled days. If none are enabled we show a
    // single neutral page (Wednesday) as a placeholder.
    val enabledDays = order.filter { enabledForDay(it) }
    val pages = if (enabledDays.isEmpty()) listOf(2) else enabledDays

    val initialIdx = remember(pages) {
        pages.indexOf(today).let { if (it >= 0) it else 0 }
    }
    val pager = rememberPagerState(
        initialPage = initialIdx.coerceIn(0, (pages.size - 1).coerceAtLeast(0)),
        pageCount = { pages.size })

    // When the enabled set shrinks to a single day, snap to it.
    LaunchedEffect(enabledDays) {
        if (enabledDays.size == 1) {
            val idx = pages.indexOf(enabledDays.first())
            if (idx >= 0 && idx != pager.currentPage) pager.animateScrollToPage(idx)
        }
    }

    val shownDay = pages.getOrElse(pager.currentPage.coerceIn(0, pages.size - 1)) { 2 }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            order.forEach { i ->
                val dayEnabled = enabledForDay(i)
                val sel = dayEnabled && i == shownDay
                Box(Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                    .background(if (dayEnabled) accent.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant)
                    .then(if (sel) Modifier.border(2.dp, Color.White, RoundedCornerShape(8.dp)) else Modifier)
                    .clickable { onToggleDay(i) }
                    .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(Weekdays.NAMES[i].take(1), style = MaterialTheme.typography.labelLarge,
                            color = if (dayEnabled) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal)
                        // Reserve the dot's vertical space always, so toggling a
                        // day (or switching weeks) never resizes the strip.
                        Box(Modifier.padding(top = 3.dp).size(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (dayEnabled) accent else Color.Transparent))
                    }
                }
            }
        }
        if (enabledDays.isEmpty()) {
            Text("No days enabled — tap a day above to turn it on.",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text("Swipe to move between enabled days · ${fullDayName(shownDay)}",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth()) { page ->
            dayContent(pages.getOrElse(page) { 2 })
        }
    }
}

private fun fullDayName(i: Int) = listOf("Monday","Tuesday","Wednesday","Thursday","Friday","Saturday","Sunday")[i]

@Composable
private fun DayEnabledFrame(enabled: Boolean, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // No switch here — enabling/disabling is done by tapping the day strip.
        Box(Modifier.fillMaxWidth().then(if (!enabled) Modifier.alpha(0.45f) else Modifier)) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
        }
    }
}

@Composable
private fun CardioDayCard(plan: CardioPlan, onChange: (CardioPlan) -> Unit) {
    DayEnabledFrame(plan.enabled) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LabelDropdown(plan.machine, CARDIO_MACHINES, Modifier.weight(1f)) { onChange(plan.copy(machine = it)) }
            LabelDropdown(plan.intensity, CARDIO_INTENSITY, Modifier.weight(1f)) { onChange(plan.copy(intensity = it)) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (plan.measureByDistance) "Distance" else "Time", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.weight(1f))
            Switch(checked = plan.measureByDistance, onCheckedChange = { onChange(plan.copy(measureByDistance = it)) })
        }
        if (plan.measureByDistance) {
            Text("${"%.1f".format(plan.distanceKm)} km", style = MaterialTheme.typography.bodyMedium)
            Slider(value = plan.distanceKm, onValueChange = { onChange(plan.copy(distanceKm = Math.round(it * 2) / 2f)) }, valueRange = 1f..42f)
        } else {
            Text("${plan.durationMinutes} min", style = MaterialTheme.typography.bodyMedium)
            Slider(value = plan.durationMinutes.toFloat(), onValueChange = { onChange(plan.copy(durationMinutes = Math.round(it / 5f) * 5)) }, valueRange = 10f..180f)
        }
        SectionDropdown(plan.section) { onChange(plan.copy(section = it)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LabelDropdown(value: String, options: List<String>, modifier: Modifier = Modifier, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }, modifier = modifier) {
        OutlinedTextField(value = value, onValueChange = {}, readOnly = true,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.menuAnchor().fillMaxWidth())
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { opt ->
                DropdownMenuItem(text = { Text(opt) }, onClick = { onSelect(opt); expanded = false })
            }
        }
    }
}

@Composable
private fun StrengthDayCard(plan: StrengthPlan, onChange: (StrengthPlan) -> Unit) {
    DayEnabledFrame(plan.enabled) {
        LabelDropdown(plan.workout, STRENGTH_WORKOUTS, Modifier.fillMaxWidth()) { onChange(plan.copy(workout = it)) }
        SectionDropdown(plan.section) { onChange(plan.copy(section = it)) }
    }
}

@Composable
private fun MealCard(plan: MealPlan, onChange: (MealPlan) -> Unit) {
    CardCol(onDelete = null) {
        Text("Default time of day", style = MaterialTheme.typography.labelLarge)
        SectionDropdown(plan.section) { onChange(plan.copy(section = it)) }
        Text("Tick days, name each, and set its time of day", style = MaterialTheme.typography.labelLarge)
        val stored = remember(plan.dayNames) { DayNames.decode(plan.dayNames) }
        val storedSections = remember(plan.daySections) { DayNames.decode(plan.daySections) }
        (0..6).forEach { i ->
            // Per-day section falls back to the card default when blank.
            val daySection = storedSections.getOrNull(i)?.takeIf { it.isNotBlank() } ?: plan.section
            DayMealRow(
                dayIndex = i,
                storedName = stored[i],
                section = daySection,
                onCommit = { newName ->
                    val updated = DayNames.decode(plan.dayNames).toMutableList()
                    updated[i] = newName
                    onChange(plan.copy(dayNames = DayNames.encode(updated)))
                },
                onSection = { newSec ->
                    val updated = DayNames.decode(plan.daySections).toMutableList()
                    while (updated.size < 7) updated.add("")
                    updated[i] = newSec
                    onChange(plan.copy(daySections = DayNames.encode(updated)))
                }
            )
        }
    }
}

@Composable
private fun DayMealRow(
    dayIndex: Int, storedName: String, section: String,
    onCommit: (String) -> Unit, onSection: (String) -> Unit
) {
    var text by remember(dayIndex) { mutableStateOf(storedName) }
    LaunchedEffect(storedName) { if (storedName != text) text = storedName }
    val active = text.isNotBlank()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.width(40.dp).clip(RoundedCornerShape(8.dp))
            .background(if (active) MealColor else MaterialTheme.colorScheme.surfaceVariant)
            .clickable {
                val newName = if (active) "" else "Meal"
                text = newName; onCommit(newName)
            }.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
            Text(Weekdays.NAMES[dayIndex], style = MaterialTheme.typography.labelSmall,
                color = if (active) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        OutlinedTextField(
            value = text,
            onValueChange = { text = it; onCommit(it) },
            placeholder = { Text("dish") }, singleLine = true,
            modifier = Modifier.weight(1f)
        )
        // Per-day time-of-day, just to the right of the name.
        CompactSectionPicker(section, enabled = active, onSelect = onSection)
    }
}

@Composable
private fun CompactSectionPicker(section: String, enabled: Boolean, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val current = DaySection.fromName(section)
    Box {
        Box(Modifier.clip(RoundedCornerShape(8.dp))
            .background(current.rail.copy(alpha = if (enabled) 0.18f else 0.06f))
            .clickable(enabled = enabled) { expanded = true }
            .padding(horizontal = 10.dp, vertical = 10.dp)) {
            Text(current.label, style = MaterialTheme.typography.labelSmall,
                color = if (enabled) current.rail else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DaySection.entries.forEach { s ->
                DropdownMenuItem(text = { Text(s.label) }, onClick = { onSelect(s.name); expanded = false })
            }
        }
    }
}

private fun relativeWeekLabelP(weekStart: java.time.LocalDate): String? {
    val thisWeek = DateUtil.planWeekStart(DateUtil.today())
    return when (java.time.temporal.ChronoUnit.WEEKS.between(thisWeek, weekStart)) {
        0L -> "This week"; 1L -> "Next week"; -1L -> "Last week"; else -> null
    }
}
