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
}
