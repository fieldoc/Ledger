package com.example.todowallapp.viewmodel

import com.example.todowallapp.capture.DayOrganizerState
import com.example.todowallapp.data.model.CalendarViewMode
import com.example.todowallapp.data.model.DayPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class PlanViewTrackerTest {
    private val day = LocalDate.of(2026, 12, 14)
    private fun ready(date: LocalDate = day) =
        DayOrganizerState.PlanReady(DayPlan(date, emptyList(), "s", 0.9f))

    private val three = CalendarViewMode.THREE_DAY

    @Test
    fun `a plan switches to 3-day and closing puts the saved view back`() {
        val t = PlanViewTracker()
        assertEquals(PlanViewChange(three, day), t.onPlannerState(ready(), CalendarViewMode.MONTH, day))
        assertNull(t.onPlannerState(DayOrganizerState.Confirming(1, 2), three, day))
        assertEquals(
            PlanViewChange(CalendarViewMode.MONTH, day),
            t.onPlannerState(DayOrganizerState.Idle, three, day)
        )
    }

    @Test
    fun `a view already 3-day is left alone both ways`() {
        val t = PlanViewTracker()
        assertNull(t.onPlannerState(ready(), three, day))
        assertNull(t.onPlannerState(DayOrganizerState.Idle, three, day))
    }

    @Test
    fun `an error while previewing keeps 3-day until the planner closes`() {
        val t = PlanViewTracker()
        t.onPlannerState(ready(), CalendarViewMode.WEEK, day)
        assertNull(t.onPlannerState(DayOrganizerState.Error("x", true), three, day))
        assertEquals(
            PlanViewChange(CalendarViewMode.WEEK, day),
            t.onPlannerState(DayOrganizerState.Idle, three, day)
        )
    }

    @Test
    fun `a view he picked himself is not undone`() {
        val t = PlanViewTracker()
        t.onPlannerState(ready(), CalendarViewMode.MONTH, day)
        t.userChose()
        assertNull(t.onPlannerState(DayOrganizerState.Idle, CalendarViewMode.WEEK, day))
    }

    @Test
    fun `a planner that never reached a plan changes nothing`() {
        val t = PlanViewTracker()
        assertNull(t.onPlannerState(DayOrganizerState.Processing(), CalendarViewMode.MONTH, day))
        assertNull(t.onPlannerState(DayOrganizerState.Idle, CalendarViewMode.MONTH, day))
    }

    @Test
    fun `a plan for tomorrow or the day after is already in the 3 days from today`() {
        val t = PlanViewTracker()
        assertNull(t.onPlannerState(ready(day.plusDays(2)), three, day))
        assertNull(t.onPlannerState(DayOrganizerState.Idle, three, day))
    }

    @Test
    fun `a plan beyond the three days moves the window to the plan's day and back afterwards`() {
        val t = PlanViewTracker()
        val friday = day.plusDays(3)
        assertEquals(PlanViewChange(three, friday), t.onPlannerState(ready(friday), three, day))
        // Further plan states, such as a change to the plan, leave the window where it is.
        assertNull(t.onPlannerState(ready(friday), three, friday))
        assertEquals(PlanViewChange(three, day), t.onPlannerState(DayOrganizerState.Idle, three, friday))
    }

    @Test
    fun `a far plan from month view switches both and restores both`() {
        val t = PlanViewTracker()
        val far = day.plusDays(20)
        assertEquals(PlanViewChange(three, far), t.onPlannerState(ready(far), CalendarViewMode.MONTH, day))
        assertEquals(
            PlanViewChange(CalendarViewMode.MONTH, day),
            t.onPlannerState(DayOrganizerState.Idle, three, far)
        )
    }
}
