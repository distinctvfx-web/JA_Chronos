package com.routineplanner.app.ui.todo

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

/**
 * Minimal long-press drag-to-reorder for a vertical list, without external
 * libraries. Tracks the dragged item's accumulated Y offset and recomputes a
 * target index against neighbouring item bounds in the LazyListState. On drop,
 * [onReordered] is called with the final ordering of stable keys.
 *
 * Designed for modest lists (a to-do list), where O(n) bound scans are fine.
 */
@Composable
fun <T> ReorderableColumn(
    items: List<T>,
    keyOf: (T) -> Any,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPaddingBottom: Int = 96,
    onReordered: (List<Any>) -> Unit,
    /** Optional trailing content (e.g. a "Completed" section) appended after the
     *  reorderable items — scrolls as part of the same list. */
    footer: (androidx.compose.foundation.lazy.LazyListScope.() -> Unit)? = null,
    row: @Composable (item: T, isDragging: Boolean, dragModifier: Modifier) -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    var draggingKey by remember { mutableStateOf<Any?>(null) }
    // Finger-anchored drag model: the row's VISUAL position is always
    // (anchor + accumulated finger movement), independent of when the list
    // remeasures after a swap. The previous model accumulated per-swap offset
    // compensations that *predicted* the post-remeasure layout; drag events
    // arriving before remeasure saw stale offsets → the row popped one slot
    // back and the swap reversed, oscillating until release.
    var dragAnchorY by remember { mutableFloatStateOf(0f) }   // row offset at pickup
    var accumDrag by remember { mutableFloatStateOf(0f) }     // finger delta since pickup
    var dragOffsetY by remember { mutableFloatStateOf(0f) }   // translationY = anchor+accum-currentOffset
    var fingerViewportY by remember { mutableFloatStateOf(0f) }
    // Working copy of the order. NOT keyed on `items`: an emission arriving
    // mid-drag (e.g. the delayed tick-commit) or in the drop→persist window used
    // to reset this to a stale sequence, visibly jumbling the list. Syncing is
    // handled by the guarded effect below instead.
    var order by remember { mutableStateOf(items.map(keyOf)) }
    // True from drop until the persisted order round-trips back to us.
    var pendingReorder by remember { mutableStateOf(false) }
    // Bumped on drag-cancel to force a resync from `items` (the pointerInput
    // closure captures a stale `items`, so it can't revert the order itself).
    var resyncTick by remember { mutableIntStateOf(0) }
    // Carries the pixels to scroll from the frame callback out to the suspending
    // scrollBy (which can't be called inside withFrameNanos).
    var scrollRequest by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(items, resyncTick) {
        val incoming = items.map(keyOf)
        val sameSet = incoming.toSet() == order.toSet()
        when {
            // Mid-drag: never re-sequence under the finger; merge additions and
            // removals only, preserving the in-progress local order.
            draggingKey != null -> if (!sameSet) {
                val incomingSet = incoming.toSet()
                // The row under the finger was DELETED (swiped away by an undo, or
                // removed on another surface). Abandon the drag — otherwise
                // draggingKey pointed at a row that no longer exists, retarget()
                // found nothing, and the gesture hung until the finger lifted.
                if (draggingKey !in incomingSet) {
                    draggingKey = null
                    accumDrag = 0f
                    dragOffsetY = 0f
                }
                val kept = order.filter { it in incomingSet }
                order = kept + incoming.filter { it !in kept.toSet() }
            }
            // Post-drop: ignore stale same-set emissions until our persisted
            // sequence round-trips (or content genuinely changed).
            pendingReorder -> when {
                incoming == order -> pendingReorder = false
                !sameSet -> { order = incoming; pendingReorder = false }
                // else: stale pre-persist emission → keep local order.
            }
            else -> order = incoming
        }
    }

    val byKey = remember(items) { items.associateBy(keyOf) }
    val ordered = order.mapNotNull { byKey[it] }

    // Recomputes translation from the finger anchor and, if the row's center has
    // crossed the midpoint of the NEAREST neighbour, moves it one slot. Called on
    // every drag event AND every frame of the auto-scroll loop, so the slot keeps
    // following the finger even while the list scrolls under a stationary finger
    // (which also stops the row's slot from scrolling out of composition).
    fun retarget() {
        val key = draggingKey ?: return
        val info = state.layoutInfo
        val dragged = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return
        // Clamp the anchored position to the viewport. Without this, dragging
        // hard past the top banked a large offscreen offset in accumDrag: the row
        // rendered above the viewport (couldn't settle), and reversing had to
        // "pay back" the banked distance all at once (the too-fast ride down).
        val half = dragged.size / 2f
        val minDesired = info.viewportStartOffset + half
        val maxDesired = info.viewportEndOffset - half
        // Clamp ONLY the rendered position, keeping the raw overshoot banked in
        // accumDrag — so after pinning at the top, the row stays put until the
        // finger physically travels back to it ("waits for the finger"), then
        // follows 1:1. (Capped at one viewport of overshoot so an extreme fling
        // doesn't take metres of travel to unwind.)
        val overshootCap = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
        val raw = dragAnchorY + accumDrag + half
        if (raw < minDesired - overshootCap) accumDrag += (minDesired - overshootCap - raw)
        else if (raw > maxDesired + overshootCap) accumDrag -= (raw - maxDesired - overshootCap)
        val desired = (dragAnchorY + accumDrag + half).coerceIn(minDesired, maxDesired)
        dragOffsetY = desired - half - dragged.offset
        fingerViewportY = desired
        // Pinned hard against an edge → claim the first/last slot outright. The
        // clamp caps the centre exactly AT the edge item's midpoint, so the
        // midpoint-crossing test below could never quite reach slot 0.
        if (raw < minDesired && dragged.index > 0 &&
            !state.canScrollBackward) {
            val cur = order.toMutableList()
            cur.add(0, cur.removeAt(cur.indexOf(key)))
            if (cur != order) { order = cur
                runCatching { state.requestScrollToItem(
                    state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset) } }
            return
        }
        val cur = order.toMutableList()
        val from = cur.indexOf(key)
        if (from < 0) return
        val target = info.visibleItemsInfo
            .filter { other ->
                other.key != key && run {
                    val mid = other.offset + other.size / 2f
                    if (other.index < dragged.index) fingerViewportY < mid else fingerViewportY > mid
                }
            }
            .minByOrNull { kotlin.math.abs((it.offset + it.size / 2f) - fingerViewportY) }
            ?: return
        val to = cur.indexOf(target.key)
        if (to in cur.indices && to != from) {
            cur.add(to, cur.removeAt(from))
            order = cur
            // No offset compensation: the anchored formula above self-corrects on
            // the next retarget (≤1 frame away) once the list has remeasured.
            //
            // EXCEPT when the FIRST item is involved: LazyColumn anchors its
            // scroll position to the first visible item, so moving item 0 makes
            // the anchor jump one row and the drag visually runs ~2× finger
            // speed. Re-anchor by INDEX (not key) to keep the viewport still.
            if (from == 0 || to == 0) {
                runCatching {
                    state.requestScrollToItem(
                        state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset)
                }
            }
        }
    }

    // Edge auto-scroll while dragging near the top/bottom of the viewport. The
    // loop also retargets every frame so translation stays finger-anchored while
    // content scrolls beneath a stationary finger.
    LaunchedEffect(draggingKey) {
        if (draggingKey == null) return@LaunchedEffect
        val edgePx = with(density) { 56.dp.toPx() }
        // Speed is now per SECOND, not "per frame": the loop used delay(16), which
        // is wall-clock and drifts against the actual refresh rate. On a 120Hz
        // panel it under-scrolled; when a frame ran long it lurched. Driving off
        // withFrameNanos and scaling by the real elapsed time makes the scroll rate
        // identical on every device and smooth when frames are uneven.
        val maxSpeedPxPerSec = with(density) { 16.dp.toPx() } * 60f
        fun ramp(t0: Float): Float { val t = t0.coerceIn(0f, 1f); return t * t * (3f - 2f * t) }

        var lastFrame = 0L
        while (draggingKey != null) {
            withFrameNanos { now ->
                val dt = if (lastFrame == 0L) 1f / 60f
                         else ((now - lastFrame) / 1_000_000_000f).coerceIn(0f, 1f / 20f)
                lastFrame = now

                val info = state.layoutInfo
                val top = info.viewportStartOffset.toFloat()
                val bottom = info.viewportEndOffset.toFloat()
                val y = fingerViewportY
                val speed = when {
                    y < top + edgePx -> -maxSpeedPxPerSec * ramp((top + edgePx - y) / edgePx)
                    y > bottom - edgePx -> maxSpeedPxPerSec * ramp((y - (bottom - edgePx)) / edgePx)
                    else -> 0f
                }
                if (speed != 0f) scrollRequest = speed * dt
            }
            // scrollBy must run outside withFrameNanos (it suspends).
            val req = scrollRequest
            if (req != 0f) {
                scrollRequest = 0f
                runCatching { state.scrollBy(req) }
            }
            retarget()
        }
    }

    LazyColumn(
        modifier = modifier,
        state = state,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = contentPaddingBottom.dp)
    ) {
        itemsIndexed(ordered, key = { _, item -> keyOf(item) },
            contentType = { _, _ -> "row" }) { index, item ->
            val key = keyOf(item)
            val isDragging = key == draggingKey

            // Short-press drag from the grip handle: starts immediately (no long
            // press), since the handle is a dedicated grip that won't be confused
            // with a row tap or list scroll.
            val dragMod = Modifier.pointerInput(key) {
                detectDragGestures(
                    onDragStart = {
                        // Anchor the pickup: the row's laid-out offset now, plus the
                        // finger delta, defines its visual position from here on.
                        val info = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
                        dragAnchorY = info?.offset?.toFloat() ?: 0f
                        accumDrag = 0f
                        dragOffsetY = 0f
                        draggingKey = key
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    },
                    onDragEnd = {
                        // Order matters: flag the pending persist BEFORE releasing
                        // draggingKey, so no emission can slip through unguarded.
                        pendingReorder = true
                        draggingKey = null; dragOffsetY = 0f; accumDrag = 0f
                        onReordered(order)
                    },
                    onDragCancel = {
                        draggingKey = null; dragOffsetY = 0f; accumDrag = 0f
                        resyncTick++   // revert the half-dragged order from source
                    },
                    onDrag = { change, drag ->
                        change.consume()
                        accumDrag += drag.y
                        retarget()
                    }
                )
            }

            // Pickup animation: the dragged row scales up slightly and lifts with
            // a shadow, easing in/out rather than snapping.
            val pickupScale by androidx.compose.animation.core.animateFloatAsState(
                if (isDragging) 1.02f else 1f, label = "pickupScale")
            val pickupShadow by androidx.compose.animation.core.animateFloatAsState(
                if (isDragging) 12f else 0f, label = "pickupShadow")

            Box(
                Modifier
                    .fillMaxWidth()
                    .zIndex(if (isDragging) 1f else 0f)
                    // Siblings slide smoothly into their new slots as the order
                    // changes; the dragged row itself is positioned manually via
                    // translationY, so it must NOT also animate placement.
                    .then(if (!isDragging)
                        Modifier.animateItem(placementSpec =
                            androidx.compose.animation.core.tween(140))
                    else Modifier)
                    .graphicsLayer {
                        // ALWAYS assign translationY: assigning it only while
                        // dragging left a stale translation on the layer after
                        // drop (the row rendered far off-screen → "invisible
                        // until something else recomposed").
                        translationY = if (isDragging) dragOffsetY else 0f
                        scaleX = pickupScale
                        scaleY = pickupScale
                        shadowElevation = pickupShadow.dp.toPx()
                    }
            ) {
                row(item, isDragging, dragMod)
            }
        }
            footer?.invoke(this)
    }
}
