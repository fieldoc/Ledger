package com.example.todowallapp.ui.screens

import com.example.todowallapp.data.model.CalendarEvent
import com.example.todowallapp.data.model.CalendarViewMode
import com.example.todowallapp.data.model.occursOn
import com.example.todowallapp.ui.components.CalendarTimeSlot
import com.example.todowallapp.ui.components.buildHalfHourSlots
import java.time.LocalDate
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
