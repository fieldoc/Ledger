package com.example.todowallapp.capture

import com.example.todowallapp.data.model.BlockCategory
import com.example.todowallapp.data.model.CalendarEvent
import com.example.todowallapp.data.model.DayPlan
import com.example.todowallapp.data.model.PlanBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class DayPlanTimelineTest {

    private val day = LocalDate.parse("2026-12-13")
    private fun at(h: Int, m: Int = 0): LocalDateTime = day.atTime(h, m)

    private fun block(title: String, start: Int, end: Int, existing: Boolean = false) = PlanBlock(
        title = title,
        startTime = at(start),
        endTime = at(end),
        category = BlockCategory.entries.first(),
        isExistingEvent = existing
    )

    private fun event(id: String, start: Int?, end: Int?, allDay: Boolean = false) = CalendarEvent(
        id = id,
        title = "Event $id",
        startDateTime = start?.let { at(it) },
        endDateTime = end?.let { at(it) },
        isAllDay = allDay
    )

    @Test
    fun `timeline rows are in time order and keep each block's index for removal`() {
        val plan = DayPlan(
            targetDate = day,
            blocks = listOf(
                block("Car wash", 14, 15),
                block("Dentist", 9, 10, existing = true),
                block("Groceries", 11, 12)
            ),
            summary = "",
            confidence = 1f
        )
        val rows = planTimelineRows(plan)
        assertEquals(listOf("Dentist", "Groceries", "Car wash"), rows.map { it.title })
        assertEquals(listOf(1, 2, 0), rows.map { it.blockIndex })
        assertEquals(listOf(true, false, false), rows.map { it.isExisting })
        assertEquals(LocalTime.of(9, 0), rows.first().start)
        assertEquals(LocalTime.of(10, 0), rows.first().end)
    }

    @Test
    fun `at the same start time the existing event comes first`() {
        val plan = DayPlan(
            targetDate = day,
            blocks = listOf(block("Planned", 9, 10), block("Meeting", 9, 10, existing = true)),
            summary = "",
            confidence = 1f
        )
        assertEquals(listOf("Meeting", "Planned"), planTimelineRows(plan).map { it.title })
    }

    @Test
    fun `schedule leaves out events that are over and puts all-day events first`() {
        val entries = todayScheduleEntries(
            events = listOf(
                event("late", 18, 19),
                event("over", 8, 9),
                event("now", 10, 12),
                event("holiday", null, null, allDay = true)
            ),
            now = at(11)
        )
        assertEquals(listOf("holiday", "now", "late"), entries.map { it.eventId })
        assertTrue(entries.first().isAllDay)
        assertEquals(LocalTime.of(10, 0), entries[1].start)
    }

    @Test
    fun `schedule is capped so the section stays short`() {
        val events = (12..20).map { event("e$it", it, it + 1) }
        val entries = todayScheduleEntries(events, now = at(11))
        assertEquals(MAX_SCHEDULE_ENTRIES, entries.size)
        assertEquals("e12", entries.first().eventId)
    }

    @Test
    fun `an event with no end counts as running until its start and no start is skipped`() {
        val entries = todayScheduleEntries(
            events = listOf(event("noEnd", 15, null), event("noStart", null, 16)),
            now = at(11)
        )
        assertEquals(listOf("noEnd"), entries.map { it.eventId })
    }

    @Test
    fun `planner event lines match the prompt format`() {
        val lines = plannerEventLines(listOf(event("a", 9, 10), event("b", null, null, allDay = true)))
        assertEquals(listOf("09:00-10:00 Event a", "All day Event b (all-day)"), lines)
    }
}
