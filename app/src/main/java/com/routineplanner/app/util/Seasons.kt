package com.routineplanner.app.util

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/**
 * Maps a month (1–12) to a seasonal accent color, fading smoothly between
 * seasons. Spring=green, Summer=yellow, Autumn=orange, Winter=blue. Hemisphere
 * shifts the calendar by six months.
 */
object Seasons {
    @Volatile var southern: Boolean = true

    private val spring = Color(0xFF4CAF50)
    private val summer = Color(0xFFF6C026)
    private val autumn = Color(0xFFE0792B)
    private val winter = Color(0xFF4A90D9)

    /** Continuous seasonal color for [month] (1–12). */
    fun colorFor(month: Int): Color {
        // Northern reference: Dec–Feb winter, Mar–May spring, Jun–Aug summer,
        // Sep–Nov autumn. Build a continuous phase where 0=mid-winter.
        val m = ((month - 1) % 12 + 12) % 12
        // Shift by 6 months for the southern hemisphere.
        val shifted = if (southern) (m + 6) % 12 else m
        // Phase 0..4 across the four seasons (winter→spring→summer→autumn→winter).
        // Center winter at month index 1 (January) for the northern reference.
        val phase = (((shifted - 1) + 12) % 12) / 3f   // 0..4
        val seasons = listOf(winter, spring, summer, autumn, winter)
        val i = phase.toInt().coerceIn(0, 3)
        val frac = phase - i
        return lerp(seasons[i], seasons[i + 1], frac)
    }
}
