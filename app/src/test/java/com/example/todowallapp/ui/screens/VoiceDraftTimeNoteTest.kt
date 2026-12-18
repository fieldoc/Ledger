package com.example.todowallapp.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

/** The wall's draft card must not promise a calendar event it will not create. */
class VoiceDraftTimeNoteTest {

    @Test
    fun `with calendar access a timed item says calendar`() {
        assertEquals("3:00 PM \u00B7 calendar", draftTimeNote("3:00 PM", goesToCalendar = true))
    }

    @Test
    fun `without calendar access a timed item says it is saved as a task with the time in the title`() {
        assertEquals(
            "3:00 PM \u00B7 saved as a task with the time in the title",
            draftTimeNote("3:00 PM", goesToCalendar = false)
        )
    }
}
