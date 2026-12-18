package com.example.todowallapp.capture

import com.example.todowallapp.capture.repository.ParsedVoiceResponse
import com.example.todowallapp.capture.repository.ParsedVoiceTaskItem
import com.example.todowallapp.capture.repository.VoiceIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DraftTitleEditsTest {

    private fun item(title: String, sharedParentName: String? = null) = ParsedVoiceTaskItem(
        title = title,
        dueDate = null,
        preferredTime = null,
        targetListId = null,
        newListName = null,
        parentTaskId = null,
        confidence = 1f,
        duplicateOf = null,
        sharedParentName = sharedParentName,
    )

    private fun response(
        vararg items: ParsedVoiceTaskItem,
        intent: VoiceIntent = VoiceIntent.ADD,
        clarification: String? = null,
    ) = ParsedVoiceResponse(intent, items.toList(), clarification, rawTranscript = "")

    @Test
    fun `typed title replaces the misheard one, trimmed`() {
        val edited = response(item("Drop Daisy off in Feminess"))
            .withEditedTitles(mapOf(0 to "  Drop Daisy off in Chemainus "))
        assertEquals("Drop Daisy off in Chemainus", edited.tasks[0].title)
    }

    @Test
    fun `blank edit, unknown index and unchanged title leave the draft as it was`() {
        val draft = response(item("Buy milk"), clarification = "Did you mean oat milk?")
        assertSame(draft, draft.withEditedTitles(mapOf(0 to "   ")))
        assertSame(draft, draft.withEditedTitles(mapOf(5 to "Other")))
        assertSame(draft, draft.withEditedTitles(mapOf(0 to "Buy milk")))
        assertSame(draft, draft.withEditedTitles(emptyMap()))
    }

    @Test
    fun `any change clears the clarification question`() {
        val edited = response(item("Buy milk"), clarification = "Did you mean oat milk?")
            .withEditedTitles(mapOf(0 to "Buy oat milk"))
        assertNull(edited.clarification)
    }

    @Test
    fun `children follow a renamed parent`() {
        val edited = response(
            item("Go to grocery store"),
            item("Buy bananas", sharedParentName = "go to grocery store!"),
            item("Call mum", sharedParentName = "Something else"),
        ).withEditedTitles(mapOf(0 to "Go to Thrifty Foods"))
        assertEquals("Go to Thrifty Foods", edited.tasks[0].title)
        assertEquals("Go to Thrifty Foods", edited.tasks[1].sharedParentName)
        assertEquals("Something else", edited.tasks[2].sharedParentName)
    }

    @Test
    fun `only adds and amends with a title can be edited`() {
        assertTrue(response(item("Buy milk")).allowsTitleEdits())
        assertTrue(response(item("Buy milk"), intent = VoiceIntent.AMEND).allowsTitleEdits())
        assertFalse(response(item("Buy milk"), intent = VoiceIntent.DELETE).allowsTitleEdits())
        assertFalse(response(item("Buy milk"), intent = VoiceIntent.COMPLETE).allowsTitleEdits())
        assertFalse(response(item(" ")).allowsTitleEdits())
    }
}
