package com.routineplanner.app.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlin.math.roundToInt

/**
 * A simple RGB color picker dialog with a live preview. Returns an opaque ARGB
 * Long via [onPick]. Lightweight (three sliders) — no external dependency.
 */
@Composable
fun ColorPickerDialog(
    initial: Color,
    onDismiss: () -> Unit,
    onPick: (Long) -> Unit
) {
    var r by remember { mutableStateOf((initial.red * 255f)) }
    var g by remember { mutableStateOf((initial.green * 255f)) }
    var b by remember { mutableStateOf((initial.blue * 255f)) }
    val preview = Color(r.roundToInt(), g.roundToInt(), b.roundToInt())

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp) {
            Column(Modifier.padding(20.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                Text("Custom color", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(preview)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp)))
                    Spacer(Modifier.width(12.dp))
                    val hex = "#%02X%02X%02X".format(r.roundToInt(), g.roundToInt(), b.roundToInt())
                    Text(hex, style = MaterialTheme.typography.bodyLarge)
                }
                ColorSlider("R", r, Color(0xFFE53935)) { r = it }
                ColorSlider("G", g, Color(0xFF43A047)) { g = it }
                ColorSlider("B", b, Color(0xFF1366E0)) { b = it }
                Row(Modifier.fillMaxWidth(),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = {
                        val argb = (0xFFL shl 24) or
                            (r.roundToInt().toLong() shl 16) or
                            (g.roundToInt().toLong() shl 8) or
                            b.roundToInt().toLong()
                        onPick(argb)
                    }) { Text("Use color", fontWeight = FontWeight.SemiBold) }
                }
            }
        }
    }
}

@Composable
private fun ColorSlider(label: String, value: Float, tint: Color, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.width(18.dp), color = tint, fontWeight = FontWeight.Bold)
        Slider(
            value = value, onValueChange = onChange, valueRange = 0f..255f,
            colors = SliderDefaults.colors(thumbColor = tint, activeTrackColor = tint),
            modifier = Modifier.weight(1f)
        )
        Text(value.roundToInt().toString(), style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.width(32.dp))
    }
}
