package com.example.todowallapp.ui.screens

import com.example.todowallapp.data.model.CalendarEvent
import com.example.todowallapp.data.model.CalendarViewMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarScreenModelTest {

    private val start = LocalDate.of(2026, 12, 11)

    private fun event(id: String, startTime: LocalDateTime, endTime: LocalDateTime? = null) =
        CalendarEvent(id = id, title = id, startDateTime = startTime, endDateTime = endTime)

    @Test
    fun threeDayDates_isStartDateAndTheTwoDaysAfter() {
        assertEquals(
            listOf(start, start.plusDays(1), start.plusDays(2)),
            threeDayDates(start)
        )
    }

    @Test
    fun buildThreeDaySlots_hasThreeColumnsCoveringSevenToTwentyThree() {
        val columns = buildThreeDaySlots(start, emptyList())

        assertEquals(3, columns.size)
        columns.forEachIndexed { column, slots ->
            val date = start.plusDays(column.toLong())
            assertEquals(32, slots.size)
            assertEquals(date.atTime(7, 0), slots.first().start)
            assertEquals(date.atTime(22, 30), slots.last().start)
            assertTrue(slots.all { it.events.isEmpty() })
        }
    }

    @Test
    fun buildThreeDaySlots_placesEventInItsColumnAndSlot() {
        val secondDay = start.plusDays(1)
        val meeting = event("meeting", secondDay.atTime(9, 0), secondDay.atTime(9, 30))

        val columns = buildThreeDaySlots(start, listOf(meeting))

        assertTrue(columns[0].all { it.events.isEmpty() })
        assertTrue(columns[2].all { it.events.isEmpty() })
        val busy = columns[1].filter { it.events.isNotEmpty() }
        assertEquals(1, busy.size)
        assertEquals(secondDay.atTime(9, 0), busy.single().start)
        assertEquals(listOf(meeting), busy.single().events)
    }

    @Test
    fun buildThreeDaySlots_longEventFillsEverySlotItOverlaps() {
        val block = event("block", start.atTime(10, 0), start.atTime(11, 30))

        val busyStarts = buildThreeDaySlots(start, listOf(block))[0]
            .filter { it.events.isNotEmpty() }
            .map { it.start }

        assertEquals(
            listOf(start.atTime(10, 0), start.atTime(10, 30), start.atTime(11, 0)),
            busyStarts
        )
    }

    @Test
    fun buildThreeDaySlots_ignoresEventsOutsideTheThreeDays() {
        val before = event("before", start.minusDays(1).atTime(9, 0), start.minusDays(1).atTime(10, 0))
        val after = event("after", start.plusDays(3).atTime(9, 0), start.plusDays(3).atTime(10, 0))

        val columns = buildThreeDaySlots(start, listOf(before, after))

        assertTrue(columns.flatten().all { it.events.isEmpty() })
    }

    @Test
    fun calendarHeaderTitle_monthViewShowsMonthAndYear() {
        val expected = start.format(DateTimeFormatter.ofPattern("MMMM yyyy"))

        assertEquals(expected, calendarHeaderTitle(start, CalendarViewMode.MONTH))
        assertTrue(calendarHeaderTitle(start, CalendarViewMode.MONTH).endsWith("2026"))
    }

    @Test
    fun calendarHeaderTitle_weekShowsTheDrawnWeek() {
        // Friday Dec 11 2026 sits in the week Sunday Dec 6 to Saturday Dec 12.
        val expected = "${LocalDate.of(2026, 12, 6).format(DateTimeFormatter.ofPattern("MMM d"))} – 12"

        assertEquals(expected, calendarHeaderTitle(start, CalendarViewMode.WEEK))
    }

    @Test
    fun calendarHeaderTitle_threeDayShowsTheThreeDrawnDays() {
        val expected = "${start.format(DateTimeFormatter.ofPattern("MMM d"))} – 13"

        assertEquals(expected, calendarHeaderTitle(start, CalendarViewMode.THREE_DAY))
    }

    @Test
    fun calendarRangeTitle_namesBothMonthsAcrossAMonthEnd() {
        val first = LocalDate.of(2026, 11, 29)
        val last = LocalDate.of(2026, 12, 5)
        val format = DateTimeFormatter.ofPattern("MMM d")

        assertEquals("${first.format(format)} – ${last.format(format)}", calendarRangeTitle(first, last))
    }

    @Test
    fun weekDates_isTheSundayToSaturdayWeekHoldingTheDate() {
        val week = weekDates(start)

        assertEquals(7, week.size)
        assertEquals(LocalDate.of(2026, 12, 6), week.first())
        assertEquals(LocalDate.of(2026, 12, 12), week.last())
        assertTrue(start in week)
    }

    @Test
    fun weekStartOf_aSundayIsItsOwnWeekStart() {
        val sunday = LocalDate.of(2026, 12, 6)

        assertEquals(sunday, weekStartOf(sunday))
        assertEquals(sunday, weekStartOf(LocalDate.of(2026, 12, 12)))
        assertEquals(LocalDate.of(2026, 12, 13), weekStartOf(LocalDate.of(2026, 12, 13)))
    }

    @Test
    fun dateCursor_threeFastDetentsMoveThreeDays() {
        val cursor = CalendarDateCursor(start)

        // Three detents before the screen recomposes; the stale composed date comes back between.
        cursor.step(1)
        cursor.sync(start)
        cursor.step(1)
        cursor.step(1)

        assertEquals(start.plusDays(3), cursor.current)
    }

    @Test
    fun dateCursor_echoesOfItsOwnStepsDoNotPullItBack() {
        val cursor = CalendarDateCursor(start)
        cursor.step(1)
        cursor.step(1)
        cursor.step(1)

        cursor.sync(start.plusDays(1))
        cursor.sync(start.plusDays(2))
        assertEquals(start.plusDays(3), cursor.current)

        cursor.sync(start.plusDays(3))
        assertEquals(start.plusDays(3), cursor.current)
    }

    @Test
    fun dateCursor_conflatedEchoesStillSettle() {
        val cursor = CalendarDateCursor(start)
        cursor.step(1)
        cursor.step(1)
        cursor.step(1)

        // The flow skipped the first two values.
        cursor.sync(start.plusDays(3))
        cursor.step(-1)

        assertEquals(start.plusDays(2), cursor.current)
    }

    @Test
    fun dateCursor_anOutsideChangeMovesTheCursor() {
        val cursor = CalendarDateCursor(start)
        cursor.step(1)

        // The jump back to today, a tap or a header arrow: a date the cursor never sent.
        val today = LocalDate.of(2026, 12, 20)
        cursor.sync(today)

        assertEquals(today, cursor.current)
        assertEquals(today.plusDays(1), cursor.step(1))
    }

    @Test
    fun dateCursor_backAndForthEndsWhereItStarted() {
        val cursor = CalendarDateCursor(start)
        cursor.step(1)
        cursor.step(-1)

        cursor.sync(start.plusDays(1))
        cursor.sync(start)

        assertEquals(start, cursor.current)
    }
}
