package com.example.todowallapp.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.todowallapp.data.model.CalendarEvent
import com.example.todowallapp.data.model.PlanBlock
import com.example.todowallapp.data.model.TaskUrgency
import com.example.todowallapp.data.model.WeatherCondition
import com.example.todowallapp.ui.theme.LocalWallColors
import com.example.todowallapp.ui.theme.WallAnimations
import com.example.todowallapp.ui.theme.WallColors
import com.example.todowallapp.ui.screens.threeDayFollowFirstRow
import com.example.todowallapp.ui.screens.threeDayInitialFirstRow
import com.example.todowallapp.ui.screens.wholeRowsThatFit
import com.example.todowallapp.ui.utils.rememberLayoutDimensions
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.min

private val ThreeDayTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/**
 * 3-day landscape calendar view.
 * Renders [startDate, startDate+1, startDate+2] — typically today + next two days.
 * Shared time column on the left with 3 side-by-side day columns.
 * Each day column shows half-hour slots with events.
 *
 * [taskListTitleByTaskId] is accepted for the existing CalendarScreen call but not used here.
 */
@Composable
fun Calendar3DayView(
    startDate: LocalDate,
    /** The three day columns' half-hour slots, built once by the caller (see buildThreeDaySlots). */
    daySlots: List<List<CalendarTimeSlot>>,
    selectedDayOffset: Int,
    selectedSlotIndex: Int,
    selectedEventId: String?,
    onSlotActivated: (LocalDate, LocalDateTime) -> Unit,
    onEventActivated: (CalendarEvent) -> Unit,
    modifier: Modifier = Modifier,
    taskListTitleByTaskId: Map<String, String> = emptyMap(),
    taskUrgencyByTaskId: Map<String, TaskUrgency> = emptyMap(),
    onSlotRangeSelected: (SlotDragRange) -> Unit = {},
    weatherForecast: Map<LocalDate, WeatherCondition> = emptyMap(),
    planBlocks: List<PlanBlock> = emptyList(),
    recentlyCreatedEventIds: Set<String> = emptySet(),
    /** False while encoder focus is in the header: the selected column is outlined in a neutral colour, not coral. */
    showFocus: Boolean = true,
    /** Told the first whole row on screen whenever it changes, so the cursor can start there. */
    onFirstVisibleSlotChange: (Int) -> Unit = {}
) {
    val colors = LocalWallColors.current
    val dims = rememberLayoutDimensions()
    val density = LocalDensity.current

    val exactNowState = produceState(initialValue = LocalDateTime.now()) {
        while (true) {
            value = LocalDateTime.now()
            delay(30_000)
        }
    }
    // Whole minutes: everything but the hour label below changes at a minute or a half-hour
    // boundary at most, and readers are only notified when the minute changes.
    val nowState = remember { derivedStateOf { exactNowState.value.truncatedTo(ChronoUnit.MINUTES) } }

    val days = remember(startDate) {
        listOf(
            startDate,
            startDate.plusDays(1),
            startDate.plusDays(2)
        )
    }

    // For each row, the row whose event chip is drawn over it (see threeDayChipCover). A cursor on
    // a row covered by a chip is shown on the chip itself, so every stop shows focus.
    val chipCover = remember(daySlots) { daySlots.map(::threeDayChipCover) }
    // The chip drawn in each row and how many rows it spans, worked out once per set of slots.
    val chipEvents = remember(daySlots) { daySlots.map { column -> column.map(::threeDayChipEvent) } }
    val chipSpans = remember(daySlots) {
        daySlots.map { column ->
            IntArray(column.size) { row -> threeDayChipSpan(column[row], row, column.size) }
        }
    }

    val slotCount = daySlots.firstOrNull()?.size ?: 0

    // Where "now" sits in the grid. Derived, so a row only recomposes when one of these really
    // changes (a half-hour passes), not on every tick of the clock.
    val rowStartMinutes = remember(daySlots) {
        IntArray(slotCount) { row ->
            val start = daySlots[0][row].start
            start.hour * 60 + start.minute
        }
    }
    val nowInfo by remember(days, rowStartMinutes) {
        derivedStateOf {
            val now = nowState.value
            val todayCol = days.indexOf(now.toLocalDate())
            val nowMinutes = now.hour * 60 + now.minute
            val exactNowTime = exactNowState.value.toLocalTime()
            var pastRows = 0
            var nowRow = -1
            var hiddenHourRow = -1
            for (row in 0 until slotCount) {
                val start = rowStartMinutes[row]
                if (nowMinutes >= start + 30) pastRows++
                else if (nowMinutes >= start) nowRow = row
                // An hour label within 15 minutes of now is left out so the two never overlap.
                if (start % 60 == 0 &&
                    abs(Duration.between(LocalTime.of(start / 60, start % 60), exactNowTime).toMinutes()) < 15
                ) {
                    hiddenHourRow = row
                }
            }
            ThreeDayNow(
                todayCol = todayCol,
                pastRows = pastRows,
                nowRow = if (todayCol >= 0) nowRow else -1,
                hiddenHourRow = if (todayCol >= 0) hiddenHourRow else -1
            )
        }
    }
    // The cursor and focus are read per row through these, so a detent recomposes the rows that
    // gain or lose the highlight and not every visible row.
    val selectedSlotState = rememberUpdatedState(selectedSlotIndex)
    val selectedDayState = rememberUpdatedState(selectedDayOffset)
    val showFocusState = rememberUpdatedState(showFocus)
    val selectedEventIdState = rememberUpdatedState(selectedEventId)
    val latestOnSlotActivated = rememberUpdatedState(onSlotActivated)
    val latestOnEventActivated = rememberUpdatedState(onEventActivated)
    val latestOnSlotRangeSelected = rememberUpdatedState(onSlotRangeSelected)
    val stableOnSlotActivated = remember { { date: LocalDate, time: LocalDateTime ->
        latestOnSlotActivated.value(date, time)
    } }
    val stableOnEventActivated = remember { { event: CalendarEvent ->
        latestOnEventActivated.value(event)
    } }

    // Ghost block lookup: maps the slot index where a ghost block STARTS to the block,
    // per day column. Only ghost (non-existing-event) blocks are surfaced as previews.
    val ghostBlocksByDayAndSlot: Map<Pair<Int, Int>, PlanBlock> = remember(days, planBlocks, slotCount, daySlots) {
        if (planBlocks.isEmpty() || slotCount == 0) {
            emptyMap()
        } else {
            buildMap {
                planBlocks.asSequence()
                    .filter { !it.isExistingEvent }
                    .forEach { block ->
                        val blockDate = block.startTime.toLocalDate()
                        val dayIdx = days.indexOf(blockDate)
                        if (dayIdx < 0) return@forEach
                        val slotsForDay = daySlots.getOrNull(dayIdx) ?: return@forEach
                        val idx = slotsForDay.indexOfFirst { slot ->
                            val end = slot.start.plusMinutes(30)
                            block.startTime >= slot.start && block.startTime < end
                        }
                        if (idx >= 0) {
                            // Only one chip per slot — first writer wins
                            putIfAbsent(dayIdx to idx, block)
                        }
                    }
            }
        }
    }

    // Drag selection state
    var dragStartSlotIdx by remember { mutableIntStateOf(-1) }
    var dragCurrentSlotIdx by remember { mutableIntStateOf(-1) }
    var dragDayColumn by remember { mutableIntStateOf(-1) }
    val isDragging = dragStartSlotIdx >= 0

    // Every half-hour row is the same height, so every hour is the same height and an event never
    // stretches its hour (44 + 28 dp an hour, so 36 dp a row on the wall tablet).
    val rowHeight = (dims.daySlotHeightEmptyHour + dims.daySlotHeightEmptyHalfHour) / 2
    // Room above the first whole row for its hour label, which is centred on the row's top line.
    val listTopPadding = 14.dp
    val stridePx = with(density) { rowHeight.roundToPx() + 1.dp.roundToPx() }
    val listTopPaddingPx = with(density) { listTopPadding.roundToPx() }
    var listHeightPx by remember { mutableIntStateOf(0) }
    val visibleRows = wholeRowsThatFit(listHeightPx - listTopPaddingPx, stridePx)

    // The grid follows the encoder's cursor. When the view opens it snaps so the cursor row sits
    // two rows below the top, on a whole row; after that every move scrolls calmly, and only as
    // far as needed to keep the cursor row whole on screen with a row of margin. The list always
    // has a row's worth of bottom padding, so it never has to settle on a part row at the end.
    val listState = rememberLazyListState()
    var placedInitially by remember { mutableStateOf(false) }
    LaunchedEffect(selectedSlotIndex, startDate, visibleRows, slotCount) {
        if (visibleRows <= 0 || slotCount <= 0 || selectedSlotIndex !in 0 until slotCount) {
            return@LaunchedEffect
        }
        if (!placedInitially) {
            placedInitially = true
            listState.scrollToItem(threeDayInitialFirstRow(selectedSlotIndex, visibleRows, slotCount))
            return@LaunchedEffect
        }
        val firstWholeRow = listState.firstVisibleItemIndex +
            if (listState.firstVisibleItemScrollOffset > 0) 1 else 0
        val target = threeDayFollowFirstRow(selectedSlotIndex, firstWholeRow, visibleRows, slotCount)
            ?: return@LaunchedEffect
        val deltaPx = (target - listState.firstVisibleItemIndex) * stridePx -
            listState.firstVisibleItemScrollOffset
        listState.animateScrollBy(
            deltaPx.toFloat(),
            tween(durationMillis = 280, easing = FastOutSlowInEasing)
        )
    }

    val currentOnFirstVisibleSlotChange by rememberUpdatedState(onFirstVisibleSlotChange)
    LaunchedEffect(listState) {
        snapshotFlow {
            listState.firstVisibleItemIndex + if (listState.firstVisibleItemScrollOffset > 0) 1 else 0
        }.collect { currentOnFirstVisibleSlotChange(it) }
    }

    val dragRange: SlotDragRange? = if (isDragging && dragDayColumn in daySlots.indices) {
        val daySlotList = daySlots[dragDayColumn]
        if (dragStartSlotIdx in daySlotList.indices && dragCurrentSlotIdx in daySlotList.indices) {
            val minIdx = minOf(dragStartSlotIdx, dragCurrentSlotIdx)
            val maxIdx = maxOf(dragStartSlotIdx, dragCurrentSlotIdx)
            SlotDragRange(
                startTime = daySlotList[minIdx].start,
                endTime = daySlotList[maxIdx].start.plusMinutes(30)
            )
        } else null
    } else null

    val timeColumnWidthPx = with(density) { dims.dayTimeColumnWidth.toPx() }
    var totalWidthPx by remember { mutableIntStateOf(0) }

    val columnWidthDp: Dp = if (totalWidthPx > 0) {
        with(density) { ((totalWidthPx - timeColumnWidthPx) / 3f).toDp().coerceAtLeast(0.dp) }
    } else 0.dp

    // Animated x-offset for the focused-column halo — glides between columns.
    val focusedLeft by animateDpAsState(
        targetValue = dims.dayTimeColumnWidth + columnWidthDp * selectedDayOffset.coerceIn(0, 2),
        animationSpec = tween(280, easing = FastOutSlowInEasing),
        label = "threeDayFocusedColumnLeft"
    )

    // Halo alphas are tuned per theme. Dark backgrounds need slightly more accent
    // to read; light backgrounds make even small alphas feel saturated.
    val haloAlphaEdge = if (!showFocus) 0f else if (colors.isDark) 0.10f else 0.05f
    val haloAlphaMid = if (!showFocus) 0f else if (colors.isDark) 0.06f else 0.025f
    val haloBorderAlpha = if (colors.isDark) 0.15f else 0.20f
    val focusedHeaderBorderAlpha = if (colors.isDark) 0.40f else 0.45f

    val haloBrush = remember(colors.accentPrimary, haloAlphaEdge, haloAlphaMid) {
        Brush.verticalGradient(
            0f to colors.accentPrimary.copy(alpha = haloAlphaEdge),
            0.5f to colors.accentPrimary.copy(alpha = haloAlphaMid),
            1f to colors.accentPrimary.copy(alpha = haloAlphaEdge)
        )
    }

    Column(modifier = modifier.fillMaxSize().onSizeChanged { totalWidthPx = it.width }) {
        // Frozen day headers — single baseline-aligned row, no underline.
        Row(modifier = Modifier.fillMaxWidth()) {
            // Time column placeholder (aligns with the time labels below)
            Spacer(modifier = Modifier.width(dims.dayTimeColumnWidth))

            days.forEachIndexed { dayIdx, date ->
                val isToday = dayIdx == nowInfo.todayCol
                val isSelectedDay = dayIdx == selectedDayOffset
                val weatherCondition = weatherForecast[date]
                // Weather tints are opaque, quiet shifts of the page colour; use them as they are.
                val weatherBg = weatherCondition?.tintColor(colors.isDark) ?: Color.Transparent

                val headerShape = MaterialTheme.shapes.extraSmall
                // Focused header: surfaceCard base + a subtle accent overlay so the swatch
                // reads in both themes without hardcoded hex.
                val focusedHeaderTintAlpha = if (!showFocus) 0f else if (colors.isDark) 0.10f else 0.07f
                val headerModifier = if (isSelectedDay) {
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 2.dp, vertical = 2.dp)
                        .background(colors.surfaceCard, headerShape)
                        .background(
                            colors.accentPrimary.copy(alpha = focusedHeaderTintAlpha),
                            headerShape
                        )
                        .border(
                            1.dp,
                            if (showFocus) colors.accentPrimary.copy(alpha = focusedHeaderBorderAlpha) else colors.borderColor,
                            headerShape
                        )
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                } else {
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 2.dp, vertical = 2.dp)
                        .background(weatherBg, headerShape)
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                }

                Row(
                    modifier = headerModifier,
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.Bottom
                ) {
                    Text(
                        text = date.dayOfWeek.getDisplayName(TextStyle.SHORT, LocalLocale.current.platformLocale),
                        style = MaterialTheme.typography.labelSmall,
                        color = headerDowColor(isToday, isSelectedDay, colors),
                        modifier = Modifier.alignByBaseline()
                    )
                    if (isToday) {
                        // Quiet today marker; the coral border above is encoder focus only.
                        TodayDateBadge(
                            text = date.dayOfMonth.toString(),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.alignByBaseline()
                        )
                    } else {
                        Text(
                            text = date.dayOfMonth.toString(),
                            style = MaterialTheme.typography.titleSmall,
                            color = headerNumColor(isSelectedDay, colors),
                            modifier = Modifier.alignByBaseline()
                        )
                    }
                    if (weatherCondition != null && weatherCondition != WeatherCondition.PARTLY_CLOUDY) {
                        WeatherIcon(
                            condition = weatherCondition,
                            tint = colors.calendarTextSecondary,
                            size = 18.dp,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                    }
                }
            }
        }

        // Slot grid container — wraps LazyColumn so we can overlay halo + hairlines
        // across the entire grid height (not per-row).
        Box(modifier = Modifier.fillMaxSize()) {
            // 1. Focused-column halo — drawn ONCE behind the slot grid so it glides
            //    between columns instead of stuttering.
            if (columnWidthDp > 0.dp) {
                Box(
                    modifier = Modifier
                        .offset { IntOffset(focusedLeft.roundToPx(), 0) }
                        .width(columnWidthDp)
                        .fillMaxHeight()
                        .background(
                            brush = haloBrush,
                            shape = MaterialTheme.shapes.extraSmall
                        )
                        .border(
                            1.dp,
                            if (showFocus) colors.accentPrimary.copy(alpha = haloBorderAlpha) else colors.borderColor,
                            MaterialTheme.shapes.extraSmall
                        )
                )
            }

            // 2. Slot rows
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { listHeightPx = it.height }
                    .pointerInput(daySlots, timeColumnWidthPx, totalWidthPx) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { offset ->
                                if (totalWidthPx <= 0) return@detectDragGesturesAfterLongPress
                                val columnAreaWidth = (totalWidthPx - timeColumnWidthPx) / 3f
                                val xInColumns = offset.x - timeColumnWidthPx
                                val col = if (xInColumns < 0) -1
                                    else (xInColumns / columnAreaWidth).toInt().coerceIn(0, 2)
                                val hitItem = listState.layoutInfo.visibleItemsInfo.find { item ->
                                    offset.y >= item.offset && offset.y < item.offset + item.size
                                }
                                val idx = if (hitItem != null) {
                                    hitItem.index.coerceIn(0, slotCount - 1)
                                } else -1
                                if (col in 0..2 && idx >= 0) {
                                    dragDayColumn = col
                                    dragStartSlotIdx = idx
                                    dragCurrentSlotIdx = idx
                                }
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                val visibleSlots = listState.layoutInfo.visibleItemsInfo
                                val hitItem = visibleSlots.find { item ->
                                    change.position.y >= item.offset &&
                                        change.position.y < item.offset + item.size
                                }
                                val idx = when {
                                    hitItem != null -> hitItem.index
                                    visibleSlots.isNotEmpty() &&
                                        change.position.y < visibleSlots.first().offset ->
                                        visibleSlots.first().index
                                    visibleSlots.isNotEmpty() ->
                                        visibleSlots.last().index
                                    else -> dragCurrentSlotIdx
                                }
                                dragCurrentSlotIdx = idx.coerceIn(0, slotCount - 1)
                            },
                            onDragEnd = {
                                val startIdx = dragStartSlotIdx
                                val endIdx = dragCurrentSlotIdx
                                val dayCol = dragDayColumn
                                if (startIdx >= 0 && endIdx >= 0 && dayCol in daySlots.indices) {
                                    val daySlotList = daySlots[dayCol]
                                    if (startIdx in daySlotList.indices && endIdx in daySlotList.indices) {
                                        val minIdx = minOf(startIdx, endIdx)
                                        val maxIdx = maxOf(startIdx, endIdx)
                                        val range = SlotDragRange(
                                            startTime = daySlotList[minIdx].start,
                                            endTime = daySlotList[maxIdx].start.plusMinutes(30)
                                        )
                                        if (range.durationMinutes >= 30) {
                                            latestOnSlotRangeSelected.value(range)
                                        }
                                    }
                                }
                                dragStartSlotIdx = -1
                                dragCurrentSlotIdx = -1
                                dragDayColumn = -1
                            },
                            onDragCancel = {
                                dragStartSlotIdx = -1
                                dragCurrentSlotIdx = -1
                                dragDayColumn = -1
                            }
                        )
                    },
                userScrollEnabled = !isDragging,
                // Top: room for the first row's hour label. Bottom: one row, so the list can
                // always rest with a whole row at the top.
                contentPadding = PaddingValues(top = listTopPadding, bottom = rowHeight + 1.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                items(
                    count = slotCount,
                    key = { idx -> "slot_$idx" },
                    contentType = { "slot" }
                ) { slotIdx ->
                    val timeSlot = daySlots[0][slotIdx]
                    val slotTime = timeSlot.start
                    val isOnTheHour = slotTime.minute == 0
                    val info = nowInfo
                    val isNowRow = info.nowRow == slotIdx
                    // Which column's cursor is on this row (-1 for none). Derived per row, so only
                    // the two rows that gain or lose the highlight recompose on a detent.
                    val selectedColumn by remember(slotIdx, chipCover) {
                        derivedStateOf {
                            if (!showFocusState.value) {
                                -1
                            } else {
                                val column = selectedDayState.value
                                val focusRow = threeDayFocusRow(chipCover.getOrNull(column), selectedSlotState.value)
                                if (slotIdx == focusRow) column else -1
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(rowHeight),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Time gutter. Hour labels sit centred on the hour line (the top edge of
                        // an on-the-hour row); the live time sits on the now line. An hour label
                        // within 15 minutes of now is left out so the two never overlap.
                        val showHourLabel = isOnTheHour && info.hiddenHourRow != slotIdx
                        Box(
                            modifier = Modifier
                                .width(dims.dayTimeColumnWidth)
                                .fillMaxHeight()
                                .padding(end = 4.dp)
                        ) {
                            if (showHourLabel) {
                                Text(
                                    text = slotTime.format(ThreeDayTimeFormatter),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.calendarTextSecondary,
                                    maxLines = 1,
                                    modifier = Modifier.centredOnY(0.dp)
                                )
                            }
                            if (isNowRow) {
                                NowTimeLabel(nowState = nowState, rowHeight = rowHeight)
                            }
                        }

                        // 3 day columns
                        days.forEachIndexed { dayIdx, date ->
                            val slot = daySlots[dayIdx][slotIdx]
                            // The cursor is highlighted only while encoder focus is in the grid.
                            // On a row under an event chip, the chip that covers it shows focus.
                            val isSelected = selectedColumn == dayIdx
                            val isTodayColumn = dayIdx == info.todayCol
                            val hasNow = isTodayColumn && isNowRow

                            val slotInDragRange = dragDayColumn == dayIdx && dragRange?.let { range ->
                                slot.start < range.endTime && slot.start.plusMinutes(30) > range.startTime
                            } == true

                            // Multi-slot event handling: render the chip ONLY at the start slot,
                            // expanded to span all covered rows. Continuation slots paint nothing,
                            // so the tall chip from the start slot covers them visually.
                            //
                            // Pick the first event that ACTUALLY starts in this slot — not just
                            // slot.events.first(), which could be a continuation. This makes a
                            // concurrent new event B at slot N visible even when an earlier
                            // event A is continuing through slot N.
                            val renderedEvent = chipEvents[dayIdx][slotIdx]
                            val eventStartsHere = renderedEvent != null
                            val eventSpanSlots = chipSpans[dayIdx][slotIdx]

                            // Past-of-now recede (today's column only).
                            // For chips: fade based on the event's END, not the start cell — a
                            // 09:00–11:00 meeting at 10:30 is currently ongoing and must NOT be
                            // dimmed just because slot 09:00 is in the past.
                            // For continuation slots (events but eventStartsHere=false): alpha
                            // doesn't matter since the cell renders nothing.
                            // For empty cells: fade based on the slot's end vs now.
                            val dimTarget = when {
                                renderedEvent != null -> {
                                    val renderedEnd = renderedEvent.endDateTime
                                        ?: (renderedEvent.startDateTime ?: slot.start).plusMinutes(30)
                                    if (isTodayColumn && renderedEnd <= nowState.value) 0.5f else 1f
                                }
                                slot.events.isNotEmpty() -> 1f
                                else -> if (isTodayColumn && slotIdx < info.pastRows) 0.5f else 1f
                            }

                            ThreeDaySlotCell(
                                slot = slot,
                                renderedEvent = renderedEvent,
                                isOnTheHour = isOnTheHour,
                                isSelected = isSelected,
                                isInDragRange = slotInDragRange,
                                hasNow = hasNow,
                                rowHeight = rowHeight,
                                spanSlots = eventSpanSlots,
                                eventStartsHere = eventStartsHere,
                                nowFraction = if (hasNow) (nowState.value.minute % 30) / 30f else 0f,
                                dimTarget = dimTarget,
                                selectedEventId = if (dayIdx == selectedDayState.value) selectedEventIdState.value else null,
                                taskUrgencyByTaskId = taskUrgencyByTaskId,
                                ghostBlock = ghostBlocksByDayAndSlot[dayIdx to slotIdx],
                                recentlyCreatedEventIds = recentlyCreatedEventIds,
                                onSlotActivated = { stableOnSlotActivated(date, slot.start) },
                                onEventActivated = stableOnEventActivated,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .padding(horizontal = 1.dp)
                            )
                        }
                    }
                }
            }

            // 3. Inter-column hairlines — full-grid-height vertical 1dp dividers between
            //    columns. Drawn over the grid; pointer events continue to pass through the
            //    underlying LazyColumn since these are 1dp and don't intercept gestures.
            if (columnWidthDp > 0.dp) {
                listOf(1, 2).forEach { i ->
                    Box(
                        modifier = Modifier
                            .offset(x = dims.dayTimeColumnWidth + columnWidthDp * i)
                            .width(1.dp)
                            .fillMaxHeight()
                            .background(colors.dividerColor.copy(alpha = 0.7f))
                    )
                }
            }
        }
    }
}

private fun headerDowColor(isToday: Boolean, isSelectedDay: Boolean, colors: WallColors): Color =
    if (isToday || isSelectedDay) colors.textPrimary else colors.calendarTextMuted

private fun headerNumColor(isSelectedDay: Boolean, colors: WallColors): Color =
    if (isSelectedDay) colors.textPrimary else colors.calendarTextSecondary

/** Places a child so its vertical centre sits [y] below the top of its parent. */
private fun Modifier.centredOnY(y: Dp): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) {
        placeable.place(0, y.roundToPx() - placeable.height / 2)
    }
}

@Composable
private fun ThreeDaySlotCell(
    slot: CalendarTimeSlot,
    renderedEvent: CalendarEvent?,
    isOnTheHour: Boolean,
    isSelected: Boolean,
    hasNow: Boolean,
    rowHeight: Dp,
    spanSlots: Int,
    eventStartsHere: Boolean,
    nowFraction: Float,
    /** 0.5 for a cell in today's past, 1 otherwise. The fade to it is drawn, not recomposed. */
    dimTarget: Float,
    selectedEventId: String?,
    taskUrgencyByTaskId: Map<String, TaskUrgency>,
    onSlotActivated: () -> Unit,
    onEventActivated: (CalendarEvent) -> Unit,
    modifier: Modifier = Modifier,
    isInDragRange: Boolean = false,
    ghostBlock: PlanBlock? = null,
    recentlyCreatedEventIds: Set<String> = emptySet()
) {
    val colors = LocalWallColors.current
    val hasEvents = slot.events.isNotEmpty()
    val isHighlighted = isSelected || isInDragRange
    val cellShape = MaterialTheme.shapes.extraSmall
    val cellAlpha = animateFloatAsState(
        targetValue = dimTarget,
        animationSpec = tween(WallAnimations.SHORT),
        label = "threeDayPastAlpha"
    )
    // A cell that draws one shape (nothing, or just the hour hairline) fades by scaling that
    // shape's alpha, which looks the same as fading a layer and needs no offscreen buffer. A cell
    // whose parts overlap (chip, highlight, now line, ghost) keeps the layer so it fades as one.
    val partsOverlap = hasEvents || ghostBlock != null || isHighlighted || hasNow

    Box(
        modifier = modifier
            .graphicsLayer {
                alpha = cellAlpha.value
                compositingStrategy =
                    if (partsOverlap) CompositingStrategy.Auto else CompositingStrategy.ModulateAlpha
            }
            .pointerInput(Unit) { detectTapGestures { onSlotActivated() } }
    ) {
        // Hour-boundary hairline — visible only on empty on-the-hour cells to create rhythm
        if (!hasEvents && isOnTheHour) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .align(Alignment.TopCenter)
                    .background(colors.dividerColor.copy(alpha = 0.6f))
            )
        }

        // Now indicator — single precise hairline at the actual minute, with a leading dot
        // and a soft outer glow. Replaces the old pulsing line + tinted band.
        if (hasNow && !hasEvents) {
            // A quiet neutral line, clearly visible but not coral, which is kept for focus.
            val nowLineColor = colors.calendarTextSecondary
            val lineY = rowHeight * nowFraction
            // Soft outer glow around the line
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset(y = lineY - 1.dp)
                    .height(3.dp)
                    .align(Alignment.TopStart)
                    .background(nowLineColor.copy(alpha = 0.12f))
            )
            // Crisp 1.5dp line
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset(y = lineY)
                    .height(1.5.dp)
                    .align(Alignment.TopStart)
                    .background(nowLineColor)
            )
            // Leading dot
            Box(
                modifier = Modifier
                    .offset(x = (-3).dp, y = lineY - 3.dp)
                    .size(7.dp)
                    .align(Alignment.TopStart)
                    .background(nowLineColor, CircleShape)
            )
        }

        // Cursor and drag highlight on any cell that draws no chip of its own. The cursor is never
        // passed to a row under another row's chip (the chip shows it instead), so this cannot
        // paint over a chip. Same strength as focus elsewhere: a 2 dp coral edge over a tint.
        val chipHere = hasEvents && eventStartsHere && renderedEvent != null
        if ((isSelected && !chipHere) || (isInDragRange && !hasEvents)) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 1.dp, vertical = 2.dp)
                    .background(
                        if (isInDragRange) colors.accentPrimary.copy(alpha = 0.18f)
                        else colors.accentPrimary.copy(alpha = if (colors.isDark) 0.10f else 0.12f),
                        cellShape
                    )
                    .border(2.dp, colors.accentPrimary, cellShape)
            )
        }

        // Ghost plan block — dashed outline + spine, no fill. Reads as provisional at distance.
        if (ghostBlock != null && !hasEvents) {
            val ghostColor = colors.planAccent
            val dashStrokeWidthPx = with(LocalDensity.current) { 1.dp.toPx() }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 1.dp, vertical = 2.dp)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawRoundRect(
                        color = ghostColor.copy(alpha = 0.60f),
                        cornerRadius = CornerRadius(4.dp.toPx()),
                        style = Stroke(
                            width = dashStrokeWidthPx,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f), 0f)
                        )
                    )
                }
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(2.dp)
                            .background(ghostColor.copy(alpha = 0.55f))
                    )
                    Text(
                        text = ghostBlock.title,
                        style = MaterialTheme.typography.labelSmall,
                        color = ghostColor.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }
        }

        // Event chip — only at the start slot. Continuation slots paint nothing so the tall
        // chip from the start slot covers them.
        //
        // Cross-row overdraw safety: covered slots gate every render path on `!hasEvents`
        // (hour-line, selection, now-line, ghost) and `eventStartsHere` (chip), so they
        // produce no paint operations at the chip's overflow Y range. zIndex(1f) is a belt-
        // and-suspenders lift so the chip stacks above siblings within the cell. The
        // remaining LazyColumn scroll-out limitation (chip disappears when start slot leaves
        // the viewport) is accepted scope; an overlay refactor is out of scope here.
        if (hasEvents && eventStartsHere && renderedEvent != null) {
            val event = renderedEvent
            val isEventSelected = event.id == selectedEventId
            val urgency = event.sourceTaskId?.let(taskUrgencyByTaskId::get)
            val accentColor = when (urgency) {
                TaskUrgency.OVERDUE -> colors.urgencyOverdue
                TaskUrgency.DUE_TODAY -> colors.urgencyDueToday
                TaskUrgency.DUE_SOON -> colors.urgencyDueSoon
                // Coral (and the light coral accentWarm) is kept for encoder focus; every other
                // event gets a neutral spine at secondary-text strength.
                else -> colors.calendarTextSecondary
            }

            val chipBg by animateColorAsState(
                targetValue = when {
                    isInDragRange -> colors.accentPrimary.copy(alpha = 0.18f)
                    isEventSelected -> colors.accentPrimary.copy(alpha = 0.20f)
                    // The encoder cursor is on this chip (on any row it covers).
                    isSelected -> lerp(colors.surfaceCard, colors.accentPrimary, if (colors.isDark) 0.10f else 0.12f)
                    event.isPromotedTask -> accentColor.copy(alpha = 0.10f)
                    else -> colors.surfaceCard
                },
                animationSpec = tween(WallAnimations.SHORT),
                label = "threeDayChipBg"
            )

            val chipBorder by animateColorAsState(
                targetValue = when {
                    isHighlighted -> colors.accentPrimary
                    event.isPromotedTask -> accentColor.copy(alpha = 0.45f)
                    else -> colors.borderColor
                },
                animationSpec = tween(WallAnimations.SHORT),
                label = "threeDayChipBorder"
            )

            // Multi-slot height: span * rowHeight + (span - 1) * 1dp of vertical spacing.
            val chipHeight = rowHeight * spanSlots + 1.dp * (spanSlots - 1)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(chipHeight)
                    .zIndex(1f)
                    .padding(horizontal = 1.dp, vertical = 2.dp)
                    .clip(cellShape)
                    .background(chipBg)
                    .border(if (isHighlighted) 2.dp else 1.dp, chipBorder, cellShape)
                    .clickable { onEventActivated(event) }
            ) {
                // Left accent bar — urgency-colored spine
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(2.dp)
                        .background(accentColor)
                )

                Row(
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .fillMaxHeight(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = event.displayTitle(),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isEventSelected) colors.accentPrimary else colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    // Quiet overflow: up to three 3dp dots, then "+N" only if extras > 3.
                    val extras = slot.events.size - 1
                    if (extras > 0) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            repeat(min(extras, 3)) {
                                Box(
                                    modifier = Modifier
                                        .size(3.dp)
                                        .background(colors.calendarTextMuted, CircleShape)
                                )
                            }
                            if (extras > 3) {
                                Text(
                                    text = "+${extras - 3}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.calendarTextMuted,
                                    modifier = Modifier.padding(start = 2.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Pulse highlight for recently created events — fades over 2 seconds
            if (event.id in recentlyCreatedEventIds) {
                val highlightAlpha = remember(event.id) { Animatable(0.35f) }
                LaunchedEffect(event.id) {
                    highlightAlpha.animateTo(0f, animationSpec = tween(durationMillis = 2000))
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(chipHeight)
                        .padding(horizontal = 1.dp, vertical = 2.dp)
                        .clip(cellShape)
                        .background(colors.accentWarm.copy(alpha = highlightAlpha.value))
                )
            }
        }
    }
}

/** What the grid needs to know about "now", so rows compare cheap numbers, not date-times. */
private data class ThreeDayNow(
    /** Which of the three columns is today, or -1 when today is not shown. */
    val todayCol: Int,
    /** Rows that have ended, counted from the first row (today's column dims these). */
    val pastRows: Int,
    /** The row holding now, or -1. */
    val nowRow: Int,
    /** The on-the-hour row whose label sits too close to the time label, or -1. */
    val hiddenHourRow: Int
)

/** The live time in the gutter. Reads the clock here, so a tick recomposes only this label. */
@Composable
private fun NowTimeLabel(nowState: State<LocalDateTime>, rowHeight: Dp) {
    val colors = LocalWallColors.current
    val now = nowState.value
    Text(
        text = now.format(ThreeDayTimeFormatter),
        style = MaterialTheme.typography.labelSmall,
        // Neutral, not coral: coral is kept for encoder focus.
        color = colors.textPrimary,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = Modifier.centredOnY(rowHeight * ((now.minute % 30) / 30f))
    )
}
