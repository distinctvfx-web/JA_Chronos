package com.routineplanner.app.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.routineplanner.app.data.entity.TagEntity

private val PALETTE = listOf(
    0xFF23A866, 0xFFEA7A26, 0xFF3F72D6, 0xFF8654D4, 0xFFCA9C10,
    0xFF1AA3AA, 0xFFE25060, 0xFF6A52D8, 0xFFD32F2F, 0xFF00897B,
    0xFF5E35B1, 0xFF43A047, 0xFFEF6C00, 0xFF3949AB, 0xFFC2185B
)

@Composable
fun TagAddDialog(
    existing: TagEntity? = null,
    onDismiss: () -> Unit,
    onSave: (TagEntity) -> Unit,
    onDelete: ((TagEntity) -> Unit)? = null
) {
    var label by remember { mutableStateOf(existing?.label ?: "") }
    var color by remember { mutableStateOf(existing?.colorArgb ?: PALETTE.first()) }
    var customOpen by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(if (existing == null) "New tag" else "Edit tag",
                    style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(value = label, onValueChange = { label = it },
                    label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Color", style = MaterialTheme.typography.labelLarge)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PALETTE.chunked(5).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { argb ->
                                val sel = argb == color
                                Box(Modifier.size(40.dp).clip(CircleShape).background(Color(argb))
                                    .border(if (sel) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                    .clickable { color = argb; customOpen = false })
                            }
                        }
                    }
                }
                TextButton(onClick = { customOpen = !customOpen }) {
                    Text(if (customOpen) "Hide custom color" else "Custom color…")
                }
                if (customOpen) {
                    // RGB sliders with live preview.
                    val r = (color shr 16 and 0xFF).toInt()
                    val g = (color shr 8 and 0xFF).toInt()
                    val b = (color and 0xFF).toInt()
                    fun compose(rr: Int, gg: Int, bb: Int): Long =
                        0xFF000000L or (rr.toLong() shl 16) or (gg.toLong() shl 8) or bb.toLong()
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(48.dp).clip(CircleShape).background(Color(color))
                            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
                        Column(Modifier.weight(1f)) {
                            ColorSlider("R", r) { color = compose(it, g, b) }
                            ColorSlider("G", g) { color = compose(r, it, b) }
                            ColorSlider("B", b) { color = compose(r, g, it) }
                        }
                    }
                }
                Row {
                    if (existing != null && onDelete != null) {
                        TextButton(onClick = { onDelete(existing) }) {
                            Text("Delete", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Button(enabled = label.isNotBlank(), onClick = {
                        onSave((existing ?: TagEntity(label = "", colorArgb = color))
                            .copy(label = label.trim(), colorArgb = color))
                    }) { Text("Save") }
                }
            }
        }
    }
}

@Composable
private fun ColorSlider(label: String, value: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(16.dp))
        Slider(value = value.toFloat(), onValueChange = { onChange(it.toInt().coerceIn(0, 255)) },
            valueRange = 0f..255f, modifier = Modifier.weight(1f))
        Text("$value", style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(28.dp))
    }
}
