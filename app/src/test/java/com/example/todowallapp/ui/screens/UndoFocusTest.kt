package com.example.todowallapp.ui.screens

import androidx.compose.ui.input.key.Key
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The wall's rule for the undo toast: a click acts on what has focus, and the toast is a focus stop
 * one counter-clockwise detent before wherever focus was when it appeared.
 */
class UndoFocusTest {

    private val task1 = taskUndoStopId(1)
    private val task2 = taskUndoStopId(2)
    private val plan1 = planUndoStopId(1)

    private fun turn(
        state: UndoFocus,
        toasts: List<String>,
        focusKey: String,
        ccw: Boolean
    ) = undoFocusTurn(state, toasts, focusKey, counterClockwise = ccw)

    @Test
    fun aClickWithNoTurnIsNeverUndo_soTwoCompletionsInARowAreTwoCompletions() {
        // Completed A, focus moved to B, toast 1 is showing. The owner clicks without turning.
        val state = UndoFocus()

        assertNull(undoFocusClick(state, listOf(task1)))
    }

    @Test
    fun oneDetentBackPutsFocusOnTheToast_andAClickThereUndoes() {
        val toasts = listOf(task1)

        val result = turn(UndoFocus(), toasts, focusKey = "task-B", ccw = true)

        assertEquals(UndoTurn.TO_TOAST, result.turn)
        assertEquals(task1, result.state.focusedAmong(toasts))
        assertEquals(task1, undoFocusClick(result.state, toasts))
    }

    @Test
    fun clockwiseFromTheToastReturnsToWhereFocusWas() {
        val toasts = listOf(task1)
        val onToast = turn(UndoFocus(), toasts, "task-B", ccw = true).state

        val back = turn(onToast, toasts, "task-B", ccw = false)

        assertEquals(UndoTurn.BACK_TO_ANCHOR, back.turn)
        assertNull(back.state.focusedAmong(toasts))
        assertNull(undoFocusClick(back.state, toasts))
    }

    @Test
    fun counterClockwiseOnTheToastReleasesItSoTheTurnMovesOneItemUp() {
        val toasts = listOf(task1)
        val onToast = turn(UndoFocus(), toasts, "task-B", ccw = true).state

        val again = turn(onToast, toasts, "task-B", ccw = true)

        // Not ours: the normal turn runs and moves focus one item up from task-B.
        assertEquals(UndoTurn.NOT_HANDLED, again.turn)
        assertNull(again.state.focusedAmong(toasts))
        // A click now acts on what has focus, never on the toast.
        assertNull(undoFocusClick(again.state, toasts))
    }

    @Test
    fun aClockwiseTurnAwayFromTheAnchorIsAnOrdinaryTurn() {
        val toasts = listOf(task1)

        val result = turn(UndoFocus(), toasts, "task-B", ccw = false)

        assertEquals(UndoTurn.NOT_HANDLED, result.turn)
        assertNull(result.state.focusedAmong(toasts))
    }

    @Test
    fun theToastIsOnlyReachableFromTheAnchor() {
        val toasts = listOf(task1)
        // Anchor is B. Turn clockwise to C, then back counter-clockwise onto B, then once more.
        val first = turn(UndoFocus(), toasts, "task-B", ccw = false)
        assertEquals(UndoTurn.NOT_HANDLED, first.turn)

        val backOnB = turn(first.state, toasts, "task-C", ccw = true)
        assertEquals(UndoTurn.NOT_HANDLED, backOnB.turn)

        val pastB = turn(backOnB.state, toasts, "task-B", ccw = true)
        assertEquals(UndoTurn.TO_TOAST, pastB.turn)
    }

    @Test
    fun whenTheToastTimesOutWhileFocusedFocusIsBackOnTheAnchor() {
        val onToast = turn(UndoFocus(), listOf(task1), "task-B", ccw = true).state

        // The toast is gone (timed out or used).
        assertNull(onToast.focusedAmong(emptyList()))
        assertNull(undoFocusClick(onToast, emptyList()))
        val after = turn(onToast, emptyList(), "task-B", ccw = true)
        assertEquals(UndoTurn.NOT_HANDLED, after.turn)
    }

    @Test
    fun aNewToastLearnsItsOwnAnchor() {
        // Toast 1 with anchor B; the owner moved on to C and clicked, so toast 2 shows with focus on D.
        val first = turn(UndoFocus(), listOf(task1), "task-B", ccw = false)

        val second = turn(first.state, listOf(task2), "task-D", ccw = true)

        assertEquals(UndoTurn.TO_TOAST, second.turn)
        assertEquals(task2, second.state.focusedAmong(listOf(task2)))
    }

    @Test
    fun aToastReplacedWhileFocusedReleasesFocus() {
        val onToast = turn(UndoFocus(), listOf(task1), "task-B", ccw = true).state

        assertNull(onToast.focusedAmong(listOf(task2)))
        assertNull(undoFocusClick(onToast, listOf(task2)))
    }

    @Test
    fun noToastMeansTurnsAreNeverHandled() {
        val result = turn(UndoFocus(), emptyList(), "task-B", ccw = true)

        assertEquals(UndoTurn.NOT_HANDLED, result.turn)
    }

    @Test
    fun withBothToastsCounterClockwiseGoesTaskThenPlanThenReleases() {
        val toasts = listOf(plan1, task1)

        val onTask = turn(UndoFocus(), toasts, "task-B", ccw = true)
        assertEquals(task1, onTask.state.focusedAmong(toasts))

        val onPlan = turn(onTask.state, toasts, "task-B", ccw = true)
        assertEquals(UndoTurn.TO_TOAST, onPlan.turn)
        assertEquals(plan1, undoFocusClick(onPlan.state, toasts))

        val released = turn(onPlan.state, toasts, "task-B", ccw = true)
        assertEquals(UndoTurn.NOT_HANDLED, released.turn)
        assertNull(undoFocusClick(released.state, toasts))

        val backToTask = turn(onPlan.state, toasts, "task-B", ccw = false)
        assertEquals(task1, backToTask.state.focusedAmong(toasts))

        val backToAnchor = turn(backToTask.state, toasts, "task-B", ccw = false)
        assertEquals(UndoTurn.BACK_TO_ANCHOR, backToAnchor.turn)
        assertNull(backToAnchor.state.focusedAmong(toasts))
    }

    @Test
    fun theViewSwitcherCanBeTheAnchorToo() {
        val toasts = listOf(plan1)

        val result = turn(UndoFocus(), toasts, "view-switcher", ccw = true)

        assertEquals(UndoTurn.TO_TOAST, result.turn)
    }

    @Test
    fun counterClockwiseKeysAreUpAndLeft() {
        assertTrue(isCounterClockwiseKey(Key.DirectionUp))
        assertTrue(isCounterClockwiseKey(Key.DirectionLeft))
        assertFalse(isCounterClockwiseKey(Key.DirectionDown))
        assertFalse(isCounterClockwiseKey(Key.DirectionRight))
    }
}
