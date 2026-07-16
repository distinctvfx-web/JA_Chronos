package com.routineplanner.app.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/**
 * Google/iOS-style rubber-band horizontal dragging for content that should NOT
 * page (Routine/Planner, which use horizontal swipes for day/week navigation).
 * The content follows the finger with increasing resistance, then springs back
 * to center on release. Crossing [thresholdPx] fires [onCommitLeft] /
 * [onCommitRight] once per gesture so navigation triggers while the spring
 * animates home.
 */
fun Modifier.rubberBandNav(
    thresholdPx: Float = 90f,
    maxStretchPx: Float = 160f,
    onCommitLeft: () -> Unit,
    onCommitRight: () -> Unit
): Modifier = composed {
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    var committed by remember { mutableStateOf(false) }

    this
        .graphicsLayer { translationX = offset.value }
        .pointerInput(Unit) {
            detectHorizontalDragGestures(
                onDragStart = { committed = false },
                onDragEnd = {
                    scope.launch {
                        offset.animateTo(0f, spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMedium))
                    }
                },
                onDragCancel = {
                    scope.launch { offset.animateTo(0f, spring(stiffness = Spring.StiffnessMedium)) }
                },
                onHorizontalDrag = { change, dragAmount ->
                    change.consume()
                    val raw = offset.value + dragAmount
                    val resisted = rubberBand(raw, maxStretchPx)
                    scope.launch { offset.snapTo(resisted) }
                    if (!committed && abs(offset.value) >= thresholdPx) {
                        committed = true
                        if (offset.value < 0) onCommitLeft() else onCommitRight()
                    }
                }
            )
        }
}

/** Smooth capped rubber-band curve, matching iOS/Material overscroll feel. */
private fun rubberBand(raw: Float, limit: Float): Float {
    val s = sign(raw)
    val x = abs(raw)
    val pulled = limit * (1f - 1f / (x / limit + 1f))
    return s * pulled
}
