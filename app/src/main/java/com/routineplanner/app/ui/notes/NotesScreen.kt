package com.routineplanner.app.ui.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.routineplanner.app.data.entity.NoteEntity
import com.routineplanner.app.ui.PlannerViewModel

/**
 * Notes page (Google Keep style): a two-column grid of note cards. Tap a card to
 * open the full-screen editor; the "+" creates a new note. Notes hold free-form
 * long text (lists, lyrics, etc.).
 */


@Composable
internal fun NoteEditor(
    note: NoteEntity,
    onClose: () -> Unit,
    onSave: (NoteEntity) -> Unit,
    onDelete: (NoteEntity) -> Unit
) {
    var title by remember { mutableStateOf(note.title) }
    var body by remember { mutableStateOf(note.body) }
    // Full-screen editor as a dialog filling the window.
    Dialog(onDismissRequest = { onSave(note.copy(title = title, body = body)) },
        properties = androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            // imePadding lifts the editor above the keyboard so the line you're
            // typing (and text below it) stays visible instead of being hidden.
            Column(Modifier.fillMaxSize().imePadding()) {
                // Top bar.
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { onSave(note.copy(title = title, body = body)) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { onDelete(note) }) {
                        Icon(Icons.Default.Delete, "Delete note")
                    }
                }
                Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                    BasicTextField(
                        value = title, onValueChange = { title = it },
                        textStyle = MaterialTheme.typography.headlineSmall.copy(
                            color = MaterialTheme.colorScheme.onBackground,
                            fontWeight = FontWeight.SemiBold),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                    ) { inner ->
                        if (title.isEmpty()) Text("Title", style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        inner()
                    }
                    BasicTextField(
                        value = body, onValueChange = { body = it },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onBackground),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxSize()
                    ) { inner ->
                        if (body.isEmpty()) Text("Start typing…", style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        inner()
                    }
                }
            }
        }
    }
}
