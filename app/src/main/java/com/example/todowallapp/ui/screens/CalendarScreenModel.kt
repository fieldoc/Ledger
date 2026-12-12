package com.example.todowallapp.ui.screens

import com.example.todowallapp.data.model.CalendarEvent
import com.example.todowallapp.data.model.CalendarViewMode
import com.example.todowallapp.data.model.occursOn
import com.example.todowallapp.ui.components.CalendarTimeSlot
import com.example.todowallapp.ui.components.buildHalfHourSlots
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val CalendarDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, MMM d")
private val CalendarMonthFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM yyyy")

/** The three day columns of the 3-day view: [startDate] and the two days after it. */
internal fun threeDayDates(startDate: LocalDate): List<LocalDate> =
    listOf(startDate, startDate.plusDays(1), startDate.plusDays(2))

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

/** Title in the date bar: month and year for the month grid, weekday and day for week and 3-day. */
internal fun calendarHeaderTitle(date: LocalDate, viewMode: CalendarViewMode): String =
    when (viewMode) {
        CalendarViewMode.MONTH -> date.format(CalendarMonthFormatter)
        else -> date.format(CalendarDateFormatter)
    }
