package com.routineplanner.app.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.routineplanner.app.util.TimeUtil
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * A single scrollable wheel: shows [values], snaps the centered row, and reports
 * the selected index. Three rows tall; centered row is bold/full-opacity.
 */
@Composable
fun <T> WheelColumn(
    values: List<T>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
    label: (T) -> String
) {
    val rowHeight = 44.dp
    val state = rememberLazyListState(initialFirstVisibleItemIndex = selectedIndex)
    val fling = rememberSnapFlingBehavior(lazyListState = state)

    // Report the centered item (firstVisibleItemIndex, since we pad by one row).
    LaunchedEffect(state) {
        snapshotFlow { state.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { idx -> onSelected(idx.coerceIn(0, values.lastIndex)) }
    }
    // Keep external selection in sync if changed programmatically.
    LaunchedEffect(selectedIndex) {
        if (selectedIndex != state.firstVisibleItemIndex) state.scrollToItem(selectedIndex)
    }

    Box(modifier.height(rowHeight * 3), contentAlignment = Alignment.Center) {
        // center highlight band
        Box(Modifier.fillMaxWidth().height(rowHeight).clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant))
        LazyColumn(
            state = state,
            flingBehavior = fling,
            modifier = Modifier.fillMaxWidth().height(rowHeight * 3)
        ) {
            item { Spacer(Modifier.height(rowHeight)) }   // top pad
            itemsCount(values.size) { i ->
                val centered = i == state.firstVisibleItemIndex
                Box(Modifier.fillMaxWidth().height(rowHeight), contentAlignment = Alignment.Center) {
                    Text(label(values[i]), textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (centered) FontWeight.Bold else FontWeight.Normal,
                        color = if (centered) MaterialTheme.colorScheme.onSurface
                                else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item { Spacer(Modifier.height(rowHeight)) }   // bottom pad
        }
    }
}

// tiny helper so we don't need the lazy items import here
private fun androidx.compose.foundation.lazy.LazyListScope.itemsCount(
    count: Int, content: @Composable (Int) -> Unit
) = items(count) { content(it) }

/** Google-style time picker: hour + minute wheels (+ AM/PM). Returns minutes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeWheelDialog(
    initialMinute: Int,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val initH = (initialMinute / 60).coerceIn(0, 23)
    val initM = initialMinute % 60
    var hour by remember { mutableStateOf(initH % 12) }      // 0..11 -> 12,1..11
    var minute by remember { mutableStateOf(initM) }
    var pm by remember { mutableStateOf(initH >= 12) }

    val hours = (0..11).map { if (it == 0) 12 else it }
    val minutes = (0..59)

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Select time", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WheelColumn(hours, hour, { hour = it }, Modifier.width(72.dp)) { "$it" }
                    Text(":", style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.padding(horizontal = 4.dp))
                    WheelColumn(minutes.toList(), minute, { minute = it }, Modifier.width(72.dp)) { "%02d".format(it) }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        AmPmButton("AM", !pm) { pm = false }
                        Spacer(Modifier.height(6.dp))
                        AmPmButton("PM", pm) { pm = true }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row {
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Button(onClick = {
                        val h12 = hours[hour]                 // 12,1..11
                        val base = if (h12 == 12) 0 else h12   // 12 -> 0
                        val h24 = if (pm) base + 12 else base
                        onConfirm((h24 * 60 + minute).coerceIn(0, 1439))
                    }) { Text("OK") }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AmPmButton(text: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
    ) {
        Text(text, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge)
    }
}

/** Common durations in minutes for the length picker. */
val LENGTH_OPTIONS = listOf(5, 10, 15, 20, 30, 45, 60, 75, 90, 105, 120,
    150, 180, 210, 240, 300, 360, 480, 600, 720, 1440)

fun lengthLabel(min: Int): String = when {
    min < 60 -> "$min min"
    min % 60 == 0 -> "${min / 60} hr"
    else -> "${min / 60} hr ${min % 60} min"
}

@Composable
fun LengthWheelDialog(initialMinutes: Int, onConfirm: (Int) -> Unit, onDismiss: () -> Unit) {
    val idx = LENGTH_OPTIONS.indexOf(initialMinutes).let { if (it < 0) 4 else it }
    var sel by remember { mutableStateOf(idx) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Length", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(12.dp))
                WheelColumn(LENGTH_OPTIONS, sel, { sel = it }, Modifier.width(160.dp)) { lengthLabel(it) }
                Spacer(Modifier.height(12.dp))
                Row {
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Button(onClick = { onConfirm(LENGTH_OPTIONS[sel]) }) { Text("OK") }
                }
            }
        }
    }
}
