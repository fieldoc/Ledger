package com.example.todowallapp.viewmodel

import com.example.todowallapp.capture.DayOrganizerState
import com.example.todowallapp.data.model.CalendarViewMode
import com.example.todowallapp.data.model.DayPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class PlanViewTrackerTest {
    private val ready = DayOrganizerState.PlanReady(DayPlan(LocalDate.of(2026, 12, 14), emptyList(), "s", 0.9f))

    @Test
    fun `a plan switches to 3-day and closing puts the saved view back`() {
        val t = PlanViewTracker()
        assertEquals(CalendarViewMode.THREE_DAY, t.onPlannerState(ready, CalendarViewMode.MONTH))
        assertNull(t.onPlannerState(DayOrganizerState.Confirming(1, 2), CalendarViewMode.THREE_DAY))
        assertEquals(CalendarViewMode.MONTH, t.onPlannerState(DayOrganizerState.Idle, CalendarViewMode.THREE_DAY))
    }

    @Test
    fun `a view already 3-day is left alone both ways`() {
        val t = PlanViewTracker()
        assertNull(t.onPlannerState(ready, CalendarViewMode.THREE_DAY))
        assertNull(t.onPlannerState(DayOrganizerState.Idle, CalendarViewMode.THREE_DAY))
    }

    @Test
    fun `an error while previewing keeps 3-day until the planner closes`() {
        val t = PlanViewTracker()
        t.onPlannerState(ready, CalendarViewMode.WEEK)
        assertNull(t.onPlannerState(DayOrganizerState.Error("x", true), CalendarViewMode.THREE_DAY))
        assertEquals(CalendarViewMode.WEEK, t.onPlannerState(DayOrganizerState.Idle, CalendarViewMode.THREE_DAY))
    }

    @Test
    fun `a view he picked himself is not undone`() {
        val t = PlanViewTracker()
        t.onPlannerState(ready, CalendarViewMode.MONTH)
        t.userChose()
        assertNull(t.onPlannerState(DayOrganizerState.Idle, CalendarViewMode.WEEK))
    }

    @Test
    fun `a planner that never reached a plan changes nothing`() {
        val t = PlanViewTracker()
        assertNull(t.onPlannerState(DayOrganizerState.Processing(), CalendarViewMode.MONTH))
        assertNull(t.onPlannerState(DayOrganizerState.Idle, CalendarViewMode.MONTH))
    }
}
