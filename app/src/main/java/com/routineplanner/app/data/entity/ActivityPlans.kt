package com.routineplanner.app.data.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Planner entities — now PER WEEK. Each cardio/strength config is keyed by
 * [weekStart] (ISO Monday) + [dayIndex] (0=Mon..6=Sun). Scrolling to a new week
 * in the planner shows a blank slate for that week while prior weeks stay saved.
 * Presets are applied to one specific week.
 *
 * Meals are three kinds per week (keyed by weekStart + kind), per-day names.
 */

@Entity(tableName = "cardio_plan")
data class CardioPlan(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val weekStart: String = "",              // ISO yyyy-MM-dd (Monday)
    val dayIndex: Int = 0,                   // 0=Mon .. 6=Sun
    val machine: String = "Run",
    val measureByDistance: Boolean = true,
    val distanceKm: Float = 5f,
    val durationMinutes: Int = 30,
    val intensity: String = "Easy",
    val section: String = "MORNING",
    val enabled: Boolean = false
)

@Entity(tableName = "strength_plan")
data class StrengthPlan(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val weekStart: String = "",
    val dayIndex: Int = 0,
    val workout: String = "Full Body",
    val section: String = "EVENING",
    val enabled: Boolean = false
)

@Entity(tableName = "meal_plan")
data class MealPlan(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val weekStart: String = "",
    val kind: String = "COOK_DINNER",
    val dayNames: String = "",               // DayNames codec, 7 entries
    val section: String = "EVENING",         // default/fallback section
    val daySections: String = "",            // optional per-day section names, DayNames codec
    val enabled: Boolean = true
)

enum class MealKind(val label: String, val defaultSection: String) {
    BREAKFAST_PREP("Breakfast Prep", "MORNING"),
    LUNCH_PREP("Lunch Prep", "MORNING"),
    COOK_DINNER("Cook Dinner", "EVENING");
    companion object {
        fun fromName(n: String): MealKind = entries.firstOrNull { it.name == n } ?: COOK_DINNER
    }
}

/** Length-prefixed codec for 7 per-day strings (robust to any character). */
object DayNames {
    fun decode(encoded: String): List<String> {
        val out = ArrayList<String>(7)
        var i = 0
        while (i < encoded.length && out.size < 7) {
            val colon = encoded.indexOf(':', i)
            if (colon < 0) break
            val len = encoded.substring(i, colon).toIntOrNull() ?: break
            val start = colon + 1
            val end = (start + len).coerceAtMost(encoded.length)
            out.add(encoded.substring(start, end))
            i = end
        }
        while (out.size < 7) out.add("")
        return out
    }
    fun encode(names: List<String>): String {
        val padded = (names + List(7) { "" }).take(7)
        return buildString { padded.forEach { append(it.length).append(':').append(it) } }
    }
    fun nameFor(encoded: String, dayIndex: Int): String =
        decode(encoded).getOrNull(dayIndex).orEmpty()
}
