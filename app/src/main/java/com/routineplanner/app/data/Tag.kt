package com.routineplanner.app.data

import androidx.compose.ui.graphics.Color
import com.routineplanner.app.data.entity.TagEntity

/**
 * Default tags seeded on first run. After that, tags live in the `tags` table
 * and are fully user-manageable (add/rename/recolor) from Settings.
 *
 * Cardio (green), Strength (orange) and Meals (yellow) are the planner category
 * colors. They default to these colors but remain user-editable; Settings shows
 * them as the "reserved" planner colors.
 */
object DefaultTags {
    val seed: List<TagEntity> = listOf(
        TagEntity(label = "Cardio", colorArgb = 0xFF23A866, sortOrder = 0, builtIn = true),   // green
        TagEntity(label = "Strength", colorArgb = 0xFFEA7A26, sortOrder = 1, builtIn = true), // orange
        TagEntity(label = "Meals", colorArgb = 0xFFCA9C10, sortOrder = 2, builtIn = true),    // yellow
        TagEntity(label = "Health", colorArgb = 0xFF1AA3AA, sortOrder = 3, builtIn = true),
        TagEntity(label = "Work", colorArgb = 0xFF3F72D6, sortOrder = 4, builtIn = true),
        TagEntity(label = "Social", colorArgb = 0xFF8654D4, sortOrder = 5, builtIn = true),
        TagEntity(label = "Chores", colorArgb = 0xFF00838F, sortOrder = 6, builtIn = true),   // deep cyan
        TagEntity(label = "Personal", colorArgb = 0xFFE25060, sortOrder = 7, builtIn = true),
        TagEntity(label = "House", colorArgb = 0xFF00897B, sortOrder = 8, builtIn = true),
        TagEntity(label = "Car", colorArgb = 0xFF5E6BC0, sortOrder = 9, builtIn = true),
        TagEntity(label = "Bills", colorArgb = 0xFFB23C58, sortOrder = 10, builtIn = true),
        TagEntity(label = "Finance", colorArgb = 0xFF2E7D32, sortOrder = 11, builtIn = true),
        TagEntity(label = "Errands", colorArgb = 0xFFD4761A, sortOrder = 12, builtIn = true), // burnt orange
        TagEntity(label = "Hobbies", colorArgb = 0xFFB0578D, sortOrder = 13, builtIn = true),  // magenta
    )

    // Stable label references used by planner-sync to find seeded tags.
    const val CARDIO = "Cardio"
    const val STRENGTH = "Strength"
    const val MEALS = "Meals"
    const val PERSONAL = "Personal"

    // Reserved planner colors (defaults; user may override per tag).
    const val CARDIO_COLOR = 0xFF23A866
    const val STRENGTH_COLOR = 0xFFEA7A26
    const val MEALS_COLOR = 0xFFCA9C10
}

/** A neutral fallback color when an item has no tag. */
val NoTagColor = Color(0xFF8A8A85)

fun Long.toColor(): Color = Color(this)
