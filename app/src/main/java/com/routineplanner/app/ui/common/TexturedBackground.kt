package com.routineplanner.app.ui.common

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * A gentle "paper grain" texture for backgrounds: the base color plus a very
 * faint grid of dots. It's drawn programmatically (no image asset, no extra
 * memory) and reads as a subtle texture rather than a flat fill. The dot layer
 * is cached implicitly by Compose since it only depends on size + colors.
 *
 * Kept extremely low-contrast so it never competes with content — on light
 * backgrounds the dots are slightly darker; tune via [alpha].
 */
@Composable
fun Modifier.texturedBackground(
    base: Color,
    dot: Color,
    enabled: Boolean = true,
    alpha: Float = 0.05f,
    spacing: androidx.compose.ui.unit.Dp = 22.dp
): Modifier = this
    .background(base)
    .drawBehind {
        if (!enabled) return@drawBehind
        val step = spacing.toPx()
        val r = 1.1f
        val c = dot.copy(alpha = alpha)
        var y = step / 2f
        var row = 0
        while (y < size.height) {
            // Offset every other row for a woven, less mechanical look.
            val xStart = if (row % 2 == 0) step / 2f else step
            var x = xStart
            while (x < size.width) {
                drawCircle(color = c, radius = r, center = Offset(x, y))
                x += step
            }
            y += step
            row++
        }
    }
