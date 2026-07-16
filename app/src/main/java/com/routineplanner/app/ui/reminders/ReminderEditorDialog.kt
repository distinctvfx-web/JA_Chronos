package com.routineplanner.app.ui.reminders

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.routineplanner.app.data.OffsetUnit
import com.routineplanner.app.data.ReminderOffset
import com.routineplanner.app.data.entity.BigReminder
import com.routineplanner.app.data.entity.TagEntity
import com.routineplanner.app.ui.common.DatePickerPopup
import com.routineplanner.app.ui.common.Stepper
import com.routineplanner.app.ui.common.TagPickerRow
import com.routineplanner.app.util.DateUtil

private val RECUR_OPTIONS = listOf(0 to "One-off", 1 to "Monthly", 3 to "Quarterly",
    6 to "Six monthly", 12 to "Yearly")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderEditorDialog(
    initial: BigReminder?,
    tags: List<TagEntity>,
    onDismiss: () -> Unit,
    onSave: (BigReminder) -> Unit,
    onDelete: (BigReminder) -> Unit
) {
    var title by remember { mutableStateOf(initial?.title ?: "") }
    var costText by remember { mutableStateOf(initial?.cost?.let { "%.2f".format(it) } ?: "") }
    var tagId by remember { mutableStateOf(initial?.tagId ?: tags.firstOrNull()?.id) }
    var notes by remember { mutableStateOf(initial?.notes ?: "") }
    var recurrenceMonths by remember { mutableStateOf(initial?.recurrenceMonths ?: 0) }
    var dueDate by remember { mutableStateOf(initial?.dueDate ?: DateUtil.todayIso()) }
    var offsets by remember { mutableStateOf(ReminderOffset.parseList(initial?.reminderOffsets ?: "7:DAY")) }
    var showDatePicker by remember { mutableStateOf(false) }
    var recurExpanded by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp) {
            Column(Modifier.padding(18.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (initial == null) "New reminder" else "Edit reminder",
                    style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(value = title, onValueChange = { title = it },
                    label = { Text("Title (e.g. Car WoF)") }, singleLine = true, modifier = Modifier.fillMaxWidth())

                // Date — click the field to open picker (no separate button)
                OutlinedTextField(value = DateUtil.prettyDate(dueDate), onValueChange = {},
                    readOnly = true, label = { Text("Due date") },
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = { TextButton(onClick = { showDatePicker = true }) { Text("Change") } })

                OutlinedTextField(value = costText,
                    onValueChange = { costText = it.filter { c -> c.isDigit() || c == '.' } },
                    label = { Text("Cost (optional)") }, leadingIcon = { Text("$") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true, modifier = Modifier.fillMaxWidth())

                Text("Tag", style = MaterialTheme.typography.labelLarge)
                TagPickerRow(tags = tags, selectedId = tagId, onSelect = { tagId = it }, onAdd = {})

                Text("Repeats", style = MaterialTheme.typography.labelLarge)
                ExposedDropdownMenuBox(expanded = recurExpanded, onExpandedChange = { recurExpanded = it }) {
                    OutlinedTextField(
                        value = RECUR_OPTIONS.firstOrNull { it.first == recurrenceMonths }?.second ?: "One-off",
                        onValueChange = {}, readOnly = true,
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = recurExpanded) },
                        modifier = Modifier.menuAnchor().fillMaxWidth())
                    ExposedDropdownMenu(expanded = recurExpanded, onDismissRequest = { recurExpanded = false }) {
                        RECUR_OPTIONS.forEach { (m, label) ->
                            DropdownMenuItem(text = { Text(label) }, onClick = { recurrenceMonths = m; recurExpanded = false })
                        }
                    }
                }

                // Reminders — borderless labeled group, consistent with the
                // compacted routine editor.
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("REMINDERS", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f))
                        if (offsets.size < 3) {
                            FilledTonalIconButton(onClick = {
                                offsets = (offsets + ReminderOffset(1, OffsetUnit.DAY)).take(3)
                            }, modifier = Modifier.size(32.dp)) { Text("+") }
                        }
                    }
                    if (offsets.isEmpty()) {
                        Text("No reminders", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    offsets.forEachIndexed { i, off ->
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Stepper(off.value, 1, 60) { v ->
                                offsets = offsets.toMutableList().also { it[i] = off.copy(value = v) }
                            }
                            var uExpanded by remember { mutableStateOf(false) }
                            ExposedDropdownMenuBox(expanded = uExpanded, onExpandedChange = { uExpanded = it }) {
                                OutlinedTextField(value = off.unit.label, onValueChange = {}, readOnly = true,
                                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = uExpanded) },
                                    modifier = Modifier.menuAnchor().width(110.dp))
                                ExposedDropdownMenu(expanded = uExpanded, onDismissRequest = { uExpanded = false }) {
                                    OffsetUnit.entries.forEach { unit ->
                                        DropdownMenuItem(text = { Text(unit.label) }, onClick = {
                                            offsets = offsets.toMutableList().also { it[i] = off.copy(unit = unit) }
                                            uExpanded = false
                                        })
                                    }
                                }
                            }
                            Text("before", style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.weight(1f))
                            FilledTonalIconButton(onClick = {
                                offsets = offsets.toMutableList().also { it.removeAt(i) }
                            }, modifier = Modifier.size(32.dp)) { Text("−") }
                        }
                    }
                }

                OutlinedTextField(value = notes, onValueChange = { notes = it },
                    label = { Text("Notes (optional)") }, modifier = Modifier.fillMaxWidth())

                Row {
                    if (initial != null) TextButton(onClick = { onDelete(initial) }) {
                        Text("Delete", color = MaterialTheme.colorScheme.error) }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Button(enabled = title.isNotBlank(), onClick = {
                        onSave((initial ?: BigReminder(title = "", dueDate = dueDate)).copy(
                            title = title.trim(), dueDate = dueDate, cost = costText.toDoubleOrNull(),
                            tagId = tagId, notes = notes, recurrenceMonths = recurrenceMonths,
                            reminderOffsets = ReminderOffset.encodeList(offsets), notifiedKey = ""))
                    }) { Text("Save") }
                }
            }
        }
    }

    if (showDatePicker) DatePickerPopup(initialIso = dueDate,
        onPick = { dueDate = it; showDatePicker = false }, onDismiss = { showDatePicker = false })
}
