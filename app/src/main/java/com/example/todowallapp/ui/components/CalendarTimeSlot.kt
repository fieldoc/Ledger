package com.example.todowallapp.ui.components

import com.example.todowallapp.data.model.CalendarEvent
import java.time.LocalDate
import java.time.LocalDateTime

data class CalendarTimeSlot(
    val start: LocalDateTime,
    val events: List<CalendarEvent>
)

fun buildHalfHourSlots(
    date: LocalDate,
    events: List<CalendarEvent>,
    startHour: Int = 7,
    endHourExclusive: Int = 23
): List<CalendarTimeSlot> {
    val slots = mutableListOf<CalendarTimeSlot>()
    var cursor = date.atTime(startHour, 0)
    val end = date.atTime(endHourExclusive, 0)
    while (cursor < end) {
        val next = cursor.plusMinutes(30)
        val slotEvents = events.filter { event ->
            val eventStart = event.startDateTime ?: return@filter false
            val eventEnd = event.endDateTime ?: eventStart.plusMinutes(30)
            eventStart < next && eventEnd > cursor
        }
        slots += CalendarTimeSlot(start = cursor, events = slotEvents)
        cursor = next
    }
    return slots
}

/**
 * Represents a drag-selected range of time slots.
 * [startTime] is always <= [endTime] regardless of drag direction.
 */
data class SlotDragRange(
    val startTime: LocalDateTime,
    val endTime: LocalDateTime
) {
    val durationMinutes: Int
        get() = java.time.Duration.between(startTime, endTime).toMinutes().toInt()
}

/**
 * The event the 3-day view draws as a chip in [slot]: the first one that starts inside it. An
 * event that only continues through the slot is drawn by the chip of the slot it started in.
 */
internal fun threeDayChipEvent(slot: CalendarTimeSlot): CalendarEvent? {
    val slotEnd = slot.start.plusMinutes(30)
    return slot.events.firstOrNull { event ->
        val s = event.startDateTime
        s != null && s >= slot.start && s < slotEnd
    }
}

/**
 * How many half-hour rows the chip drawn in row [slotIndex] spans (0 when no chip starts there),
 * kept inside the [slotCount] rows of the grid.
 */
internal fun threeDayChipSpan(slot: CalendarTimeSlot, slotIndex: Int, slotCount: Int): Int {
    val event = threeDayChipEvent(slot) ?: return 0
    val start = event.startDateTime ?: slot.start
    val end = event.endDateTime ?: start.plusMinutes(30)
    val minutes = java.time.Duration.between(start, end).toMinutes().coerceAtLeast(30L)
    val span = ((minutes + 29L) / 30L).toInt()
    return span.coerceIn(1, (slotCount - slotIndex).coerceAtLeast(1))
}

/**
 * For each row of one 3-day column, the row whose chip is drawn over it, or -1 when no chip
 * covers it. A row where a chip starts maps to itself. Where chips overlap, the later one wins,
 * because it is drawn on top.
 */
internal fun threeDayChipCover(slots: List<CalendarTimeSlot>): IntArray {
    val cover = IntArray(slots.size) { -1 }
    slots.forEachIndexed { index, slot ->
        val span = threeDayChipSpan(slot, index, slots.size)
        for (row in index until (index + span).coerceAtMost(slots.size)) cover[row] = index
    }
    return cover
}

/**
 * The row that shows the cursor when it is on [cursorRow]: the chip's own row when a chip covers
 * it, otherwise the cursor row itself. So the cursor is never hidden under a chip.
 */
internal fun threeDayFocusRow(cover: IntArray?, cursorRow: Int): Int {
    val owner = cover?.getOrNull(cursorRow) ?: -1
    return if (owner >= 0) owner else cursorRow
}
