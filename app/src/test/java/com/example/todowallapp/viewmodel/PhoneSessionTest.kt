package com.example.todowallapp.viewmodel

import com.example.todowallapp.capture.repository.PendingCaptureRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneSessionTest {

    @Test
    fun `signing out drops the open sheets and the lists`() {
        val open = PhoneCaptureUiState(
            sessionReady = true,
            showVoiceSheet = true,
            showDayPlanSheet = true,
            dayPlanNeedsCalendar = true,
            infoMessage = "hello"
        )

        val after = phoneStateAfterSignOut(open, claudeKeyPresent = false)

        assertFalse(after.sessionReady)
        assertFalse(after.showVoiceSheet)
        assertFalse(after.showDayPlanSheet)
        assertFalse(after.dayPlanNeedsCalendar)
        assertEquals(null, after.infoMessage)
    }

    @Test
    fun `signing out keeps the scans waiting to retry and the key flag`() {
        val pending = listOf(PendingCaptureRecord(id = "a", filePath = "/x", createdAtEpochMs = 1L))
        val open = PhoneCaptureUiState(pendingCaptures = pending)

        val after = phoneStateAfterSignOut(open, claudeKeyPresent = true)

        assertEquals(pending, after.pendingCaptures)
        assertTrue(after.claudeKeyPresent)
    }

    @Test
    fun `signing out keeps the day planner hours, which belong to the device`() {
        val open = PhoneCaptureUiState(wakeHour = 6, sleepHour = 22)

        val after = phoneStateAfterSignOut(open, claudeKeyPresent = false)

        assertEquals(6, after.wakeHour)
        assertEquals(22, after.sleepHour)
    }
}
