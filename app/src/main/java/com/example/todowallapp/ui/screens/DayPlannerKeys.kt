package com.example.todowallapp.ui.screens

import com.example.todowallapp.capture.DayOrganizerState
import com.example.todowallapp.capture.PlannerErrorRow
import com.example.todowallapp.capture.PlanReadyRow
import com.example.todowallapp.data.model.PlanBlock

/**
 * What the encoder can say to the day planner: a turn one way, a turn the other, a click, or
 * Back (a key the tablet may not send, kept for a keyboard or the system back button).
 */
internal enum class PlannerKey { NEXT, PREVIOUS, CLICK, BACK }

/** What a key does in the planner's present state. */
internal sealed interface PlannerAction {
    /** Nothing: the key has no meaning here. */
    object None : PlannerAction

    /** Move the focus mark to row [index]. A pending "remove?" mark is cleared by any move. */
    data class MoveFocus(val index: Int) : PlannerAction

    /** First click on a block: mark it for removal. */
    data class MarkBlock(val index: Int) : PlannerAction

    /** Second click on the marked block: take it out of the plan. */
    data class RemoveBlock(val index: Int) : PlannerAction

    object Accept : PlannerAction
    object Adjust : PlannerAction
    object Cancel : PlannerAction
    object Retry : PlannerAction
    object PlanAnyway : PlannerAction
    data class RetryFailedBlocks(val blocks: List<PlanBlock>) : PlannerAction
    object AnswerQuestion : PlannerAction
    object PlanWithoutAnswer : PlannerAction
}

/**
 * The planner's whole key map, in one place for both wall pages. Rotation moves the focus mark
 * through the rows of the card on screen and a click runs the focused row, so every state can be
 * used and left with rotate and click alone.
 */
internal fun plannerKeyAction(state: DayOrganizerState, key: PlannerKey): PlannerAction {
    return when (state) {
        is DayOrganizerState.AwaitingAnswer -> when (key) {
            PlannerKey.NEXT -> PlannerAction.MoveFocus(
                (state.focusedIndex + 1).coerceAtMost(DayOrganizerState.AwaitingAnswer.ROW_COUNT - 1)
            )
            PlannerKey.PREVIOUS -> PlannerAction.MoveFocus((state.focusedIndex - 1).coerceAtLeast(0))
            PlannerKey.CLICK -> when (state.focusedIndex) {
                DayOrganizerState.AwaitingAnswer.ROW_ANSWER -> PlannerAction.AnswerQuestion
                DayOrganizerState.AwaitingAnswer.ROW_JUST_PLAN -> PlannerAction.PlanWithoutAnswer
                else -> PlannerAction.Cancel
            }
            PlannerKey.BACK -> PlannerAction.Cancel
        }

        is DayOrganizerState.PlanReady -> {
            val blockCount = state.plan.blocks.size
            when (key) {
                PlannerKey.NEXT -> PlannerAction.MoveFocus((state.focusedIndex + 1).coerceAtMost(state.rowCount - 1))
                PlannerKey.PREVIOUS -> PlannerAction.MoveFocus((state.focusedIndex - 1).coerceAtLeast(0))
                PlannerKey.CLICK -> {
                    val fi = state.focusedIndex
                    when (state.rowAt(fi)) {
                        // First click marks the block, second click removes it.
                        PlanReadyRow.BLOCK ->
                            if (state.pendingRemoveIndex == fi) PlannerAction.RemoveBlock(fi)
                            else PlannerAction.MarkBlock(fi)
                        PlanReadyRow.ACCEPT -> PlannerAction.Accept
                        PlanReadyRow.ADJUST -> PlannerAction.Adjust
                        PlanReadyRow.CANCEL -> PlannerAction.Cancel
                    }
                }
                PlannerKey.BACK -> PlannerAction.Cancel
            }
        }

        is DayOrganizerState.PartialSuccess -> when (key) {
            PlannerKey.NEXT -> PlannerAction.MoveFocus(
                (state.focusedIndex + 1).coerceAtMost(DayOrganizerState.PartialSuccess.ROW_COUNT - 1)
            )
            PlannerKey.PREVIOUS -> PlannerAction.MoveFocus((state.focusedIndex - 1).coerceAtLeast(0))
            PlannerKey.CLICK ->
                if (state.focusedIndex == DayOrganizerState.PartialSuccess.ROW_RETRY) {
                    PlannerAction.RetryFailedBlocks(state.failedBlocks)
                } else {
                    PlannerAction.Cancel
                }
            PlannerKey.BACK -> PlannerAction.Cancel
        }

        is DayOrganizerState.Error -> when (key) {
            PlannerKey.NEXT -> PlannerAction.MoveFocus((state.focusedIndex + 1).coerceAtMost(state.rows.size - 1))
            PlannerKey.PREVIOUS -> PlannerAction.MoveFocus((state.focusedIndex - 1).coerceAtLeast(0))
            PlannerKey.CLICK -> when (state.rows.getOrNull(state.focusedIndex)) {
                PlannerErrorRow.RETRY -> PlannerAction.Retry
                PlannerErrorRow.PLAN_ANYWAY -> PlannerAction.PlanAnyway
                else -> PlannerAction.Cancel
            }
            PlannerKey.BACK -> PlannerAction.Cancel
        }

        // While Claude is thinking the one row is Cancel, so a click (or Back) stops the wait.
        is DayOrganizerState.Processing -> when (key) {
            PlannerKey.CLICK, PlannerKey.BACK -> PlannerAction.Cancel
            else -> PlannerAction.None
        }

        // Nothing to choose while the events are being written.
        else -> PlannerAction.None
    }
}

/** What the screens do for each [PlannerAction]; each page passes its own callbacks. */
internal class PlannerHandlers(
    val onMoveFocus: (Int) -> Unit,
    val onSetPendingRemove: (Int?) -> Unit,
    val onConfirmRemove: (Int) -> Unit,
    val onAccept: () -> Unit,
    val onAdjust: () -> Unit,
    val onCancel: () -> Unit,
    val onRetry: () -> Unit,
    val onPlanAnyway: () -> Unit = {},
    val onRetryFailedBlocks: (List<PlanBlock>) -> Unit,
    val onAnswerQuestion: () -> Unit,
    val onPlanWithoutAnswer: () -> Unit
)

/** Runs [action] through [handlers]. Returns true when it did something (for a haptic). */
internal fun runPlannerAction(action: PlannerAction, handlers: PlannerHandlers): Boolean {
    when (action) {
        PlannerAction.None -> return false
        is PlannerAction.MoveFocus -> {
            handlers.onSetPendingRemove(null)
            handlers.onMoveFocus(action.index)
        }
        is PlannerAction.MarkBlock -> handlers.onSetPendingRemove(action.index)
        is PlannerAction.RemoveBlock -> handlers.onConfirmRemove(action.index)
        PlannerAction.Accept -> handlers.onAccept()
        PlannerAction.Adjust -> handlers.onAdjust()
        PlannerAction.Cancel -> handlers.onCancel()
        PlannerAction.Retry -> handlers.onRetry()
        PlannerAction.PlanAnyway -> handlers.onPlanAnyway()
        is PlannerAction.RetryFailedBlocks -> handlers.onRetryFailedBlocks(action.blocks)
        PlannerAction.AnswerQuestion -> handlers.onAnswerQuestion()
        PlannerAction.PlanWithoutAnswer -> handlers.onPlanWithoutAnswer()
    }
    return true
}
