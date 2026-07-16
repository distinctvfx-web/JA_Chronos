package com.routineplanner.app.ui.todo

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.combinedClickable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.automirrored.filled.ArrowRight
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Outbox
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlin.time.Duration.Companion.milliseconds
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.routineplanner.app.data.entity.PlannerItem
import com.routineplanner.app.ui.PlannerViewModel
import com.routineplanner.app.ui.common.ItemEditorDialog
import com.routineplanner.app.ui.common.TagAddDialog
import com.routineplanner.app.util.DateUtil
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun TodoScreen(
    vm: PlannerViewModel,
    fullscreen: Boolean = false,
    onOpenPlanner: (() -> Unit)? = null,
    initialTabId: Long? = null,
    onBack: (() -> Unit)? = null,
    onToggleFullscreen: (() -> Unit)? = null
) {
    if (onBack != null) androidx.activity.compose.BackHandler { onBack() }
    val items by vm.items.collectAsState()
    val tags by vm.tags.collectAsState()
    val tabs by vm.todoTabs.collectAsState()
    val today = DateUtil.today()

    // null = "Auto": new tasks are saved with no tag so the repository
    // auto-categorises them from their title.
    var quickTagId by remember { mutableStateOf<Long?>(null) }
    var editing by remember { mutableStateOf<PlannerItem?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var showAddTag by remember { mutableStateOf(false) }
    var completedExpanded by remember { mutableStateOf(false) }
    // null = the built-in "To-Do" tab.
    var currentTabId by remember { mutableStateOf(initialTabId) }
    var showAddTabDialog by remember { mutableStateOf(false) }
    var editingTab by remember { mutableStateOf<com.routineplanner.app.data.entity.TodoTab?>(null) }
    var sortMode by remember { mutableStateOf(TodoSort.MANUAL) }
    // Multi-select mode for grouping.
    var selectMode by remember { mutableStateOf(false) }
    val selectedIds = remember { mutableStateListOf<Long>() }
    var showGroupNameDialog by remember { mutableStateOf(false) }
    var editingGroup by remember { mutableStateOf<com.routineplanner.app.data.entity.TodoGroup?>(null) }
    val groups by vm.todoGroups.collectAsState()
    // Inline editing (Google Keep style): which task is being edited in place.
    var inlineEditId by remember { mutableStateOf<Long?>(null) }
    var pendingFocusAfter by remember { mutableStateOf<Long?>(null) }
    // Hoisted so we can deterministically scroll a newly-created/edited row into
    // view. Letting the focus system scroll instead caused the keyboard to bounce
    // when the new row landed below the fold.
    val todoListState = androidx.compose.foundation.lazy.rememberLazyListState()
    // Dismiss the inline edit when the USER scrolls the list — a focused field
    // fighting a fling made the row lag behind.
    //
    // It must be a USER-DRIVEN scroll. `isScrollInProgress` is also true for
    // Compose's OWN bring-into-view scroll, which fires automatically when a
    // newly-focused TextField would sit under the keyboard. Keying off it created
    // a deadlock: tapping a row low on the screen opened the IME, Compose scrolled
    // the field up, that scroll dismissed the editor, the field left composition
    // and the keyboard closed again — a flash, and the keyboard "wouldn't open".
    // Rows high on the screen needed no scroll and worked, which is what made it
    // look like a rendering glitch.
    //
    // Drag interactions only appear in interactionSource for REAL gestures, so
    // this distinguishes the two.
    val userDragging by todoListState.interactionSource
        .collectIsDraggedAsState()
    LaunchedEffect(userDragging) {
        if (userDragging && inlineEditId != null) inlineEditId = null
    }

    // Drag-to-group state. While dragging an item, we track the finger's absolute
    // Y and each drop target's screen bounds; on release the item is assigned to
    // whichever group band (or the "ungrouped" band) the finger is over. This
    // drop-target model is far more stable than positional cross-list reordering.
    // dropTargets: groupId (null = ungrouped) -> vertical bounds (topY..bottomY).
    val dropTargets = remember { mutableStateMapOf<Long?, ClosedFloatingPointRange<Float>>() }
    var draggingItemId by remember { mutableStateOf<Long?>(null) }
    var draggingTitle by remember { mutableStateOf("") }
    var draggingColor by remember { mutableStateOf(androidx.compose.ui.graphics.Color.Gray) }
    var dragFingerY by remember { mutableFloatStateOf(0f) }
    var dragStartY by remember { mutableFloatStateOf(0f) }
    var containerRootY by remember { mutableFloatStateOf(0f) }
    // Returns the matched entry, or null when the finger is over no registered
    // band at all (so a drop there is a no-op, NOT an accidental ungroup).
    fun targetEntryAt(y: Float): Map.Entry<Long?, ClosedFloatingPointRange<Float>>? =
        dropTargets.entries.firstOrNull { y in it.value }
    val hoverEntry = if (draggingItemId != null) targetEntryAt(dragFingerY) else null
    val hoverFound = hoverEntry != null
    val hoverGroupId = hoverEntry?.key

    // If the selected tab was deleted, fall back to default.
    LaunchedEffect(tabs) { if (currentTabId != null && tabs.none { it.id == currentTabId }) currentTabId = null }

    // Auto-categorise mode of the current tab → enables grocery grouping + TAG default.
    val curMode = remember(tabs, currentTabId) {
        tabs.firstOrNull { it.id == currentTabId }?.autoCategorize ?: "GENERIC"
    }
    val groceryMode = curMode == "GROCERIES"

    val todos = remember(items, currentTabId) { vm.todoItemsForTab(currentTabId) }
    val activeRaw = todos.filter { !it.completed }
    // Groceries tabs default to TAG sort (aisle grouping); user can still change it.
    val effectiveSort = if (groceryMode && sortMode == TodoSort.MANUAL) TodoSort.TAG else sortMode
    val active = remember(activeRaw, effectiveSort, tags) {
        when (effectiveSort) {
            TodoSort.MANUAL -> activeRaw  // already in sortOrder from the query
            TodoSort.DATE -> activeRaw.sortedWith(compareBy({ it.date == null }, { it.date ?: "" }))
            // Sort by the tag's own sortOrder (grocery aisle order), then title, so
            // grouped sections appear in shopping sequence rather than alphabetically.
            TodoSort.TAG -> activeRaw.sortedWith(
                compareBy({ vm.tagSortOrder(it.tagId) }, { vm.tagLabel(it.tagId) ?: "~" },
                    { it.title.lowercase() }))
            TodoSort.NAME -> activeRaw.sortedBy { it.title.lowercase() }
        }
    }
    val completed = todos.filter { it.completed }

    // When a new task is created: focus it instantly, then — only if it would sit
    // partially under the keyboard — scroll up by EXACTLY the hidden amount plus a
    // small margin, smoothly over 0.2s. The keyboard never moves. (Google Keep
    // behaviour: minimal scroll, just enough to clear the row.)
    val density = androidx.compose.ui.platform.LocalDensity.current
    var prevActiveCount by remember { mutableIntStateOf(active.size) }
    // The id of the row the VM just created. Previously the UI GUESSED this as
    // "the highest id in this tab", which lands on the wrong row whenever a
    // higher-id item is present (e.g. after merging another list in) — the cursor
    // would jump to some other task instead of the new blank one.
    val createdId by vm.lastCreatedItemId.collectAsState()
    LaunchedEffect(active.size, createdId) {
        if (pendingFocusAfter != null && active.size > prevActiveCount) {
            val newItem = createdId?.let { id -> active.firstOrNull { it.id == id } }
                ?: active.maxByOrNull { it.id }     // fallback for legacy paths
            if (newItem != null) {
                // Focus moves in the SAME frame the row appears. Any gap here lets
                // the IME begin hiding (the old field has already blurred), and the
                // hide/re-show pair is what flashed twice on Enter-at-start.
                inlineEditId = newItem.id
                // Let the new row lay out and any inset settle before measuring.
                kotlinx.coroutines.delay(50.milliseconds)
                val info = todoListState.layoutInfo
                val rowInfo = info.visibleItemsInfo.firstOrNull { it.key == newItem.id }
                val marginPx = with(density) { 10.dp.toPx() }
                if (rowInfo == null) {
                    // Row isn't laid out at all (e.g. inserted ABOVE the viewport
                    // by Enter-at-start on the first task) — jump to its index.
                    val idx = active.indexOfFirst { it.id == newItem.id }
                    if (idx >= 0) runCatching {
                        todoListState.animateScrollToItem(idx, -marginPx.toInt())
                    }
                } else {
                    val rowBottom = rowInfo.offset + rowInfo.size
                    val hiddenBelow = rowBottom - info.viewportEndOffset
                    // ABOVE the top edge (the Enter-at-start case) — scroll back up.
                    val hiddenAbove = info.viewportStartOffset - rowInfo.offset
                    when {
                        hiddenAbove > -marginPx -> runCatching {
                            todoListState.animateScrollBy(
                                -(hiddenAbove + marginPx),
                                animationSpec = androidx.compose.animation.core.tween(200))
                        }
                        hiddenBelow > -marginPx -> runCatching {
                            todoListState.animateScrollBy(
                                hiddenBelow + marginPx,
                                animationSpec = androidx.compose.animation.core.tween(200))
                        }
                    }
                }
            }
            pendingFocusAfter = null
            vm.consumeLastCreatedItemId()
        }
        prevActiveCount = active.size
    }
    fun createTaskAndFocus(afterItem: PlannerItem? = null, before: Boolean = false) {
        pendingFocusAfter = -1L  // sentinel: "a create is pending"
        // On the Dailies tab, new rows must be DAILY-shaped items.
        if (currentTabId == com.routineplanner.app.ui.PlannerViewModel.DAILIES_TAB) {
            vm.createBlankDaily()
            return
        }
        if (afterItem != null) {
            // Insert directly before/after the anchor — done as ONE transaction in
            // the repo so the new blank row lands exactly in the slot (the old
            // per-row bump writes raced and the row could end up at the bottom).
            vm.insertBlankNear(afterItem, before, currentTabId, quickTagId)
        } else {
            val order = (active.maxOfOrNull { it.sortOrder } ?: 0) + 1
            vm.createAndFocus(PlannerItem(title = "", type = "TODO",
                tagId = quickTagId, sortOrder = order, todoTabId = currentTabId))
        }
    }

    // Ends inline editing. Any task still left completely blank is removed here —
    // Just stop editing — never deletes anything. Blank tasks are only removed by
    // explicit user action (swipe, backspace-on-empty, or the back button below).
    fun clearInlineEdit() {
        inlineEditId = null
    }

    // Pressing the system/keyboard back button while editing: if the current row
    // is blank, treat back as "discard this empty row" (an explicit user action);
    // otherwise just deselect. Silent — no toast for an empty placeholder.
    androidx.activity.compose.BackHandler(enabled = inlineEditId != null) {
        val editingItem = active.firstOrNull { it.id == inlineEditId }
        if (editingItem != null && editingItem.title.isBlank()) vm.deleteItemSilently(editingItem)
        inlineEditId = null
    }

    Box(Modifier.fillMaxSize().onGloballyPositioned { containerRootY = it.positionInRoot().y }) {
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        // (Title lives in the Tasks hub header tab bar now.)

        // (The old top quick-add bar was removed: tasks are now created by typing
        // inline and pressing Enter, or via the + button. New tasks are saved with
        // tagId = null so the repository auto-categorises them from their title.)

        // Tabs + sort share a row: scrollable tab strip on the left, sort on right.
        // Hidden in fullscreen mode (clean screenshots — just the list).
        if (!fullscreen) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                TodoTabDropdown(
                    tabs = tabs, currentTabId = currentTabId,
                    onSelect = { currentTabId = it },
                    onAdd = { showAddTabDialog = true },
                    onLongPress = { editingTab = it }
                )
            }
            // Fullscreen (clean screenshots) — chrome hides; exit via hub row.
            if (onToggleFullscreen != null) {
                IconButton(onClick = { onToggleFullscreen() }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.Fullscreen, "Fullscreen",
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            // To-Do planner: assign tasks to the next 7 days / time slots.
            if (onOpenPlanner != null) {
                IconButton(onClick = { onOpenPlanner() }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.DateRange, "Plan tasks",
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.primary)
                }
            }
            var sortMenu by remember { mutableStateOf(false) }
            Box {
                TextButton(onClick = { sortMenu = true },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) {
                    Icon(Icons.AutoMirrored.Filled.Sort, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(when (sortMode) {
                        TodoSort.MANUAL -> "Manual"; TodoSort.DATE -> "Date"
                        TodoSort.TAG -> "Tag"; TodoSort.NAME -> "Name" },
                        style = MaterialTheme.typography.labelMedium)
                }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    listOf(TodoSort.MANUAL to "Manual (drag order)", TodoSort.DATE to "Date",
                        TodoSort.TAG to "Tag", TodoSort.NAME to "Name").forEach { (mode, label) ->
                        DropdownMenuItem(text = { Text(label) },
                            onClick = { sortMode = mode; sortMenu = false })
                    }
                }
            }
        }
        } // end if(!fullscreen)
        Spacer(Modifier.height(4.dp))

        // Select-mode action bar.
        if (selectMode) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.primaryContainer)
                .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("${selectedIds.size} selected",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.weight(1f))
                TextButton(enabled = selectedIds.isNotEmpty(),
                    onClick = { showGroupNameDialog = true }) {
                    Icon(Icons.Default.CreateNewFolder, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp)); Text("Group")
                }
                TextButton(onClick = { selectMode = false; selectedIds.clear() }) { Text("Cancel") }
            }
            Spacer(Modifier.height(4.dp))
        }

        val curGroups = groups.filter { it.tabId == currentTabId }
        val isDailies = currentTabId == com.routineplanner.app.ui.PlannerViewModel.DAILIES_TAB
        val addLabel = if (isDailies) "Add daily task…" else "Add a task…"
        val tabIsEmpty = active.isEmpty() && curGroups.isEmpty()

        // Add-item box, rendered OUTSIDE the pull-refresh wrapper below so its
        // text field has a stable composition identity. (When it lived inside the
        // wrapper, opening the keyboard flipped pullEnabled → the wrapper swapped
        // → the field was recreated → focus lost → keyboard closed: the flicker.)
        // Shown always on grocery tabs (fast bulk entry); on other tabs only when
        // the list is empty — once tasks exist you add via inline Enter or "+".
        if (!selectMode && (groceryMode || tabIsEmpty)) {
            var quickTask by remember(currentTabId) { mutableStateOf("") }
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Add, null, tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                BasicTextField(
                    value = quickTask, onValueChange = { quickTask = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences,
                        imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                        onDone = {
                            val t = quickTask.trim()
                            if (t.isNotEmpty()) {
                                when {
                                    isDailies -> vm.createDaily(t, weekdaysOnly = false)
                                    groceryMode -> vm.saveItem(PlannerItem(title = t, type = "TODO",
                                        tagId = null,   // auto-categorise into its aisle
                                        sortOrder = (active.maxOfOrNull { it.sortOrder } ?: 0) + 1,
                                        todoTabId = currentTabId))
                                    else -> vm.saveItem(PlannerItem(title = t, type = "TODO",
                                        tagId = quickTagId,
                                        sortOrder = (active.maxOfOrNull { it.sortOrder } ?: 0) + 1,
                                        todoTabId = currentTabId))
                                }
                                quickTask = ""   // stay focused + blank for the next item
                            }
                        }),
                    modifier = Modifier.weight(1f)
                ) { inner ->
                    if (quickTask.isEmpty()) Text(
                        if (groceryMode) "Add an item…" else addLabel,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    inner()
                }
            }
        }

        // Pull-to-refresh re-runs this tab's auto-categoriser over its items.
        // IMPORTANT: it's disabled while inline-editing or when the keyboard is up,
        // because the pull-down gesture would otherwise eat the "scroll up to see
        // tasks above" gesture (you couldn't scroll up with the keyboard open).
        var refreshing by remember { mutableStateOf(false) }
        val pullState = androidx.compose.material3.pulltorefresh.rememberPullToRefreshState()
        LaunchedEffect(refreshing) {
            if (refreshing) {
                vm.reapplyAutoTags(currentTabId)
                kotlinx.coroutines.delay(450.milliseconds)
                refreshing = false
            }
        }
        val keyboardUp = WindowInsets.isImeVisible
        val pullEnabled = inlineEditId == null && !keyboardUp
        // ── Completed section as an IN-LIST footer: it scrolls with the list and
        // only comes into view at the bottom (transparent — just text on the
        // page background). Rows themselves already render with no card fill. ──
        val completedFooter: androidx.compose.foundation.lazy.LazyListScope.() -> Unit = {
            if (!fullscreen && completed.isNotEmpty()) {
                item(key = "completed-hdr") {
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f).clickable { completedExpanded = !completedExpanded },
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (completedExpanded) Icons.Default.ArrowDropDown
                                 else Icons.AutoMirrored.Filled.ArrowRight, null)
                            Text("Completed (${completed.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(onClick = { vm.clearCompletedTodos() }) {
                            Text("Clear all", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                if (completedExpanded) {
                    items(completed, key = { "done-${it.id}" }, contentType = { "todo" }) { item ->
                        TodoRow(item, vm, today, Modifier, false,
                            onClick = { editing = item; showEditor = true }, showHandle = false)
                    }
                }
            }
        }
        val listContent: @Composable () -> Unit = {
        Column(Modifier.fillMaxSize()) {
        // ── "Today" on the default tab: dailies scheduled today, tickable here
        // without switching to the Dailies tab. Hidden once all are done. ──
        if (currentTabId == null && !selectMode) {
            val itemsSnapshot by vm.items.collectAsState()
            val todaysDailies = remember(itemsSnapshot, today) {
                vm.dailies().filter { d ->
                    vm.dailyOccursOn(d, today) &&
                        !d.completedDates.split(",").contains(DateUtil.format(today))
                }
            }
            if (todaysDailies.isNotEmpty()) {
                Text("Today", style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 8.dp, top = 4.dp, bottom = 2.dp))
                todaysDailies.forEach { d ->
                    TodoRow(d, vm, today, Modifier, false,
                        onClick = { editing = d; showEditor = true },
                        showHandle = false, swipeEnabled = false,
                        onStartInline = { editing = d; showEditor = true },
                        onLongPress = { editing = d; showEditor = true })
                }
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
            }
        }
        if (tabIsEmpty) {
            Column(Modifier.fillMaxWidth().weight(1f, fill = true),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                Text("\u2713", style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
                Spacer(Modifier.height(8.dp))
                Text("All clear here", style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface)
                Text("Tap “$addLabel” above to add one.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else if (groceryMode) {
            // ── Groceries view: hide per-row tags, GROUP items under collapsible
            // section headers (aisle order). Colour inference stays via the row's
            // left accent. Section collapse state is remembered per section name. ──
            val collapsedSections = remember { mutableStateMapOf<String, Boolean>() }
            // Bucket active items by their tag label (section); untagged → "Other".
            val sections = remember(active, items) {
                active.groupBy { vm.tagLabel(it.tagId) ?: "Other" }
                    .toList()
                    .sortedBy { (label, _) ->
                        val r = com.routineplanner.app.data.AutoCategorize.groceryRank(label)
                        if (r >= 900 && label == "Other") 1000 else r
                    }
            }
            // (The add-item box is rendered above the pull-refresh wrapper so its
            // field identity is stable — see the unified add-box near the top.)
            val groceryListState = androidx.compose.foundation.lazy.rememberLazyListState()
            androidx.compose.foundation.lazy.LazyColumn(
                Modifier.weight(1f, fill = true),
                state = groceryListState,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 120.dp)) {
                sections.forEachIndexed { secIndex, (label, secItems) ->
                    val collapsed = collapsedSections[label] ?: false
                    item(key = "sec-$label") {
                        val secColor = secItems.firstOrNull()?.let { vm.tagColor(it.tagId) }
                            ?: MaterialTheme.colorScheme.primary
                        val allCollapsed = sections.isNotEmpty() &&
                            sections.all { (l, _) -> collapsedSections[l] == true }
                        // Header row + (on the first section only) a collapse-all
                        // button overlaid at the right, on top so its taps win.
                        Box(Modifier.fillMaxWidth().animateItem()) {
                            Row(Modifier.fillMaxWidth()
                                .padding(top = 4.dp, bottom = 2.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { collapsedSections[label] = !collapsed }
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    if (collapsed) Icons.Default.ChevronRight else Icons.Default.ExpandMore,
                                    null, tint = secColor, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(4.dp))
                                Box(Modifier.size(10.dp).clip(RoundedCornerShape(50)).background(secColor))
                                Spacer(Modifier.width(8.dp))
                                Text(label, style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold, color = secColor)
                                Spacer(Modifier.width(6.dp))
                                Text("${secItems.size}", style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (secIndex == 0) {
                                // Sits on top, right-aligned; press detection is fine
                                // because it's drawn above the header row.
                                TextButton(
                                    onClick = {
                                        val target = !allCollapsed
                                        sections.forEach { (l, _) -> collapsedSections[l] = target }
                                    },
                                    modifier = Modifier.align(Alignment.CenterEnd),
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) {
                                    Icon(if (allCollapsed) Icons.Default.UnfoldMore else Icons.Default.UnfoldLess,
                                        null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (allCollapsed) "Expand all" else "Collapse all",
                                        style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                    if (!collapsed) {
                        items(secItems, key = { it.id }, contentType = { "todo" }) { item ->
                            TodoRow(item, vm, today, Modifier.animateItem(), false,
                                onClick = { editing = item; showEditor = true },
                                selectMode = selectMode, selected = selectedIds.contains(item.id),
                                onToggleSelect = { toggleSel(selectedIds, item.id) },
                                onLongPress = {
                                    if (!selectMode) { editing = item; showEditor = true }
                                },
                                hideTag = true,
                                inlineEditing = inlineEditId == item.id,
                                onStartInline = { inlineEditId = item.id },
                                onInlineCommit = { newTitle ->
                                    // Save the new title; re-categorisation runs in the
                                    // repo (tagId may change), so animateItem slides the
                                    // row into its new section when you click out / Enter.
                                    val trimmed = newTitle.trim()
                                    if (trimmed != item.title) vm.saveItem(item.copy(title = trimmed, tagId = null))
                                },
                                onInlineEnter = { enteredText ->
                                    if (enteredText.trim() != item.title) {
                                        vm.saveItem(item.copy(title = enteredText.trim(), tagId = null))
                                    }
                                    createTaskAndFocus(item)
                                },
                                onInlineEnterAtStart = { createTaskAndFocus(item, before = true) },
                                onInlineAutosave = { txt -> vm.autosaveTitle(item.id, txt) },
                                swipeEnabled = !groceryListState.isScrollInProgress,
                                onBackspaceEmpty = {
                                    val idx = active.indexOfFirst { it.id == item.id }
                                    val prev = if (idx > 0) active[idx - 1] else null
                                    vm.deleteItemSilently(item)
                                    inlineEditId = prev?.id
                                })
                        }
                    }
                }
                            completedFooter(this)
            }
        } else if (sortMode == TodoSort.MANUAL && curGroups.isEmpty() && !selectMode) {
            // Plain manual order: long-press drag to reorder.
            ReorderableColumn(
                items = active,
                keyOf = { it.id },
                modifier = Modifier.weight(1f, fill = true),
                state = todoListState,
                // Extra bottom room so a newly-focused row scrolls to sit clearly
                // above the keyboard (and isn't flush against it, which made the
                // field's auto-scroll re-adjust and bounce).
                contentPaddingBottom = 160,
                footer = completedFooter,
                onReordered = { keys -> vm.reorderTodos(keys.filterIsInstance<Long>()) }
            ) { item, isDragging, dragModifier ->
                TodoRow(item, vm, today, dragModifier, isDragging,
                    onClick = { editing = item; showEditor = true },
                    selectMode = false, selected = false, onToggleSelect = {},
                    onLongPress = { editing = item; showEditor = true },
                    inlineEditing = inlineEditId == item.id,
                    onStartInline = {
                        // Switching to another row just moves the edit focus. We do
                        // NOT delete the previous (possibly blank) row here — clicking
                        // away should never destroy a task. Blank rows are only
                        // removed via backspace-on-empty or full dismissal.
                        inlineEditId = item.id
                    },
                    onInlineCommit = { newTitle ->
                        // Committing only SAVES — it never deletes, so pressing
                        // Enter (which moves focus and commits the prior row) can
                        // never remove a task. Blank-row cleanup happens only when
                        // editing fully ends (see clearInlineEdit()).
                        val trimmed = newTitle.trim()
                        if (trimmed != item.title) vm.saveItem(item.copy(title = trimmed))
                    },
                    onInlineEnter = { enteredText ->
                        // Enter always commits this row and creates a fresh one below
                        // with the cursor moved into it (Google Keep style).
                        if (enteredText.trim() != item.title) {
                            vm.saveItem(item.copy(title = enteredText.trim()))
                        }
                        createTaskAndFocus(item)
                    },
                    onInlineEnterAtStart = { createTaskAndFocus(item, before = true) },
                    onInlineAutosave = { txt -> vm.autosaveTitle(item.id, txt) },
                    swipeEnabled = !todoListState.isScrollInProgress,
                    onBackspaceEmpty = {
                        // Delete this empty task and move the cursor to the end of
                        // the task directly above it. Silent — it's an empty row.
                        val idx = active.indexOfFirst { it.id == item.id }
                        val prev = if (idx > 0) active[idx - 1] else null
                        vm.deleteItemSilently(item)
                        inlineEditId = prev?.id
                    })
            }
        } else {
            // Grouped / sorted / select-mode view. A LazyColumn so rows animate
            // into place — when one is completed it leaves the active list and the
            // others slide up to fill the gap.
            androidx.compose.foundation.lazy.LazyColumn(
                state = todoListState,
                modifier = Modifier.weight(1f, fill = true)) {
                // Groups first — each is a visually distinct card with a header
                // band, divider, and its items enclosed/indented inside it.
                curGroups.forEach { g ->
                    val groupItems = active.filter { it.groupId == g.id }
                    val isHover = hoverGroupId == g.id && draggingItemId != null
                    item(key = "group-${g.id}") {
                        Column(Modifier.fillMaxWidth().animateItem()
                            .padding(vertical = 4.dp)
                            .onGloballyPositioned { co ->
                                // Drop target spans the header plus roughly its
                                // (expanded) items, so dropping anywhere on the
                                // group joins it. Collapsed groups are just the band.
                                val top = co.positionInRoot().y
                                val itemsExtent = if (g.collapsed) 0f else groupItems.size * 130f
                                dropTargets[g.id] = top..(top + co.size.height + itemsExtent)
                            }
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (isHover) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))) {
                            // Header band.
                            Row(Modifier.fillMaxWidth()
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = if (isHover) 0.25f else 0.12f))
                                .clickable { vm.toggleGroupCollapsed(g) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Icon(if (g.collapsed) Icons.Default.ChevronRight else Icons.Default.ExpandMore,
                                    null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(6.dp))
                                Icon(Icons.Default.Folder, null, tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(g.name.uppercase(), style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
                                    letterSpacing = 0.5.sp, modifier = Modifier.weight(1f))
                                Box(Modifier.clip(RoundedCornerShape(50))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f))
                                    .padding(horizontal = 8.dp, vertical = 1.dp)) {
                                    Text("${groupItems.size}", style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                                }
                                IconButton(onClick = { editingGroup = g }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Default.MoreVert, "Group options", modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                    if (!g.collapsed) {
                        if (groupItems.isEmpty()) {
                            item(key = "group-empty-${g.id}") {
                                Text("No tasks in this group yet",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.animateItem().padding(start = 18.dp, top = 2.dp, bottom = 6.dp))
                            }
                        }
                        items(groupItems, key = { it.id }, contentType = { "todo" }) { item ->
                            // Indented + left rule to read as "inside" the group.
                            Box(Modifier.animateItem().fillMaxWidth()
                                .padding(start = 8.dp, end = 2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.width(2.dp).height(40.dp)
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)))
                                    if (selectMode) {
                                        GroupDragHandle(
                                            itemId = item.id,
                                            onStart = { absY -> draggingItemId = item.id; draggingTitle = item.title; draggingColor = vm.tagColor(item.tagId)
                                                dragStartY = absY; dragFingerY = absY },
                                            onDrag = { dy -> dragFingerY += dy },
                                            onEnd = {
                                                val entry = targetEntryAt(dragFingerY)
                                                val target = entry?.key
                                                // Only act if released over a real band and it changes the group.
                                                if (entry != null && draggingItemId == item.id && target != item.groupId) {
                                                    if (target == null) vm.ungroupItems(listOf(item.id))
                                                    else vm.assignToGroup(listOf(item.id), target)
                                                }
                                                draggingItemId = null
                                            },
                                            onCancel = { draggingItemId = null })
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Box(Modifier.weight(1f)) {
                                        TodoRow(item, vm, today, Modifier, false,
                                            onClick = { editing = item; showEditor = true }, showHandle = false,
                                            selectMode = selectMode, selected = selectedIds.contains(item.id),
                                            onToggleSelect = { toggleSel(selectedIds, item.id) },
                                            onLongPress = { selectMode = true; selectedIds.add(item.id) })
                                    }
                                }
                            }
                        }
                    }
                    item(key = "group-gap-${g.id}") { Spacer(Modifier.height(6.dp)) }
                }
                // Ungrouped items header (only if there are also groups, for clarity).
                if (curGroups.isNotEmpty()) {
                    item(key = "ungrouped-hdr") {
                        val isHover = hoverFound && hoverGroupId == null && draggingItemId != null
                        Text("OTHER TASKS", style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (isHover) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            letterSpacing = 0.5.sp,
                            modifier = Modifier.fillMaxWidth()
                                .onGloballyPositioned { co ->
                                    val top = co.positionInRoot().y
                                    // The ungrouped band extends down to cover its items.
                                    dropTargets[null] = top..(top + co.size.height + 2000f)
                                }
                                .then(if (isHover) Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)) else Modifier)
                                .padding(start = 4.dp, top = 4.dp, bottom = 2.dp))
                    }
                }
                // Ungrouped items.
                items(active.filter { it.groupId == null }, key = { it.id }, contentType = { "todo" }) { item ->
                    if (selectMode && curGroups.isNotEmpty()) {
                        Row(Modifier.animateItem().fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            GroupDragHandle(
                                itemId = item.id,
                                onStart = { absY -> draggingItemId = item.id; draggingTitle = item.title; draggingColor = vm.tagColor(item.tagId)
                                    dragStartY = absY; dragFingerY = absY },
                                onDrag = { dy -> dragFingerY += dy },
                                onEnd = {
                                    val target = targetEntryAt(dragFingerY)?.key
                                    if (draggingItemId == item.id && target != item.groupId && target != null) {
                                        vm.assignToGroup(listOf(item.id), target)
                                    }
                                    draggingItemId = null
                                },
                                onCancel = { draggingItemId = null })
                            Spacer(Modifier.width(6.dp))
                            Box(Modifier.weight(1f)) {
                                TodoRow(item, vm, today, Modifier, false,
                                    onClick = { editing = item; showEditor = true }, showHandle = false,
                                    selectMode = selectMode, selected = selectedIds.contains(item.id),
                                    onToggleSelect = { toggleSel(selectedIds, item.id) },
                                    onLongPress = { selectMode = true; selectedIds.add(item.id) })
                            }
                        }
                    } else {
                        TodoRow(item, vm, today, Modifier.animateItem(), false,
                            onClick = { editing = item; showEditor = true }, showHandle = false,
                            selectMode = selectMode, selected = selectedIds.contains(item.id),
                            onToggleSelect = { toggleSel(selectedIds, item.id) },
                            onLongPress = { selectMode = true; selectedIds.add(item.id) },
                            inlineEditing = inlineEditId == item.id,
                            onStartInline = { inlineEditId = item.id },
                            onInlineCommit = { newTitle ->
                                // Re-categorise on commit so a renamed task animates to
                                // its new tag position (matches the manual-order feel).
                                val trimmed = newTitle.trim()
                                if (trimmed != item.title) vm.saveItem(item.copy(title = trimmed, tagId = null))
                            },
                            onInlineEnter = { enteredText ->
                                if (enteredText.trim() != item.title) {
                                    vm.saveItem(item.copy(title = enteredText.trim(), tagId = null))
                                }
                                createTaskAndFocus(item)
                            },
                            onInlineEnterAtStart = { createTaskAndFocus(item, before = true) },
                            onInlineAutosave = { txt -> vm.autosaveTitle(item.id, txt) },
                            swipeEnabled = !todoListState.isScrollInProgress,
                            onBackspaceEmpty = {
                                val idx = active.indexOfFirst { it.id == item.id }
                                val prev = if (idx > 0) active[idx - 1] else null
                                vm.deleteItemSilently(item)
                                inlineEditId = prev?.id
                            })
                    }
                }
                // Tapping the blank area below the list: if a task is being inline-
                // edited, just deselect it; otherwise open the new-task editor.
                item(key = "blank-tap") {
                    Box(Modifier.fillMaxWidth().height(160.dp)
                        .clickable(
                            indication = null,
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                        ) {
                            if (inlineEditId != null) clearInlineEdit()
                            else { editing = null; showEditor = true }
                        })
                }
                            completedFooter(this)
            }
        }
        } // end wrapper Column
        } // end listContent lambda
        // ONE PullToRefreshBox, always mounted, with the GESTURE gated.
        //
        // This used to swap between PullToRefreshBox and a plain Box depending on
        // `pullEnabled` — but those are different composables at the same slot, so
        // Compose disposed and REBUILT the entire list subtree every time the
        // keyboard opened (pullEnabled flips when editing starts). A full tree
        // rebuild, re-measured from zero, at exactly the moment the IME animation
        // needs its frames — a guaranteed hitch.
        //
        // `enabled` gates the gesture without touching the tree.
        // The pull gesture must be suppressed while editing (it would otherwise
        // eat the "scroll up to see the rows above the keyboard" drag). We do that
        // with a nestedScroll connection that swallows downward drags at the top,
        // BEFORE the pull box sees them — rather than swapping the composable,
        // which rebuilt the whole list.
        //
        // (material3 1.3's PullToRefreshBox has no `enabled` parameter — checked,
        // not assumed.)
        val blockPull = remember(pullEnabled) {
            object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
                override fun onPreScroll(
                    available: androidx.compose.ui.geometry.Offset,
                    source: androidx.compose.ui.input.nestedscroll.NestedScrollSource
                ): androidx.compose.ui.geometry.Offset =
                    // Only intercept when the pull would trigger: dragging DOWN
                    // while the list is already at the top.
                    if (!pullEnabled && available.y > 0f &&
                        !todoListState.canScrollBackward
                    ) androidx.compose.ui.geometry.Offset(0f, available.y)
                    else androidx.compose.ui.geometry.Offset.Zero
            }
        }
        androidx.compose.material3.pulltorefresh.PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { if (pullEnabled) refreshing = true },
            state = pullState,
            modifier = Modifier.weight(1f, fill = true)
                .nestedScroll(blockPull)
        ) { listContent() }

    }

        // Floating "ghost" of the dragged item: follows the finger and tints to
        // show the current drop target (primary when over a valid band).
        if (draggingItemId != null) {
            val localY = (dragFingerY - containerRootY)
            val onTarget = hoverFound
            Box(Modifier.fillMaxWidth()
                .offset { androidx.compose.ui.unit.IntOffset(0, (localY - 24f).toInt()) }
                .padding(horizontal = 24.dp)) {
                Row(Modifier.fillMaxWidth()
                    .shadow(8.dp, RoundedCornerShape(12.dp))
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(2.dp,
                        if (onTarget) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(4.dp).height(22.dp).clip(RoundedCornerShape(50)).background(draggingColor))
                    Spacer(Modifier.width(10.dp))
                    Text(draggingTitle, style = MaterialTheme.typography.bodyLarge, maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f))
                    Icon(
                        if (hoverGroupId != null) Icons.Default.Folder else Icons.Default.Outbox,
                        null, tint = if (onTarget) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp))
                }
            }
        }
        // Bottom-right "+" to add a task (same as the quick-add / blank-space tap).
        FloatingActionButton(
            onClick = { editing = null; showEditor = true },
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
            containerColor = MaterialTheme.colorScheme.primary) {
            Icon(Icons.Default.Add, "Add task")
        }
    }

    if (showEditor) {
        ItemEditorDialog(initial = editing, tags = tags, defaultType = "TODO",
            onDismiss = { showEditor = false },
            onSave = { saved ->
                // New tasks created from the FAB/editor go to the currently
                // selected tab (Dailies handled by its own create path).
                val stamped = if (editing == null && currentTabId != com.routineplanner.app.ui.PlannerViewModel.DAILIES_TAB)
                    saved.copy(todoTabId = currentTabId) else saved
                vm.saveItem(stamped); showEditor = false
            },
            onDelete = { vm.deleteItem(it); showEditor = false },
            onAddTag = { showAddTag = true })
    }
    if (showAddTag) TagAddDialog(onDismiss = { showAddTag = false }, onSave = { vm.saveTag(it); showAddTag = false })

    // Add-tab dialog
    if (showAddTabDialog) {
        TabEditDialog(initial = null,
            onDismiss = { showAddTabDialog = false },
            onSave = { name, color, mode -> vm.addTodoTab(name, color, mode); showAddTabDialog = false },
            onDelete = null)
    }
    // Edit/delete existing tab (from long-press)
    editingTab?.let { tab ->
        TabEditDialog(initial = tab,
            onDismiss = { editingTab = null },
            mergeTargets = tabs.filter { it.id != tab.id },
            onMerge = { targetId ->
                if (currentTabId == tab.id) currentTabId = targetId
                vm.mergeTodoTabs(tab.id, targetId); editingTab = null
            },
            onSave = { name, color, mode ->
                vm.updateTodoTab(tab.copy(name = name, colorArgb = color, autoCategorize = mode)); editingTab = null
            },
            onDelete = {
                if (currentTabId == tab.id) currentTabId = null
                vm.deleteTodoTab(tab); editingTab = null
            })
    }

    // Name a new group from the current selection.
    if (showGroupNameDialog) {
        var groupName by remember { mutableStateOf("") }
        androidx.compose.ui.window.Dialog(onDismissRequest = { showGroupNameDialog = false }) {
            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Group ${selectedIds.size} tasks", style = MaterialTheme.typography.titleLarge)
                    OutlinedTextField(value = groupName, onValueChange = { groupName = it },
                        placeholder = { Text("Group name") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth())
                    Row {
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { showGroupNameDialog = false }) { Text("Cancel") }
                        Button(enabled = groupName.isNotBlank(), onClick = {
                            vm.createGroup(groupName, currentTabId, selectedIds.toList())
                            showGroupNameDialog = false; selectMode = false; selectedIds.clear()
                        }) { Text("Create") }
                    }
                }
            }
        }
    }

    // Group options (rename / ungroup / delete).
    editingGroup?.let { g ->
        var gName by remember { mutableStateOf(g.name) }
        androidx.compose.ui.window.Dialog(onDismissRequest = { editingGroup = null }) {
            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Edit group", style = MaterialTheme.typography.titleLarge)
                    OutlinedTextField(value = gName, onValueChange = { gName = it },
                        label = { Text("Group name") },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                    Button(enabled = gName.isNotBlank(), modifier = Modifier.fillMaxWidth(), onClick = {
                        vm.renameGroup(g, gName); editingGroup = null
                    }) { Text("Save name") }

                    HorizontalDivider()

                    // Ungroup: keep the tasks, move them to the normal list, remove the group.
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
                        vm.deleteGroup(g); editingGroup = null
                    }) {
                        Icon(Icons.Default.Outbox, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Ungroup (keep tasks)")
                    }
                    // Delete the group AND everything in it.
                    TextButton(modifier = Modifier.fillMaxWidth(), onClick = {
                        vm.deleteGroupWithItems(g); editingGroup = null
                    }) {
                        Icon(Icons.Default.DeleteForever, null, tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Delete group & tasks", color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(modifier = Modifier.fillMaxWidth(), onClick = { editingGroup = null }) {
                        Text("Cancel")
                    }
                }
            }
        }
    }
}

/** A grip handle that drags an item vertically to reassign its group. Reports
 *  the absolute (root) Y on start and pointer deltas during the drag, so the
 *  caller can hit-test against group bounds. */
@Composable
private fun GroupDragHandle(
    itemId: Long,
    onStart: (absY: Float) -> Unit,
    onDrag: (dy: Float) -> Unit,
    onEnd: () -> Unit,
    onCancel: () -> Unit
) {
    var rootY by remember { mutableFloatStateOf(0f) }
    Box(Modifier
        .onGloballyPositioned { rootY = it.positionInRoot().y }
        .pointerInput(itemId) {
            detectDragGestures(
                onDragStart = { offset -> onStart(rootY + offset.y) },
                onDrag = { change, dragAmount -> change.consume(); onDrag(dragAmount.y) },
                onDragEnd = { onEnd() },
                onDragCancel = { onCancel() }
            )
        }
        .padding(6.dp)) {
        Icon(Icons.Default.DragIndicator, "Drag to a group",
            tint = MaterialTheme.colorScheme.primary)
    }
}

/** Toggle an id's presence in a selection list. */
private fun toggleSel(list: androidx.compose.runtime.snapshots.SnapshotStateList<Long>, id: Long) {
    if (list.contains(id)) list.remove(id) else list.add(id)
}


@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun TabChipUi(label: String, color: Color, selected: Boolean,
    onClick: () -> Unit, onLongClick: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(50))
        .background(if (selected) color else Color.Transparent)
        .border(1.5.dp, color, RoundedCornerShape(50))
        .combinedClickable(onClick = onClick, onLongClick = onLongClick)
        .padding(horizontal = 14.dp, vertical = 6.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge,
            color = if (selected) Color.White else color)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun TabEditDialog(
    initial: com.routineplanner.app.data.entity.TodoTab?,
    onDismiss: () -> Unit,
    onSave: (String, Long, String) -> Unit,
    onDelete: (() -> Unit)?,
    mergeTargets: List<com.routineplanner.app.data.entity.TodoTab> = emptyList(),
    onMerge: ((Long?) -> Unit)? = null
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var color by remember { mutableLongStateOf(initial?.colorArgb ?: 0xFF6B7280L) }
    var autoMode by remember { mutableStateOf(initial?.autoCategorize ?: "GENERIC") }
    val palette = listOf(0xFF6B7280L, 0xFF23A866L, 0xFFEA7A26L, 0xFFCA9C10L, 0xFF3B82F6L,
        0xFFA855F7L, 0xFFEC4899L, 0xFFEF4444L, 0xFF14B8A6L)
    val modeLabels = mapOf("NONE" to "None", "GENERIC" to "Generic To-Do", "GROCERIES" to "Groceries")
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (initial == null) "New tab" else "Edit tab",
                    style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(value = name, onValueChange = { name = it },
                    placeholder = { Text("Tab name") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                Text("Color", style = MaterialTheme.typography.labelMedium)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    palette.forEach { c ->
                        Box(Modifier.size(32.dp).clip(RoundedCornerShape(50)).background(Color(c))
                            .then(if (c == color) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, RoundedCornerShape(50)) else Modifier)
                            .clickable { color = c })
                    }
                }
                // Auto-categorise mode picker.
                Text("Auto-categorise", style = MaterialTheme.typography.labelMedium)
                var modeMenu by remember { mutableStateOf(false) }
                Box {
                    OutlinedButton(onClick = { modeMenu = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(modeLabels[autoMode] ?: "Generic To-Do", modifier = Modifier.weight(1f),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Start)
                        Icon(Icons.Default.ArrowDropDown, null)
                    }
                    DropdownMenu(expanded = modeMenu, onDismissRequest = { modeMenu = false }) {
                        listOf("NONE", "GENERIC", "GROCERIES").forEach { m ->
                            DropdownMenuItem(
                                text = { Text(modeLabels[m] ?: m) },
                                onClick = { autoMode = m; modeMenu = false })
                        }
                    }
                }
                Text(
                    when (autoMode) {
                        "GROCERIES" -> "Sorts items into supermarket sections (produce, frozen, baking…)."
                        "NONE" -> "No automatic tagging on this tab."
                        else -> "Tags tasks by type (Car, Bills, Work, Health…)."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                // ── Merge this list into another (moves all its tasks, then
                // deletes this tab). Only offered when editing an existing tab. ──
                if (initial != null && onMerge != null && mergeTargets.isNotEmpty()) {
                    Text("Merge into", style = MaterialTheme.typography.labelMedium)
                    var mergeMenu by remember { mutableStateOf(false) }
                    Box {
                        OutlinedButton(onClick = { mergeMenu = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("Choose a list…", modifier = Modifier.weight(1f),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Start)
                            Icon(Icons.Default.ArrowDropDown, null)
                        }
                        DropdownMenu(expanded = mergeMenu, onDismissRequest = { mergeMenu = false }) {
                            DropdownMenuItem(text = { Text("Default (To-Do)") },
                                onClick = { mergeMenu = false; onMerge(null) })
                            mergeTargets.forEach { t2 ->
                                DropdownMenuItem(text = { Text(t2.name) },
                                    onClick = { mergeMenu = false; onMerge(t2.id) })
                            }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onDelete != null) {
                        TextButton(onClick = onDelete) {
                            Text("Delete", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Button(enabled = name.isNotBlank(), onClick = { onSave(name.trim(), color, autoMode) }) { Text("Save") }
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun TodoRow(
    item: PlannerItem, vm: PlannerViewModel, today: java.time.LocalDate,
    modifier: Modifier, isDragging: Boolean,
    onClick: () -> Unit = {}, showHandle: Boolean = true,
    selectMode: Boolean = false, selected: Boolean = false,
    onToggleSelect: () -> Unit = {}, onLongPress: () -> Unit = {},
    inlineEditing: Boolean = false,
    onStartInline: () -> Unit = {},
    onInlineCommit: (String) -> Unit = {},
    onInlineEnter: (String) -> Unit = {},
    onInlineEnterAtStart: () -> Unit = {},
    onInlineAutosave: (String) -> Unit = {},
    swipeEnabled: Boolean = true,
    onBackspaceEmpty: () -> Unit = {},
    hideTag: Boolean = false
) {
    val color = vm.tagColor(item.tagId)
    val elevation by androidx.compose.animation.core.animateFloatAsState(
        if (isDragging) 6f else 0f, label = "todoElev")

    // Brief "just ticked" state: when the user checks an active item we show the
    // strikethrough immediately, then after a short beat commit the toggle so the
    // row visibly slides into the Completed section (animateItem handles the
    // others sliding up). For already-completed items, toggling is immediate.
    var pendingComplete by remember(item.id) { mutableStateOf(false) }
    // Recurring items (incl. dailies) complete per-day via completedDates, not the
    // one-off `completed` flag — without this, ticking a daily never "stuck".
    val isRecurring = com.routineplanner.app.data.RecurrencePreset.fromName(item.recurrence) !=
        com.routineplanner.app.data.RecurrencePreset.NONE
    val doneNow = if (isRecurring)
        item.completedDates.split(",").contains(DateUtil.format(today))
    else item.completed
    val showStrike = doneNow || pendingComplete
    LaunchedEffect(pendingComplete) {
        if (pendingComplete) {
            // Short beat so the tick/strike reads, then immediately commit so the
            // row slides to Completed without lingering (half the previous wait).
            kotlinx.coroutines.delay(180.milliseconds)
            vm.toggleCompleteWithUndo(item, today)
            pendingComplete = false
        }
    }
    fun tick() {
        if (item.completed) vm.toggleCompleteWithUndo(item, today)  // un-complete: immediate
        else pendingComplete = true                                 // complete: animate, then slide
    }

    // Tick animations (kept simple/stable): a brief scale "pop", a fade of the
    // text, and a flash of the row background toward the tag color, all driven by
    // the pendingComplete flag.
    val tickScale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pendingComplete) 1.04f else 1f,
        animationSpec = androidx.compose.animation.core.spring(
            dampingRatio = androidx.compose.animation.core.Spring.DampingRatioMediumBouncy,
            stiffness = androidx.compose.animation.core.Spring.StiffnessMedium),
        label = "tickScale")
    val flash by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pendingComplete) 1f else 0f,
        animationSpec = androidx.compose.animation.core.tween(180),
        label = "tickFlash")
    val checkScale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (showStrike) 1f else 0.85f,
        animationSpec = androidx.compose.animation.core.spring(
            dampingRatio = androidx.compose.animation.core.Spring.DampingRatioMediumBouncy,
            stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow),
        label = "checkScale")

    // Swipe right = complete, swipe left = delete. Disabled in select mode so it
    // doesn't fight selection, and tab-swipe still works in empty areas.
    val swipeDensity = androidx.compose.ui.platform.LocalDensity.current
    val dismissState = androidx.compose.material3.rememberSwipeToDismissBoxState(
        // Require a long, deliberate horizontal drag before a swipe confirms — the
        // larger of ~55% of the row width or a 120dp minimum. This stops mostly-
        // vertical scroll gestures (which only drift sideways a little) from being
        // mistaken for complete/delete.
        positionalThreshold = { totalDistance ->
            val minPx = with(swipeDensity) { 120.dp.toPx() }
            maxOf(totalDistance * 0.55f, minPx)
        },
        confirmValueChange = { value ->
            when (value) {
                androidx.compose.material3.SwipeToDismissBoxValue.StartToEnd -> {
                    vm.toggleCompleteWithUndo(item, today); false  // keep row; list will refilter
                }
                androidx.compose.material3.SwipeToDismissBoxValue.EndToStart -> {
                    // Recurring items lose only the swiped occurrence (see the VM):
                    // swiping one row away must not destroy the whole series.
                    vm.deleteSwiped(item, today); true
                }
                else -> false
            }
        }
    )

    val rowContent: @Composable () -> Unit = {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)
        .graphicsLayer { scaleX = tickScale; scaleY = tickScale }
        .shadow(elevation.dp, RoundedCornerShape(14.dp), clip = false)
        .clip(RoundedCornerShape(14.dp))
        // Keep a consistent height across normal/select modes so toggling select
        // mode (which hides the checkbox) doesn't visibly slim the cards.
        .heightIn(min = 42.dp)
        // Card fill: gray panel (color in accents) by default, or fully tinted
        // with the tag color when the "Colored cards" setting is on. On tick,
        // briefly flash toward the tag color; selected uses the accent.
        .background(
            androidx.compose.ui.graphics.lerp(
                when {
                    selected -> MaterialTheme.colorScheme.primaryContainer
                    // Completed rows sit on a transparent card — de-emphasized.
                    doneNow -> androidx.compose.ui.graphics.Color.Transparent
                    // Snapshot read (not collectAsState): avoids one flow
                    // subscription PER ROW; rebinds pick up setting changes.
                    vm.coloredCards.value ->
                        // Uncategorized stays gray but noticeably darker than before.
                        color.copy(alpha = if (item.tagId == null) 0.34f else 0.20f)
                    else -> MaterialTheme.colorScheme.surface
                },
                color.copy(alpha = 0.28f),
                flash))
        .combinedClickable(
            onClick = {
                when {
                    selectMode -> onToggleSelect()
                    inlineEditing -> {}            // already editing
                    else -> onStartInline()        // tap to inline-edit the title
                }
            },
            onLongClick = onLongPress)              // long-press opens full editor
        .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (selectMode) {
            Icon(if (selected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                null, tint = if (selected) MaterialTheme.colorScheme.primary
                             else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp).padding(end = 4.dp))
        } else if (showHandle) {
            Box(modifier.padding(4.dp)) {
                Icon(Icons.Default.DragIndicator, "Drag to reorder",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // Checkbox sits between the grip handle and the title. We disable the
        // 48dp minimum-interactive enforcement so it doesn't force the row tall;
        // the whole row is still tappable, and the checkbox keeps a ~32dp target.
        if (!selectMode) {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalMinimumInteractiveComponentSize provides 0.dp) {
                Checkbox(checked = showStrike, onCheckedChange = { tick() },
                    colors = CheckboxDefaults.colors(checkedColor = color),
                    modifier = Modifier.size(32.dp)
                        .graphicsLayer { scaleX = checkScale; scaleY = checkScale })
            }
        }
        Box(Modifier.width(4.dp).height(22.dp).clip(RoundedCornerShape(50)).background(color))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Animated strikethrough: a line that draws from the right edge
                // leftward when ticked. Already-completed items show it full.
                val strikeProgress by androidx.compose.animation.core.animateFloatAsState(
                    targetValue = if (showStrike) 1f else 0f,
                    animationSpec = androidx.compose.animation.core.tween(
                        durationMillis = if (item.completed && !pendingComplete) 0 else 280),
                    label = "strike")
                // fill = true so the title area is the SAME width in display and
                // edit mode (the edit field previously expanded it, shoving the
                // tag chip to the far edge — the "edit mode looks different" bug).
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (inlineEditing && !selectMode) {
                        // Inline-editable title (Google Keep style). On focus the
                        // cursor is placed at the END of the text; the keyboard's
                        // action creates a new task right after this one.
                        var tfv by remember(item.id) {
                            mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(
                                item.title,
                                selection = androidx.compose.ui.text.TextRange(item.title.length)))
                        }
                        val focusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
                        val ime = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
                        LaunchedEffect(Unit) {
                            // Caret to end, then focus. The BasicTextField scrolls
                            // ITSELF into view on focus — we deliberately do NOT add a
                            // second BringIntoViewRequester scroll here. Two scrollers
                            // settling at slightly different heights was the bounce;
                            // the list's bottom contentPadding (below) gives the field
                            // room to land above the keyboard on its own.
                            tfv = tfv.copy(selection = androidx.compose.ui.text.TextRange(tfv.text.length))
                            runCatching { focusRequester.requestFocus() }
                            // Re-assert the IME immediately. When focus moves between
                            // two rows (Enter-at-start), the old field's blur asks the
                            // IME to hide; without this the keyboard hides and re-shows,
                            // and each transition flashed the unpainted region.
                            runCatching { ime?.show() }
                        }
                        // Crash-safe autosave: persist the title ~600ms after the
                        // user stops typing, without waiting for Enter/blur. Saves
                        // the EXACT text (no trim, no re-categorise) so the field —
                        // keyed on item.id — is never reset mid-typing.
                        LaunchedEffect(tfv.text) {
                            kotlinx.coroutines.delay(600.milliseconds)
                            if (tfv.text != item.title) onInlineAutosave(tfv.text)
                        }
                        BasicTextField(
                            value = tfv, onValueChange = { tfv = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                imeAction = androidx.compose.ui.text.input.ImeAction.None,
                                capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
                            modifier = Modifier.fillMaxWidth()
                                .focusRequester(focusRequester)
                                .onPreviewKeyEvent { ev ->
                                    if (ev.type != androidx.compose.ui.input.key.KeyEventType.KeyDown)
                                        return@onPreviewKeyEvent false
                                    when (ev.key) {
                                        // Enter creates the next row. Handled as a key
                                        // event (not ImeAction.Done) so the keyboard
                                        // does NOT close+reopen between rows — that
                                        // close/reopen was the keyboard "dip".
                                        androidx.compose.ui.input.key.Key.Enter,
                                        androidx.compose.ui.input.key.Key.NumPadEnter -> {
                                            if (tfv.selection.collapsed && tfv.selection.start == 0
                                                && tfv.text.isNotEmpty()) {
                                                // Enter at the START of a row: push this
                                                // row down one and open a new blank row in
                                                // its place, cursor on the new one.
                                                onInlineCommit(tfv.text)
                                                onInlineEnterAtStart()
                                            } else {
                                                onInlineCommit(tfv.text); onInlineEnter(tfv.text)
                                            }
                                            true
                                        }
                                        // Backspace on an empty row deletes it and
                                        // moves the cursor to the end of the row above.
                                        androidx.compose.ui.input.key.Key.Backspace -> {
                                            if (tfv.text.isEmpty()) { onBackspaceEmpty(); true } else false
                                        }
                                        else -> false
                                    }
                                }
                                .onFocusChanged {
                                    // Commit the text, but do NOT dismiss the IME: the
                                    // focus may simply be moving to a sibling row.
                                    if (!it.isFocused) onInlineCommit(tfv.text)
                                }
                        )
                    } else {
                        Text(item.title, style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.alpha(if (showStrike) 0.55f else 1f))
                        if (strikeProgress > 0f) {
                            Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
                                Box(Modifier
                                    .fillMaxWidth(strikeProgress)
                                    .height(1.5.dp)
                                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)))
                            }
                        }
                    }
                }
                if (item.recurrence != "NONE" && item.recurrence.isNotBlank()) {
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Default.Repeat, "Recurring", tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(13.dp))
                }
                if (!hideTag) vm.tagLabel(item.tagId)?.let { label ->
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.20f))
                        .padding(horizontal = 6.dp, vertical = 1.dp)) {
                        Text(label, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
                    }
                }
            }
            // Recurring items never show the stored date — it's just the recurrence
            // anchor, so it read as a permanently-"Overdue" old date on dailies.
            if (!isRecurring) item.date?.let { iso ->
                val days = DateUtil.daysUntil(iso)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(DateUtil.prettyDate(iso) + (item.startMinute?.let { m ->
                            "  \u00b7  " + com.routineplanner.app.util.TimeUtil.label(m) } ?: ""),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(6.dp))
                    // One-tap defer: push this dated task to tomorrow.
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, "Defer to tomorrow",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                            .clip(RoundedCornerShape(50))
                            .clickable { vm.deferToTomorrow(item) })
                    if (!doneNow && days != null && days <= 0) {
                        Spacer(Modifier.width(6.dp))
                        val overdue = days < 0
                        val c = if (overdue) Color(0xFFD32F2F) else Color(0xFFEF6C00)
                        Box(Modifier.clip(RoundedCornerShape(50)).background(c.copy(alpha = 0.18f))
                            .padding(horizontal = 6.dp, vertical = 1.dp)) {
                            Text(if (overdue) "Overdue" else "Due today",
                                style = MaterialTheme.typography.labelSmall, color = c, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        // Quick "open link" button when the task has an attachment.
        if (item.linkType != null && item.linkUri != null) {
            val ctxRow = androidx.compose.ui.platform.LocalContext.current
            IconButton(onClick = {
                com.routineplanner.app.util.LinkLauncher.open(ctxRow, item.linkType, item.linkUri)
            }, modifier = Modifier.size(34.dp)) {
                Icon(
                    when (item.linkType) {
                        "FILE" -> Icons.AutoMirrored.Filled.InsertDriveFile
                        "APP" -> Icons.Default.Apps
                        else -> Icons.Default.Link
                    }, "Open link", modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.tertiary)
            }
        }
        // Priority flag on the right (tap to cycle none → low → med → high).
        val pColor = when (item.priority) {
            3 -> Color(0xFFEF4444); 2 -> Color(0xFFEA7A26); 1 -> Color(0xFFCA9C10)
            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
        }
        Icon(Icons.Default.Flag, "Priority", tint = pColor,
            modifier = Modifier.size(18.dp).clickable {
                vm.setPriority(item, (item.priority + 1) % 4)
            })
    }
    }  // end rowContent

    if (selectMode) {
        // No swipe gestures while selecting.
        rowContent()
    } else {
        // Angle gate: a gesture only counts as a swipe if its FIRST movement is
        // clearly horizontal (|dx| > 1.5×|dy| at touch-slop). Steep diagonals —
        // scrolling up-and-left — stay scrolls instead of deleting a task. The
        // check runs in the Initial pointer pass, ahead of the box's own claim.
        var gestureHorizontal by remember { mutableStateOf(true) }
        androidx.compose.material3.SwipeToDismissBox(
            state = dismissState,
            modifier = Modifier.pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(
                        requireUnconsumed = false,
                        pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    gestureHorizontal = true
                    var decided = false
                    while (!decided) {
                        val ev = awaitPointerEvent(
                            androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        val dx = ch.position.x - down.position.x
                        val dy = ch.position.y - down.position.y
                        if (kotlin.math.abs(dx) + kotlin.math.abs(dy) >
                            viewConfiguration.touchSlop * 0.9f) {
                            gestureHorizontal = kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.5f
                            decided = true
                        }
                    }
                }
            },
            // Also disabled WHILE the list is scrolling, so a flick mid-scroll
            // can never be mistaken for a swipe.
            enableDismissFromStartToEnd = swipeEnabled && gestureHorizontal,
            enableDismissFromEndToStart = swipeEnabled && gestureHorizontal,
            backgroundContent = {
                val dir = dismissState.dismissDirection
                val (bg, icon, align) = when (dir) {
                    androidx.compose.material3.SwipeToDismissBoxValue.StartToEnd ->
                        Triple(Color(0xFF23A866), Icons.Default.CheckCircle, Alignment.CenterStart)
                    androidx.compose.material3.SwipeToDismissBoxValue.EndToStart ->
                        Triple(Color(0xFFD32F2F), Icons.Default.Delete, Alignment.CenterEnd)
                    else -> Triple(Color.Transparent, Icons.Default.CheckCircle, Alignment.Center)
                }
                Box(Modifier.fillMaxWidth().padding(vertical = 2.dp)
                    .clip(RoundedCornerShape(14.dp)).background(bg.copy(alpha = 0.85f))
                    .padding(horizontal = 20.dp), contentAlignment = align) {
                    if (dir != androidx.compose.material3.SwipeToDismissBoxValue.Settled)
                        Icon(icon, null, tint = Color.White)
                }
            },
            content = { rowContent() }
        )
    }
}

private enum class TodoSort { MANUAL, DATE, TAG, NAME }


/**
 * Dropdown list selector — replaces the horizontal tab scroller. The button
 * shows the current list; the menu offers To-Do, Dailies, every custom list
 * (with an edit affordance), and "New list…". Long-press editing moves to the
 * per-row edit icon.
 */
@Composable
private fun TodoTabDropdown(
    tabs: List<com.routineplanner.app.data.entity.TodoTab>,
    currentTabId: Long?,
    onSelect: (Long?) -> Unit,
    onAdd: () -> Unit,
    onLongPress: (com.routineplanner.app.data.entity.TodoTab) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    val currentName = when (currentTabId) {
        null -> "To-Do"
        PlannerViewModel.DAILIES_TAB -> "Dailies"
        else -> tabs.firstOrNull { it.id == currentTabId }?.name ?: "To-Do"
    }
    val currentColor = when (currentTabId) {
        null, PlannerViewModel.DAILIES_TAB -> MaterialTheme.colorScheme.primary
        else -> tabs.firstOrNull { it.id == currentTabId }?.let { Color(it.colorArgb) }
            ?: MaterialTheme.colorScheme.primary
    }
    Box {
        Row(verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                .clickable { open = true }
                .padding(horizontal = 12.dp, vertical = 6.dp)) {
            Box(Modifier.size(10.dp).clip(RoundedCornerShape(50)).background(currentColor))
            Spacer(Modifier.width(8.dp))
            Text(currentName, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            Icon(Icons.Default.ArrowDropDown, null, modifier = Modifier.size(20.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                leadingIcon = { Box(Modifier.size(10.dp).clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.primary)) },
                text = { Text("To-Do") },
                onClick = { open = false; onSelect(null) })
            DropdownMenuItem(
                leadingIcon = { Box(Modifier.size(10.dp).clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.primary)) },
                text = { Text("Dailies") },
                onClick = { open = false; onSelect(PlannerViewModel.DAILIES_TAB) })
            if (tabs.isNotEmpty()) HorizontalDivider()
            tabs.forEach { tab ->
                DropdownMenuItem(
                    leadingIcon = { Box(Modifier.size(10.dp).clip(RoundedCornerShape(50))
                        .background(Color(tab.colorArgb))) },
                    text = { Text(tab.name, maxLines = 1) },
                    trailingIcon = {
                        Icon(Icons.Default.Edit, "Edit list",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                                .clickable { open = false; onLongPress(tab) })
                    },
                    onClick = { open = false; onSelect(tab.id) })
            }
            HorizontalDivider()
            DropdownMenuItem(
                leadingIcon = { Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp)) },
                text = { Text("New list\u2026") },
                onClick = { open = false; onAdd() })
        }
    }
}
