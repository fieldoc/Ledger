package com.example.todowallapp.ui.screens

import com.example.todowallapp.data.model.CalendarEvent
import com.example.todowallapp.data.model.CalendarViewMode
import com.example.todowallapp.data.model.occursOn
import com.example.todowallapp.ui.components.CalendarTimeSlot
import com.example.todowallapp.ui.components.buildHalfHourSlots
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private val CalendarMonthFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM yyyy")
private val CalendarRangeDayFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d")

/** The three day columns of the 3-day view: [startDate] and the two days after it. */
internal fun threeDayDates(startDate: LocalDate): List<LocalDate> =
    listOf(startDate, startDate.plusDays(1), startDate.plusDays(2))

/**
 * The Sunday that starts the week holding [date]. Sunday first, the same as the month grid's
 * rows and the ViewModel's week range, so the week view and the month view agree on a "week".
 */
internal fun weekStartOf(date: LocalDate): LocalDate =
    date.minusDays((date.dayOfWeek.value % 7).toLong())

/** The seven days the week view draws: the Sunday-to-Saturday week that holds [date]. */
internal fun weekDates(date: LocalDate): List<LocalDate> {
    val start = weekStartOf(date)
    return (0L..6L).map { start.plusDays(it) }
}

/**
 * Half-hour slots for each of the [threeDayDates] columns, in column order. Each slot holds the
 * events that overlap it, so an event spanning several slots appears in all of them.
 */
internal fun buildThreeDaySlots(
    startDate: LocalDate,
    events: List<CalendarEvent>
): List<List<CalendarTimeSlot>> =
    threeDayDates(startDate).map { date ->
        val dayEvents = events.filter { it.occursOn(date) }
        buildHalfHourSlots(date, dayEvents)
    }

/** "Dec 6 – 12" inside one month, "Nov 29 – Dec 5" across two. */
internal fun calendarRangeTitle(first: LocalDate, last: LocalDate): String =
    if (first.year == last.year && first.month == last.month) {
        "${first.format(CalendarRangeDayFormatter)} – ${last.dayOfMonth}"
    } else {
        "${first.format(CalendarRangeDayFormatter)} – ${last.format(CalendarRangeDayFormatter)}"
    }

/**
 * Title in the date bar. It always describes what is drawn: the month for the month grid, the
 * week's date range for the week view and the three days for the 3-day view.
 */
internal fun calendarHeaderTitle(date: LocalDate, viewMode: CalendarViewMode): String =
    when (viewMode) {
        CalendarViewMode.MONTH -> date.format(CalendarMonthFormatter)
        CalendarViewMode.WEEK -> weekDates(date).let { calendarRangeTitle(it.first(), it.last()) }
        CalendarViewMode.THREE_DAY -> calendarRangeTitle(date, date.plusDays(2))
    }

// ---- Encoder model for the calendar page ----
//
// Header: the stops run in the same order as the tasks page starts (view switcher, Voice), then
// Settings and the calendar's own controls: previous, next and the view mode. Clockwise past the
// last stop enters the grid; counter-clockwise at the first stop stays there.
//
// Grid: clockwise past the last day the view draws moves into the next period; counter-clockwise
// before the first day it draws goes to the header's last stop. Rotation never changes the view
// mode: only a click on the view-mode control (or on a day, which drills in) does.

/** The calendar page's header controls, in encoder order. */
internal enum class CalendarHeaderStop { PAGE_SWITCHER, VOICE, SETTINGS, PREVIOUS, NEXT, VIEW_MODE }

/** The header stops in encoder order. Voice is left out while it is hidden. */
internal fun calendarHeaderStops(voiceVisible: Boolean): List<CalendarHeaderStop> =
    CalendarHeaderStop.entries.filter { it != CalendarHeaderStop.VOICE || voiceVisible }

/**
 * Where one detent moves header focus. Null means focus leaves the header for the grid
 * (clockwise past the last stop). Counter-clockwise at the first stop stays put, with no wrap.
 */
internal fun calendarHeaderStep(
    current: CalendarHeaderStop,
    clockwise: Boolean,
    stops: List<CalendarHeaderStop>
): CalendarHeaderStop? {
    val index = stops.indexOf(current)
    if (index < 0) return stops.firstOrNull()
    return if (clockwise) stops.getOrNull(index + 1) else stops[(index - 1).coerceAtLeast(0)]
}

/** The view a click on the view-mode control moves to: Month, Week, 3-day, then Month again. */
internal fun nextCalendarViewMode(mode: CalendarViewMode): CalendarViewMode = when (mode) {
    CalendarViewMode.MONTH -> CalendarViewMode.WEEK
    CalendarViewMode.WEEK -> CalendarViewMode.THREE_DAY
    CalendarViewMode.THREE_DAY -> CalendarViewMode.MONTH
}

/** The date the previous or next control moves to: a month, a week or a day, as the view draws. */
internal fun calendarPeriodStep(date: LocalDate, viewMode: CalendarViewMode, forward: Boolean): LocalDate {
    val sign = if (forward) 1L else -1L
    return when (viewMode) {
        CalendarViewMode.MONTH -> date.plusMonths(sign)
        CalendarViewMode.WEEK -> date.plusWeeks(sign)
        CalendarViewMode.THREE_DAY -> date.plusDays(sign)
    }
}

/**
 * True when [date] is the first day the Month or Week view draws, so a counter-clockwise detent
 * there goes to the header. Month: the 1st. Week: the Sunday.
 */
internal fun isFirstGridDay(date: LocalDate, viewMode: CalendarViewMode): Boolean = when (viewMode) {
    CalendarViewMode.MONTH -> date.dayOfMonth == 1
    CalendarViewMode.WEEK -> date <= weekStartOf(date)
    CalendarViewMode.THREE_DAY -> false
}

/** First hour of the 3-day grid. Matches the default of buildHalfHourSlots. */
internal const val THREE_DAY_START_HOUR = 7

/** Half-hour rows in the 3-day grid: 07:00 to 22:30. Matches buildHalfHourSlots. */
internal const val THREE_DAY_SLOT_COUNT = (23 - THREE_DAY_START_HOUR) * 2

/** The encoder's place in the 3-day grid: a day column (0 to 2) and a half-hour row. */
internal data class ThreeDayCursor(val column: Int, val slot: Int)

/** The half-hour row holding [time], kept inside the grid (before 07:00 is the first row). */
internal fun threeDaySlotIndexAt(time: LocalTime, slotCount: Int = THREE_DAY_SLOT_COUNT): Int =
    ((time.hour - THREE_DAY_START_HOUR) * 2 + time.minute / 30)
        .coerceIn(0, (slotCount - 1).coerceAtLeast(0))

/**
 * Where the 3-day cursor starts when the view opens or the grid gains encoder focus: the row
 * holding the current time when today is one of the three days, otherwise [firstVisibleSlot] in
 * the first column.
 */
internal fun threeDayEntryCursor(
    startDate: LocalDate,
    now: LocalDateTime,
    firstVisibleSlot: Int,
    slotCount: Int = THREE_DAY_SLOT_COUNT
): ThreeDayCursor {
    val todayColumn = threeDayDates(startDate).indexOf(now.toLocalDate())
    return if (todayColumn >= 0) {
        ThreeDayCursor(todayColumn, threeDaySlotIndexAt(now.toLocalTime(), slotCount))
    } else {
        ThreeDayCursor(0, firstVisibleSlot.coerceIn(0, (slotCount - 1).coerceAtLeast(0)))
    }
}

/** What one detent does in the 3-day grid. */
internal sealed interface ThreeDayMove {
    /** The cursor moves to another row, possibly in the next or previous column. */
    data class To(val cursor: ThreeDayCursor) : ThreeDayMove

    /** Past the last row of the third day: the view moves on one day and the cursor sits on the new third day's first row. */
    object NextDay : ThreeDayMove

    /** Before the first row of the first day: focus goes to the header's last control. */
    object ToHeader : ThreeDayMove
}

internal fun threeDayRotate(
    cursor: ThreeDayCursor,
    clockwise: Boolean,
    slotCount: Int = THREE_DAY_SLOT_COUNT
): ThreeDayMove {
    val lastSlot = (slotCount - 1).coerceAtLeast(0)
    return if (clockwise) {
        when {
            cursor.slot < lastSlot -> ThreeDayMove.To(cursor.copy(slot = cursor.slot + 1))
            cursor.column < 2 -> ThreeDayMove.To(ThreeDayCursor(cursor.column + 1, 0))
            else -> ThreeDayMove.NextDay
        }
    } else {
        when {
            cursor.slot > 0 -> ThreeDayMove.To(cursor.copy(slot = cursor.slot - 1))
            cursor.column > 0 -> ThreeDayMove.To(ThreeDayCursor(cursor.column - 1, lastSlot))
            else -> ThreeDayMove.ToHeader
        }
    }
}

/** How many whole rows fit in [heightPx] when each row plus its gap takes [stridePx]. */
internal fun wholeRowsThatFit(heightPx: Int, stridePx: Int): Int =
    if (stridePx <= 0 || heightPx <= 0) 0 else heightPx / stridePx

/**
 * The first whole row to show when the 3-day view opens: two rows of context above the cursor
 * (fewer when little fits), never past the point where the last row would leave a gap.
 */
internal fun threeDayInitialFirstRow(cursorSlot: Int, visibleRows: Int, slotCount: Int): Int {
    if (slotCount <= 0) return 0
    val lead = minOf(2, ((visibleRows - 1) / 2).coerceAtLeast(0))
    val maxFirst = (slotCount - visibleRows).coerceAtLeast(0)
    return (cursorSlot - lead).coerceIn(0, maxFirst)
}

/**
 * The first whole row to scroll to so the cursor row stays fully visible with [margin] rows
 * beside it, or null when it already is. [firstRow] is the first whole row now on screen.
 */
internal fun threeDayFollowFirstRow(
    cursorSlot: Int,
    firstRow: Int,
    visibleRows: Int,
    slotCount: Int,
    margin: Int = 1
): Int? {
    if (slotCount <= 0 || visibleRows <= 0 || cursorSlot !in 0 until slotCount) return null
    val m = margin.coerceAtMost(((visibleRows - 1) / 2).coerceAtLeast(0))
    val maxFirst = (slotCount - visibleRows).coerceAtLeast(0)
    val target = when {
        cursorSlot < firstRow + m -> cursorSlot - m
        cursorSlot > firstRow + visibleRows - 1 - m -> cursorSlot - (visibleRows - 1 - m)
        else -> return null
    }.coerceIn(0, maxFirst)
    return if (target == firstRow) null else target
}

/**
 * The date the encoder is on, kept beside the ViewModel's selected date so that fast rotation
 * counts every detent.
 *
 * The key handler can run several times before the screen recomposes with the date from the
 * previous detent. Stepping from the composed date then lands on the same day again and drops
 * detents. Instead each step moves [current] at once and remembers the date it sent. [sync] is
 * fed every composed date: a date this cursor sent is an echo and is only crossed off, while any
 * other new date (the jump back to today, a tap, the header arrows) moves the cursor there.
 */
internal class CalendarDateCursor(initial: LocalDate) {
    var current: LocalDate = initial
        private set

    private var lastComposed: LocalDate = initial
    private val sent = ArrayDeque<LocalDate>()

    /** Moves by [days] and returns the new date, which the caller hands to the ViewModel. */
    fun step(days: Long): LocalDate {
        current = current.plusDays(days)
        sent.addLast(current)
        return current
    }

    /** Called with the selected date of every composition. */
    fun sync(composed: LocalDate) {
        if (composed == lastComposed) return
        lastComposed = composed
        val index = sent.indexOf(composed)
        if (index >= 0) {
            // Our own step coming back. A conflated flow can skip some, so cross off up to it.
            repeat(index + 1) { sent.removeFirst() }
            if (sent.isEmpty()) current = composed
        } else {
            sent.clear()
            current = composed
        }
    }
}

/**
 * Detents closer together than this belong to one continuous turn. A pause longer than this
 * leaves the selection where the user stopped.
 */
internal const val CALENDAR_TURN_BACK_REST_MS = 1_500L

/**
 * What the calendar remembers about the selected date between page visits, so the view-mode
 * control never opens a view on a date the user did not pick.
 *
 * In Month and Week the only way from the grid to the header is to turn back past the first day
 * the view draws (the 1st, or the Sunday), and every detent on the way moves the selection. Those
 * detents are a route to the header, not a choice of day. So a continuous turn back that ends in
 * the header puts the selection back where it was when that turn began ([onLeaveGrid]).
 *
 * The date counts as chosen once the user moves it on purpose this visit: a turn in the grid that
 * comes to rest, a click or tap on a day, previous or next. Until then a new view opens on today
 * ([dateForNewView]), even if the page has been left open past midnight.
 */
internal class CalendarSelectionMemory(private val restMs: Long = CALENDAR_TURN_BACK_REST_MS) {
    /** True once the user has moved the selected date on purpose since the page was entered. */
    var chosen: Boolean = false
        private set

    private var runStart: LocalDate? = null
    private var runStartChosen = false
    private var lastStepBackMs = 0L

    /** The page became the current page. The ViewModel puts the selection back on today. */
    fun onPageEntered() {
        chosen = false
        runStart = null
    }

    /** A move that is a choice in itself: a forward detent, a click or tap on a day, previous or next. */
    fun onChosen() {
        chosen = true
        runStart = null
    }

    /** A counter-clockwise detent in the grid that moved the selection back one day from [from]. */
    fun onStepBack(from: LocalDate, eventTimeMs: Long) {
        if (runStart == null || eventTimeMs - lastStepBackMs > restMs) {
            runStart = from
            runStartChosen = chosen
        }
        chosen = true
        lastStepBackMs = eventTimeMs
    }

    /**
     * Focus leaves the grid for the header with the selection on [current]. Returns the date the
     * selection should be on: where the continuous turn back began, or [current] if there was no
     * such turn (focus left from the first stop at once, or after a pause there).
     */
    fun onLeaveGrid(current: LocalDate, eventTimeMs: Long): LocalDate {
        val start = runStart
        runStart = null
        if (start == null || eventTimeMs - lastStepBackMs > restMs) return current
        chosen = runStartChosen
        return start
    }

    /** The date a view chosen from the header opens on: the chosen date, otherwise today. */
    fun dateForNewView(selected: LocalDate, today: LocalDate): LocalDate =
        if (chosen) selected else today
}
