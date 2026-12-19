package io.github.ngth1010v.campusradar.ui.calendar

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.tween
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import io.github.ngth1010v.campusradar.R
import io.github.ngth1010v.campusradar.data.db.EventEntity
import io.github.ngth1010v.campusradar.data.db.SourceEntity
import io.github.ngth1010v.campusradar.domain.CalItem
import io.github.ngth1010v.campusradar.domain.CalendarLayout
import io.github.ngth1010v.campusradar.domain.Decision
import io.github.ngth1010v.campusradar.domain.VN_ZONE
import io.github.ngth1010v.campusradar.domain.toVnDateTime
import io.github.ngth1010v.campusradar.ui.LocalAppContainer
import io.github.ngth1010v.campusradar.ui.Navigator
import io.github.ngth1010v.campusradar.ui.Route
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

private enum class Level { MONTH, WEEK, DAY }

@Immutable
private data class CalView(val level: Level, val anchor: LocalDate) {
    /** The same view [n] periods later (earlier when negative). */
    fun shifted(n: Int) = copy(
        anchor = when (level) {
            Level.MONTH -> anchor.plusMonths(n.toLong()).withDayOfMonth(1)
            Level.WEEK -> anchor.plusWeeks(n.toLong())
            Level.DAY -> anchor.plusDays(n.toLong())
        },
    )
}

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
private val MONTH_HEAD = 24.dp
private val WEEK_HEAD = 40.dp
private val CHIP_ROW = 18.dp
private const val ZOOM_MS = 420

/**
 * How a page is drawn while the calendar morphs between levels; the defaults draw it settled.
 * Month <-> week: [expand] goes 0 (still the month's row [rowTop]/[rowH]) to 1. Week <-> day: [collapse]
 * goes 0 to 1 on the week page and [reveal] 0 to 1 on the day page, both drawn on one time grid whose
 * top is [gridTop]; [sel] is the week column the day opens from.
 */
@Immutable
private data class Morph(
    val expand: Float = 1f,
    val rowTop: Float = 0f,
    val rowH: Float = 1f,
    val collapse: Float = 0f,
    val reveal: Float = 1f,
    val sel: Int = 0,
    val gridTop: Float? = null,
)

@Composable
fun CalendarScreen(nav: Navigator) {
    var view by rememberSaveable(stateSaver = CalViewSaver) { mutableStateOf(CalView(Level.MONTH, LocalDate.now(VN_ZONE))) }
    val window = rememberSaveable(saver = TimeWindow.Saver) { TimeWindow() }
    // The level as a number, so a page can be drawn part way between two levels.
    val level = remember { Animatable(view.level.ordinal.toFloat()) }
    // Horizontal shift of the period pager, in px.
    val swipe = remember { Animatable(0f) }
    var pageW by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val c = LocalAppContainer.current
    val sources by remember { c.sourceRepository.observeAll() }.collectAsState(initial = emptyList())
    val l = locale()

    fun step(dir: Int) {
        if (level.isRunning) return
        view = view.shifted(dir)
        // The new period slides in from the side it lies on, as in a pager.
        scope.launch { swipe.snapTo(swipe.value + dir * pageW); swipe.animateTo(0f, tween(260)) }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { step(-1) }) { Icon(painterResource(R.drawable.ph_caret_left), stringResource(R.string.cal_prev), Modifier.size(20.dp)) }
            Text(
                title(view, l), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { step(1) }) { Icon(painterResource(R.drawable.ph_caret_right), stringResource(R.string.cal_next), Modifier.size(20.dp)) }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds().onSizeChanged { pageW = it.width.toFloat() }) {
            val h = constraints.maxHeight.toFloat()
            val anchor = view.anchor
            // Band heights of the current week and day, for the week <-> day morph.
            val data = rememberCalData(anchor)
            val ws = CalendarLayout.weekStart(anchor)
            val weekBand = bandPx(density, weekAllDayRows(data.items, ws), head = true)
            val dayBand = bandPx(density, dayAllDayRows(data.items, anchor), head = false)

            fun go(to: CalView) {
                if (level.isRunning || swipe.isRunning) return
                val from = view.level
                view = to
                scope.launch {
                    val spec = tween<Float>(ZOOM_MS, easing = FastOutSlowInEasing)
                    if (from != Level.DAY && to.level != Level.DAY) {
                        level.animateTo(to.level.ordinal.toFloat(), spec)
                        return@launch
                    }
                    // Week <-> day, drawn on the day's taller grid: the week's window there keeps every hour where
                    // the week showed it ([weekOnDay]); the day's own window is that, fitted inside the day ([day]).
                    // The morph slides from one to the other, so hours move only where midnight forces it.
                    val dayH = h - dayBand
                    val weekH = h - weekBand
                    val day: Pair<Float, Float>
                    val week: Pair<Float, Float>
                    if (to.level == Level.DAY) {
                        week = window.start to window.span
                        day = CalendarLayout.regrow(week.first, week.second, weekH, dayH, weekBand - dayBand)
                            .let { CalendarLayout.clampWindow(it.first, it.second) }
                    } else {
                        day = window.start to window.span
                        val back = CalendarLayout.regrow(day.first, day.second, dayH, weekH, dayBand - weekBand)
                        // A day scrolled to midnight goes back to a week scrolled to midnight, a whole day to a whole day.
                        val whole = day.second >= CalendarLayout.DAY_MIN - 1f
                        week = CalendarLayout.clampWindow(if (day.first <= 0f) 0f else back.first, if (whole) CalendarLayout.DAY_MIN.toFloat() else back.second)
                    }
                    val weekOnDay = CalendarLayout.regrow(week.first, week.second, weekH, dayH, weekBand - dayBand)
                    level.animateTo(to.level.ordinal.toFloat(), spec) {
                        val p = value - 1f
                        window.start = lerp(weekOnDay.first, day.first, p)
                        window.span = lerp(weekOnDay.second, day.second, p)
                    }
                    val (s, span) = if (to.level == Level.DAY) day else week
                    window.start = s
                    window.span = span
                }
            }

            val actions = PageActions(
                onWeek = { go(CalView(Level.WEEK, it)) },
                onDay = { go(CalView(Level.DAY, it)) },
                onOpen = { nav.push(Route.Detail(it)) },
            )
            val lv = level.value
            when {
                // Settled. While a zoom starts or ends, [view] already names the target and [lv] still says where we are.
                lv == view.level.ordinal.toFloat() -> {
                    val moving by remember { derivedStateOf { swipe.value != 0f } }
                    Box(Modifier.fillMaxSize().periodSwipe(enabled = !level.isRunning, swipe, { pageW }) { step(it) }) {
                        (if (moving) listOf(-1, 0, 1) else listOf(0)).forEach { p ->
                            val v = view.shifted(p)
                            key(v) {
                                Box(Modifier.fillMaxSize().graphicsLayer { translationX = swipe.value + p * size.width }) {
                                    Page(v, window, sources, actions, Morph(), interactive = p == 0)
                                }
                            }
                        }
                    }
                }
                lv < 1f || view.level == Level.MONTH -> {
                    // Month <-> week: the picked week row opens to fill the page.
                    val weeks = CalendarLayout.monthWeeks(YearMonth.from(anchor))
                    val row = weeks.indexOfFirst { !anchor.isBefore(it) && anchor.isBefore(it.plusDays(7)) }.coerceAtLeast(0)
                    val mh = with(density) { MONTH_HEAD.toPx() }
                    val rowH = (h - mh) / weeks.size
                    val m = Morph(expand = lv, rowTop = mh + row * rowH, rowH = rowH)
                    MonthPage(anchor, actions, m)
                    Page(CalView(Level.WEEK, anchor), window, sources, actions, m, interactive = false)
                }
                else -> {
                    // Week <-> day: the picked column opens to fill the page, on the day's time grid.
                    val p = lv - 1f
                    val sel = (anchor.toEpochDay() - ws.toEpochDay()).toInt()
                    // The day under the week, so the week's band covers the day's grid until it slides away.
                    Page(CalView(Level.DAY, anchor), window, sources, actions, Morph(reveal = p, sel = sel, gridTop = dayBand), interactive = false)
                    Page(CalView(Level.WEEK, anchor), window, sources, actions, Morph(collapse = p, sel = sel, gridTop = dayBand), interactive = false)
                }
            }
            // Zoom out; hidden on the month, the top level.
            val shown by animateFloatAsState(if (view.level != Level.MONTH) 1f else 0f, label = "cal-up")
            if (shown > 0f) SmallFloatingActionButton(
                onClick = { if (view.level != Level.MONTH) go(view.copy(level = Level.entries[view.level.ordinal - 1])) },
                modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp).graphicsLayer { alpha = shown; scaleX = shown; scaleY = shown },
            ) {
                Icon(painterResource(R.drawable.ph_caret_up), stringResource(R.string.cal_up), Modifier.size(20.dp))
            }
        }
    }
}

private class PageActions(val onWeek: (LocalDate) -> Unit, val onDay: (LocalDate) -> Unit, val onOpen: (Long) -> Unit)

@Composable
private fun Page(v: CalView, window: TimeWindow, sources: List<SourceEntity>, actions: PageActions, morph: Morph, interactive: Boolean) {
    when (v.level) {
        Level.MONTH -> MonthPage(v.anchor, actions, Morph(expand = 0f))
        Level.WEEK -> {
            val ws = CalendarLayout.weekStart(v.anchor)
            TimePage((0..6L).map(ws::plusDays), detailed = false, window, rememberCalData(v.anchor), sources, actions, morph, interactive)
        }
        Level.DAY -> TimePage(listOf(v.anchor), detailed = true, window, rememberCalData(v.anchor), sources, actions, morph, interactive)
    }
}

private fun title(v: CalView, l: Locale): String = when (v.level) {
    Level.MONTH -> v.anchor.format(DateTimeFormatter.ofPattern("LLLL yyyy", l)).capitalized(l)
    Level.WEEK -> {
        val ws = CalendarLayout.weekStart(v.anchor)
        val we = ws.plusDays(6)
        "${ws.format(DateTimeFormatter.ofPattern(if (ws.year == we.year) "dd/MM" else "dd/MM/yyyy"))} – ${we.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))}"
    }
    Level.DAY -> v.anchor.format(DateTimeFormatter.ofPattern("EEEE, dd/MM/yyyy", l)).capitalized(l)
}

/**
 * Horizontal swipe = next / previous period, like a pager: the pages follow the finger, and a swipe
 * past a quarter of the width (or a quick flick) steps. Vertical drags and pinches stay with the grid.
 */
private fun Modifier.periodSwipe(enabled: Boolean, offset: Animatable<Float, *>, width: () -> Float, onStep: (Int) -> Unit) =
    pointerInput(enabled) {
        if (!enabled) return@pointerInput
        coroutineScope {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                var dx = 0f
                val tracker = VelocityTracker()
                val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over -> change.consume(); dx = over } ?: return@awaitEachGesture
                launch { offset.snapTo(dx) }
                val finished = horizontalDrag(start.id) { change ->
                    dx += change.positionChange().x
                    tracker.addPointerInputChange(change)
                    change.consume()
                    launch { offset.snapTo(dx) }
                }
                val v = tracker.calculateVelocity().x
                val far = abs(dx) > width() / 4 || (abs(v) > 800f && abs(dx) > 24.dp.toPx() && v * dx > 0)
                if (finished && far) onStep(if (dx < 0) 1 else -1)
                else launch { offset.animateTo(0f, tween(200)) }
            }
        }
    }

/** Events of the month grid around [anchor] (also covers its week and day), turned into calendar items. */
@Composable
private fun rememberCalData(anchor: LocalDate): CalData {
    val c = LocalAppContainer.current
    val weeks = remember(YearMonth.from(anchor)) { CalendarLayout.monthWeeks(YearMonth.from(anchor)) }
    val fromMs = weeks.first().atStartOfDay(VN_ZONE).toInstant().toEpochMilli()
    val toMs = weeks.last().plusDays(7).atStartOfDay(VN_ZONE).toInstant().toEpochMilli()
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

private fun weekAllDayRows(items: List<CalItem>, ws: LocalDate) = min(2, (0..6L).maxOf { CalendarLayout.allDayOn(items, ws.plusDays(it)).size })
private fun dayAllDayRows(items: List<CalItem>, day: LocalDate) = min(4, CalendarLayout.allDayOn(items, day).size)

/** Height of the band above a time grid: the week's day header, the all-day rows, the divider. */
private fun bandPx(d: Density, allDayRows: Int, head: Boolean): Float = with(d) {
    (if (head) WEEK_HEAD.toPx() else 0f) + (if (allDayRows > 0) (CHIP_ROW * allDayRows + 4.dp).toPx() else 0f) + 1.dp.toPx()
}

@Composable
private fun locale(): Locale = LocalConfiguration.current.locales[0]

private fun String.capitalized(l: Locale) = replaceFirstChar { it.titlecase(l) }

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

/**
 * The month grid. While [morph] expands it (0 -> 1) into the week of its anchor, the columns make room
 * for the time column on the left, the picked row and the rows above slide up to the top, the rows below
 * slide down, and all of them fade under the week page growing out of the picked row. Nothing is scaled,
 * so the text never stretches.
 */
@Composable
private fun MonthPage(anchor: LocalDate, actions: PageActions, morph: Morph) {
    val l = locale()
    val ym = YearMonth.from(anchor)
    val weeks = remember(ym) { CalendarLayout.monthWeeks(ym) }
    val data = rememberCalData(anchor)
    val today = LocalDate.now(VN_ZONE)
    val e = morph.expand
    val sel = weeks.indexOfFirst { !anchor.isBefore(it) && anchor.isBefore(it.plusDays(7)) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val h = constraints.maxHeight.toFloat()
        Column(Modifier.fillMaxSize().padding(start = TIME_COL * e)) {
            Row(Modifier.fillMaxWidth().height(MONTH_HEAD).graphicsLayer { alpha = 1f - e }, verticalAlignment = Alignment.CenterVertically) {
                (0..6L).forEach { d ->
                    Text(
                        weeks.first().plusDays(d).dayOfWeek.getDisplayName(TextStyle.SHORT, l),
                        style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 1,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                    )
                }
            }
            weeks.forEachIndexed { i, ws ->
                // The whole row opens its week; land on a day inside this month so "up" returns here.
                val target = (0..6L).map(ws::plusDays).firstOrNull { YearMonth.from(it) == ym } ?: ws
                Column(
                    Modifier.weight(1f).fillMaxWidth()
                        .graphicsLayer {
                            if (e == 0f) return@graphicsLayer
                            alpha = 1f - e
                            translationY = if (i <= sel) -e * morph.rowTop else e * (h - (morph.rowTop + morph.rowH))
                        }
                        .clickable { actions.onWeek(target) },
                ) {
                    HorizontalDivider()
                    Row(Modifier.weight(1f)) {
                        (0..6L).forEach { d ->
                            val day = ws.plusDays(d)
                            MonthCell(day, YearMonth.from(day) == ym, day == today, CalendarLayout.onDay(data.items, day), Modifier.weight(1f).fillMaxHeight())
                        }
                    }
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

/**
 * Time column + one column per day under a band (week: day names and dates; both: all-day items).
 * Pinch to zoom (24 h down to 10 min per screen), drag to scroll. Week ([detailed] false): tapping a
 * column opens that day. Day: tapping an item opens it. The week has no hour lines, the day does.
 */
@Composable
private fun TimePage(
    days: List<LocalDate>, detailed: Boolean, window: TimeWindow, data: CalData, sources: List<SourceEntity>,
    actions: PageActions, m: Morph, interactive: Boolean,
) {
    val l = locale()
    val today = LocalDate.now(VN_ZONE)
    val density = LocalDensity.current
    val allDay = days.map { CalendarLayout.allDayOn(data.items, it) }
    val rows = min(if (detailed) 4 else 2, allDay.maxOf { it.size })
    val band = bandPx(density, rows, head = !detailed)
    val gridTop = m.gridTop ?: band
    val week = !detailed

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val tc = with(density) { TIME_COL.toPx() }
        val e = m.expand
        // Month -> week: the day columns start as wide as the month's and make room for the time column.
        val left = lerp(0f, tc, e)
        val leftDp = with(density) { left.toDp() }
        val colW = (w - left) / 7
        val area = w - left
        // Left edge and width of column j inside the day area. Week <-> day: the picked column's edges move
        // to the area's edges and the others slide out beside it; laid out for real, so text reflows, not stretches.
        fun col(j: Int): Pair<Float, Float> = when {
            week && m.collapse > 0f -> {
                val c = m.collapse
                val selX = lerp(m.sel * colW, 0f, c)
                val selW = lerp(colW, area, c)
                when {
                    j < m.sel -> selX - (m.sel - j) * colW to colW
                    j == m.sel -> selX to selW
                    else -> selX + selW + (j - m.sel - 1) * colW to colW
                }
            }
            !week && m.reveal < 1f -> lerp(m.sel * colW, 0f, m.reveal) to lerp(colW, area, m.reveal)
            week -> j * colW to colW
            else -> 0f to area
        }
        val colAlpha = if (week) 1f - m.collapse else m.reveal
        fun colMod(j: Int): Modifier {
            val (x, cw) = col(j)
            return Modifier.offset { IntOffset(x.roundToInt(), 0) }.width(with(density) { cw.toDp() }).graphicsLayer { alpha = colAlpha }
        }
        // The grid grows out of the month row it was ([rowTop], [rowH]).
        val gridY = lerp(m.rowTop, gridTop, e)
        val gridH = lerp(m.rowH, h - gridTop, e)
        val step = CalendarLayout.labelStep(window.span, gridH, with(density) { 32.dp.toPx() })

        // The time grid.
        Box(
            Modifier.fillMaxWidth().height(with(density) { gridH.toDp() }).offset { IntOffset(0, gridY.roundToInt()) }
                .graphicsLayer { if (e < 1f) alpha = e }
                .then(if (interactive) Modifier.pointerInput(Unit) { zoomPanFling(window) } else Modifier),
        ) {
            TimeColumn(
                window, step,
                Modifier.offset { IntOffset((left - tc).roundToInt(), 0) }.width(TIME_COL).fillMaxHeight().graphicsLayer {
                    // Week <-> day: the week page draws it; the day page's copy would double it.
                    if (!week && m.reveal < 1f) alpha = 0f
                },
            )
            Box(Modifier.padding(start = leftDp).fillMaxSize().clipToBounds()) {
                days.forEachIndexed { j, day ->
                    DayColumn(
                        day, CalendarLayout.piecesOn(data.items, day), window, step, lines = detailed, detailed = detailed,
                        data = data, sources = sources, actions = actions, interactive = interactive,
                        modifier = colMod(j).fillMaxHeight(),
                    )
                }
            }
        }

        // The band, drawn over the grid: on the way to a day it slides up and uncovers the grid's top.
        Column(
            // The layer before the background, so the background fades and slides with the rest.
            Modifier.fillMaxWidth().height(with(density) { band.toDp() })
                .graphicsLayer {
                    when {
                        e < 1f -> alpha = e
                        week && m.collapse > 0f -> { translationY = -m.collapse * band; alpha = 1f - m.collapse }
                        !week && m.reveal < 1f -> alpha = m.reveal
                    }
                }
                .background(MaterialTheme.colorScheme.surface),
        ) {
            if (week) Box(Modifier.fillMaxWidth().height(WEEK_HEAD).padding(start = leftDp).clipToBounds()) {
                days.forEachIndexed { j, d ->
                    Column(
                        colMod(j).fillMaxHeight().then(if (interactive) Modifier.clickable { actions.onDay(d) } else Modifier),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                    ) {
                        Text(d.dayOfWeek.getDisplayName(TextStyle.SHORT, l), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        Text(
                            "${d.dayOfMonth}", style = MaterialTheme.typography.labelLarge, maxLines = 1,
                            color = if (d == today) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            fontWeight = if (d == today) FontWeight.Bold else null,
                        )
                    }
                }
            }
            if (rows > 0) Box(Modifier.fillMaxWidth().padding(vertical = 2.dp).padding(start = leftDp).clipToBounds()) {
                allDay.forEachIndexed { j, list ->
                    Column(colMod(j).padding(horizontal = 1.dp)) {
                        list.take(rows).forEach { i ->
                            val (bg, fg) = itemColors(i)
                            Text(
                                i.title, style = MaterialTheme.typography.labelSmall, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth().height(CHIP_ROW).padding(vertical = 1.dp).alpha(if (i.going) 1f else 0.6f)
                                    .clip(MaterialTheme.shapes.extraSmall).background(bg)
                                    .then(if (detailed && interactive) Modifier.clickable { actions.onOpen(i.eventId) } else Modifier)
                                    .padding(horizontal = 4.dp),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            HorizontalDivider()
        }
    }
}

/** Minutes of the visible labels, [step] apart. */
private fun labelMinutes(window: TimeWindow, step: Int): List<Int> {
    // A morph can draw before midnight; there are no labels there.
    val first = (ceil(window.start / step).toInt() * step).coerceAtLeast(0)
    return (first until CalendarLayout.DAY_MIN step step).takeWhile { it <= window.start + window.span }
}

/** The hour labels, centered in their column. */
@Composable
private fun TimeColumn(window: TimeWindow, step: Int, modifier: Modifier) {
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    BoxWithConstraints(modifier.clipToBounds()) {
        val ppm = constraints.maxHeight / window.span
        labelMinutes(window, step).forEach { min ->
            val y = ((min - window.start) * ppm).roundToInt()
            Text(
                "%02d:%02d".format(min / 60, min % 60), style = MaterialTheme.typography.labelSmall, color = labelColor,
                textAlign = TextAlign.Center, maxLines = 1,
                modifier = Modifier.fillMaxWidth().offset { IntOffset(0, (y - 6.dp.roundToPx()).coerceAtLeast(0)) },
            )
        }
    }
}

@Composable
private fun DayColumn(
    day: LocalDate, pieces: List<io.github.ngth1010v.campusradar.domain.DayPiece>, window: TimeWindow, step: Int, lines: Boolean, detailed: Boolean,
    data: CalData, sources: List<SourceEntity>, actions: PageActions, interactive: Boolean, modifier: Modifier,
) {
    val density = LocalDensity.current
    val lineColor = MaterialTheme.colorScheme.outlineVariant
    BoxWithConstraints(
        modifier.clipToBounds().then(
            if (!detailed && interactive) Modifier.pointerInput(day) { detectTapGestures { actions.onDay(day) } } else Modifier,
        ),
    ) {
        val hPx = constraints.maxHeight.toFloat()
        val wPx = constraints.maxWidth.toFloat()
        val start = window.start
        val span = window.span
        val ppm = hPx / span
        Canvas(Modifier.fillMaxSize()) {
            drawLine(lineColor, Offset(0f, 0f), Offset(0f, size.height), strokeWidth = 1f)
            if (lines) labelMinutes(window, step).forEach { min ->
                val y = (min - start) * ppm
                drawLine(lineColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
            }
        }
        pieces.filter { it.endMin > start && it.startMin < start + span }.forEach { p ->
            val laneW = wPx / p.lanes
            val x = p.lane * laneW
            val y = (p.startMin - start) * ppm
            val hBlock = (p.endMin - p.startMin) * ppm
            Block(
                p.item, detailed,
                source = data.events[p.item.eventId]?.sourceId?.let { id -> sources.firstOrNull { it.id == id }?.label },
                onClick = if (detailed && interactive) ({ actions.onOpen(p.item.eventId) }) else null,
                modifier = Modifier
                    .offset { IntOffset(x.roundToInt() + 1, y.roundToInt() + 1) }
                    .requiredSize(with(density) { (laneW - 2).coerceAtLeast(1f).toDp() }, with(density) { (hBlock - 2).coerceAtLeast(1f).toDp() }),
            )
        }
    }
}

/**
 * Pinch to zoom, drag to scroll, and keep scrolling after a one-finger drag is released (fling).
 * A drag that starts mostly sideways is left alone: it belongs to the period swipe.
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
        var drift = Offset.Zero
        do {
            val event = awaitPointerEvent()
            if (event.changes.any { it.isConsumed }) break
            val zoom = event.calculateZoom()
            val pan = event.calculatePan()
            if (event.changes.size > 1) pinched = true
            if (!moving) {
                drift += pan
                if (zoom != 1f || pinched) moving = true
                else if (drift.getDistance() > viewConfiguration.touchSlop) {
                    if (abs(drift.x) > abs(drift.y)) break
                    moving = true
                }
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
