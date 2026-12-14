package com.example.todowallapp.ui.screens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The wall's rule for the undo toast: after a completion a click with no turn since is Undo, and
 * any turn ends that capture for the toast on screen.
 */
class UndoClickCaptureTest {

    @Test
    fun aClickRightAfterACompletionIsUndo() {
        val capture = UndoClickCapture()

        assertTrue(capture.capturesClick(toastVisible = true, shownSerial = 1))
    }

    @Test
    fun noToastMeansNoCapture() {
        val capture = UndoClickCapture()

        assertFalse(capture.capturesClick(toastVisible = false, shownSerial = 0))
    }

    @Test
    fun anyTurnEndsTheCapture_soTheNextClickActsOnTheFocusedItem() {
        val capture = UndoClickCapture()

        capture.onRotation(shownSerial = 1)

        assertFalse(capture.capturesClick(toastVisible = true, shownSerial = 1))
    }

    @Test
    fun theCaptureStaysEndedForTheRestOfThatToast() {
        val capture = UndoClickCapture()
        capture.onRotation(shownSerial = 1)

        // A second and third click, still inside the same toast's five seconds.
        assertFalse(capture.capturesClick(toastVisible = true, shownSerial = 1))
        assertFalse(capture.capturesClick(toastVisible = true, shownSerial = 1))
    }

    @Test
    fun aCompletionAfterATurnIsCapturedAgain() {
        val capture = UndoClickCapture()
        capture.onRotation(shownSerial = 1)

        // Turned to the next task and clicked it: that completion has its own toast.
        assertTrue(capture.capturesClick(toastVisible = true, shownSerial = 2))
    }

    @Test
    fun twoCompletionsInARowWithoutTurningUndoTheSecondOne() {
        val capture = UndoClickCapture()

        // The first click after completion 1 is Undo; nothing is completed behind it.
        assertTrue(capture.capturesClick(toastVisible = true, shownSerial = 1))
    }

    @Test
    fun aTurnWithNoToastChangesNothing() {
        val capture = UndoClickCapture()

        capture.onRotation(shownSerial = null)

        assertTrue(capture.capturesClick(toastVisible = true, shownSerial = 1))
    }

    @Test
    fun theSamePlanCaptureServesBothPages_aTurnOnEitherEndsIt() {
        // MainActivity holds one capture for the plan toast and gives it to both pages.
        val planCapture = UndoClickCapture()

        // Accepted on the calendar page: toast 7 shows and a click would undo.
        assertTrue(planCapture.capturesClick(toastVisible = true, shownSerial = 7))

        // A turn there ends the window, and the tasks page sees that too.
        planCapture.onRotation(shownSerial = 7)
        assertFalse(planCapture.capturesClick(toastVisible = true, shownSerial = 7))

        // A plan accepted later gets a new number and is captured afresh.
        assertTrue(planCapture.capturesClick(toastVisible = true, shownSerial = 8))
    }
}
