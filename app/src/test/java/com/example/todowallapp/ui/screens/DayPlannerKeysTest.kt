package com.example.todowallapp.ui.screens

import com.example.todowallapp.capture.DayOrganizerState
import com.example.todowallapp.capture.PlannerRetry
import com.example.todowallapp.data.model.BlockCategory
import com.example.todowallapp.data.model.DayPlan
import com.example.todowallapp.data.model.PlanBlock
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** The planner's key map: rotate moves a focus mark through real rows, click runs the focused one. */
class DayPlannerKeysTest {

    private fun block(title: String) = PlanBlock(
        title = title,
        startTime = LocalDateTime.of(2026, 12, 14, 10, 0),
        endTime = LocalDateTime.of(2026, 12, 14, 11, 0),
        category = BlockCategory.ACTIVE,
        isExistingEvent = false
    )

    private fun planReady(blocks: Int, focused: Int, pendingRemove: Int? = null) = DayOrganizerState.PlanReady(
        plan = DayPlan(LocalDate.of(2026, 12, 14), List(blocks) { block("Block $it") }, "s", 0.9f),
        focusedIndex = focused,
        pendingRemoveIndex = pendingRemove
    )

    @Test
    fun `a click on a block marks it, a second click removes it`() {
        assertEquals(PlannerAction.MarkBlock(1), plannerKeyAction(planReady(3, focused = 1), PlannerKey.CLICK))
        assertEquals(
            PlannerAction.RemoveBlock(1),
            plannerKeyAction(planReady(3, focused = 1, pendingRemove = 1), PlannerKey.CLICK)
        )
    }

    @Test
    fun `after the blocks the rows are Accept, Adjust, Cancel`() {
        assertEquals(PlannerAction.Accept, plannerKeyAction(planReady(3, focused = 3), PlannerKey.CLICK))
        assertEquals(PlannerAction.Adjust, plannerKeyAction(planReady(3, focused = 4), PlannerKey.CLICK))
        assertEquals(PlannerAction.Cancel, plannerKeyAction(planReady(3, focused = 5), PlannerKey.CLICK))
    }

    @Test
    fun `a plan with nothing left to add has no Accept row`() {
        val empty = planReady(0, focused = 0)
        assertEquals(PlannerAction.Adjust, plannerKeyAction(empty, PlannerKey.CLICK))
        assertEquals(PlannerAction.MoveFocus(1), plannerKeyAction(empty, PlannerKey.NEXT))
        assertEquals(PlannerAction.MoveFocus(1), plannerKeyAction(empty.copy(focusedIndex = 1), PlannerKey.NEXT))
        assertEquals(PlannerAction.Cancel, plannerKeyAction(empty.copy(focusedIndex = 1), PlannerKey.CLICK))
    }

    @Test
    fun `turning stops at the first and last rows`() {
        assertEquals(PlannerAction.MoveFocus(0), plannerKeyAction(planReady(3, focused = 0), PlannerKey.PREVIOUS))
        assertEquals(PlannerAction.MoveFocus(5), plannerKeyAction(planReady(3, focused = 5), PlannerKey.NEXT))
        assertEquals(PlannerAction.MoveFocus(2), plannerKeyAction(planReady(3, focused = 1), PlannerKey.NEXT))
    }

    @Test
    fun `the question has three rows in a line`() {
        val q = DayOrganizerState.AwaitingAnswer("Which?", focusedIndex = 0)
        assertEquals(PlannerAction.AnswerQuestion, plannerKeyAction(q, PlannerKey.CLICK))
        assertEquals(PlannerAction.PlanWithoutAnswer, plannerKeyAction(q.copy(focusedIndex = 1), PlannerKey.CLICK))
        assertEquals(PlannerAction.Cancel, plannerKeyAction(q.copy(focusedIndex = 2), PlannerKey.CLICK))
        assertEquals(PlannerAction.MoveFocus(2), plannerKeyAction(q.copy(focusedIndex = 2), PlannerKey.NEXT))
    }

    @Test
    fun `a partial write has Retry failed and Dismiss, and turning no longer dismisses it`() {
        val failed = listOf(block("Mow the lawn"))
        val partial = DayOrganizerState.PartialSuccess(createdCount = 2, failedBlocks = failed)

        assertEquals(PlannerAction.RetryFailedBlocks(failed), plannerKeyAction(partial, PlannerKey.CLICK))
        assertEquals(PlannerAction.MoveFocus(1), plannerKeyAction(partial, PlannerKey.NEXT))
        assertEquals(PlannerAction.MoveFocus(0), plannerKeyAction(partial, PlannerKey.PREVIOUS))
        assertEquals(PlannerAction.Cancel, plannerKeyAction(partial.copy(focusedIndex = 1), PlannerKey.CLICK))
    }

    @Test
    fun `an error with Retry has Try again then Dismiss`() {
        val error = DayOrganizerState.Error("Claude is busy.", canRetry = true, retry = PlannerRetry.REQUEST)

        assertEquals(PlannerAction.Retry, plannerKeyAction(error, PlannerKey.CLICK))
        assertEquals(PlannerAction.MoveFocus(1), plannerKeyAction(error, PlannerKey.NEXT))
        assertEquals(PlannerAction.Cancel, plannerKeyAction(error.copy(focusedIndex = 1), PlannerKey.CLICK))
    }

    @Test
    fun `an unreadable calendar has Try again, Plan anyway and Dismiss in turn`() {
        val error = DayOrganizerState.Error("Couldn't read your calendar", canRetry = true, retry = PlannerRetry.CALENDAR_READ)

        assertEquals(PlannerAction.Retry, plannerKeyAction(error, PlannerKey.CLICK))
        assertEquals(PlannerAction.PlanAnyway, plannerKeyAction(error.copy(focusedIndex = 1), PlannerKey.CLICK))
        assertEquals(PlannerAction.Cancel, plannerKeyAction(error.copy(focusedIndex = 2), PlannerKey.CLICK))
        assertEquals(PlannerAction.MoveFocus(2), plannerKeyAction(error.copy(focusedIndex = 1), PlannerKey.NEXT))
    }

    @Test
    fun `an error with nothing to retry has only Dismiss`() {
        val error = DayOrganizerState.Error("No key.", canRetry = false)

        assertEquals(PlannerAction.Cancel, plannerKeyAction(error, PlannerKey.CLICK))
        assertEquals(PlannerAction.MoveFocus(0), plannerKeyAction(error, PlannerKey.NEXT))
    }

    @Test
    fun `Back leaves every card`() {
        assertEquals(PlannerAction.Cancel, plannerKeyAction(planReady(2, 0), PlannerKey.BACK))
        assertEquals(PlannerAction.Cancel, plannerKeyAction(DayOrganizerState.Error("x", true), PlannerKey.BACK))
        assertEquals(
            PlannerAction.Cancel,
            plannerKeyAction(DayOrganizerState.PartialSuccess(1, emptyList()), PlannerKey.BACK)
        )
    }

    @Test
    fun `writing the events takes no keys`() {
        assertEquals(PlannerAction.None, plannerKeyAction(DayOrganizerState.Confirming(1, 3), PlannerKey.CLICK))
    }
}
