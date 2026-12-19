package io.github.ngth1010v.campusradar.ui.calendar

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.ngth1010v.campusradar.R
import io.github.ngth1010v.campusradar.data.db.EventEntity
import io.github.ngth1010v.campusradar.domain.CalItem
import io.github.ngth1010v.campusradar.domain.CalendarLayout
import io.github.ngth1010v.campusradar.domain.Decision
import io.github.ngth1010v.campusradar.domain.VN_ZONE
import io.github.ngth1010v.campusradar.domain.toVnDateTime
import io.github.ngth1010v.campusradar.ui.LocalAppContainer
import io.github.ngth1010v.campusradar.ui.Navigator
import io.github.ngth1010v.campusradar.ui.Route
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

private enum class Level { MONTH, WEEK, DAY }

@Immutable
private data class CalView(val level: Level, val anchor: LocalDate)

private val CalViewSaver = listSaver<CalView, Long>(
    save = { listOf(it.level.ordinal.toLong(), it.anchor.toEpochDay()) },
    restore = { CalView(Level.entries[it[0].toInt()], LocalDate.ofEpochDay(it[1])) },
)

/** Visible time window of the week/day grids, in minutes of the day. Shared so week -> day keeps the zoom. */
@Stable
private class TimeWindow(start: Float = 0f, span: Float = CalendarLayout.DAY_MIN.toFloat()) {
    var start by mutableFloatStateOf(start)
    var span by mutableFloatStateOf(span)

    companion object {
        val Saver = listSaver<TimeWindow, Float>({ listOf(it.start, it.span) }, { TimeWindow(it[0], it[1]) })
    }
}

private class CalData(val events: Map<Long, EventEntity>, val items: List<CalItem>)

private val TIME_COL = 44.dp

@Composable
fun CalendarScreen(nav: Navigator) {
    var view by rememberSaveable(stateSaver = CalViewSaver) { mutableStateOf(CalView(Level.MONTH, LocalDate.now(VN_ZONE))) }
    val window = rememberSaveable(saver = TimeWindow.Saver) { TimeWindow() }

    Box(Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = view,
            transitionSpec = {
                when {
                    // Into a row/column: zoom in. Back up a layer: zoom out. Same layer: slide by period.
                    targetState.level > initialState.level -> (fadeIn() + scaleIn(initialScale = 0.85f)) togetherWith (fadeOut() + scaleOut(targetScale = 1.15f))
                    targetState.level < initialState.level -> (fadeIn() + scaleIn(initialScale = 1.15f)) togetherWith (fadeOut() + scaleOut(targetScale = 0.85f))
                    else -> {
                        val forward = targetState.anchor > initialState.anchor
                        (slideInHorizontally { if (forward) it else -it } + fadeIn()) togetherWith
                            (slideOutHorizontally { if (forward) -it else it } + fadeOut())
                    }
                }
            },
            label = "calendar",
        ) { v ->
            when (v.level) {
                Level.MONTH -> MonthView(v.anchor) { view = CalView(Level.WEEK, it) }
                Level.WEEK -> WeekView(v.anchor, window) { view = CalView(Level.DAY, it) }
                Level.DAY -> DayView(v.anchor, window) { nav.push(Route.Detail(it)) }
            }
        }
        Controls(
            upEnabled = view.level != Level.MONTH,
            onUp = { view = view.copy(level = Level.entries[view.level.ordinal - 1]) },
            onStep = { dir ->
                val a = view.anchor
                view = view.copy(
                    anchor = when (view.level) {
                        Level.MONTH -> a.plusMonths(dir.toLong()).withDayOfMonth(1)
                        Level.WEEK -> a.plusWeeks(dir.toLong())
                        Level.DAY -> a.plusDays(dir.toLong())
                    },
                )
            },
            modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
        )
    }
}

@Composable
private fun Controls(upEnabled: Boolean, onUp: () -> Unit, onStep: (Int) -> Unit, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SmallFloatingActionButton(
            onClick = { if (upEnabled) onUp() },
            containerColor = if (upEnabled) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.alpha(if (upEnabled) 1f else 0.4f).semantics { if (!upEnabled) disabled() },
        ) { Icon(Icons.Default.KeyboardArrowUp, stringResource(R.string.cal_up)) }
        SmallFloatingActionButton(onClick = { onStep(1) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.cal_next))
        }
        SmallFloatingActionButton(onClick = { onStep(-1) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.cal_prev))
        }
    }
}

/** Events touching [from, toExclusive), turned into calendar items (span + deadline marker). */
@Composable
private fun rememberCalData(from: LocalDate, toExclusive: LocalDate): CalData {
    val c = LocalAppContainer.current
    val fromMs = from.atStartOfDay(VN_ZONE).toInstant().toEpochMilli()
    val toMs = toExclusive.atStartOfDay(VN_ZONE).toInstant().toEpochMilli()
    val events by remember(fromMs, toMs) { c.eventRepository.observeBetween(fromMs, toMs) }.collectAsState(initial = emptyList())
    return remember(events) {
        CalData(
            events.associateBy { it.id },
            events.flatMap { e ->
                CalendarLayout.itemsOf(
                    e.id, e.title, e.startAt?.toVnDateTime(), e.endAt?.toVnDateTime(), e.allDay,
                    e.regDeadlineAt?.toVnDateTime(), going = e.decision == Decision.ACCEPTED, needsCheck = e.needsCheck, location = e.location,
                )
            },
        )
    }
}

@Composable
private fun locale(): Locale = LocalConfiguration.current.locales[0]

private fun String.capitalized(l: Locale) = replaceFirstChar { it.titlecase(l) }

@Composable
private fun Title(text: String) =
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))

/** Going: solid. Waiting: faded. Deadline markers: tertiary. */
@Composable
private fun itemColors(i: CalItem): Pair<Color, Color> = when {
    i.deadline -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
    i.going -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
    else -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun itemLabel(i: CalItem) = if (i.deadline) stringResource(R.string.cal_deadline, i.title) else i.title

// ---------- Month ----------

@Composable
private fun MonthView(anchor: LocalDate, onWeek: (LocalDate) -> Unit) {
    val l = locale()
    val ym = YearMonth.from(anchor)
    val weeks = remember(ym) { CalendarLayout.monthWeeks(ym) }
    val data = rememberCalData(weeks.first(), weeks.last().plusDays(7))
    val today = LocalDate.now(VN_ZONE)
    Column(Modifier.fillMaxSize()) {
        Title(ym.atDay(1).format(DateTimeFormatter.ofPattern("LLLL yyyy", l)).capitalized(l))
        Row(Modifier.fillMaxWidth()) {
            weeks.first().let { ws ->
                (0..6).forEach { d ->
                    Text(
                        ws.plusDays(d.toLong()).dayOfWeek.getDisplayName(TextStyle.SHORT, l),
                        style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        weeks.forEach { ws ->
            HorizontalDivider()
            // The whole row opens its week; land on a day inside this month so "up" returns here.
            val target = (0..6L).map(ws::plusDays).firstOrNull { YearMonth.from(it) == ym } ?: ws
            Row(Modifier.weight(1f).fillMaxWidth().clickable { onWeek(target) }) {
                (0..6L).forEach { d ->
                    val day = ws.plusDays(d)
                    MonthCell(day, YearMonth.from(day) == ym, day == today, CalendarLayout.onDay(data.items, day), Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
}

@Composable
private fun MonthCell(day: LocalDate, inMonth: Boolean, today: Boolean, items: List<CalItem>, modifier: Modifier) {
    Column(modifier.alpha(if (inMonth) 1f else 0.4f).padding(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Box(
            Modifier.align(Alignment.CenterHorizontally).size(24.dp).clip(CircleShape)
                .then(if (today) Modifier.background(MaterialTheme.colorScheme.primary) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "${day.dayOfMonth}", style = MaterialTheme.typography.labelMedium,
                color = if (today) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            )
        }
        items.take(2).forEach { i ->
            val (bg, fg) = itemColors(i)
            Text(
                itemLabel(i), style = MaterialTheme.typography.labelSmall, color = fg, maxLines = 1, overflow = TextOverflow.Clip,
                modifier = Modifier.fillMaxWidth().alpha(if (i.going) 1f else 0.6f).clip(MaterialTheme.shapes.extraSmall).background(bg).padding(horizontal = 2.dp),
            )
        }
        if (items.size > 2) Text(stringResource(R.string.cal_more, items.size - 2), style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

// ---------- Week / Day ----------

@Composable
private fun WeekView(anchor: LocalDate, window: TimeWindow, onDay: (LocalDate) -> Unit) {
    val ws = CalendarLayout.weekStart(anchor)
    val days = remember(ws) { (0..6L).map(ws::plusDays) }
    val we = days.last()
    val title = "${ws.format(DateTimeFormatter.ofPattern(if (ws.year == we.year) "dd/MM" else "dd/MM/yyyy"))} – ${we.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))}"
    TimeGrid(title, days, window, rememberCalData(ws, ws.plusDays(7)), onDay = onDay, onOpen = null)
}

@Composable
private fun DayView(day: LocalDate, window: TimeWindow, onOpen: (Long) -> Unit) {
    val l = locale()
    TimeGrid(
        day.format(DateTimeFormatter.ofPattern("EEEE, dd/MM/yyyy", l)).capitalized(l),
        listOf(day), window, rememberCalData(day, day.plusDays(1)), onDay = null, onOpen = onOpen,
    )
}

/**
 * Time column + one column per day. Pinch to zoom (24 h down to 10 min per screen), drag to scroll.
 * Week mode ([onDay] set): tapping a column opens that day. Day mode ([onOpen] set): tapping an item opens it.
 */
@Composable
private fun TimeGrid(
    title: String, days: List<LocalDate>, window: TimeWindow, data: CalData,
    onDay: ((LocalDate) -> Unit)?, onOpen: ((Long) -> Unit)?,
) {
    val l = locale()
    val today = LocalDate.now(VN_ZONE)
    val detailed = onOpen != null
    Column(Modifier.fillMaxSize()) {
        Title(title)
        if (!detailed) Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.width(TIME_COL))
            days.forEach { d ->
                Column(
                    Modifier.weight(1f).clickable { onDay?.invoke(d) }.padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(d.dayOfWeek.getDisplayName(TextStyle.SHORT, l), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        "${d.dayOfMonth}", style = MaterialTheme.typography.labelLarge,
                        color = if (d == today) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        fontWeight = if (d == today) FontWeight.Bold else null,
                    )
                }
            }
        }
        val allDay = days.map { CalendarLayout.allDayOn(data.items, it) }
        if (allDay.any { it.isNotEmpty() }) Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            Spacer(Modifier.width(TIME_COL))
            allDay.forEach { list ->
                Column(Modifier.weight(1f).padding(horizontal = 1.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    list.take(if (detailed) 4 else 2).forEach { i ->
                        val (bg, fg) = itemColors(i)
                        Text(
                            i.title, style = MaterialTheme.typography.labelSmall, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth().alpha(if (i.going) 1f else 0.6f).clip(MaterialTheme.shapes.extraSmall).background(bg)
                                .then(if (onOpen != null) Modifier.clickable { onOpen(i.eventId) } else Modifier).padding(horizontal = 4.dp),
                        )
                    }
                }
            }
        }
        HorizontalDivider()
        Grid(days, window, data, onDay, onOpen)
    }
}

@Composable
private fun Grid(days: List<LocalDate>, window: TimeWindow, data: CalData, onDay: ((LocalDate) -> Unit)?, onOpen: ((Long) -> Unit)?) {
    val density = LocalDensity.current
    val lineColor = MaterialTheme.colorScheme.outlineVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val c = LocalAppContainer.current
    val sources by remember { c.sourceRepository.observeAll() }.collectAsState(initial = emptyList())
    BoxWithConstraints(
        Modifier.fillMaxSize().clipToBounds()
            .pointerInput(Unit) { zoomPanFling(window) }
            .then(
                if (onDay == null) Modifier else Modifier.pointerInput(days) {
                    val timeColPx = TIME_COL.toPx()
                    detectTapGestures { o ->
                        if (o.x >= timeColPx) {
                            val col = ((o.x - timeColPx) / ((size.width - timeColPx) / days.size)).toInt().coerceIn(0, days.lastIndex)
                            onDay(days[col])
                        }
                    }
                },
            ),
    ) {
        val hPx = constraints.maxHeight.toFloat()
        val wPx = constraints.maxWidth.toFloat()
        val timeColPx = with(density) { TIME_COL.toPx() }
        val colW = (wPx - timeColPx) / days.size
        val start = window.start
        val span = window.span
        val pxPerMin = hPx / span
        val step = CalendarLayout.labelStep(span, hPx, with(density) { 32.dp.toPx() })
        val firstLabel = (ceil(start / step).toInt() * step)
        val labels = (firstLabel until CalendarLayout.DAY_MIN step step).takeWhile { it <= start + span }

        Canvas(Modifier.fillMaxSize()) {
            labels.forEach { m ->
                val y = (m - start) * pxPerMin
                drawLine(lineColor, Offset(timeColPx, y), Offset(size.width, y), strokeWidth = 1f)
            }
            (0..days.size).forEach { i ->
                val x = timeColPx + i * colW
                drawLine(lineColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
            }
        }
        labels.forEach { m ->
            val y = ((m - start) * pxPerMin).roundToInt()
            Text(
                "%02d:%02d".format(m / 60, m % 60), style = MaterialTheme.typography.labelSmall, color = labelColor,
                textAlign = TextAlign.End, maxLines = 1,
                modifier = Modifier.width(TIME_COL - 4.dp).offset { IntOffset(0, (y - 6.dp.roundToPx()).coerceAtLeast(0)) },
            )
        }
        days.forEachIndexed { col, day ->
            CalendarLayout.piecesOn(data.items, day).filter { it.endMin > start && it.startMin < start + span }.forEach { p ->
                val laneW = colW / p.lanes
                val x = timeColPx + col * colW + p.lane * laneW
                val y = (p.startMin - start) * pxPerMin
                val hBlock = (p.endMin - p.startMin) * pxPerMin
                Block(
                    p.item, detailed = onOpen != null,
                    source = data.events[p.item.eventId]?.sourceId?.let { id -> sources.firstOrNull { it.id == id }?.label },
                    onClick = onOpen?.let { { it(p.item.eventId) } },
                    modifier = Modifier
                        .offset { IntOffset(x.roundToInt() + 1, y.roundToInt() + 1) }
                        .requiredSize(with(density) { (laneW - 2).coerceAtLeast(1f).toDp() }, with(density) { (hBlock - 2).coerceAtLeast(1f).toDp() }),
                )
            }
        }
    }
}

/**
 * Pinch to zoom, drag to scroll, and keep scrolling after a one-finger drag is released (fling).
 * Like detectTransformGestures, but with a velocity tracker; a new touch stops a running fling.
 */
private suspend fun PointerInputScope.zoomPanFling(window: TimeWindow) = coroutineScope {
    val decay = splineBasedDecay<Float>(this@zoomPanFling)
    var fling: Job? = null
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        fling?.cancel()
        val tracker = VelocityTracker().apply { addPointerInputChange(down) }
        var moving = false
        var pinched = false
        var slop = 0f
        do {
            val event = awaitPointerEvent()
            if (event.changes.any { it.isConsumed }) break
            val zoom = event.calculateZoom()
            val pan = event.calculatePan()
            if (event.changes.size > 1) pinched = true
            if (!moving) {
                slop += pan.getDistance()
                moving = slop > viewConfiguration.touchSlop || zoom != 1f
            }
            // Previous positions: on the finger-up event no pointer is pressed and the current centroid is unspecified (NaN).
            val centroid = event.calculateCentroid(useCurrent = false)
            if (moving && centroid.isSpecified) {
                val h = size.height.toFloat()
                val (s, span) = CalendarLayout.transform(window.start, window.span, zoom, centroid.y / h, pan.y / h)
                window.start = s
                window.span = span
                event.changes.forEach { if (it.positionChanged()) it.consume() }
            }
            event.changes.firstOrNull { it.id == down.id }?.let(tracker::addPointerInputChange)
        } while (event.changes.any { it.pressed })

        val vy = tracker.calculateVelocity().y
        if (moving && !pinched && abs(vy) > 50f) {
            // Animate in pixels (the decay spec's unit), then map back to minutes of the day.
            val start0 = window.start
            val minPerPx = window.span / size.height
            fling = launch {
                AnimationState(0f, vy).animateDecay(decay) {
                    val target = start0 - value * minPerPx
                    window.start = target.coerceIn(0f, CalendarLayout.DAY_MIN - window.span)
                    if (window.start != target) cancelAnimation()
                }
            }
        }
    }
}

@Composable
private fun Block(i: CalItem, detailed: Boolean, source: String?, onClick: (() -> Unit)?, modifier: Modifier) {
    val (bg, fg) = itemColors(i)
    val t = DateTimeFormatter.ofPattern("HH:mm")
    Column(
        modifier.clip(MaterialTheme.shapes.extraSmall).background(bg.copy(alpha = if (i.going || i.deadline) 1f else 0.6f))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 3.dp, vertical = 1.dp),
    ) {
        Text(
            itemLabel(i), color = fg, maxLines = if (detailed) 2 else 4, overflow = TextOverflow.Ellipsis,
            style = if (detailed) MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold) else MaterialTheme.typography.labelSmall,
        )
        if (detailed) {
            val time = if (i.deadline) i.end.format(t) else "${i.start.format(t)}–${i.end.format(t)}"
            Text(time, color = fg, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            i.location?.let { Text(it, color = fg, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            val status = when {
                i.going -> stringResource(R.string.chip_going)
                i.needsCheck -> stringResource(R.string.chip_needs_check)
                else -> stringResource(R.string.tab_waiting)
            }
            Text(listOfNotNull(status, source).joinToString(" · "), color = fg, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
