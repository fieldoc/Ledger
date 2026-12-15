package com.example.todowallapp.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class VoicePreviewFocusTest {

    @Test
    fun `with a new list row the encoder walks row, Confirm, Cancel and stops at both ends`() {
        assertEquals(VOICE_FOCUS_NEW_LIST, nextVoicePreviewFocus(VOICE_FOCUS_CONFIRM, forward = false, hasNewListRow = true))
        assertEquals(VOICE_FOCUS_NEW_LIST, nextVoicePreviewFocus(VOICE_FOCUS_NEW_LIST, forward = false, hasNewListRow = true))
        assertEquals(VOICE_FOCUS_CONFIRM, nextVoicePreviewFocus(VOICE_FOCUS_NEW_LIST, forward = true, hasNewListRow = true))
        assertEquals(VOICE_FOCUS_CANCEL, nextVoicePreviewFocus(VOICE_FOCUS_CONFIRM, forward = true, hasNewListRow = true))
        assertEquals(VOICE_FOCUS_CANCEL, nextVoicePreviewFocus(VOICE_FOCUS_CANCEL, forward = true, hasNewListRow = true))
    }

    @Test
    fun `without the row only Confirm and Cancel are reachable`() {
        assertEquals(VOICE_FOCUS_CONFIRM, nextVoicePreviewFocus(VOICE_FOCUS_CONFIRM, forward = false, hasNewListRow = false))
        assertEquals(VOICE_FOCUS_CANCEL, nextVoicePreviewFocus(VOICE_FOCUS_CONFIRM, forward = true, hasNewListRow = false))
        assertEquals(VOICE_FOCUS_CONFIRM, nextVoicePreviewFocus(VOICE_FOCUS_CANCEL, forward = false, hasNewListRow = false))
        // Focus left on a row that has gone returns to Confirm.
        assertEquals(VOICE_FOCUS_CONFIRM, nextVoicePreviewFocus(VOICE_FOCUS_NEW_LIST, forward = true, hasNewListRow = false))
    }

    @Test
    fun `a long draft scrolls down with each clockwise turn before focus moves`() {
        val turn = voicePreviewTurn(VOICE_FOCUS_CONFIRM, forward = true, hasNewListRow = false, canScrollDown = true, canScrollUp = false)
        assertEquals(VoicePreviewTurn.ScrollDown, turn)
    }

    @Test
    fun `at the bottom of the list a clockwise turn moves focus on`() {
        val turn = voicePreviewTurn(VOICE_FOCUS_CONFIRM, forward = true, hasNewListRow = false, canScrollDown = false, canScrollUp = true)
        assertEquals(VoicePreviewTurn.Focus(VOICE_FOCUS_CANCEL), turn)
    }

    @Test
    fun `counter-clockwise on the first row scrolls the list back up`() {
        assertEquals(
            VoicePreviewTurn.ScrollUp,
            voicePreviewTurn(VOICE_FOCUS_CONFIRM, forward = false, hasNewListRow = false, canScrollDown = false, canScrollUp = true)
        )
        assertEquals(
            VoicePreviewTurn.ScrollUp,
            voicePreviewTurn(VOICE_FOCUS_NEW_LIST, forward = false, hasNewListRow = true, canScrollDown = true, canScrollUp = true)
        )
    }

    @Test
    fun `counter-clockwise off the first row still moves focus up`() {
        assertEquals(
            VoicePreviewTurn.Focus(VOICE_FOCUS_CONFIRM),
            voicePreviewTurn(VOICE_FOCUS_CANCEL, forward = false, hasNewListRow = false, canScrollDown = true, canScrollUp = true)
        )
    }

    @Test
    fun `a short draft behaves as before`() {
        assertEquals(
            VoicePreviewTurn.Focus(VOICE_FOCUS_CANCEL),
            voicePreviewTurn(VOICE_FOCUS_CONFIRM, forward = true, hasNewListRow = false, canScrollDown = false, canScrollUp = false)
        )
    }

    @Test
    fun `with the plan row the encoder walks new list, plan, Confirm, Cancel`() {
        fun next(current: Int, forward: Boolean) =
            nextVoicePreviewFocus(current, forward, hasNewListRow = true, hasPlanRow = true)
        assertEquals(VOICE_FOCUS_SAVE_AND_PLAN, next(VOICE_FOCUS_CONFIRM, forward = false))
        assertEquals(VOICE_FOCUS_NEW_LIST, next(VOICE_FOCUS_SAVE_AND_PLAN, forward = false))
        assertEquals(VOICE_FOCUS_NEW_LIST, next(VOICE_FOCUS_NEW_LIST, forward = false))
        assertEquals(VOICE_FOCUS_SAVE_AND_PLAN, next(VOICE_FOCUS_NEW_LIST, forward = true))
        assertEquals(VOICE_FOCUS_CONFIRM, next(VOICE_FOCUS_SAVE_AND_PLAN, forward = true))
        assertEquals(VOICE_FOCUS_CANCEL, next(VOICE_FOCUS_CANCEL, forward = true))
    }

    @Test
    fun `the plan row alone sits just above Confirm and is the first row for scrolling`() {
        assertEquals(
            VOICE_FOCUS_SAVE_AND_PLAN,
            nextVoicePreviewFocus(VOICE_FOCUS_CONFIRM, forward = false, hasNewListRow = false, hasPlanRow = true)
        )
        assertEquals(
            VoicePreviewTurn.ScrollUp,
            voicePreviewTurn(
                VOICE_FOCUS_SAVE_AND_PLAN, forward = false, hasNewListRow = false,
                canScrollDown = false, canScrollUp = true, hasPlanRow = true
            )
        )
        // Focus left on the plan row after it has gone returns to Confirm.
        assertEquals(
            VOICE_FOCUS_CONFIRM,
            nextVoicePreviewFocus(VOICE_FOCUS_SAVE_AND_PLAN, forward = true, hasNewListRow = false, hasPlanRow = false)
        )
    }
}
