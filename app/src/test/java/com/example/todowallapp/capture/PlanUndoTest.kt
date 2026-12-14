package com.example.todowallapp.capture

import org.junit.Assert.assertEquals
import org.junit.Test

class PlanUndoTest {

    @Test
    fun theAddedMessageCountsEvents() {
        assertEquals("Added 1 event to calendar", planAddedMessage(1))
        assertEquals("Added 5 events to calendar", planAddedMessage(5))
    }
}
