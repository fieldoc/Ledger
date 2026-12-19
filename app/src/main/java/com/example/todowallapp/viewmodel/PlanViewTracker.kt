package com.example.todowallapp.viewmodel

import com.example.todowallapp.capture.DayOrganizerState
import com.example.todowallapp.data.model.CalendarViewMode
import java.time.LocalDate

/** The calendar view and first day to show now. */
internal data class PlanViewChange(val mode: CalendarViewMode, val date: LocalDate)

/**
 * Keeps the calendar page in 3-day view, starting at the plan's day when that day is not among the
 * three showing, while a day plan is on screen (that is the view that draws the plan's ghost
 * blocks). When the planner closes it puts back the view and the day he had. Neither change is his
 * choice, so neither is saved; only his own click on a view is.
 */
internal class PlanViewTracker {
    private var restoreMode: CalendarViewMode? = null
    private var restoreDate: LocalDate? = null

    /**
     * The view to show now, or null to leave it alone. Call on every planner state change with the
     * view and first day that are showing.
     */
    fun onPlannerState(
        state: DayOrganizerState,
        current: CalendarViewMode,
        selectedDate: LocalDate
    ): PlanViewChange? = when {
        state is DayOrganizerState.PlanReady && restoreMode == null && restoreDate == null -> {
            val target = state.plan.targetDate
            val needsMode = current != CalendarViewMode.THREE_DAY
            // The three days shown are selectedDate and the two after it.
            val needsDate = target < selectedDate || target > selectedDate.plusDays(2)
            if (needsMode) restoreMode = current
            if (needsDate) restoreDate = selectedDate
            if (needsMode || needsDate) {
                PlanViewChange(CalendarViewMode.THREE_DAY, if (needsDate) target else selectedDate)
            } else {
                null
            }
        }
        state is DayOrganizerState.Idle -> {
            val change = if (restoreMode != null || restoreDate != null) {
                PlanViewChange(restoreMode ?: current, restoreDate ?: selectedDate)
            } else {
                null
            }
            restoreMode = null
            restoreDate = null
            change
        }
        else -> null
    }

    /** He picked a view himself while the plan was up: that one stays, nothing is restored. */
    fun userChose() {
        restoreMode = null
        restoreDate = null
    }
}
