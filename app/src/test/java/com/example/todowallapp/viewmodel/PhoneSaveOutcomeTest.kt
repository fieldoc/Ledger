package com.example.todowallapp.viewmodel

import com.example.todowallapp.capture.model.ListTarget
import com.example.todowallapp.capture.model.ParsedListDraft
import com.example.todowallapp.capture.model.ParsedTaskDraft
import com.example.todowallapp.capture.repository.VoiceIntent
import com.example.todowallapp.voice.VoiceInputState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneSaveOutcomeTest {

    @Test
    fun `while he waits on the sheet, unsaved items go back on its draft`() {
        assertEquals(
            UnsavedPlacement.STAY_ON_SHEET,
            placeUnsavedVoiceItems(abandoned = false, voice = VoiceInputState.Processing)
        )
    }

    @Test
    fun `after Cancel with the sheet idle, a draft of the unsaved items opens again`() {
        assertEquals(
            UnsavedPlacement.REOPEN_DRAFT,
            placeUnsavedVoiceItems(abandoned = true, voice = VoiceInputState.Idle)
        )
    }

    @Test
    fun `after Cancel and a new listen, the unsaved items are named in a snackbar`() {
        assertEquals(
            UnsavedPlacement.SNACKBAR,
            placeUnsavedVoiceItems(abandoned = true, voice = VoiceInputState.Listening())
        )
    }

    @Test
    fun `the late result names what happened`() {
        assertTrue(voiceFinishedAfterCancelMessage(VoiceIntent.ADD, null).startsWith("Saved"))
        assertTrue(voiceFinishedAfterCancelMessage(VoiceIntent.DELETE, null).startsWith("Deleted"))
    }

    @Test
    fun `the unsaved message names up to three items and counts the rest`() {
        val text = voiceUnsavedMessage(listOf("milk", "eggs", "bread", "jam", "tea"), total = 6)
        assertEquals("Couldn't save 5 of 6: \"milk\", \"eggs\", \"bread\" and 2 more. Say them again to add them.", text)
    }

    @Test
    fun `a photo save that lost some tasks says so`() {
        assertEquals(
            "Added 5 tasks. 2 tasks didn't save, so they're back on the list to try again.",
            photoCommitMessage(createdTasks = 5, createdLists = 0, unsavedTasks = 2)
        )
        assertEquals("Added 1 task, 1 new list", photoCommitMessage(1, 1, 0))
        assertEquals(
            "3 tasks didn't save, so they're back on the list to try again.",
            photoCommitMessage(0, 0, 3)
        )
    }

    @Test
    fun `draft tasks are counted with their subtasks`() {
        val lists = listOf(
            ParsedListDraft(
                name = "Home",
                target = ListTarget.EXISTING,
                tasks = listOf(
                    ParsedTaskDraft(title = "a", subtasks = listOf(ParsedTaskDraft(title = "b"))),
                    ParsedTaskDraft(title = "c")
                )
            )
        )
        assertEquals(3, countDraftTasks(lists))
    }
}
