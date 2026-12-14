package com.example.todowallapp.viewmodel

import com.example.todowallapp.capture.DayOrganizerState
import com.example.todowallapp.data.model.CalendarViewMode

/**
 * Keeps the calendar page in 3-day view while a day plan is on screen (that is the view that draws
 * the plan's ghost blocks), and puts the view he had back when the planner closes. Neither change
 * is his choice, so neither is saved; only his own click on a view is.
 */
internal class PlanViewTracker {
    private var restoreTo: CalendarViewMode? = null

    /**
     * The view to show now, or null to leave it alone. Call on every planner state change with the
     * view that is showing.
     */
    fun onPlannerState(state: DayOrganizerState, current: CalendarViewMode): CalendarViewMode? = when {
        state is DayOrganizerState.PlanReady && current != CalendarViewMode.THREE_DAY && restoreTo == null -> {
            restoreTo = current
            CalendarViewMode.THREE_DAY
        }
        state is DayOrganizerState.Idle -> restoreTo.also { restoreTo = null }
        else -> null
    }

    /** He picked a view himself while the plan was up: that one stays, nothing is restored. */
    fun userChose() {
        restoreTo = null
    }
}
