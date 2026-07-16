package com.routineplanner.app.ui.todo

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.routineplanner.app.data.entity.NoteEntity
import com.routineplanner.app.ui.PlannerViewModel
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** One card on the Tasks home grid (a to-do list or a note). */
private data class GridCard(
    val key: String,          // "default" | "dailies" | "tab:<id>" | "note:<id>"
    val title: String,
    val accent: Color,
    val isNote: Boolean,
    val lines: List<String>,
    val pinned: Boolean,
    val editable: Boolean,
    val onOpen: () -> Unit,
    val onTogglePin: () -> Unit
)

/**
 * Keep-style Tasks home: every to-do list and note as a card in a 2-wide grid.
 * Tap a card to open it; tap its pin to pin/unpin (pinned section on top);
 * LONG-PRESS then drag to rearrange — the unified order (lists and notes mixed)
 * persists across sections and launches.
 */
@Composable
fun TasksHome(
    vm: PlannerViewModel,
    onOpenList: (Long?) -> Unit,
    onOpenNote: (Long) -> Unit
) {
    val tabs by vm.todoTabs.collectAsState()
    val allNotes by vm.notes.collectAsState()
    @Suppress("UNUSED_VARIABLE") val itemsTick by vm.items.collectAsState()
    val savedOrder by vm.gridOrder.collectAsState()
    val pinnedCsv by vm.pinnedBuiltins.collectAsState()
    val notes = allNotes.filter { it.deletedAt == null }
    val trash = allNotes.filter { it.deletedAt != null }
    var showNewList by remember { mutableStateOf(false) }
    var trashExpanded by remember { mutableStateOf(false) }

    // ── Build the card set (colours resolved here, in composition) ──
    val defaultPinned = pinnedCsv.split(",").contains("default")
    val dailiesPinned = pinnedCsv.split(",").contains("dailies")
    val primary = MaterialTheme.colorScheme.primary
    val noteDefault = MaterialTheme.colorScheme.onSurfaceVariant
    val cards: List<GridCard> = remember(tabs, notes, pinnedCsv, savedOrder, itemsTick) {
        val list = ArrayList<GridCard>()
        list += GridCard("default", "To-Do", primary, false,
            vm.todoItemsForTab(null)
                .filter { it.type == "TODO" && !it.completed && it.sectionOverride != "DAILY" }
                .map { it.title },
            defaultPinned, editable = false,
            onOpen = { onOpenList(null) }, onTogglePin = { vm.toggleBuiltinPinned("default") })
        list += GridCard("dailies", "Dailies", primary, false,
            vm.dailies().map { it.title },
            dailiesPinned, editable = false,
            onOpen = { onOpenList(PlannerViewModel.DAILIES_TAB) },
            onTogglePin = { vm.toggleBuiltinPinned("dailies") })
        tabs.forEach { tab ->
            list += GridCard("tab:${tab.id}", tab.name, Color(tab.colorArgb), false,
                vm.todoItemsForTab(tab.id).filter { it.type == "TODO" && !it.completed }
                    .map { it.title },
                tab.pinned, editable = true,
                onOpen = { onOpenList(tab.id) }, onTogglePin = { vm.setTabPinned(tab, !tab.pinned) })
        }
        notes.forEach { note ->
            list += GridCard("note:${note.id}", note.title,
                if (note.colorArgb != 0L) Color(note.colorArgb) else noteDefault, true,
                note.body.lineSequence().take(5).toList(),
                note.pinned, editable = true,
                onOpen = { onOpenNote(note.id) }, onTogglePin = { vm.setNotePinned(note, !note.pinned) })
        }
        // Persisted unified order first; new/unknown cards keep insertion order after.
        // Rank map built ONCE. The old form called indexOfFirst inside the
        // comparator — O(n²) on every grid recomposition.
        val idx = savedOrder.withIndex().associate { (i, k) -> k to i }
        val fallback = list.withIndex().associate { (i, c) -> c.key to idx.size + i }
        list.sortedBy { idx[it.key] ?: fallback[it.key] ?: Int.MAX_VALUE }
    }

    // ── Drag-to-rearrange state (container = stable coordinate frame) ──
    var containerOrigin by remember { mutableStateOf(Offset.Zero) }
    var draggingKey by remember { mutableStateOf<String?>(null) }
    var finger by remember { mutableStateOf(Offset.Zero) }        // root coords
    var working by remember { mutableStateOf<List<String>?>(null) }
    var lastSwapAt by remember { mutableStateOf(0L) }
    var dragMoved by remember { mutableStateOf(0f) }
    var editKey by remember { mutableStateOf<String?>(null) }
    // Pin/unpin asks for confirmation (one accidental tap shouldn't reshuffle
    // the grid); the pencil is the reliable edit affordance.
    var confirmPin by remember { mutableStateOf<GridCard?>(null) }
    val cardRects = remember { mutableStateMapOf<String, Rect>() }
    val gridState = rememberLazyGridState()
    var gridTopRoot by remember { mutableStateOf(0f) }
    var gridBottomRoot by remember { mutableStateOf(0f) }

    val byKey = remember(cards) { cards.associateBy { it.key } }
    // Drop rects for cards that no longer exist — a deleted note otherwise left a
    // ghost hit-target the drag could still snap to.
    LaunchedEffect(byKey.keys) {
        cardRects.keys.filter { it !in byKey }.forEach { cardRects.remove(it) }
    }
    val displayCards = remember(cards, working) {
        val w = working
        if (w == null) cards
        else cards.sortedBy { w.indexOf(it.key).let { i -> if (i < 0) Int.MAX_VALUE else i } }
    }
    val pinnedCards = displayCards.filter { it.pinned }
    val otherCards = displayCards.filter { !it.pinned }
    // pointerInput(Unit) runs a long-lived closure: plain vals captured there go
    // stale after recomposition. These holders always expose the CURRENT lists.
    val liveKeys = androidx.compose.runtime.rememberUpdatedState(
        (pinnedCards + otherCards).map { it.key })
    val liveByKey = androidx.compose.runtime.rememberUpdatedState(byKey)

    fun endDrag(persist: Boolean) {
        if (persist) working?.let { vm.setGridOrder(it) }
        draggingKey = null; working = null
    }

    // Edge auto-scroll while dragging near the grid's top/bottom.
    LaunchedEffect(draggingKey) {
        if (draggingKey == null) return@LaunchedEffect
        while (draggingKey != null) {
            val zone = 88f
            val speed = when {
                finger.y < gridTopRoot + zone ->
                    -14f * (((gridTopRoot + zone - finger.y) / zone).coerceIn(0f, 1f))
                finger.y > gridBottomRoot - zone ->
                    14f * (((finger.y - (gridBottomRoot - zone)) / zone).coerceIn(0f, 1f))
                else -> 0f
            }
            if (speed != 0f) runCatching { gridState.scrollBy(speed) }
            delay(16)
        }
    }

    Box(Modifier.fillMaxSize()
        .onGloballyPositioned { containerOrigin = it.positionInRoot() }
        .pointerInput(Unit) {
            detectDragGesturesAfterLongPress(
                onDragStart = { off ->
                    val p = containerOrigin + off
                    val hit = cardRects.entries.firstOrNull { it.value.contains(p) }?.key
                    if (hit != null) {
                        draggingKey = hit
                        finger = p
                        dragMoved = 0f
                        working = liveKeys.value
                    }
                },
                onDrag = { change, amount ->
                    if (draggingKey == null) return@detectDragGesturesAfterLongPress
                    change.consume()
                    finger += amount
                    dragMoved += amount.getDistance()
                    val dk = draggingKey ?: return@detectDragGesturesAfterLongPress
                    // Nearest-CENTRE targeting: responsive even over gaps/padding
                    // (strict containment made reordering feel hesitant), gated by
                    // a distance cap and a short cooldown so cards can't jitter
                    // back and forth while placement animations are mid-flight.
                    val now = System.currentTimeMillis()
                    if (now - lastSwapAt < 160) return@detectDragGesturesAfterLongPress
                    val target = cardRects.entries
                        .filter { it.key != dk &&
                            liveByKey.value[it.key]?.pinned == liveByKey.value[dk]?.pinned }
                        .minByOrNull { (it.value.center - finger).getDistance() }
                    if (target != null) {
                        val nearEnough = (target.value.center - finger).getDistance() <
                            target.value.height.coerceAtLeast(80f)
                        if (nearEnough) {
                            val cur = working?.toMutableList()
                                ?: return@detectDragGesturesAfterLongPress
                            val from = cur.indexOf(dk); val to = cur.indexOf(target.key)
                            if (from >= 0 && to >= 0 && from != to) {
                                cur.removeAt(from); cur.add(to, dk)
                                working = cur
                                lastSwapAt = now
                            }
                        }
                    }
                },
                onDragEnd = {
                    // Long-press with (almost) no movement = edit, not reorder.
                    if (dragMoved < 24f) { editKey = draggingKey; endDrag(persist = false) }
                    else endDrag(persist = true)
                },
                onDragCancel = { endDrag(persist = false) })
        }) {
        Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Text("Tasks", style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                PillAction("List", Icons.Default.Checklist) { showNewList = true }
                Spacer(Modifier.width(8.dp))
                PillAction("Note", Icons.Default.Description) { onOpenNote(-1L) }
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                state = gridState,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 96.dp),
                modifier = Modifier.fillMaxSize().onGloballyPositioned {
                    val b = it.boundsInRoot(); gridTopRoot = b.top; gridBottomRoot = b.bottom
                }
            ) {
                if (pinnedCards.isNotEmpty()) {
                    item(key = "hdr:pinned", span = { GridItemSpan(maxLineSpan) }) {
                        SectionHeader("Pinned")
                    }
                    items(pinnedCards, key = { it.key }) { card ->
                        HomeCard(card, dimmed = draggingKey == card.key,
                            onPinTap = { confirmPin = card },
                            onEditTap = { editKey = card.key },
                            modifier = (if (draggingKey == card.key) Modifier
                                        else Modifier.animateItem())
                                .onGloballyPositioned { cardRects[card.key] = it.boundsInRoot() })
                    }
                    item(key = "hdr:others", span = { GridItemSpan(maxLineSpan) }) {
                        SectionHeader("Others")
                    }
                }
                items(otherCards, key = { it.key }) { card ->
                    HomeCard(card, dimmed = draggingKey == card.key,
                        onPinTap = { confirmPin = card },
                        onEditTap = { editKey = card.key },
                        modifier = (if (draggingKey == card.key) Modifier
                                    else Modifier.animateItem())
                            .onGloballyPositioned { cardRects[card.key] = it.boundsInRoot() })
                }

                // ── Notes trash (kept until emptied manually) ──
                if (trash.isNotEmpty()) {
                    item(key = "trash", span = { GridItemSpan(maxLineSpan) }) {
                        Column {
                            HorizontalDivider(Modifier.padding(vertical = 4.dp))
                            Row(Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically) {
                                Row(Modifier.weight(1f).clickable { trashExpanded = !trashExpanded },
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Delete, null,
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Trash (${trash.size})",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (trashExpanded) TextButton(onClick = { vm.emptyNoteTrash() }) {
                                    Text("Empty trash")
                                }
                            }
                            if (trashExpanded) trash.forEach { note ->
                                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text(note.title.ifBlank {
                                        note.body.take(30).ifBlank { "(empty note)" } },
                                        style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f))
                                    TextButton(onClick = { vm.restoreNote(note) }) { Text("Restore") }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Drag ghost: a floating chip of the card title under the finger.
        draggingKey?.let { dk ->
            val card = byKey[dk] ?: return@let
            val pos = finger - containerOrigin
            Surface(shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.primaryContainer,
                shadowElevation = 8.dp,
                modifier = Modifier.zIndex(3f)
                    .offset { IntOffset(pos.x.roundToInt() - 50, pos.y.roundToInt() - 100) }) {
                Text(card.title.ifBlank { if (card.isNote) "Note" else "List" },
                    style = MaterialTheme.typography.labelLarge, maxLines = 1,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
            }
        }
    }

    // ── Pin/unpin confirmation ──
    confirmPin?.let { card ->
        AlertDialog(onDismissRequest = { confirmPin = null },
            title = { Text(if (card.pinned) "Unpin?" else "Pin to top?") },
            text = { Text(if (card.pinned)
                "\"${card.title.ifBlank { if (card.isNote) "Note" else "List" }}\" moves back to Others."
            else
                "\"${card.title.ifBlank { if (card.isNote) "Note" else "List" }}\" moves to the Pinned section.") },
            confirmButton = {
                Button(onClick = { card.onTogglePin(); confirmPin = null }) {
                    Text(if (card.pinned) "Unpin" else "Pin")
                }
            },
            dismissButton = { TextButton(onClick = { confirmPin = null }) { Text("Cancel") } })
    }

    // ── Long-press (no drag) edit: rename + recolour a list or note. ──
    editKey?.let { key ->
        when {
            key.startsWith("tab:") -> {
                val tab = tabs.firstOrNull { "tab:" + it.id.toString() == key }
                if (tab == null) { editKey = null } else {
                    CardEditDialog(
                        initialTitle = tab.name, initialColor = tab.colorArgb,
                        allowDefault = false,
                        onDismiss = { editKey = null },
                        onSave = { t, c ->
                            vm.updateTodoTab(tab.copy(name = t,
                                colorArgb = if (c == 0L) tab.colorArgb else c))
                            editKey = null
                        })
                }
            }
            key.startsWith("note:") -> {
                val note = allNotes.firstOrNull { "note:" + it.id.toString() == key }
                if (note == null) { editKey = null } else {
                    CardEditDialog(
                        initialTitle = note.title, initialColor = note.colorArgb,
                        allowDefault = true,
                        onDismiss = { editKey = null },
                        onSave = { t, c ->
                            vm.saveNote(note.copy(title = t, colorArgb = c))
                            editKey = null
                        })
                }
            }
            else -> editKey = null   // built-ins aren't renameable
        }
    }

    // New list dialog (name only; colour is a stable hash of the name).
    if (showNewList) {
        var name by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { showNewList = false },
            title = { Text("New list") },
            text = {
                OutlinedTextField(value = name, onValueChange = { name = it },
                    singleLine = true, placeholder = { Text("List name") })
            },
            confirmButton = {
                Button(enabled = name.isNotBlank(), onClick = {
                    val palette = listOf(0xFF23A866, 0xFFCA9C10, 0xFFEA7A26, 0xFFE0526E,
                        0xFF8654D4, 0xFF3B6CA8, 0xFF00897B, 0xFF6D4C41)
                    vm.addTodoTab(name.trim(),
                        palette[kotlin.math.abs(name.trim().hashCode()) % palette.size])
                    showNewList = false
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showNewList = false }) { Text("Cancel") } })
    }
}

@Composable
private fun SectionHeader(label: String) {
    Text(label, style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 2.dp))
}

@Composable
private fun PillAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector,
                       onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 6.dp)) {
        Icon(Icons.Default.Add, null, modifier = Modifier.size(14.dp),
            tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(2.dp))
        Icon(icon, null, modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

/** One grid card. Tap opens; the pin icon toggles pinning; long-press drags. */
@Composable
private fun HomeCard(card: GridCard, dimmed: Boolean,
                     onPinTap: () -> Unit, onEditTap: () -> Unit,
                     modifier: Modifier = Modifier) {
    Surface(shape = RoundedCornerShape(16.dp),
        color = card.accent.copy(alpha = 0.14f),
        modifier = modifier.fillMaxWidth().heightIn(min = 96.dp)
            .graphicsLayer { alpha = if (dimmed) 0.35f else 1f }
            .clip(RoundedCornerShape(16.dp))
            .clickable { card.onOpen() }) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(card.title.ifBlank { if (card.isNote) "Note" else "List" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                // Edit (pencil) — the reliable way to rename/recolour.
                if (card.editable) {
                    Icon(Icons.Default.Edit, "Edit",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.size(16.dp)
                            .clip(RoundedCornerShape(50))
                            .clickable { onEditTap() })
                    Spacer(Modifier.width(8.dp))
                }
                // Pin toggle (asks to confirm; dim when unpinned).
                Icon(Icons.Default.PushPin, if (card.pinned) "Unpin" else "Pin",
                    tint = if (card.pinned) card.accent
                           else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier.size(16.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable { onPinTap() })
                Spacer(Modifier.width(6.dp))
                Icon(if (card.isNote) Icons.Default.Description else Icons.Default.Checklist,
                    null, tint = card.accent, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.height(6.dp))
            if (card.lines.isEmpty()) {
                Text(if (card.isNote) "Empty note" else "No open tasks",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                card.lines.take(4).forEach { line ->
                    Text(if (card.isNote) line else "\u2610  $line",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f))
                }
                if (card.lines.size > 4) Text("+${card.lines.size - 4} more",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}


/** Edit a card's title and colour: preset swatches plus a custom hue slider. */
@Composable
private fun CardEditDialog(
    initialTitle: String,
    initialColor: Long,
    allowDefault: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, Long) -> Unit
) {
    var title by remember { mutableStateOf(initialTitle) }
    var color by remember { mutableStateOf(initialColor) }
    var hue by remember {
        mutableStateOf(if (initialColor != 0L) {
            val c = Color(initialColor)
            val arr = FloatArray(3)
            android.graphics.Color.colorToHSV(
                android.graphics.Color.argb(255,
                    (c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt()), arr)
            arr[0]
        } else 210f)
    }
    val presets = listOf(0xFFE0526E, 0xFFEA7A26, 0xFFCA9C10, 0xFF23A866, 0xFF00897B,
        0xFF3B6CA8, 0xFF8654D4, 0xFFB0578D, 0xFF6D4C41, 0xFF546E7A)
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text("Edit card") },
        text = {
            Column {
                OutlinedTextField(value = title, onValueChange = { title = it },
                    singleLine = true, label = { Text("Title") },
                    modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(12.dp))
                Text("Colour", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                // Preset swatches (two rows of five), plus optional Default.
                presets.chunked(5).forEach { rowColors ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        rowColors.forEach { c ->
                            val selected = color == c
                            Box(Modifier.size(36.dp).clip(RoundedCornerShape(50))
                                .background(Color(c))
                                .then(if (selected) Modifier.border(
                                    3.dp, MaterialTheme.colorScheme.onSurface,
                                    RoundedCornerShape(50)) else Modifier)
                                .clickable { color = c })
                        }
                    }
                }
                if (allowDefault) {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 4.dp)
                            .clip(RoundedCornerShape(50))
                            .clickable { color = 0L }
                            .padding(horizontal = 8.dp, vertical = 4.dp)) {
                        Box(Modifier.size(20.dp).clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .then(if (color == 0L) Modifier.border(
                                2.dp, MaterialTheme.colorScheme.onSurface,
                                RoundedCornerShape(50)) else Modifier))
                        Spacer(Modifier.width(8.dp))
                        Text("Default (no colour)", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Spacer(Modifier.height(10.dp))
                // Custom colour: hue slider with live swatch.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Custom", style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.size(24.dp).clip(RoundedCornerShape(50))
                        .background(Color.hsv(hue, 0.62f, 0.82f)))
                }
                androidx.compose.material3.Slider(
                    value = hue,
                    onValueChange = { h ->
                        hue = h
                        val c = Color.hsv(h, 0.62f, 0.82f)
                        color = (0xFF000000L
                            or ((c.red * 255).toLong() shl 16)
                            or ((c.green * 255).toLong() shl 8)
                            or (c.blue * 255).toLong())
                    },
                    valueRange = 0f..360f)
            }
        },
        confirmButton = {
            Button(enabled = title.isNotBlank(),
                onClick = { onSave(title.trim(), color) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}
