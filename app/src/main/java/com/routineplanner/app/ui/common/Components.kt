package com.routineplanner.app.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Add
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.routineplanner.app.data.entity.TagEntity

/** Pill showing a tag label in its color. Selected = filled; unselected = a
 *  soft tinted fill with a hairline border, which reads cleaner than a bare
 *  outline. */
@Composable
fun TagChip(label: String, color: Color, selected: Boolean = true, onClick: (() -> Unit)? = null) {
    val mod = Modifier
        .clip(RoundedCornerShape(50))
        .background(if (selected) color else color.copy(alpha = 0.12f))
        .border(1.dp, color.copy(alpha = if (selected) 1f else 0.45f), RoundedCornerShape(50))
        .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
        .padding(horizontal = 13.dp, vertical = 6.dp)
    Box(mod, contentAlignment = Alignment.Center) {
        Text(label, style = MaterialTheme.typography.labelLarge,
            color = if (selected) Color.White else color)
    }
}

/** Tag picker: dropdown to select + removable chip, plus a trailing "+" to add
 *  a new tag (via [onAdd]). Scales cleanly to many tags. */
@Composable
fun TagPickerRow(
    tags: List<TagEntity>,
    selectedId: Long?,
    onSelect: (Long?) -> Unit,
    modifier: Modifier = Modifier,
    onAdd: (() -> Unit)? = null
) {
    // Dropdown picker + removable chip — scales to many tags (the old horizontal
    // scroller became unusable once grocery section tags piled up).
    var menu by remember { mutableStateOf(false) }
    val selected = tags.firstOrNull { it.id == selectedId }
    // Grocery aisle tags are managed by auto-categorise on shopping tabs; keep
    // them out of manual pickers so they don't contaminate normal tag lists.
    // (A grocery tag already set still renders as the selected chip above.)
    val pickable = tags.filter {
        com.routineplanner.app.data.AutoCategorize.groceryRank(it.label) >= 900
    }
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (selected != null) {
            Row(Modifier.clip(RoundedCornerShape(50))
                .background(Color(selected.colorArgb).copy(alpha = 0.2f))
                .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(RoundedCornerShape(50)).background(Color(selected.colorArgb)))
                Spacer(Modifier.width(8.dp))
                Text(selected.label, style = MaterialTheme.typography.labelLarge,
                    color = Color(selected.colorArgb))
                Spacer(Modifier.width(4.dp))
                Icon(Icons.Default.Close, "Remove tag",
                    modifier = Modifier.size(18.dp).clip(RoundedCornerShape(50))
                        .clickable { onSelect(null) }.padding(2.dp),
                    tint = Color(selected.colorArgb))
            }
        }
        Box {
            OutlinedButton(onClick = { menu = true },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                Text(if (selected == null) "Select tag" else "Change",
                    style = MaterialTheme.typography.labelLarge)
                Icon(Icons.Default.ArrowDropDown, null,
                    modifier = Modifier.size(18.dp))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false },
                modifier = Modifier.heightIn(max = 360.dp)) {
                DropdownMenuItem(text = { Text("No tag") },
                    onClick = { onSelect(null); menu = false })
                pickable.forEach { t ->
                    DropdownMenuItem(
                        text = { Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(12.dp).clip(RoundedCornerShape(50)).background(Color(t.colorArgb)))
                            Spacer(Modifier.width(8.dp)); Text(t.label) } },
                        onClick = { onSelect(t.id); menu = false })
                }
            }
        }
        // Trailing "+" to create a new tag, if a handler was supplied.
        if (onAdd != null) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(50))
                .border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(50))
                .clickable { onAdd() }, contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Add, "Add tag", tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** Countdown color: green far out → red near/overdue. */
fun countdownColor(daysUntil: Long?): Color {
    if (daysUntil == null) return Color(0xFF8A8A85)
    return when {
        daysUntil <= 0 -> Color(0xFFD32F2F)
        daysUntil <= 1 -> Color(0xFFE53935)
        daysUntil <= 3 -> Color(0xFFF4511E)
        daysUntil <= 7 -> Color(0xFFFB8C00)
        daysUntil <= 14 -> Color(0xFFF9A825)
        daysUntil <= 30 -> Color(0xFF7CB342)
        else -> Color(0xFF2E9E5B)
    }
}

fun countdownLabel(daysUntil: Long?): String = when {
    daysUntil == null -> "—"
    daysUntil < 0 -> "${-daysUntil}d overdue"
    daysUntil == 0L -> "Today"
    daysUntil == 1L -> "1 day to go"
    else -> "$daysUntil days to go"
}
