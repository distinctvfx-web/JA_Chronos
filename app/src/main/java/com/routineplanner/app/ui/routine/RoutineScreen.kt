package com.routineplanner.app.ui.routine

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.EditCalendar
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.routineplanner.app.data.entity.MealKind
import com.routineplanner.app.data.Weekdays
import com.routineplanner.app.data.entity.CardioPlan
import com.routineplanner.app.data.entity.MealPlan
import com.routineplanner.app.data.entity.PlannerItem
import com.routineplanner.app.data.entity.StrengthPlan
import com.routineplanner.app.ui.PlannerViewModel
import androidx.compose.animation.togetherWith
import com.routineplanner.app.ui.common.ItemEditorDialog
import com.routineplanner.app.ui.common.TagAddDialog
import com.routineplanner.app.util.DateUtil
import com.routineplanner.app.util.TimeUtil
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private enum class ViewMode { DAY, WEEK, MONTH }

private val FitnessColor = Color(0xFFEA7A26)
private val CardioColor = Color(0xFF23A866)
private val MealColor = Color(0xFFCA9C10)

@Composable
private fun WeekColorRow(color: Color, detail: (Int) -> String? = { null }, cell: (Int) -> String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 1.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        (0..6).forEach { i ->
            val text = cell(i)
            WeekCell(text, color, Modifier.weight(1f), detail = detail(i))
        }
    }
}

@Composable
private fun WeekColorRowDynamic(detail: (Int) -> String? = { null }, cell: (Int) -> Pair<String, Color>?) {
    Row(Modifier.fillMaxWidth().padding(vertical = 1.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        (0..6).forEach { i ->
            val cellData = cell(i)
            val color = cellData?.second ?: MaterialTheme.colorScheme.onSurfaceVariant
            val text = cellData?.first ?: "–"
            WeekCell(text, color, Modifier.weight(1f), detail = detail(i))
        }
    }
}

/** A single week-overview cell. Tapping shows a popup anchored at the cell with
 *  the full label plus optional [detail] (type, time slot, time). */
@Composable
private fun WeekCell(text: String, color: Color, modifier: Modifier = Modifier, detail: String? = null) {
    var showPopup by remember { mutableStateOf(false) }
    val tappable = text.isNotBlank() && text != "–" && text != "Rest"
    Box(modifier.clip(RoundedCornerShape(6.dp)).background(color.copy(alpha = 0.12f))
        .clickable(enabled = tappable) { showPopup = true }
        .padding(3.dp)) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        if (showPopup) {
            androidx.compose.ui.window.Popup(
                alignment = Alignment.TopCenter,
                offset = androidx.compose.ui.unit.IntOffset(0, -120),
                onDismissRequest = { showPopup = false },
                properties = androidx.compose.ui.window.PopupProperties(focusable = true)
            ) {
                Column(Modifier.shadow(6.dp, RoundedCornerShape(12.dp))
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.5.dp, color.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(text, style = MaterialTheme.typography.bodyMedium,
                        color = color, fontWeight = FontWeight.SemiBold)
                    if (!detail.isNullOrBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(detail, style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoutineScreen(vm: PlannerViewModel, onOpenPlanner: () -> Unit) {
    val selectedDate by vm.selectedDate.collectAsState()
    val coloredCards by vm.coloredCards.collectAsState()
    val items by vm.items.collectAsState()
    // Month-view dot colours, computed once per (items, month) instead of per cell.
    val dotCache = remember(items) { HashMap<LocalDate, List<Color>>() }
    val dotsForDay: (LocalDate) -> List<Color> = { d ->
        dotCache.getOrPut(d) {
            vm.routineFor(d).map { vm.tagColor(it.tagId) }.distinct().take(4)
        }
    }
    val tags by vm.tags.collectAsState()
    val cardio by vm.cardio.collectAsState()
    val strength by vm.strength.collectAsState()
    val meals by vm.meals.collectAsState()

    val persistedMode by vm.routineViewMode.collectAsState()
    var viewMode by remember { mutableStateOf(ViewMode.DAY) }
    // Adopt the last-used view once the persisted value arrives (and whenever it
    // changes externally). Local taps update both this state and the store.
    LaunchedEffect(persistedMode) {
        viewMode = runCatching { ViewMode.valueOf(persistedMode) }.getOrDefault(ViewMode.DAY)
    }
    fun changeView(m: ViewMode) { viewMode = m; vm.setRoutineViewMode(m.name) }
    var editing by remember { mutableStateOf<PlannerItem?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var editorStart by remember { mutableStateOf(480) }
    var editorDate by remember { mutableStateOf<LocalDate?>(null) }
    var showAddTag by remember { mutableStateOf(false) }

    var showCalendar by remember { mutableStateOf(false) }
    var monthPopupDay by remember { mutableStateOf<LocalDate?>(null) }
    val externalEvents by vm.externalEvents.collectAsState()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // Only fetch Google events once on first load (when we have none yet).
    // Subsequent refreshes happen via pull-to-refresh, keeping navigation fast.
    LaunchedEffect(Unit) { if (externalEvents.isEmpty()) vm.refreshExternalEvents(quiet = true) }

    fun stepNav(forward: Boolean) {
        val dir = if (forward) 1 else -1
        when (viewMode) {
            ViewMode.DAY -> vm.selectDate(selectedDate.plusDays(dir.toLong()))
            ViewMode.WEEK -> vm.selectDate(selectedDate.plusDays(7L * dir))
            ViewMode.MONTH -> vm.selectDate(selectedDate.plusMonths(dir.toLong()))
        }
    }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(onClick = { editing = null; editorStart = 480; showEditor = true }) {
                Icon(Icons.Default.Add, "Add")
            }
        }
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().padding(horizontal = 12.dp)
        ) {
            val onCurrent = when (viewMode) {
                ViewMode.DAY -> selectedDate == DateUtil.today()
                ViewMode.WEEK -> DateUtil.monday(selectedDate) == DateUtil.monday(DateUtil.today())
                ViewMode.MONTH -> java.time.YearMonth.from(selectedDate) == java.time.YearMonth.from(DateUtil.today())
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("Routine", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.width(8.dp))
                // Jump-to-today sits between the title and the mini calendar.
                // Always present; greys out (disabled) when already on the
                // current day/week/month so the header never reflows.
                TextButton(
                    onClick = { vm.selectDate(DateUtil.today()) },
                    enabled = !onCurrent,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)
                ) {
                    Icon(Icons.Default.Restore, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Jump back")
                }
                Spacer(Modifier.weight(1f))
                MiniNavigator(viewMode, selectedDate, onPickDay = { vm.selectDate(it) },
                    onOpenCalendar = { showCalendar = true })
            }
            // Day/Week/Month selector + Planner button on one row.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SegmentedToggle(viewMode) { changeView(it) }
                Spacer(Modifier.weight(1f))
                // Compact planner shortcut, right-aligned.
                FilledTonalButton(
                    onClick = { onOpenPlanner() },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.height(36.dp)
                ) {
                    Icon(Icons.Default.EditCalendar, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Planner", style = MaterialTheme.typography.labelMedium)
                }
            }
            // Arrows + period label centered just below, taking minimal height.
            DateNavigator(selectedDate, viewMode,
                onPrev = { stepNav(false) },
                onNext = { stepNav(true) },
                onToday = { vm.selectDate(DateUtil.today()) },
                modifier = Modifier.fillMaxWidth())

            Spacer(Modifier.height(8.dp))

            when (viewMode) {
                ViewMode.WEEK -> {
                    // Real sliding pager. Page index maps to a week offset from a
                    // fixed anchor; swiping slides to the adjacent week.
                    val anchor = remember { DateUtil.today() }
                    val unitDays = 7L
                    val center = 5000
                    fun pageToDate(page: Int): LocalDate {
                        val offset = (page - center).toLong() * unitDays
                        return DateUtil.monday(anchor).plusDays(offset)
                    }
                    fun dateToPage(date: LocalDate): Int {
                        val base = DateUtil.monday(anchor)
                        val target = DateUtil.monday(date)
                        val diff = java.time.temporal.ChronoUnit.DAYS.between(base, target) / unitDays
                        return center + diff.toInt()
                    }
                    val pagerState = rememberPagerState(
                        initialPage = dateToPage(selectedDate),
                        pageCount = { 10000 })
                    LaunchedEffect(pagerState.settledPage) {
                        val d = pageToDate(pagerState.settledPage)
                        if (d != DateUtil.monday(selectedDate)) vm.selectDate(d)
                    }
                    LaunchedEffect(selectedDate) {
                        val target = dateToPage(selectedDate)
                        if (target != pagerState.currentPage) pagerState.animateScrollToPage(target)
                    }
                    HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                        val pageDate = pageToDate(page)
                        @Suppress("UNUSED_EXPRESSION") items; cardio; strength; meals
                        WeekSummaryView(
                            weekStart = pageDate, vm = vm,
                            onPickDay = { vm.selectDate(it); changeView(ViewMode.DAY) },
                            onOpenPlanner = onOpenPlanner,
                            onEditItem = { editing = it; showEditor = true },
                            onEditExternal = { ev -> openGoogleEvent(ctx, ev) })
                    }
                }
                ViewMode.DAY -> {
                    // No inner horizontal pager: the timeline itself consumes
                    // horizontal swipes for prev/next day, while the tasks section
                    // and empty areas below fall through to the page pager.
                    val isRefreshing by vm.isRefreshing.collectAsState()
                    androidx.compose.material3.pulltorefresh.PullToRefreshBox(
                        isRefreshing = isRefreshing,
                        onRefresh = { vm.refreshExternalEvents() },
                        modifier = Modifier.fillMaxSize()
                    ) {
                        val dayScroll = rememberScrollState()
                        Column(Modifier.fillMaxSize().verticalScroll(dayScroll)) {
                            // ── Compact habit strip (today only): info-only chips
                            // showing each habit scheduled today and its tick state.
                            // Ticking still happens on the items/workouts below. ──
                            if (selectedDate == DateUtil.today()) {
                                val habitsToday by vm.habits.collectAsState()
                                val scheduled = habitsToday.filter { it.scheduledToday }
                                if (scheduled.isNotEmpty()) {
                                    Row(Modifier.fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        scheduled.forEach { h ->
                                            val accent = Color(h.colorArgb)
                                            Row(Modifier.clip(RoundedCornerShape(50))
                                                .background(accent.copy(alpha = if (h.doneToday) 0.25f else 0.12f))
                                                .padding(horizontal = 10.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically) {
                                                Box(Modifier.size(8.dp).clip(RoundedCornerShape(50))
                                                    .background(accent))
                                                Spacer(Modifier.width(6.dp))
                                                Text(h.name, style = MaterialTheme.typography.labelMedium,
                                                    maxLines = 1)
                                                if (h.doneToday) {
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("\u2713", style = MaterialTheme.typography.labelMedium,
                                                        color = accent)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            @Suppress("UNUSED_EXPRESSION") items; cardio; strength; meals
                            externalEvents
                            val ext = vm.externalEventsOn(selectedDate)
                            val allDayExt = ext.filter { it.allDay || it.startMinute == null }
                            if (allDayExt.isNotEmpty()) {
                                ExternalEventsCard(allDayExt, colorFor = { vm.externalColorFor(it) })
                                Spacer(Modifier.height(8.dp))
                            }
                            // Compressed checklist at the top of the day: dailies
                            // that apply today + dated tasks/reminders, all with
                            // checkboxes. Completed items disappear (not just fade).
                            // Daily items get a small "Daily" tag.
                            val topDailies = remember(items, selectedDate) {
                                vm.dailies().filter { vm.dailyOccursOn(it, selectedDate) && !vm.isComplete(it, selectedDate) }
                            }
                            val topDated = remember(items, externalEvents, selectedDate) {
                                vm.topOfDayFor(selectedDate).filter { !vm.isComplete(it, selectedDate) }
                            }
                            if (topDailies.isNotEmpty() || topDated.isNotEmpty()) {
                                Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.06f))
                                    .padding(8.dp)) {
                                    topDailies.forEach { d ->
                                        DayTaskRow(d, isDaily = true, color = vm.tagColor(d.tagId),
                                            onComplete = { vm.toggleCompleteWithUndo(d, selectedDate) },
                                            onOpen = { editing = d; showEditor = true })
                                    }
                                    topDated.forEach { t ->
                                        DayTaskRow(t, isDaily = false, color = vm.tagColor(t.tagId),
                                            onComplete = { vm.toggleCompleteWithUndo(t, selectedDate) },
                                            onOpen = { editing = t; showEditor = true })
                                    }
                                }
                            }
                            // Timeline owns horizontal date-swipe; the content
                            // slides in the swipe direction via AnimatedContent.
                            Box(Modifier.pointerInput(selectedDate) {
                                var acc = 0f
                                detectHorizontalDragGestures(
                                    onDragEnd = { acc = 0f }, onDragCancel = { acc = 0f },
                                    onHorizontalDrag = { change, dragAmount ->
                                        acc += dragAmount
                                        if (acc <= -80f) { vm.selectDate(selectedDate.plusDays(1)); acc = 0f; change.consume() }
                                        else if (acc >= 80f) { vm.selectDate(selectedDate.minusDays(1)); acc = 0f; change.consume() }
                                    })
                            }) {
                                androidx.compose.animation.AnimatedContent(
                                    targetState = selectedDate,
                                    transitionSpec = {
                                        val forward = targetState.isAfter(initialState)
                                        val w = 280
                                        (androidx.compose.animation.slideInHorizontally(
                                            animationSpec = androidx.compose.animation.core.tween(220)
                                        ) { if (forward) w else -w } + androidx.compose.animation.fadeIn(
                                            androidx.compose.animation.core.tween(180)))
                                            .togetherWith(
                                            androidx.compose.animation.slideOutHorizontally(
                                                animationSpec = androidx.compose.animation.core.tween(220)
                                            ) { if (forward) -w else w } + androidx.compose.animation.fadeOut(
                                                androidx.compose.animation.core.tween(180)))
                                    },
                                    label = "daySwipe"
                                ) { date ->
                                    val dayRoutine = remember(items, date) { vm.routineFor(date) }
                                    val dayTimed = remember(externalEvents, date) {
                                        vm.externalEventsOn(date).filter { !it.allDay && it.startMinute != null }
                                    }
                                    DayTimeline(
                                        items = dayRoutine,
                                        externalTimed = dayTimed,
                                        tagColor = { vm.tagColor(it) },
                                        isComplete = { vm.isComplete(it, date) },
                                        onToggle = { vm.toggleCompleteWithUndo(it, date) },
                                        onEdit = { editing = it; showEditor = true },
                                        // Pass the DATE being viewed: a recurring item
                                        // must move only the dragged occurrence.
                                        onMove = { item, m -> vm.moveItem(item, m, date) },
                                        onCreateAt = { minute -> editing = null; editorStart = minute; editorDate = date; showEditor = true },
                                        onExternalClick = { ev -> openGoogleEvent(ctx, ev) },
                                        externalColorFor = { vm.externalColorFor(it) },
                                        coloredCards = coloredCards,
                                        scrollState = if (date == selectedDate) dayScroll else null,
                                        nowMinute = if (date == DateUtil.today()) {
                                            val now = java.time.LocalTime.now(); now.hour * 60 + now.minute
                                        } else null
                                    )
                                }
                            }
                            // (Tasks & reminders now shown compressed at the TOP
                            // of the day, above the timeline — not duplicated here.)
                            Spacer(Modifier.height(96.dp))
                        }
                    }
                }
                ViewMode.MONTH -> {
                    val anchorM = remember { java.time.YearMonth.from(DateUtil.today()) }
                    val centerM = 5000
                    fun pageToMonth(p: Int): java.time.YearMonth = anchorM.plusMonths((p - centerM).toLong())
                    fun monthToPage(m: java.time.YearMonth): Int =
                        centerM + (m.year - anchorM.year) * 12 + (m.monthValue - anchorM.monthValue)
                    val monthPager = rememberPagerState(
                        initialPage = monthToPage(java.time.YearMonth.from(selectedDate)),
                        pageCount = { 10000 })
                    LaunchedEffect(monthPager.settledPage) {
                        val m = pageToMonth(monthPager.settledPage)
                        if (m != java.time.YearMonth.from(selectedDate)) {
                            // Move selection to the 1st of the settled month (keep day if valid).
                            val day = selectedDate.dayOfMonth.coerceAtMost(m.lengthOfMonth())
                            vm.selectDate(m.atDay(day))
                        }
                    }
                    LaunchedEffect(selectedDate) {
                        val tp = monthToPage(java.time.YearMonth.from(selectedDate))
                        if (tp != monthPager.currentPage) monthPager.animateScrollToPage(tp)
                    }
                    HorizontalPager(state = monthPager, modifier = Modifier.fillMaxSize()) { page ->
                        items // observe
                        MonthView(
                            month = pageToMonth(page),
                            selected = selectedDate, vm = vm,
                            onPickDay = { monthPopupDay = it }
                        )
                    }
                }
            }
        }
    }

    if (showEditor) {
        ItemEditorDialog(
            initial = editing, tags = tags, defaultType = "ROUTINE",
            defaultStartMinute = editorStart,
            defaultDate = editorDate ?: selectedDate,
            forceDate = editorDate != null && editing == null,
            occurrenceDate = selectedDate,
            onDismiss = { showEditor = false; editorDate = null },
            onSave = { vm.saveItem(it); showEditor = false; editorDate = null },
            onDelete = { vm.deleteItem(it); showEditor = false; editorDate = null },
            onDeleteInstance = { item, d -> vm.deleteInstance(item, d); showEditor = false; editorDate = null },
            onAddTag = { showAddTag = true }
        )
    }
    if (showAddTag) {
        TagAddDialog(onDismiss = { showAddTag = false }, onSave = { vm.saveTag(it); showAddTag = false })
    }
    if (showCalendar) {
        com.routineplanner.app.ui.common.CalendarPopupDialog(
            initialMonth = java.time.YearMonth.from(selectedDate),
            selected = selectedDate,
            // Memoized: this ran vm.routineFor (a full scan of all items) once per
            // day CELL, every recomposition of the month grid.
            dotsFor = dotsForDay,
            onPickDay = { vm.selectDate(it); showCalendar = false },
            onDismiss = { showCalendar = false }
        )
    }
    monthPopupDay?.let { day ->
        MonthDayPopup(
            day = day, vm = vm,
            onOpenFullDay = { vm.selectDate(day); changeView(ViewMode.DAY); monthPopupDay = null },
            onEditItem = { editing = it; monthPopupDay = null; showEditor = true },
            onDismiss = { monthPopupDay = null }
        )
    }
}

@Composable
private fun MonthDayPopup(
    day: LocalDate, vm: PlannerViewModel,
    onOpenFullDay: () -> Unit,
    onEditItem: (PlannerItem) -> Unit,
    onDismiss: () -> Unit
) {
    val routine = vm.routineFor(day)
    val top = vm.topOfDayFor(day)
    val all = (top + routine)
    var detail by remember { mutableStateOf<PlannerItem?>(null) }

    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp) {
            Column(Modifier.padding(18.dp).widthIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(day.format(DateTimeFormatter.ofPattern("EEEE, d MMM")),
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f))
                    relativeDayLabel(day)?.let {
                        Box(Modifier.clip(RoundedCornerShape(50))
                            .background(if (day == DateUtil.today()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                            .padding(horizontal = 8.dp, vertical = 2.dp)) {
                            Text(it, style = MaterialTheme.typography.labelSmall,
                                color = if (day == DateUtil.today()) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                val gEvents = vm.externalEventsOn(day)
                if (all.isEmpty() && gEvents.isEmpty()) {
                    Text("Nothing scheduled", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        all.forEach { item ->
                            val color = vm.tagColor(item.tagId)
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                .background(color.copy(alpha = 0.10f))
                                .clickable { detail = item }.padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(color))
                                Spacer(Modifier.width(8.dp))
                                item.startMinute?.let {
                                    Text(TimeUtil.shortLabel(it) + "  ", style = MaterialTheme.typography.labelSmall,
                                        color = color, fontWeight = FontWeight.Bold)
                                }
                                Text(item.title, style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f))
                            }
                        }
                        // Google Calendar events (read-only)
                        gEvents.forEach { ev ->
                            val gcal = vm.externalColorFor(ev)
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                .background(gcal.copy(alpha = 0.10f)).padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(gcal))
                                Spacer(Modifier.width(8.dp))
                                Text((if (ev.allDay) "All day" else ev.startMinute?.let { TimeUtil.shortLabel(it) } ?: "") + "  ",
                                    style = MaterialTheme.typography.labelSmall, color = gcal, fontWeight = FontWeight.Bold)
                                Column(Modifier.weight(1f)) {
                                    Text(ev.title, style = MaterialTheme.typography.bodyMedium)
                                    Text(ev.source, style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                Row {
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onOpenFullDay) { Text("Open day") }
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
            }
        }
    }

    // Item mini-popup: tap an item to see details/notes; tap outside closes.
    detail?.let { item ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { detail = null }) {
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp) {
                Column(Modifier.padding(16.dp).widthIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).clip(RoundedCornerShape(50)).background(vm.tagColor(item.tagId)))
                        Spacer(Modifier.width(8.dp))
                        Text(item.title, style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold)
                    }
                    vm.tagLabel(item.tagId)?.let {
                        Text(it, style = MaterialTheme.typography.labelMedium, color = vm.tagColor(item.tagId))
                    }
                    item.startMinute?.let { s ->
                        val end = item.finishMinute ?: (s + item.durationMinutes)
                        Text("${TimeUtil.label(s)} – ${TimeUtil.label(end)}",
                            style = MaterialTheme.typography.bodyMedium)
                    }
                    if (item.recurrence != "NONE") {
                        Text("Repeats: ${item.recurrence.lowercase().replace('_', ' ')}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (item.notes.isNotBlank()) {
                        Text(item.notes, style = MaterialTheme.typography.bodyMedium)
                    }
                    Row {
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { val t = item; detail = null; onEditItem(t) }) { Text("Edit") }
                        TextButton(onClick = { detail = null }) { Text("Close") }
                    }
                }
            }
        }
    }
}

/**
 * A compact task row for the day-view top checklist. Tapping the checkbox runs
 * the same pop + strikethrough animation as the to-do list, then completes via
 * [onComplete] (which raises the Undo snackbar). Tapping the row body opens the
 * editor. Daily items show a small "Daily" tag.
 */
@Composable
private fun DayTaskRow(
    item: PlannerItem,
    isDaily: Boolean,
    color: Color,
    onComplete: () -> Unit,
    onOpen: () -> Unit
) {
    var pendingComplete by remember(item.id) { mutableStateOf(false) }
    LaunchedEffect(pendingComplete) {
        if (pendingComplete) {
            kotlinx.coroutines.delay(360)
            onComplete()
            pendingComplete = false
        }
    }
    val tickScale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pendingComplete) 1.04f else 1f,
        animationSpec = androidx.compose.animation.core.spring(
            dampingRatio = androidx.compose.animation.core.Spring.DampingRatioMediumBouncy),
        label = "dayTickScale")
    val strikeProgress by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pendingComplete) 1f else 0f,
        animationSpec = androidx.compose.animation.core.tween(280), label = "dayStrike")

    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
        .graphicsLayer { scaleX = tickScale; scaleY = tickScale }
        .clickable { onOpen() }
        .padding(vertical = 1.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            Checkbox(checked = pendingComplete,
                onCheckedChange = { if (!pendingComplete) pendingComplete = true },
                colors = CheckboxDefaults.colors(checkedColor = color),
                modifier = Modifier.scale(0.85f))
        }
        Spacer(Modifier.width(2.dp))
        Box(Modifier.width(4.dp).height(20.dp).clip(RoundedCornerShape(50)).background(color))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            Text(item.title, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.alpha(if (pendingComplete) 0.55f else 1f))
            if (strikeProgress > 0f) {
                Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterStart) {
                    Box(Modifier.fillMaxWidth(strikeProgress).height(1.5.dp)
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)))
                }
            }
        }
        if (isDaily) {
            Box(Modifier.clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f))
                .padding(horizontal = 6.dp, vertical = 1.dp)) {
                Text("Daily", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ExternalEventsCard(events: List<com.routineplanner.app.sync.ExternalEvent>,
                              colorFor: (com.routineplanner.app.sync.ExternalEvent) -> Color = { Color(0xFF4285F4) }) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // Borderless, neutral surface to match the rest of the day view. All-day /
    // unspecified events are condensed into compact colored chips that wrap to at
    // most ~2 lines, rather than one full row each.
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .background(MaterialTheme.colorScheme.surface).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        androidx.compose.foundation.layout.FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            maxLines = 2
        ) {
            events.forEach { ev ->
                val c = colorFor(ev)
                Row(Modifier.clip(RoundedCornerShape(50)).background(c.copy(alpha = 0.16f))
                    .clickable { openGoogleEvent(ctx, ev) }
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(RoundedCornerShape(50)).background(c))
                    Spacer(Modifier.width(5.dp))
                    Text(ev.title, style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface, maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun ActivitySummary(date: LocalDate, cardio: List<CardioPlan>, strength: List<StrengthPlan>, meals: List<MealPlan>) {
    val dayIdx = DateUtil.mondayIndex(date)
    val cardioToday = cardio.filter { it.enabled && it.dayIndex == dayIdx }
    val strengthToday = strength.filter { it.enabled && it.dayIndex == dayIdx }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SummaryCard("Cardio", CardioColor, Modifier.weight(1f),
            if (cardioToday.isEmpty()) "Rest" else cardioToday.joinToString("\n") {
                val m = if (it.measureByDistance) "${trimF(it.distanceKm)}km" else "${it.durationMinutes}min"
                "${it.intensity} ${it.machine}\n$m"
            })
        SummaryCard("Strength", FitnessColor, Modifier.weight(1f),
            if (strengthToday.isEmpty()) "Rest" else strengthToday.joinToString("\n") { it.workout })
        SummaryCard("Meals", MealColor, Modifier.weight(1f), buildMealSummary(meals, dayIdx))
    }
}

private fun buildMealSummary(meals: List<MealPlan>, dayIdx: Int): String {
    val parts = MealKind.entries.mapNotNull { kind ->
        val plan = meals.firstOrNull { it.kind == kind.name } ?: return@mapNotNull null
        val name = com.routineplanner.app.data.entity.DayNames.nameFor(plan.dayNames, dayIdx).trim()
        if (name.isBlank()) null else "${kind.label.substringBefore(' ')}: $name"
    }
    return if (parts.isEmpty()) "—" else parts.joinToString("\n")
}

@Composable
private fun SummaryCard(title: String, color: Color, modifier: Modifier, body: String) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(color.copy(alpha = 0.12f)).padding(10.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = color, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(2.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun TopOfDay(items: List<PlannerItem>, vm: PlannerViewModel, date: LocalDate, onEdit: (PlannerItem) -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .background(MaterialTheme.colorScheme.surfaceVariant).padding(10.dp)) {
        Text("TODAY · REMINDERS & TASKS", style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        items.forEach { item ->
            val color = vm.tagColor(item.tagId)
            val done = vm.isComplete(item, date)
            Row(Modifier.fillMaxWidth().clickable { onEdit(item) }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = done, onCheckedChange = { vm.toggleCompleteWithUndo(item, date) },
                    colors = CheckboxDefaults.colors(checkedColor = color))
                Text(item.title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Box(Modifier.size(10.dp).clip(RoundedCornerShape(50)).background(color))
            }
        }
    }
}

@Composable
private fun SegmentedToggle(mode: ViewMode, onChange: (ViewMode) -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceVariant).padding(3.dp)) {
        listOf(ViewMode.DAY to "Day", ViewMode.WEEK to "Week", ViewMode.MONTH to "Month").forEach { (m, label) ->
            val sel = m == mode
            Box(Modifier.clip(RoundedCornerShape(50))
                .background(if (sel) MaterialTheme.colorScheme.primary else Color.Transparent)
                .clickable { onChange(m) }.padding(horizontal = 13.dp, vertical = 7.dp)) {
                Text(label, color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun DateNavigator(date: LocalDate, mode: ViewMode, onPrev: () -> Unit, onNext: () -> Unit, onToday: () -> Unit,
                         modifier: Modifier = Modifier) {
    Row(modifier.height(34.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onPrev,
            modifier = Modifier.size(32.dp).minimumInteractiveComponentSize()) {
            Icon(Icons.Default.ChevronLeft, "Previous")
        }
        val label = when (mode) {
            ViewMode.WEEK -> {
                val s = DateUtil.monday(date); val e = s.plusDays(6)
                "${s.format(DateTimeFormatter.ofPattern("d MMM"))} – ${e.format(DateTimeFormatter.ofPattern("d MMM"))}"
            }
            ViewMode.MONTH -> date.format(DateTimeFormatter.ofPattern("MMMM yyyy"))
            ViewMode.DAY -> date.format(DateTimeFormatter.ofPattern("EEE, d MMM"))
        }
        // Relative label (yesterday/today/tomorrow, last/this/next week or month).
        val today = DateUtil.today()
        val relative = when (mode) {
            ViewMode.DAY -> when (java.time.temporal.ChronoUnit.DAYS.between(today, date)) {
                0L -> "Today"; 1L -> "Tomorrow"; -1L -> "Yesterday"; else -> null
            }
            ViewMode.WEEK -> when (java.time.temporal.ChronoUnit.WEEKS.between(
                DateUtil.monday(today), DateUtil.monday(date))) {
                0L -> "This week"; 1L -> "Next week"; -1L -> "Last week"; else -> null
            }
            ViewMode.MONTH -> {
                val m = (date.year - today.year) * 12 + (date.monthValue - today.monthValue)
                when (m) { 0 -> "This month"; 1 -> "Next month"; -1 -> "Last month"; else -> null }
            }
        }
        Row(Modifier.weight(1f).clickable { onToday() },
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            if (relative != null) {
                Spacer(Modifier.width(8.dp))
                Box(Modifier.clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                    .padding(horizontal = 8.dp, vertical = 2.dp)) {
                    Text(relative, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
                }
            }
        }
        IconButton(onClick = onNext,
            modifier = Modifier.size(32.dp).minimumInteractiveComponentSize()) {
            Icon(Icons.Default.ChevronRight, "Next")
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WeekSummaryView(
    weekStart: LocalDate, vm: PlannerViewModel,
    onPickDay: (LocalDate) -> Unit,
    onOpenPlanner: () -> Unit = {},
    onEditItem: (PlannerItem) -> Unit = {},
    onEditExternal: (com.routineplanner.app.sync.ExternalEvent) -> Unit = {}
) {
    Column(Modifier.verticalScroll(rememberScrollState())) {
        // Day-of-week header (honors the Monday/Sunday week-start setting).
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            val names = DateUtil.weekDayNames()
            (0..6).forEach { i ->
                Text(names[i] + " " + weekStart.plusDays(i.toLong()).dayOfMonth,
                    Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(3.dp))
        // Compute each day's routine ONCE (keyed on the data that affects it),
        // then derive cardio/strength/meal labels from that single list. This
        // avoids calling routineFor() ~10×/day on every recomposition, which was
        // a real scroll-jank source on the week view.
        val items by vm.items.collectAsState()
        val perDay = remember(weekStart, items) {
            (0..6).map { i -> vm.routineFor(weekStart.plusDays(i.toLong())) }
        }
        fun cardioFull(i: Int): String? = perDay[i]
            .firstOrNull { it.sourceType == "CARDIO" }?.title?.substringAfter("· ", "")?.takeIf { it.isNotBlank() }
        fun strengthFull(i: Int): String? = perDay[i]
            .firstOrNull { it.sourceType == "STRENGTH" }?.title?.substringAfter("· ")?.takeIf { it.isNotBlank() }
        fun mealFull(i: Int): String? = perDay[i]
            .firstOrNull { it.sourceType == "MEAL" }?.title?.substringAfter("· ")?.takeIf { it.isNotBlank() }

        // Richer popup detail: time slot (Morning/etc) + start time for the item.
        fun detailFor(i: Int, type: String): String? {
            val item = perDay[i].firstOrNull { it.sourceType == type } ?: return null
            val parts = mutableListOf<String>()
            item.startMinute?.let { m ->
                parts.add(com.routineplanner.app.data.DaySection.fromMinute(m).label)
                parts.add(TimeUtil.shortLabel(m))
            }
            return parts.joinToString(" · ").ifBlank { null }
        }

        val cardioDays = remember(perDay) { (0..6).map { cardioFull(it) != null } }
        val strengthDays = remember(perDay) { (0..6).map { strengthFull(it) != null } }
        val overlap = remember(perDay) { (0..6).any { cardioDays[it] && strengthDays[it] } }

        if (!overlap) {
            WeekColorRowDynamic(detail = { i ->
                if (cardioFull(i) != null) detailFor(i, "CARDIO") else detailFor(i, "STRENGTH")
            }) { i ->
                cardioFull(i)?.let { it to CardioColor }
                    ?: strengthFull(i)?.let { it to FitnessColor }
            }
        } else {
            WeekColorRow(CardioColor, detail = { detailFor(it, "CARDIO") }) { i -> cardioFull(i) ?: "–" }
            WeekColorRow(FitnessColor, detail = { detailFor(it, "STRENGTH") }) { i -> strengthFull(i) ?: "–" }
        }
        WeekColorRow(MealColor, detail = { detailFor(it, "MEAL") }) { i -> mealFull(i) ?: "–" }
        Spacer(Modifier.height(10.dp))
        (0..6).forEach { offset ->
            val day = weekStart.plusDays(offset.toLong())
            val dayItems = perDay[offset] + vm.topOfDayFor(day)  // include dated tasks/reminders
            val isToday = day == DateUtil.today()
            val relLabel = relativeDayLabel(day)
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)
                .shadow(1.dp, RoundedCornerShape(16.dp), clip = false)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp,
                    if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                    RoundedCornerShape(16.dp))
                .clickable { onPickDay(day) }.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(day.format(DateTimeFormatter.ofPattern("EEE d")),
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (relLabel != null) {
                        Spacer(Modifier.width(8.dp))
                        Text(relLabel, style = MaterialTheme.typography.labelSmall,
                            color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal)
                    }
                }
                val gEvents = vm.externalEventsOn(day)
                if (dayItems.isEmpty() && gEvents.isEmpty()) Text("–",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else {
                    // Build a time-ordered list of rows; for today, splice in a
                    // "now" line at its chronological position (never through an item).
                    data class Row2(val minute: Int?, val color: Color, val time: String,
                                    val tag: String, val title: String, val onLong: () -> Unit)
                    val rows = ArrayList<Row2>()
                    dayItems.take(6).forEach { it2 ->
                        rows.add(Row2(it2.startMinute, vm.tagColor(it2.tagId),
                            it2.startMinute?.let { m -> TimeUtil.shortLabel(m) } ?: "",
                            vm.tagLabel(it2.tagId) ?: "", it2.title,
                            onLong = {
                                if (it2.sourceType in listOf("CARDIO", "STRENGTH", "MEAL")) onOpenPlanner()
                                else onEditItem(it2)
                            }))
                    }
                    gEvents.take(4).forEach { ev ->
                        rows.add(Row2(if (ev.allDay) null else ev.startMinute, vm.externalColorFor(ev),
                            if (ev.allDay) "all day" else ev.startMinute?.let { m -> TimeUtil.shortLabel(m) } ?: "",
                            ev.source.ifBlank { "event" }, ev.title, onLong = { onEditExternal(ev) }))
                    }
                    // Sort: untimed (null) first, then by minute.
                    val sorted = rows.sortedWith(compareBy({ it.minute == null }, { it.minute ?: 0 }))
                    val nowMin = if (isToday) {
                        val n = java.time.LocalTime.now(); n.hour * 60 + n.minute
                    } else null
                    var nowDrawn = false
                    @Composable fun nowLine() {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(vertical = 2.dp)) {
                            Box(Modifier.size(6.dp).clip(RoundedCornerShape(50)).background(Color(0xFFD32F2F)))
                            Box(Modifier.weight(1f).height(1.5.dp).background(Color(0xFFD32F2F)))
                            Text(" ${TimeUtil.shortLabel(nowMin ?: 0)}", style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFD32F2F), fontWeight = FontWeight.Bold)
                        }
                    }
                    sorted.forEach { row ->
                        // Draw the now-line just before the first item later than now.
                        if (nowMin != null && !nowDrawn && (row.minute ?: 0) >= nowMin && row.minute != null) {
                            nowLine(); nowDrawn = true
                        }
                        Row(verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                                .combinedClickable(onClick = { onPickDay(day) }, onLongClick = row.onLong)
                                .padding(vertical = 2.dp)) {
                            // Time column (fixed width, right-aligned).
                            Text(row.time, style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Normal,
                                maxLines = 1, textAlign = androidx.compose.ui.text.style.TextAlign.End,
                                modifier = Modifier.width(42.dp))
                            Spacer(Modifier.width(6.dp))
                            // Tag column (fixed width, pill right-aligned so titles line up).
                            Box(Modifier.width(70.dp), contentAlignment = Alignment.CenterEnd) {
                                if (row.tag.isNotBlank()) {
                                    Box(Modifier.clip(RoundedCornerShape(50)).background(row.color)
                                        .padding(horizontal = 7.dp, vertical = 1.dp)) {
                                        Text(row.tag.lowercase(), style = MaterialTheme.typography.labelSmall,
                                            color = Color.White, fontWeight = FontWeight.Medium, maxLines = 1)
                                    }
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            // Title column (left-aligned; all titles start at the same x).
                            Text(row.title, style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface, maxLines = 1,
                                fontWeight = FontWeight.Normal,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f))
                        }
                    }
                    // If now is after every item, draw the line at the end.
                    if (nowMin != null && !nowDrawn) nowLine()
                }
            }
        }
        Spacer(Modifier.height(96.dp))
    }
}

private fun trimF(f: Float): String =
    if (f == f.toLong().toFloat()) f.toLong().toString() else "%.1f".format(f)

/** Compact label for a month cell: drops the leading category word for cardio
 *  ("Easy Run · 5km" → "5km") and strength ("Strength · Legs" → "Legs"), and
 *  meals ("Cook Dinner · Pasta" → "Pasta"), so more fits in the tiny cell. */
private fun monthCellLabel(item: PlannerItem): String {
    val t = item.title
    return when (item.sourceType) {
        "CARDIO" -> t.substringAfter("· ", t)            // keep the measure
        "STRENGTH" -> t.substringAfter("· ", t)          // keep the workout
        "MEAL" -> t.substringAfter("· ", t)              // keep the dish
        else -> t
    }.trim()
}

@Composable
private fun MonthView(
    month: java.time.YearMonth, selected: LocalDate, vm: PlannerViewModel,
    onPickDay: (LocalDate) -> Unit
) {
    val monthItems by vm.items.collectAsState()
    val externalEvents by vm.externalEvents.collectAsState()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        // Weekday header
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            DateUtil.weekDayNames().forEach {
                Text(it.take(1), Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val firstDay = month.atDay(1)
        val lead = DateUtil.leadingBlanks(firstDay)
        val dim = month.lengthOfMonth()
        val cells = lead + dim
        val rows = (cells + 6) / 7
        val today = DateUtil.today()
        var dayNum = 1
        for (r in 0 until rows) {
            Row(Modifier.fillMaxWidth()) {
                for (c in 0 until 7) {
                    val idx = r * 7 + c
                    if (idx < lead || dayNum > dim) {
                        Box(Modifier.weight(1f).aspectRatio(0.62f))
                    } else {
                        val date = month.atDay(dayNum)
                        val isToday = date == today
                        val isSel = date == selected
                        // Compute this cell's items once, keyed on both date and
                        // the underlying data so it updates when items change (the
                        // old date-only key went stale) and avoids calling
                        // routineFor twice per cell.
                        val dayList = remember(date, monthItems) { vm.routineFor(date) + vm.topOfDayFor(date) }
                        val gEvents = remember(date, externalEvents) { vm.externalEventsOn(date) }
                        val cellLabels = remember(dayList, gEvents) {
                            val out = ArrayList<Pair<String, Color>>()
                            dayList.forEach { out.add(monthCellLabel(it) to vm.tagColor(it.tagId)) }
                            gEvents.forEach { out.add(it.title to vm.externalColorFor(it)) }
                            out
                        }
                        Box(Modifier.weight(1f).aspectRatio(0.62f).padding(2.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(when {
                                isSel -> MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                else -> MaterialTheme.colorScheme.surface
                            })
                            .then(if (isToday) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(10.dp)) else Modifier)
                            .clickable { onPickDay(date) }.padding(top = 3.dp, start = 2.dp, end = 1.dp),
                            contentAlignment = Alignment.TopCenter) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.fillMaxWidth()) {
                                Text("$dayNum", style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                                Spacer(Modifier.height(1.dp))
                                // Google-style: each entry is a colored bar with
                                // white text (no dots).
                                cellLabels.take(4).forEach { (label, c) ->
                                    Box(Modifier.fillMaxWidth().padding(horizontal = 1.dp, vertical = 0.5.dp)
                                        .clip(RoundedCornerShape(3.dp)).background(c)
                                        .padding(horizontal = 2.dp)) {
                                        Text(label, style = MaterialTheme.typography.labelSmall,
                                            color = Color.White, maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                            fontSize = 8.sp, lineHeight = 10.sp,
                                            modifier = Modifier.fillMaxWidth(),
                                            textAlign = androidx.compose.ui.text.style.TextAlign.Start)
                                    }
                                }
                            }
                        }
                        dayNum++
                    }
                }
            }
        }
        Spacer(Modifier.height(96.dp))
    }
}

private fun relativeDayLabel(day: LocalDate): String? {
    val today = DateUtil.today()
    return when (java.time.temporal.ChronoUnit.DAYS.between(today, day)) {
        0L -> "Today"
        1L -> "Tomorrow"
        -1L -> "Yesterday"
        else -> null
    }
}

/**
 * Compact navigation widget under the day/week/month selector.
 *  • DAY: a small month grid; the selected day is a filled green circle.
 *  • WEEK: same grid, but the selected week's whole row is outlined.
 *  • MONTH: 12 slim vertical strips (Jan–Dec); the selected month expands and
 *    shows its 3-letter name.
 */
@Composable
private fun MiniNavigator(
    mode: ViewMode, selected: LocalDate,
    onPickDay: (LocalDate) -> Unit,
    onOpenCalendar: () -> Unit
) {
  // Fixed-height container so switching Day/Week ↔ Month never changes the
  // header height (which previously caused a visible resize during swipes).
  Box(Modifier.height(40.dp), contentAlignment = Alignment.CenterEnd) {
    when (mode) {
        ViewMode.DAY, ViewMode.WEEK -> {
            // A tiny month thumbnail that replaces the calendar icon. Tapping it
            // opens the full calendar popup. The selected day (day mode) or week
            // (week mode) is highlighted so it reads at a glance.
            val month = java.time.YearMonth.from(selected)
            val firstDow = DateUtil.leadingBlanks(month.atDay(1))
            val dim = month.lengthOfMonth()
            val today = DateUtil.today()
            val selWeek = DateUtil.monday(selected)
            val rows = ((firstDow + dim) + 6) / 7
            Column(Modifier.height(40.dp).width(46.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                .clickable { onOpenCalendar() }
                .padding(horizontal = 3.dp, vertical = 3.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp)) {
                for (r in 0 until rows) {
                    var rowInSelWeek = false
                    for (c in 0 until 7) {
                        val d = r * 7 + c - firstDow + 1
                        if (d in 1..dim && DateUtil.monday(month.atDay(d)) == selWeek) rowInSelWeek = true
                    }
                    Row(Modifier.weight(1f).fillMaxWidth()
                        .then(if (mode == ViewMode.WEEK && rowInSelWeek)
                            Modifier.clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.30f))
                            else Modifier),
                        horizontalArrangement = Arrangement.spacedBy(0.5.dp)) {
                        for (c in 0 until 7) {
                            val d = r * 7 + c - firstDow + 1
                            val isDay = d in 1..dim
                            val date = if (isDay) month.atDay(d) else null
                            val isSelDay = mode == ViewMode.DAY && date == selected
                            val isToday = date == today
                            Box(Modifier.weight(1f).fillMaxHeight()
                                .clip(RoundedCornerShape(50))
                                .background(when {
                                    !isDay -> Color.Transparent
                                    isSelDay -> MaterialTheme.colorScheme.primary
                                    isToday -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.30f)
                                }))
                        }
                    }
                }
            }
        }
        ViewMode.MONTH -> {
            // Slim 12-month strip just LEFT of the calendar icon. Current month is
            // expanded with its 3-letter name; tap a segment to jump months.
            val selMonth = selected.monthValue
            val year = selected.year
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.weight(1f, fill = false).widthIn(max = 190.dp).height(26.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    .padding(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                    (1..12).forEach { m ->
                        val isSel = m == selMonth
                        val seasonC = com.routineplanner.app.util.Seasons.colorFor(m)
                        val name = java.time.Month.of(m).getDisplayName(
                            java.time.format.TextStyle.SHORT, java.util.Locale.getDefault())
                        Box(Modifier.weight(if (isSel) 3f else 1f).fillMaxHeight()
                            .clip(RoundedCornerShape(5.dp))
                            .background(seasonC.copy(alpha = if (isSel) 0.45f else 0.30f))
                            .clickable { onPickDay(java.time.LocalDate.of(year, m, 1)) },
                            contentAlignment = Alignment.Center) {
                            if (isSel) Text(name, style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold,
                                fontSize = 9.sp, maxLines = 1)
                        }
                    }
                }
                IconButton(onClick = onOpenCalendar,
                    modifier = Modifier.size(36.dp).minimumInteractiveComponentSize()) {
                    Icon(Icons.Default.CalendarMonth, "Calendar")
                }
            }
        }
    }
  }
}

private fun relativeWeekLabel(weekStart: LocalDate): String? {
    val thisWeek = DateUtil.monday(DateUtil.today())
    return when (java.time.temporal.ChronoUnit.WEEKS.between(thisWeek, weekStart)) {
        0L -> "This week"
        1L -> "Next week"
        -1L -> "Last week"
        else -> null
    }
}

private fun relativeMonthLabel(date: LocalDate): String? {
    val thisM = java.time.YearMonth.from(DateUtil.today())
    return when (java.time.temporal.ChronoUnit.MONTHS.between(thisM, java.time.YearMonth.from(date))) {
        0L -> "This month"
        1L -> "Next month"
        -1L -> "Last month"
        else -> null
    }
}

/** Open a Google Calendar event, preferring the Google Calendar app over the
 *  browser. Falls back to a normal view intent (browser) if the app isn't there. */
private fun openGoogleEvent(context: android.content.Context, ev: com.routineplanner.app.sync.ExternalEvent) {
    val url = ev.htmlLink ?: "https://calendar.google.com/calendar/r"
    val uri = android.net.Uri.parse(url)
    // First: try to force the Google Calendar app to handle the link.
    runCatching {
        val appIntent = android.content.Intent(android.content.Intent.ACTION_VIEW, uri)
            .setPackage("com.google.android.calendar")
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(appIntent)
        return
    }
    // Second: try opening the calendar app at the event's date/time via content URI.
    runCatching {
        val millis = java.time.LocalDateTime.of(ev.date, java.time.LocalTime.of((ev.startMinute ?: 0) / 60, (ev.startMinute ?: 0) % 60))
            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val builder = android.provider.CalendarContract.CONTENT_URI.buildUpon()
        builder.appendPath("time"); android.content.ContentUris.appendId(builder, millis)
        val timeIntent = android.content.Intent(android.content.Intent.ACTION_VIEW, builder.build())
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(timeIntent)
        return
    }
    // Last: fall back to whatever can view the link (browser).
    runCatching {
        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
