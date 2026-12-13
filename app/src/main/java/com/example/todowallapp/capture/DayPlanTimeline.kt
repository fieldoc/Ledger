package com.example.todowallapp.capture

import com.example.todowallapp.data.model.CalendarEvent
import com.example.todowallapp.data.model.DayPlan
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** 24-hour clock, the format the day planner's prompt uses for events. */
private val PROMPT_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/**
 * One row of the phone's plan timeline. [blockIndex] is the block's place in [DayPlan.blocks],
 * which is what [DayOrganizerCoordinator.confirmRemoveBlock] takes.
 */
data class PlanTimelineRow(
    val blockIndex: Int,
    val title: String,
    val start: LocalTime,
    val end: LocalTime,
    /** An event already on the calendar: shown greyed, and it cannot be removed. */
    val isExisting: Boolean
)

/** The plan's blocks in time order; at the same start time an existing event comes first. */
fun planTimelineRows(plan: DayPlan): List<PlanTimelineRow> =
    plan.blocks.withIndex()
        .sortedWith(compareBy({ it.value.startTime }, { !it.value.isExistingEvent }))
        .map { (index, block) ->
            PlanTimelineRow(
                blockIndex = index,
                title = block.title,
                start = block.startTime.toLocalTime(),
                end = block.endTime.toLocalTime(),
                isExisting = block.isExistingEvent
            )
        }

/** One line of the Today tab's schedule. [start] and [end] are null for an all-day event. */
data class ScheduleEntry(
    val eventId: String,
    val title: String,
    val start: LocalTime?,
    val end: LocalTime?
) {
    val isAllDay: Boolean get() = start == null
}

/** How many events the Today tab's schedule shows at most, so the section stays short. */
const val MAX_SCHEDULE_ENTRIES = 5

/**
 * Today's events that are not over yet, for the Today tab: all-day events first, then timed
 * events by start time. An event that has ended by [now] is left out, and so is a timed event
 * with no start time. At most [limit] entries.
 */
fun todayScheduleEntries(
    events: List<CalendarEvent>,
    now: LocalDateTime,
    limit: Int = MAX_SCHEDULE_ENTRIES
): List<ScheduleEntry> {
    val allDay = events.filter { it.isAllDay }
        .map { ScheduleEntry(it.id, it.title, null, null) }
    val timed = events
        .filter { !it.isAllDay && it.startDateTime != null }
        .filter { event -> (event.endDateTime ?: event.startDateTime!!).isAfter(now) }
        .sortedBy { it.startDateTime }
        .map { ScheduleEntry(it.id, it.title, it.startDateTime!!.toLocalTime(), it.endDateTime?.toLocalTime()) }
    return (allDay + timed).take(limit)
}

/** Today's events as the lines the day planner's prompt expects ("09:00-10:00 Dentist"). */
fun plannerEventLines(events: List<CalendarEvent>): List<String> = events.map { event ->
    if (event.isAllDay) {
        "All day ${event.title} (all-day)"
    } else {
        val start = event.startDateTime?.toLocalTime()?.format(PROMPT_TIME) ?: "?"
        val end = event.endDateTime?.toLocalTime()?.format(PROMPT_TIME) ?: "?"
        "$start-$end ${event.title}"
    }
}
