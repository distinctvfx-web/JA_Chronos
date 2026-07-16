package com.routineplanner.app.ui

import androidx.compose.foundation.background
import com.routineplanner.app.ui.common.texturedBackground
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.vector.ImageVector
import com.routineplanner.app.ui.activities.PlannerScreen
import com.routineplanner.app.ui.reminders.RemindersScreen
import com.routineplanner.app.ui.routine.RoutineScreen
import com.routineplanner.app.ui.settings.SettingsScreen
import com.routineplanner.app.ui.theme.ThemeMode
import com.routineplanner.app.ui.todo.TodoScreen
import kotlinx.coroutines.launch
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures

// Footer (bottom-bar) pages. Notes live inside the Tasks home grid (Keep-style
// cards); Habits gets its own bottom-bar slot.
private enum class Page(val label: String, val icon: ImageVector) {
    ROUTINE("Routine", Icons.Default.Today),
    TODO("Tasks", Icons.Default.Checklist),
    HABITS("Track", Icons.Default.TaskAlt),
    REMINDERS("Reminders", Icons.Default.Notifications),
    SETTINGS("Settings", Icons.Default.Settings)
}

@Composable
fun PlannerApp(vm: PlannerViewModel, themeMode: ThemeMode, onCycleTheme: () -> Unit) {
    val pages = Page.entries
    val pagerState = rememberPagerState(pageCount = { pages.size })
    val scope = rememberCoroutineScope()
    var showPlanner by remember { mutableStateOf(false) }
    // Fullscreen mode (for clean shopping-list screenshots): hides the bottom nav
    // and the Tasks header tab bar, leaving just the list.
    var fullscreen by remember { mutableStateOf(false) }
    if (fullscreen) androidx.activity.compose.BackHandler { fullscreen = false }
    // Open the planner when requested (e.g. from the Sunday planning notification).
    val openPlannerReq by vm.openPlannerRequest.collectAsState()
    LaunchedEffect(openPlannerReq) {
        if (openPlannerReq) { showPlanner = true; vm.consumeOpenPlanner() }
    }
    val snackbarHostState = remember { SnackbarHostState() }
    // Collect action events → show an Undo snackbar (delete, complete, …).
    LaunchedEffect(Unit) {
        vm.snackbarEvents.collect { evt ->
            val result = snackbarHostState.showSnackbar(
                message = evt.message,
                actionLabel = if (evt.undoable) "Undo" else null,
                duration = SnackbarDuration.Short)
            if (result == SnackbarResult.ActionPerformed) vm.undoLast()
        }
    }

    Scaffold(
        // Explicit opaque container: the default is transparent in some paths,
        // which let the window show through mid-IME-animation.
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState, Modifier.imePadding()) },
        bottomBar = {
            // Swiping horizontally on the bottom bar also flips pages.
          if (!fullscreen) {
            val barSwipe = Modifier.pointerInput(showPlanner, pagerState.currentPage) {
                if (showPlanner) return@pointerInput
                var acc = 0f
                detectHorizontalDragGestures(
                    onDragEnd = { acc = 0f }, onDragCancel = { acc = 0f },
                    onHorizontalDrag = { change, dragAmount ->
                        acc += dragAmount
                        val cur = pagerState.currentPage
                        if (acc <= -70f && cur < pages.size - 1) {
                            scope.launch { pagerState.animateScrollToPage(cur + 1) }; acc = 0f; change.consume()
                        } else if (acc >= 70f && cur > 0) {
                            scope.launch { pagerState.animateScrollToPage(cur - 1) }; acc = 0f; change.consume()
                        }
                    })
            }
            NavigationBar(modifier = barSwipe) {
                pages.forEachIndexed { index, p ->
                    NavigationBarItem(
                        selected = pagerState.currentPage == index && !showPlanner,
                        onClick = { showPlanner = false; scope.launch { pagerState.animateScrollToPage(index) } },
                        icon = { Icon(p.icon, contentDescription = p.label) },
                        label = { Text(p.label) }
                    )
                }
            }
          } // end if(!fullscreen)
        }
    ) { padding ->
        // Routine is index 0; its horizontal swipe drives day/week navigation, so
        // paging is disabled there. Planner is NOT in the pager — it opens as a
        // The page pager is enabled on every page. Inner horizontal gestures
        // (the routine date pager over the timeline, the to-do tab pager over a
        // task) consume the swipe in their own zones via nested scrolling, so the
        // page pager only fires in the surrounding areas.
        // Global page swipe is disabled: switching pages happens via the bottom
        // bar (tap or swipe on it). In-page horizontal gestures (routine day/week
        // navigation, to-do reorder) keep working since the pager never consumes
        // horizontal drags here.
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = false,
            pageSpacing = 0.dp,
            modifier = Modifier
                .padding(padding)
                // Tell downstream insets (imePadding) that the Scaffold's bars
                // padding is already applied, so the keyboard inset doesn't STACK
                // on top of the navigation-bar inset (that overlap was the grey
                // rectangle ≈ nav-bar height above the keyboard).
                .consumeWindowInsets(padding)
                .fillMaxSize()
        ) { page ->
            // ── THE BLACK FLASH ──
            // The background MUST be painted by a box that does NOT shrink with the
            // keyboard. Previously this was one box:
            //
            //     Modifier.fillMaxSize().imePadding().texturedBackground(...)
            //
            // Modifiers apply in order, so imePadding() reduced the size FIRST and
            // the background was then drawn only inside the SHRUNKEN box. While the
            // IME animates open, the strip the box has just vacated has no
            // background at all — and on an edge-to-edge window nothing else paints
            // there, so it composites BLACK. That was the flash: keyboard-only,
            // every open and close.
            //
            // So: paint on a full-height box, and lift only the CONTENT.
            Box(Modifier.fillMaxSize().texturedBackground(
                base = MaterialTheme.colorScheme.background,
                dot = MaterialTheme.colorScheme.onBackground,
                enabled = androidx.compose.foundation.isSystemInDarkTheme())) {
                Box(Modifier.fillMaxSize().imePadding()) {
                    when (pages[page]) {
                        Page.ROUTINE -> RoutineScreen(vm, onOpenPlanner = { showPlanner = true })
                        Page.TODO -> TasksHub(vm, fullscreen = fullscreen,
                            onToggleFullscreen = { fullscreen = !fullscreen })
                        Page.HABITS -> com.routineplanner.app.ui.track.TrackScreen(vm)
                        Page.REMINDERS -> RemindersScreen(vm)
                        Page.SETTINGS -> SettingsScreen(vm, themeMode, onCycleTheme)
                    }
                }
            }
        }

        if (showPlanner) {
            androidx.activity.compose.BackHandler { showPlanner = false }
            // ── Coalesced nudge banner: the same pending set the tray shows. ──
            val nudges by vm.pendingNudges.collectAsState()
            if (nudges.isNotEmpty()) {
                NudgeBanner(nudges,
                    onComplete = { vm.completeNudge(it) },
                    onDismissAll = { vm.dismissAllNudges() },
                    modifier = Modifier.padding(padding).fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .zIndex(5f))
            }
            Box(Modifier.padding(padding).fillMaxSize()
                .texturedBackground(
                    base = MaterialTheme.colorScheme.background,
                    dot = MaterialTheme.colorScheme.onBackground,
                    enabled = androidx.compose.foundation.isSystemInDarkTheme())) {
                PlannerScreen(vm, onClose = { showPlanner = false })
            }
        }
    }
}

@Composable
fun themeIcon(mode: ThemeMode): ImageVector = when (mode) {
    ThemeMode.SYSTEM -> Icons.Default.Brightness6
    ThemeMode.LIGHT -> Icons.Default.LightMode
    ThemeMode.DARK -> Icons.Default.DarkMode
}

/**
 * The Tasks hub: a header title-tab bar (To-Do / Notes / Habits) above the
 * selected sub-page. Tapping a title highlights it and switches the page.
 */
@Composable
private fun TasksHub(vm: PlannerViewModel, fullscreen: Boolean, onToggleFullscreen: () -> Unit) {
    // Keep-style hub: a 2-wide grid of list & note cards is the home page.
    // Tapping a card opens that list/note full-screen; BACK returns to the grid.
    // State survives config changes and page flips (rememberSaveable).
    //   openedKind: 0 = home grid, 1 = a to-do list, 2 = a note
    //   openedId:   list → tab id (Long.MIN_VALUE means the default To-Do);
    //               note → note id (-1 = new note)
    var openedKind by rememberSaveable { mutableStateOf(0) }
    var openedId by rememberSaveable { mutableStateOf(0L) }
    var showTodoPlanner by rememberSaveable { mutableStateOf(false) }
    // Keep the in-app nudge banner in step with the tray's pending set.
    LaunchedEffect(Unit) {
        while (true) { vm.refreshPendingNudges(); kotlinx.coroutines.delay(1000) }
    }

    Box(Modifier.fillMaxSize()) {
        when (openedKind) {
            1 -> {
                androidx.activity.compose.BackHandler { openedKind = 0 }
                Column(Modifier.fillMaxSize()) {
                    // Fullscreen exit affordance (list chrome is hidden then).
                    if (fullscreen) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                            Spacer(Modifier.weight(1f))
                            Icon(Icons.Default.FullscreenExit, "Exit fullscreen",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(24.dp).clickable { onToggleFullscreen() })
                        }
                    }
                    TodoScreen(vm, fullscreen = fullscreen,
                        onOpenPlanner = { showTodoPlanner = true },
                        initialTabId = if (openedId == Long.MIN_VALUE) null else openedId,
                        onBack = { openedKind = 0 },
                        onToggleFullscreen = onToggleFullscreen)
                }
            }
            2 -> {
                val note = vm.notes.collectAsState().value.firstOrNull { it.id == openedId }
                    ?: com.routineplanner.app.data.entity.NoteEntity()
                com.routineplanner.app.ui.notes.NoteEditor(
                    note = note,
                    onClose = { openedKind = 0 },
                    onSave = { updated ->
                        if (updated.title.isNotBlank() || updated.body.isNotBlank()) vm.saveNote(updated)
                        openedKind = 0
                    },
                    onDelete = { n -> if (n.id != 0L) vm.deleteNote(n); openedKind = 0 })
            }
            else -> com.routineplanner.app.ui.todo.TasksHome(vm,
                onOpenList = { id -> openedId = id ?: Long.MIN_VALUE; openedKind = 1 },
                onOpenNote = { id -> openedId = id; openedKind = 2 })
        }
        // The To-Do planner overlay lives inside the Tasks area, so you can flip
        // to Routine and back and it's still open.
        if (showTodoPlanner) {
            androidx.activity.compose.BackHandler { showTodoPlanner = false }
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                com.routineplanner.app.ui.todo.TodoPlannerPage(vm,
                    onClose = { showTodoPlanner = false })
            }
        }
    }
}


/**
 * In-app twin of the merged tray notification: every outstanding work nudge as a
 * compact row with its own tick. Backed by the same store, so completing here
 * also removes it from the notification (and vice versa).
 */
@Composable
private fun NudgeBanner(
    nudges: List<com.routineplanner.app.notification.PendingNudges.Nudge>,
    onComplete: (String) -> Unit,
    onDismissAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        shadowElevation = 6.dp,
        modifier = modifier) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (nudges.size == 1) "Quick thing" else "${nudges.size} quick things",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                    modifier = Modifier.weight(1f))
                TextButton(onClick = onDismissAll) { Text("Dismiss all") }
            }
            nudges.forEach { n ->
                Row(verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    Text(com.routineplanner.app.notification.PendingNudges.title(n),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f))
                    androidx.compose.material3.FilledTonalButton(
                        onClick = { onComplete(n.kind) },
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            horizontal = 14.dp, vertical = 4.dp)) {
                        Text("Done", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}
