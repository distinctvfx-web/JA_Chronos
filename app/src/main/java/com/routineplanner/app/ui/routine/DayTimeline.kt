package com.routineplanner.app.ui.routine

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.routineplanner.app.data.DaySection
import com.routineplanner.app.data.entity.PlannerItem
import com.routineplanner.app.util.TimeUtil
import kotlin.math.roundToInt

/**
 * Continuous, time-proportional day timeline.
 *
 * Y position maps to clock time through an adaptive [TimeScale] (busy stretches
 * get more pixels so packed items have room; quiet stretches compress). Hour
 * lines are drawn solid, half-hour lines faint. Each block is positioned at its
 * start time and sized to its duration. Long-press a block to drag it: it
 * follows the finger smoothly and snaps to 15-minute steps only on release.
 * Long-press empty space to create an item at that time.
 */
@Composable
fun DayTimeline(
    items: List<PlannerItem>,
    tagColor: (Long?) -> Color,
    isComplete: (PlannerItem) -> Boolean,
    onToggle: (PlannerItem) -> Unit,
    onEdit: (PlannerItem) -> Unit,
    onMove: (PlannerItem, Int) -> Unit,
    onCreateAt: (Int) -> Unit,
    nowMinute: Int? = null,
    externalTimed: List<com.routineplanner.app.sync.ExternalEvent> = emptyList(),
    onExternalClick: (com.routineplanner.app.sync.ExternalEvent) -> Unit = {},
    externalColorFor: (com.routineplanner.app.sync.ExternalEvent) -> Color = { Color(0xFF4285F4) },
    scrollState: androidx.compose.foundation.ScrollState? = null,
    coloredCards: Boolean = false,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val (rangeStart, rangeEnd) = remember(items) { TimelineLayout.visibleRange(items) }
    val laidOut = remember(items) { TimelineLayout.assignColumns(items) }
    val gridLines = remember(rangeStart, rangeEnd) { TimelineLayout.gridLines(rangeStart, rangeEnd) }

    // Drag state lifted to the top so the time scale itself can expand around the
    // drop target while dragging, and siblings can push apart.
    var draggingId by remember(laidOut) { mutableStateOf<Long?>(null) }
    var liveTargetMin by remember(laidOut) { mutableStateOf(0) }
    var liveSpan by remember(laidOut) { mutableStateOf(0) }

    // Smoothly animate the drag focus minute so the stretch glides rather than
    // jumping between 15-min steps. Set the target immediately on drag so the
    // expansion never "misses" the first frames.
    val focusAnim = remember { androidx.compose.animation.core.Animatable(0f) }
    // When a drag BEGINS, snap the focus to the block's current minute instantly
    // (no animate-from-zero), so the scale doesn't briefly rebuild around minute 0
    // and yank the block toward the top. Subsequent target changes glide.
    var dragJustStarted by remember { mutableStateOf(false) }
    LaunchedEffect(draggingId) {
        if (draggingId != null) { focusAnim.snapTo(liveTargetMin.toFloat()); dragJustStarted = true }
    }
    LaunchedEffect(draggingId, liveTargetMin) {
        if (draggingId != null) {
            if (dragJustStarted) { focusAnim.snapTo(liveTargetMin.toFloat()); dragJustStarted = false }
            else focusAnim.animateTo(liveTargetMin.toFloat(),
                animationSpec = androidx.compose.animation.core.tween(160))
        }
    }
    val dragFocus = if (draggingId != null) focusAnim.value.toInt() else null

    val scale = remember(items, rangeStart, rangeEnd, dragFocus) {
        TimelineLayout.buildScale(items, rangeStart, rangeEnd, dragFocus)
    }

    val topInset = 8.dp
    val totalHeightDp = with(density) { scale.totalHeight.toDp() } + topInset + 4.dp
    // Left gutter holds the hour time labels. am/pm labels ("01:30pm") are wider
    // than 24h ("13:30"), so size the gutter to the format to avoid the vertical
    // gridlines/labels running over each other.
    val gutter = if (TimeUtil.use24Hour) 52.dp else 64.dp

    // Hours that have an item near them (so we keep every hour there); elsewhere
    // we can show every second hour to reduce clutter.
    val busyHours = remember(items) {
        val set = HashSet<Int>()
        items.filter { it.startMinute != null }.forEach {
            val sH = it.startMinute!! / 60
            val eH = TimelineLayout.endMinuteOf(it) / 60
            for (h in (sH - 1)..(eH + 1)) set.add(h)
        }
        set
    }

    // Visible viewport height (for edge auto-scroll math).
    var boxViewportH by remember { mutableStateOf(0f) }

    // Edge auto-scroll loop while dragging near the top/bottom of the viewport.
    // Decision is content-based: compare the drop target's Y against the visible
    // scroll window, so it needs no fragile window-coordinate math. Declared AFTER
    // `scale` and `boxViewportH` so the captured vals are already in scope.
    // Accumulates auto-scroll pixels during a drag so the dragged block can add
    // them to its finger position — keeping it glued to the finger even while the
    // page scrolls under a (screen-stationary) finger near the edges.
    val dragScrollAccum = remember { mutableStateOf(0f) }
    LaunchedEffect(draggingId, liveTargetMin, scrollState) {
        if (draggingId == null || scrollState == null) { return@LaunchedEffect }
        while (true) {
            val targetY = scale.yForMinute(liveTargetMin)
            val viewTop = scrollState.value
            val viewH = if (boxViewportH > 0f) boxViewportH else 1200f
            val edge = with(density) { 72.dp.toPx() }
            val dir = when {
                targetY - viewTop < edge && viewTop > 0 -> -1
                targetY - viewTop > viewH - edge && scrollState.value < scrollState.maxValue -> 1
                else -> 0
            }
            if (dir != 0) {
                val before = scrollState.value
                scrollState.scrollBy(dir * 16f)
                // Real applied delta (may be clamped at the ends).
                dragScrollAccum.value += (scrollState.value - before).toFloat()
            }
            kotlinx.coroutines.delay(16)
        }
    }

    // Resolve colors outside the draw lambda (MaterialTheme isn't readable there).
    val railCyan = MaterialTheme.colorScheme.primary
    val gutterPx = with(density) { gutter.toPx() }
    val topInsetPx = with(density) { topInset.toPx() }

    Box(modifier.fillMaxWidth().height(totalHeightDp)
        .onGloballyPositioned { coords ->
            boxViewportH = coords.findRootCoordinates().size.height.toFloat()
        }
        .pointerInput(scale) {
            detectTapGestures(onLongPress = { off ->
                val minute = TimeUtil.snapTo15(scale.minuteForY(off.y))
                onCreateAt(minute)
            })
        }
        // Time rail: time numbers far left, then a vertical spine, with tick marks
        // extending to the LEFT of the spine (toward the time). Hour ticks longest,
        // one half-hour tick between, 15-min only where expanded. Section-start
        // lines span the whole page with their label just below.
        .drawBehind {
            val timeColW = with(density) { (if (TimeUtil.use24Hour) 34.dp else 46.dp).toPx() }
            val spineX = timeColW + 8f
            val tickHour = 12.dp.toPx()
            val tickHalf = 7.dp.toPx()
            val tickQuarter = 4.dp.toPx()
            val hourW = 1.6.dp.toPx()
            val halfW = 1.0.dp.toPx()
            val quarterW = 0.7.dp.toPx()
            val cTop = scale.yForMinute(rangeStart) + topInsetPx
            val cBot = scale.yForMinute(rangeEnd) + topInsetPx

            // Main vertical spine.
            drawLine(railCyan.copy(alpha = 0.45f),
                Offset(spineX, cTop), Offset(spineX, cBot), strokeWidth = hourW)

            // Ticks to the LEFT of the spine (connected to it).
            gridLines.forEach { gl ->
                val y = scale.yForMinute(gl.minute) + topInsetPx
                val onHour = gl.minute % 60 == 0
                val onHalf = gl.minute % 30 == 0
                val expandedHere = busyHours.contains(gl.minute / 60)
                if (!onHalf && !expandedHere) return@forEach
                val (len, w, alpha) = when {
                    onHour -> Triple(tickHour, hourW, 0.5f)
                    onHalf -> Triple(tickHalf, halfW, 0.3f)
                    else -> Triple(tickQuarter, quarterW, 0.16f)
                }
                drawLine(railCyan.copy(alpha = alpha),
                    Offset(spineX - len, y), Offset(spineX, y), strokeWidth = w)
            }

            // Section-start lines across the whole page (Morning/Afternoon/…).
            com.routineplanner.app.data.DaySection.entries.forEach { sec ->
                val s = sec.startMinute
                if (s in (rangeStart + 1) until rangeEnd) {
                    val y = scale.yForMinute(s) + topInsetPx
                    drawLine(railCyan.copy(alpha = 0.28f),
                        Offset(spineX, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                }
            }
        }
    ) {
        // Section labels just below each section-start line, centered across page.
        com.routineplanner.app.data.DaySection.entries.forEach { sec ->
            val s = sec.startMinute
            if (s in (rangeStart + 1) until rangeEnd) {
                val y = with(density) { scale.yForMinute(s).toDp() } + topInset
                Box(Modifier.fillMaxWidth().offset(y = y + 1.dp), contentAlignment = Alignment.TopCenter) {
                    Text(sec.label, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                        fontWeight = FontWeight.Bold, fontSize = 9.sp, letterSpacing = 0.5.sp)
                }
            }
        }

        // Time numbers far left, sitting just UNDER each hour line.
        gridLines.forEach { gl ->
            if (gl.major && gl.minute in 300..1320) {   // 5:00 (300) … 22:00 (1320)
                val hour = gl.minute / 60
                val y = with(density) { scale.yForMinute(gl.minute).toDp() } + topInset
                val dim = hour % 2 == 1                  // every second hour 30% darker
                Text(TimeUtil.shortLabel(gl.minute),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (dim) 0.4f else 0.7f),
                    fontSize = 9.sp,
                    modifier = Modifier.offset(x = 2.dp, y = y + 1.dp))
            }
        }

        // (Section separators are drawn AFTER the blocks, below, so they sit on
        // top of everything.)

        // Timed Google events as read-only markers (calendar-colored) with border.
        externalTimed.forEach { ev ->
            val m = ev.startMinute ?: return@forEach
            if (m in rangeStart..rangeEnd) {
                val gcal = externalColorFor(ev)
                val y = with(density) { scale.yForMinute(m).toDp() } + topInset
                Row(Modifier.offset(x = gutter, y = y).fillMaxWidth().padding(end = 8.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .border(1.dp, gcal.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                    .background(gcal.copy(alpha = 0.10f))
                    .clickable { onExternalClick(ev) }
                    .padding(horizontal = 6.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(RoundedCornerShape(50)).background(gcal))
                    Spacer(Modifier.width(4.dp))
                    Text("${TimeUtil.shortLabel(m)} ${ev.title}",
                        style = MaterialTheme.typography.labelSmall, color = gcal, maxLines = 1)
                }
            }
        }

        // Item blocks. Drag state (declared at top) drives push-apart + ticks.
        val contentLeft = gutter
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // Read the constraint directly per-item so the scope usage is explicit
            // (avoids the IDE flagging the scope as unused).
            val availableWidth = this.maxWidth
            laidOut.forEach { lo ->
                // Stacked full-width rows for overlapping items (all text visible),
                // instead of dividing the width into crushed columns.
                val stacked = lo.columnCount > 1
                val colW = if (stacked) (availableWidth - contentLeft - 6.dp)
                           else (availableWidth - contentLeft - 6.dp) / lo.columnCount
                // Push-apart: if another block is being dragged and its live target
                // span overlaps this block, nudge this block away (up if it's above
                // the target, down if below) to open a visible gap.
                val nudgeDp: Float = if (draggingId != null && lo.item.id != draggingId) {
                    val dragStart = liveTargetMin
                    val dragEnd = liveTargetMin + liveSpan
                    // Open a gap around the drop target; a soft falloff for items
                    // just outside the target range gives a gentle "stretch" feel.
                    val overlaps = lo.startMin < dragEnd && lo.endMin > dragStart
                    val nearStart = lo.endMin in dragStart..(dragStart + 45)
                    val nearEnd = lo.startMin in (dragEnd - 45)..dragEnd
                    val thisMid = (lo.startMin + lo.endMin) / 2
                    val dragMid = dragStart + liveSpan / 2
                    when {
                        overlaps -> if (thisMid <= dragMid) -14f else 14f
                        nearStart -> -7f
                        nearEnd -> 7f
                        else -> 0f
                    }
                } else 0f

                TimeBlock(
                    lo = lo,
                    scale = scale,
                    color = tagColor(lo.item.tagId),
                    done = isComplete(lo.item),
                    leftBase = contentLeft,
                    colWidth = colW,
                    column = if (stacked) 0 else lo.column,
                    topInset = topInset,
                    pushNudgeDp = nudgeDp + (if (stacked) lo.column * 38f else 0f),
                    fixedHeightDp = if (stacked) 34.dp else null,
                    onEdit = { onEdit(lo.item) },
                    onToggle = { onToggle(lo.item) },
                    onMove = { newMin -> onMove(lo.item, newMin) },
                    onDragLive = { dragging, target, span ->
                        draggingId = if (dragging) lo.item.id else null
                        liveTargetMin = target; liveSpan = span
                    },
                    coloredCards = coloredCards,
                    dragScrollAccum = dragScrollAccum
                )
            }
        }

        // (Section dividers replaced by the bracket time rail drawn in the gutter.)

        // Live 15-minute tick overlay: while dragging, show finer marks around
        // While dragging, show a single clean white line at the snapped drop
        // target (no gray ghost ticks).
        if (draggingId != null) {
            val y = with(density) { scale.yForMinute(liveTargetMin).toDp() } + topInset
            Row(Modifier.fillMaxWidth().offset(y = y), verticalAlignment = Alignment.CenterVertically) {
                Text(TimeUtil.label(liveTargetMin), style = MaterialTheme.typography.labelSmall,
                    color = Color.White, fontWeight = FontWeight.Bold,
                    modifier = Modifier.width(gutter).padding(start = 2.dp))
                HorizontalDivider(color = Color.White, thickness = 2.dp)
            }
        }

        // "Now" line — a soft dot plus a line that fades out toward the right.
        if (nowMinute != null && nowMinute in rangeStart..rangeEnd) {
            val y = with(density) { scale.yForMinute(nowMinute).toDp() } + topInset
            val nowColor = Color(0xFFE0524A)
            Row(Modifier.fillMaxWidth().offset(y = y),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(gutter - 10.dp))
                Box(Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(nowColor))
                Box(Modifier.weight(1f).height(2.dp)
                    .background(androidx.compose.ui.graphics.Brush.horizontalGradient(
                        listOf(nowColor, nowColor.copy(alpha = 0f)))))
            }
        }
    }
}

@Composable
private fun TimeBlock(
    lo: LaidOutItem,
    scale: TimeScale,
    color: Color,
    done: Boolean,
    leftBase: androidx.compose.ui.unit.Dp,
    colWidth: androidx.compose.ui.unit.Dp,
    column: Int,
    topInset: androidx.compose.ui.unit.Dp = 0.dp,
    pushNudgeDp: Float = 0f,
    fixedHeightDp: androidx.compose.ui.unit.Dp? = null,
    onEdit: () -> Unit,
    onToggle: () -> Unit,
    onMove: (Int) -> Unit,
    onDragLive: (Boolean, Int, Int) -> Unit = { _, _, _ -> },
    coloredCards: Boolean = false,
    dragScrollAccum: androidx.compose.runtime.State<Float>? = null
) {
    val density = LocalDensity.current
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    // The live target start-minute while dragging. Using minutes (not raw pixels)
    // as the source of truth means the block, the white target line and the
    // gridlines all stay coherent when the scale expands — the block never drifts
    // far from the finger.
    var dragging by remember(lo.item.id) { mutableStateOf(false) }
    val liveStartMin = remember(lo.item.id) { mutableStateOf(lo.startMin) }
    // Absolute finger position in content pixels, free-running (NOT clamped).
    // The block's start minute is derived (clamped) from this each frame, so if
    // the finger overshoots past the valid range and comes back, the block waits
    // until the finger catches up rather than jumping ahead of it.
    val fingerY = remember(lo.item.id) { mutableStateOf(0f) }
    val onMoveState = rememberUpdatedState(onMove)
    val onDragLiveState = rememberUpdatedState(onDragLive)

    val span = lo.endMin - lo.startMin

    // While this block is being dragged, fold auto-scroll deltas into the finger
    // position so it keeps tracking the (screen-stationary) finger as the page
    // scrolls at the edges.
    if (dragScrollAccum != null) {
        val lastConsumed = remember(lo.item.id) { mutableStateOf(0f) }
        LaunchedEffect(dragging) { if (dragging) lastConsumed.value = dragScrollAccum.value }
        LaunchedEffect(dragging, dragScrollAccum.value) {
            if (dragging) {
                val delta = dragScrollAccum.value - lastConsumed.value
                if (delta != 0f) {
                    fingerY.value += delta
                    lastConsumed.value = dragScrollAccum.value
                    val minY = scale.yForMinute(scale.rangeStart)
                    val maxY = scale.yForMinute(scale.rangeEnd - span)
                    val clampedY = fingerY.value.coerceIn(minY, maxY)
                    liveStartMin.value = TimeUtil.snapTo15(scale.minuteForY(clampedY))
                        .coerceIn(scale.rangeStart, scale.rangeEnd - span)
                }
            }
        }
    }

    // Effective start used for rendering: the live target while dragging.
    val effStart = if (dragging) liveStartMin.value else lo.startMin
    val baseTopPx = scale.yForMinute(effStart)
    // Block height is FIXED to its duration (constant px/minute) so the card
    // stays the same size regardless of how the adaptive scale compresses empty
    // time around it. The TOP still comes from the adaptive scale, so empty gaps
    // shrink and busy regions space out — the card itself never squashes.
    val fixedPxPerMin = with(density) { 1.7.dp.toPx() }
    val minHeightPx = with(density) { 40.dp.toPx() }
    val baseHeightPx = (span * fixedPxPerMin).coerceAtLeast(minHeightPx)
    // Stacked rows are ALWAYS compact: their height is forced, so the two-line
    // layout would clip the title (the "cut off text" bug).
    val compact = fixedHeightDp != null || baseHeightPx < with(density) { 52.dp.toPx() }

    // Report live drag state to the parent (throttled to changes only).
    LaunchedEffect(lo.item.id) {
        snapshotFlow { Triple(dragging, liveStartMin.value, span) }
            .collect { (d, target, sp) -> onDragLiveState.value(d, TimeUtil.snapTo15(target), sp) }
    }

    val nudge by animateFloatAsState(if (dragging) 0f else pushNudgeDp, label = "nudge")

    // While dragging, the block snaps to 15-min steps live and is positioned at
    // exactly the snapped minute's Y. The finger accumulator (fingerY) drives the
    // snapped minute; because the block top maps from that same snapped minute,
    // what you see during the drag is exactly where it lands on release — no jump.
    val topPx = if (dragging) {
        scale.yForMinute(liveStartMin.value)
    } else baseTopPx
    val scaleXY by animateFloatAsState(if (dragging) 1.03f else 1f, label = "scale")

    val topDp = with(density) { topPx.toDp() } + nudge.dp + topInset
    // Stacked rows use a compact fixed height (duration-height blocks would
    // overlay each other when several items share the same period).
    val heightDp = fixedHeightDp ?: with(density) { baseHeightPx.toDp() }
    val leftDp = leftBase + colWidth * column
    val snappedLive = TimeUtil.snapTo15(effStart)

    // Done items desaturate and darken slightly so completed work recedes.
    val baseColor = if (done) desaturate(color, 0.55f).copy(alpha = 1f) else color
    val fillAlpha = if (dragging) 0.34f else if (done) 0.12f else 0.20f
    val restElev by animateFloatAsState(if (dragging) 12f else 3f, label = "restElev")
    // Card surface: gray (lighter than the bg) in the new style; tinted with the
    // tag color in the legacy "colored cards" style.
    val cardSurface = MaterialTheme.colorScheme.surface
    val cardBg = if (coloredCards) baseColor.copy(alpha = fillAlpha)
                 else if (done) cardSurface.copy(alpha = 0.6f) else cardSurface

    val density2 = androidx.compose.ui.platform.LocalDensity.current
    Row(
        Modifier.offset {
            with(density2) {
                androidx.compose.ui.unit.IntOffset(leftDp.toPx().toInt(), topDp.toPx().toInt())
            }
        }.width(colWidth - 4.dp).height(heightDp)
            .graphicsLayer {
                scaleX = scaleXY; scaleY = scaleXY
                shadowElevation = restElev
                alpha = if (done) 0.85f else 1f
            }
            .clip(RoundedCornerShape(10.dp))
            // Gray card (new) or tinted fill (legacy); color lives in bar/text/tick.
            .background(cardBg)
            .pointerInput(lo.item.id) {
                detectDragGesturesAfterLongPress(
                    onDragStart = {
                        dragging = true
                        liveStartMin.value = lo.startMin
                        // Anchor the finger accumulator at the block's current top.
                        fingerY.value = scale.yForMinute(lo.startMin)
                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                    },
                    onDragEnd = {
                        dragging = false
                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                        onMoveState.value(TimeUtil.snapTo15(liveStartMin.value))
                    },
                    onDragCancel = { dragging = false },
                    onDrag = { ch, d ->
                        ch.consume()
                        // Accumulate the finger position, then derive the SNAPPED
                        // start minute live. The block renders at this snapped
                        // minute, so the drag is what-you-see-is-what-you-get and
                        // release lands exactly where shown (no post-release jump).
                        fingerY.value += d.y
                        val minY = scale.yForMinute(scale.rangeStart)
                        val maxY = scale.yForMinute(scale.rangeEnd - span)
                        val clampedY = fingerY.value.coerceIn(minY, maxY)
                        val rawMin = scale.minuteForY(clampedY)
                        liveStartMin.value = TimeUtil.snapTo15(rawMin)
                            .coerceIn(scale.rangeStart, scale.rangeEnd - span)
                    }
                )
            }
            .clickable { onEdit() },
        verticalAlignment = Alignment.Top
    ) {
        Box(Modifier.width(4.dp).fillMaxHeight().padding(vertical = 4.dp)
            .clip(RoundedCornerShape(50)).background(baseColor))
        val timeLabel = TimeUtil.shortLabel(if (dragging) snappedLive else lo.startMin) +
            if (dragging) " ▲" else ""
        if (compact) {
            // Time and title on one line so short items don't clip.
            Row(Modifier.weight(1f).padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(timeLabel, style = MaterialTheme.typography.labelSmall, color = baseColor,
                    fontWeight = FontWeight.Bold, maxLines = 1)
                Spacer(Modifier.width(6.dp))
                Text(lo.item.title, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                    textDecoration = if (done) TextDecoration.LineThrough else null,
                    modifier = Modifier.weight(1f).alpha(if (done) 0.5f else 1f))
            }
        } else {
            Column(Modifier.weight(1f).padding(horizontal = 6.dp, vertical = 5.dp)) {
                Text(timeLabel, style = MaterialTheme.typography.labelSmall, color = baseColor,
                    fontWeight = FontWeight.Bold, maxLines = 1)
                Text(lo.item.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2,
                    textDecoration = if (done) TextDecoration.LineThrough else null,
                    modifier = Modifier.alpha(if (done) 0.5f else 1f))
            }
        }
        // Compact checkbox on the right to mark done (strikes through title).
        Box(Modifier.size(36.dp).clickable {
            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
            onToggle()
        }, contentAlignment = Alignment.Center) {
            Icon(
                if (done) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = "Toggle done",
                tint = if (done) baseColor else baseColor.copy(alpha = 0.5f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/** Blend a color toward grey by [amount] (0 = unchanged, 1 = fully grey). */
private fun desaturate(c: Color, amount: Float): Color {
    val grey = (c.red * 0.299f + c.green * 0.587f + c.blue * 0.114f)
    return Color(
        red = c.red + (grey - c.red) * amount,
        green = c.green + (grey - c.green) * amount,
        blue = c.blue + (grey - c.blue) * amount,
        alpha = c.alpha
    )
}
