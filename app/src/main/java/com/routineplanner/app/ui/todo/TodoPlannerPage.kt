package com.routineplanner.app.ui.todo

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.routineplanner.app.data.DaySection
import com.routineplanner.app.data.entity.PlannerItem
import com.routineplanner.app.ui.PlannerViewModel
import com.routineplanner.app.util.DateUtil
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/**
 * The To-Do planner: assign tasks to upcoming days without leaving the lists.
 *
 * Layout: the next 7 days as blocks across the top (today highlighted), then a
 * horizontal pager of every to-do tab. HOLD & DRAG a task up onto a day block —
 * an overlay of that day's time sections appears; release on a section to turn
 * the task into a one-off routine at that time, or release on the day block
 * itself to just date the task. Sideways swipes flip between tabs (there is no
 * swipe-to-complete/delete on this page).
 */
@Composable
fun TodoPlannerPage(vm: PlannerViewModel, onClose: () -> Unit) {
    androidx.activity.compose.BackHandler { onClose() }
    val today = DateUtil.today()
    val tabs by vm.todoTabs.collectAsState()
    @Suppress("UNUSED_VARIABLE") val itemsTick by vm.items.collectAsState() // recompose lists on data change
    val pages: List<Pair<Long?, String>> = remember(tabs) {
        listOf<Pair<Long?, String>>(null to "To-Do") + tabs.map { it.id to it.name }
    }
    val pagerState = rememberPagerState(pageCount = { pages.size })

    val days = remember(today) { (0..6).map { today.plusDays(it.toLong()) } }

    // ── Drag state (root/window coordinates throughout) ──
    var dragging by remember { mutableStateOf<PlannerItem?>(null) }
    var fingerPos by remember { mutableStateOf(Offset.Zero) }
    // Latches to the last day block the finger passed over during this drag, so
    // the slot overlay stays open while the finger travels down to a slot.
    var activeDayIdx by remember { mutableStateOf<Int?>(null) }
    val dayRects = remember { mutableStateMapOf<Int, Rect>() }
    val slotRects = remember { mutableStateMapOf<Int, Rect>() }
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }

    fun hoveredDay(): Int? = dayRects.entries.firstOrNull { it.value.contains(fingerPos) }?.key
    fun hoveredSlot(): Int? = slotRects.entries.firstOrNull { it.value.contains(fingerPos) }?.key
    fun endDrag(cancelled: Boolean) {
        val item = dragging
        val day = activeDayIdx
        if (!cancelled && item != null && day != null) {
            val slot = hoveredSlot()
            when {
                slot != null -> vm.assignTaskToSlot(item, days[day],
                    DaySection.entries[slot].startMinute)
                hoveredDay() == day -> vm.assignTaskToDay(item, days[day])
                // released elsewhere → treat as cancel
            }
        }
        dragging = null
        activeDayIdx = null
        slotRects.clear()
    }

    Box(Modifier.fillMaxSize()
        .onGloballyPositioned { rootOrigin = it.positionInRoot() }) {
        Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
            // Header
            Row(verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Text("Plan tasks", style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Close") }
            }

            // ── Next 7 days ──
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                days.forEachIndexed { i, d ->
                    val isToday = d == today
                    val hot = dragging != null && (hoveredDay() == i || activeDayIdx == i)
                    val accent = MaterialTheme.colorScheme.primary
                    Column(horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(when {
                                hot -> accent.copy(alpha = 0.35f)
                                isToday -> accent.copy(alpha = 0.15f)
                                else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            })
                            .then(if (isToday || hot)
                                Modifier.border(1.5.dp, accent, RoundedCornerShape(12.dp))
                            else Modifier)
                            .onGloballyPositioned { dayRects[i] = it.boundsInRoot() }
                            .padding(vertical = 8.dp)) {
                        Text(d.format(DateTimeFormatter.ofPattern("EEE")).take(3),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(d.dayOfMonth.toString(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                            color = if (isToday) accent else MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
            Text("Hold & drag a task onto a day",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))

            // ── Tab header + dots ──
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center) {
                Text(pages.getOrNull(pagerState.currentPage)?.second ?: "",
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.Center) {
                pages.indices.forEach { i ->
                    Box(Modifier.padding(horizontal = 3.dp).size(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (i == pagerState.currentPage)
                            MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)))
                }
            }
            HorizontalDivider()

            // ── Tab pager + slot overlay ──
            Box(Modifier.weight(1f).fillMaxWidth()) {
                HorizontalPager(state = pagerState,
                    userScrollEnabled = dragging == null,
                    modifier = Modifier.fillMaxSize()) { page ->
                    val tabId = pages[page].first
                    val tasks = vm.todoItemsForTab(tabId)
                        .filter { it.type == "TODO" && !it.completed && it.sectionOverride != "DAILY" }
                    if (tasks.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("No open tasks in this list",
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        LazyColumn(Modifier.fillMaxSize(),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                top = 6.dp, bottom = 96.dp)) {
                            items(tasks, key = { it.id }) { item ->
                                PlannerTaskRow(item, vm, today,
                                    isDragSource = dragging?.id == item.id,
                                    onDragStartPos = { pos -> dragging = item; fingerPos = pos },
                                    onDragTo = { pos ->
                                        fingerPos = pos
                                        hoveredDay()?.let { activeDayIdx = it }
                                    },
                                    onDragEnd = { endDrag(cancelled = false) },
                                    onDragCancel = { endDrag(cancelled = true) })
                            }
                        }
                    }
                }

                // Slot overlay: the latched day's time sections, drop to schedule.
                val day = activeDayIdx
                if (dragging != null && day != null) {
                    Column(Modifier.fillMaxSize().zIndex(2f)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.97f))
                        .padding(vertical = 6.dp)) {
                        Text("Drop into a slot — ${DateUtil.prettyDate(DateUtil.format(days[day]))}",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
                        DaySection.entries.forEach { sec ->
                            val hot = hoveredSlot() == sec.ordinal
                            val m = sec.startMinute
                            Row(verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f).fillMaxWidth()
                                    .padding(vertical = 2.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(sec.rail.copy(alpha = if (hot) 0.45f else 0.16f))
                                    .then(if (hot) Modifier.border(2.dp, sec.rail,
                                        RoundedCornerShape(10.dp)) else Modifier)
                                    .onGloballyPositioned { slotRects[sec.ordinal] = it.boundsInRoot() }
                                    .padding(horizontal = 14.dp)) {
                                Text(sec.label, style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f))
                                Text(String.format("%d:%02d", m / 60, m % 60),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }

        // ── Drag ghost: a floating chip of the task title under the finger. ──
        dragging?.let { item ->
            val pos = fingerPos - rootOrigin
            Surface(shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.primaryContainer,
                shadowElevation = 8.dp,
                modifier = Modifier.zIndex(3f)
                    .offset { IntOffset(pos.x.roundToInt() - 40, pos.y.roundToInt() - 110) }) {
                Text(item.title.ifBlank { " " },
                    style = MaterialTheme.typography.labelLarge, maxLines = 1,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
            }
        }
    }
}

/** Task row styled like the normal To-Do rows (checkbox, tag colour) — but
 *  swipe-free: long-press then drag to pick it up and drop it on a day. */
@Composable
private fun PlannerTaskRow(
    item: PlannerItem,
    vm: PlannerViewModel,
    today: java.time.LocalDate,
    isDragSource: Boolean,
    onDragStartPos: (Offset) -> Unit,
    onDragTo: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit
) {
    var rowOrigin by remember { mutableStateOf(Offset.Zero) }
    val tagColor = vm.tagColor(item.tagId)
    // Same card treatment as the main To-Do rows: 14dp corners, 42dp min height,
    // tag-tinted fill when "Colored cards" is on (darker gray when uncategorized).
    val colored = vm.coloredCards.collectAsState().value
    val cardBg = when {
        isDragSource -> tagColor.copy(alpha = 0.10f)
        colored -> tagColor.copy(alpha = if (item.tagId == null) 0.34f else 0.20f)
        else -> MaterialTheme.colorScheme.surface
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = cardBg,
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
            .heightIn(min = 42.dp)
            .onGloballyPositioned { rowOrigin = it.positionInRoot() }
            .pointerInput(item.id) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { off -> onDragStartPos(rowOrigin + off) },
                    onDrag = { change, _ -> change.consume(); onDragTo(rowOrigin + change.position) },
                    onDragEnd = { onDragEnd() },
                    onDragCancel = { onDragCancel() }
                )
            }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)) {
            // Same tick behaviour as the main list (recurring-aware, undoable).
            Checkbox(checked = false,
                onCheckedChange = { vm.toggleCompleteWithUndo(item, today) })
            Column(Modifier.weight(1f)) {
                // Blank titles stay blank — no "(untitled)" placeholder here.
                Text(item.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    item.date?.let { iso ->
                        Text(DateUtil.prettyDate(iso), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(6.dp))
                    }
                    vm.tagLabel(item.tagId)?.let { label ->
                        Text(label, style = MaterialTheme.typography.labelSmall, color = tagColor)
                    }
                }
            }
            // Bigger handle that starts dragging IMMEDIATELY on touch — no
            // long-press wait (the row body still supports long-press drag).
            var handleOrigin by remember { mutableStateOf(Offset.Zero) }
            Icon(Icons.Default.DragIndicator, "Drag to a day",
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                modifier = Modifier.size(28.dp)
                    .onGloballyPositioned { handleOrigin = it.positionInRoot() }
                    .pointerInput(item.id) {
                        detectDragGestures(
                            onDragStart = { off -> onDragStartPos(handleOrigin + off) },
                            onDrag = { change, _ ->
                                change.consume(); onDragTo(handleOrigin + change.position)
                            },
                            onDragEnd = { onDragEnd() },
                            onDragCancel = { onDragCancel() })
                    })
        }
    }
}
