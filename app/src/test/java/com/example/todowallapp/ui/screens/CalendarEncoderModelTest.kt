package com.example.todowallapp.ui.screens

import com.example.todowallapp.data.model.CalendarViewMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarEncoderModelTest {

    private val stops = calendarHeaderStops(voiceVisible = true)

    @Test
    fun headerStops_startLikeTheTasksPage() {
        assertEquals(
            listOf(
                CalendarHeaderStop.PAGE_SWITCHER,
                CalendarHeaderStop.VOICE,
                CalendarHeaderStop.SETTINGS,
                CalendarHeaderStop.PREVIOUS,
                CalendarHeaderStop.NEXT,
                CalendarHeaderStop.VIEW_MODE
            ),
            stops
        )
    }

    @Test
    fun headerStops_skipVoiceWhileItIsHidden() {
        assertFalse(CalendarHeaderStop.VOICE in calendarHeaderStops(voiceVisible = false))
    }

    @Test
    fun headerStep_counterClockwiseAtTheFirstStopStaysThere() {
        assertEquals(
            CalendarHeaderStop.PAGE_SWITCHER,
            calendarHeaderStep(CalendarHeaderStop.PAGE_SWITCHER, clockwise = false, stops = stops)
        )
    }

    @Test
    fun headerStep_clockwisePastTheViewModeControlEntersTheGrid() {
        assertNull(calendarHeaderStep(CalendarHeaderStop.VIEW_MODE, clockwise = true, stops = stops))
    }

    @Test
    fun headerStep_movesOneStopPerDetent() {
        assertEquals(
            CalendarHeaderStop.VOICE,
            calendarHeaderStep(CalendarHeaderStop.PAGE_SWITCHER, clockwise = true, stops = stops)
        )
        assertEquals(
            CalendarHeaderStop.NEXT,
            calendarHeaderStep(CalendarHeaderStop.VIEW_MODE, clockwise = false, stops = stops)
        )
    }

    @Test
    fun viewModeClick_cyclesMonthWeekThreeDay() {
        assertEquals(CalendarViewMode.WEEK, nextCalendarViewMode(CalendarViewMode.MONTH))
        assertEquals(CalendarViewMode.THREE_DAY, nextCalendarViewMode(CalendarViewMode.WEEK))
        assertEquals(CalendarViewMode.MONTH, nextCalendarViewMode(CalendarViewMode.THREE_DAY))
    }

    @Test
    fun periodStep_movesByWhatTheViewDraws() {
        val date = LocalDate.of(2026, 1, 31)
        assertEquals(LocalDate.of(2026, 2, 28), calendarPeriodStep(date, CalendarViewMode.MONTH, forward = true))
        assertEquals(LocalDate.of(2026, 1, 24), calendarPeriodStep(date, CalendarViewMode.WEEK, forward = false))
        assertEquals(LocalDate.of(2026, 2, 1), calendarPeriodStep(date, CalendarViewMode.THREE_DAY, forward = true))
    }

    @Test
    fun firstGridDay_isTheFirstOfTheMonthOrTheSunday() {
        assertTrue(isFirstGridDay(LocalDate.of(2026, 12, 1), CalendarViewMode.MONTH))
        assertFalse(isFirstGridDay(LocalDate.of(2026, 12, 20), CalendarViewMode.MONTH))
        // 13 December 2026 is a Sunday.
        assertTrue(isFirstGridDay(LocalDate.of(2026, 12, 13), CalendarViewMode.WEEK))
        assertFalse(isFirstGridDay(LocalDate.of(2026, 12, 14), CalendarViewMode.WEEK))
    }

    @Test
    fun slotIndexAt_holdsTheTimeAndStaysInTheGrid() {
        assertEquals(0, threeDaySlotIndexAt(LocalTime.of(5, 0)))
        assertEquals(28, threeDaySlotIndexAt(LocalTime.of(21, 9)))
        assertEquals(THREE_DAY_SLOT_COUNT - 1, threeDaySlotIndexAt(LocalTime.of(23, 40)))
    }

    @Test
    fun entryCursor_startsOnTheCurrentTimeWhenTodayIsShown() {
        val now = LocalDateTime.of(2026, 12, 13, 14, 10)
        assertEquals(
            ThreeDayCursor(column = 1, slot = 14),
            threeDayEntryCursor(LocalDate.of(2026, 12, 12), now, firstVisibleSlot = 3)
        )
    }

    @Test
    fun entryCursor_startsOnTheFirstVisibleRowWhenTodayIsNotShown() {
        val now = LocalDateTime.of(2026, 12, 12, 14, 10)
        assertEquals(
            ThreeDayCursor(column = 0, slot = 6),
            threeDayEntryCursor(LocalDate.of(2026, 12, 20), now, firstVisibleSlot = 6)
        )
    }

    @Test
    fun rotate_wrapsIntoTheNextColumnThenMovesTheViewOn() {
        val last = THREE_DAY_SLOT_COUNT - 1
        assertEquals(
            ThreeDayMove.To(ThreeDayCursor(1, 0)),
            threeDayRotate(ThreeDayCursor(0, last), clockwise = true)
        )
        assertTrue(threeDayRotate(ThreeDayCursor(2, last), clockwise = true) is ThreeDayMove.NextDay)
    }

    @Test
    fun rotate_counterClockwiseBeforeTheFirstRowGoesToTheHeader() {
        assertEquals(
            ThreeDayMove.To(ThreeDayCursor(0, THREE_DAY_SLOT_COUNT - 1)),
            threeDayRotate(ThreeDayCursor(1, 0), clockwise = false)
        )
        assertTrue(threeDayRotate(ThreeDayCursor(0, 0), clockwise = false) is ThreeDayMove.ToHeader)
    }

    @Test
    fun initialFirstRow_putsTheCursorTwoRowsDownAndNeverPastTheEnd() {
        assertEquals(20, threeDayInitialFirstRow(cursorSlot = 28, visibleRows = 12, slotCount = 32))
        assertEquals(12, threeDayInitialFirstRow(cursorSlot = 14, visibleRows = 12, slotCount = 32))
        assertEquals(20, threeDayInitialFirstRow(cursorSlot = 31, visibleRows = 12, slotCount = 32))
        assertEquals(0, threeDayInitialFirstRow(cursorSlot = 1, visibleRows = 12, slotCount = 32))
    }

    @Test
    fun followFirstRow_scrollsOnlyWhenTheCursorNearsAnEdge() {
        // Rows 10 to 21 on screen, one row of margin.
        assertNull(threeDayFollowFirstRow(cursorSlot = 15, firstRow = 10, visibleRows = 12, slotCount = 32))
        assertEquals(11, threeDayFollowFirstRow(cursorSlot = 21, firstRow = 10, visibleRows = 12, slotCount = 32))
        assertEquals(9, threeDayFollowFirstRow(cursorSlot = 10, firstRow = 10, visibleRows = 12, slotCount = 32))
        // A cursor far off screen (the old 07:00 start) is brought into view.
        assertEquals(0, threeDayFollowFirstRow(cursorSlot = 0, firstRow = 14, visibleRows = 12, slotCount = 32))
    }

    @Test
    fun wholeRowsThatFit_countsOnlyWholeRows() {
        assertEquals(12, wholeRowsThatFit(heightPx = 460, stridePx = 37))
        assertEquals(0, wholeRowsThatFit(heightPx = 0, stridePx = 37))
    }
}
