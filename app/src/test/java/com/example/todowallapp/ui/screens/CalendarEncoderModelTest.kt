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

    // ---- Leaving the grid and changing the view from the header ----

    private val today = LocalDate.of(2026, 12, 12)

    /** Turns back one day at a time from [from] to [to], [gapMs] apart, starting at [t0]. Returns the last event time. */
    private fun CalendarSelectionMemory.turnBack(from: LocalDate, to: LocalDate, t0: Long, gapMs: Long = 120L): Long {
        var t = t0
        var day = from
        while (day > to) {
            onStepBack(day, t)
            day = day.minusDays(1)
            t += gapMs
        }
        return t
    }

    @Test
    fun monthOnThe20th_turnBackToHeader_keepsThe20thAndViewsOpenOnIt() {
        val memory = CalendarSelectionMemory()
        memory.onPageEntered()
        // Eight detents forward from today, the 12th, to the 20th, then a pause.
        repeat(8) { memory.onChosen() }
        val the20th = LocalDate.of(2026, 12, 20)
        // A continuous turn back to the 1st, then one more detent leaves for the header.
        val t = memory.turnBack(the20th, LocalDate.of(2026, 12, 1), t0 = 10_000L)
        val kept = memory.onLeaveGrid(LocalDate.of(2026, 12, 1), t)
        assertEquals(the20th, kept)

        // View mode to Week: the week holding the 20th, not the week of the 1st.
        val weekDate = memory.dateForNewView(kept, today)
        assertEquals(the20th, weekDate)
        assertEquals("Dec 20 – 26", calendarHeaderTitle(weekDate, CalendarViewMode.WEEK))

        // Then to 3-day: the 20th to the 22nd. Today is not shown, so the cursor starts at the top.
        val threeDayDate = memory.dateForNewView(weekDate, today)
        assertEquals("Dec 20 – 22", calendarHeaderTitle(threeDayDate, CalendarViewMode.THREE_DAY))
        assertEquals(
            ThreeDayCursor(0, 0),
            threeDayEntryCursor(threeDayDate, today.atTime(15, 10), firstVisibleSlot = 0)
        )
    }

    @Test
    fun untouchedMonth_turnBackToHeader_viewsOpenOnTodayAtTheCurrentTime() {
        val memory = CalendarSelectionMemory()
        memory.onPageEntered()
        // The only way to the header: walk back from today, the 12th, to the 1st.
        val t = memory.turnBack(today, LocalDate.of(2026, 12, 1), t0 = 5_000L)
        val kept = memory.onLeaveGrid(LocalDate.of(2026, 12, 1), t)
        assertEquals(today, kept)
        assertFalse(memory.chosen)

        val weekDate = memory.dateForNewView(kept, today)
        assertEquals("Dec 6 – 12", calendarHeaderTitle(weekDate, CalendarViewMode.WEEK))
        val threeDayDate = memory.dateForNewView(weekDate, today)
        assertEquals(today, threeDayDate)
        // 15:10 is the 15:00 row: (15 - 7) * 2 = 16.
        assertEquals(
            ThreeDayCursor(0, 16),
            threeDayEntryCursor(threeDayDate, today.atTime(15, 10), firstVisibleSlot = 0)
        )
    }

    @Test
    fun leavingFromTheFirstStopAtOnce_doesNotMoveTheSelection() {
        val memory = CalendarSelectionMemory()
        memory.onPageEntered()
        val first = LocalDate.of(2026, 12, 1)
        assertEquals(first, memory.onLeaveGrid(first, 1_000L))
    }

    @Test
    fun aPauseOnTheWayBack_keepsWhereTheUserStopped() {
        val memory = CalendarSelectionMemory()
        memory.onPageEntered()
        val t = memory.turnBack(LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 1), t0 = 1_000L)
        // Resting on the 1st longer than the rest time, then leaving.
        val kept = memory.onLeaveGrid(LocalDate.of(2026, 12, 1), t + CALENDAR_TURN_BACK_REST_MS + 500L)
        assertEquals(LocalDate.of(2026, 12, 1), kept)
        assertTrue(memory.chosen)
    }

    @Test
    fun nothingChosen_newViewOpensOnTodayEvenIfTheSelectionIsStale() {
        val memory = CalendarSelectionMemory()
        memory.onPageEntered()
        // Left open past midnight: the selection is yesterday, but nothing was chosen.
        assertEquals(today, memory.dateForNewView(today.minusDays(1), today))
    }

    @Test
    fun previousOrNext_countsAsAChoice() {
        val memory = CalendarSelectionMemory()
        memory.onPageEntered()
        memory.onChosen()
        val january = LocalDate.of(2027, 1, 12)
        assertEquals(january, memory.dateForNewView(january, today))
    }
}
