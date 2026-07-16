package com.routineplanner.app.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import com.routineplanner.app.util.DateUtil

/**
 * Month calendar popup. Year selector sits above the month selector (month name
 * only, no year beside it). Months can be swiped left/right. The current week is
 * outlined with a border. Colored dots per day come from [dotsFor].
 */
@Composable
fun CalendarPopupDialog(
    initialMonth: YearMonth,
    selected: LocalDate?,
    dotsFor: (LocalDate) -> List<Color>,
    onPickDay: (LocalDate) -> Unit,
    onDismiss: () -> Unit
) {
    val anchor = remember { initialMonth }
    val center = 6000
    fun pageToMonth(p: Int): YearMonth = anchor.plusMonths((p - center).toLong())
    fun monthToPage(m: YearMonth): Int =
        center + (m.year - anchor.year) * 12 + (m.monthValue - anchor.monthValue)

    val pager = rememberPagerState(initialPage = monthToPage(initialMonth), pageCount = { 12000 })
    val scope = rememberCoroutineScope()
    val current = pageToMonth(pager.currentPage)

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(16.dp)) {
                // Year selector (above)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { scope.launch { pager.animateScrollToPage(monthToPage(current.minusYears(1))) } }) {
                        Icon(Icons.Default.ChevronLeft, "Prev year")
                    }
                    Text("${current.year}", style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold)
                    IconButton(onClick = { scope.launch { pager.animateScrollToPage(monthToPage(current.plusYears(1))) } }) {
                        Icon(Icons.Default.ChevronRight, "Next year")
                    }
                }
                // Month selector (below, month name only)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }) {
                        Icon(Icons.Default.ChevronLeft, "Previous month")
                    }
                    Text(current.format(DateTimeFormatter.ofPattern("MMMM")),
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                    IconButton(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }) {
                        Icon(Icons.Default.ChevronRight, "Next month")
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row { DateUtil.weekDayNames().forEach {
                    Text(it.take(1), Modifier.weight(1f), textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant) } }
                Spacer(Modifier.height(4.dp))

                HorizontalPager(state = pager) { page ->
                    MonthGrid(pageToMonth(page), selected, dotsFor, onPickDay)
                }
                Spacer(Modifier.height(8.dp))
                Row { Spacer(Modifier.weight(1f)); TextButton(onClick = onDismiss) { Text("Close") } }
            }
        }
    }
}

@Composable
private fun MonthGrid(
    month: YearMonth, selected: LocalDate?,
    dotsFor: (LocalDate) -> List<Color>, onPickDay: (LocalDate) -> Unit
) {
    val firstDay = month.atDay(1)
    val lead = DateUtil.leadingBlanks(firstDay)
    val dim = month.lengthOfMonth()
    val rows = ((lead + dim) + 6) / 7
    val today = LocalDate.now()
    val todayWeekStart = DateUtil.monday(today)
    var dc = 1
    Column {
        for (r in 0 until rows) {
            // Determine if this row is the current week (for the border). Use the
            // week-start-aware week boundary so it matches the displayed grid
            // (otherwise a Sunday-start grid highlights two rows).
            var rowIsCurrentWeek = false
            for (c in 0 until 7) {
                val idx = r * 7 + c
                if (idx >= lead && (idx - lead + 1) <= dim) {
                    val d = month.atDay(idx - lead + 1)
                    if (DateUtil.monday(d) == todayWeekStart)
                        rowIsCurrentWeek = true
                }
            }
            Row(Modifier.fillMaxWidth()
                .then(if (rowIsCurrentWeek)
                    Modifier.clip(RoundedCornerShape(8.dp))
                        .border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                    else Modifier)) {
                for (c in 0 until 7) {
                    val idx = r * 7 + c
                    if (idx < lead || dc > dim) {
                        Box(Modifier.weight(1f).aspectRatio(1f))
                    } else {
                        val date = month.atDay(dc)
                        val dots = dotsFor(date).take(4)
                        val isToday = date == today
                        val isSel = date == selected
                        Box(Modifier.weight(1f).aspectRatio(1f).padding(2.dp).clip(CircleShape)
                            .background(when {
                                isSel -> MaterialTheme.colorScheme.primary
                                isToday -> MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                else -> Color.Transparent
                            }).clickable { onPickDay(date) }, contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("$dc", style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isSel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                                Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                                    dots.forEach { col ->
                                        Box(Modifier.size(4.dp).clip(CircleShape)
                                            .background(if (isSel) MaterialTheme.colorScheme.onPrimary else col))
                                    }
                                }
                            }
                        }
                        dc++
                    }
                }
            }
        }
    }
}
