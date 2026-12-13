package com.example.todowallapp.capture.repository

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class ClaudeVoicePromptTest {

    private fun prompt(dayPlanAvailable: Boolean) = buildVoiceClaudePrompt(
        rawText = "today I want to do laundry call mom go to Driftwood bar with Austin and Nathan at 4",
        existingLists = emptyList(),
        existingTasks = emptyList(),
        todayDate = LocalDate.parse("2026-12-13"),
        currentTime = LocalTime.of(8, 55),
        dayPlanAvailable = dayPlanAvailable
    ).systemInstruction

    @Test
    fun `the wall still offers day planning`() {
        val text = prompt(dayPlanAvailable = true)
        assertTrue(text.contains("\"day_plan\" — the user wants to plan"))
        assertFalse(text.contains("NOT available on this device"))
    }

    @Test
    fun `the phone is told to turn a spoken list into tasks, not a day plan`() {
        val text = prompt(dayPlanAvailable = false)
        assertTrue(text.contains("\"day_plan\" is NOT available on this device. Never return it."))
        assertFalse(text.contains("\"day_plan\" — the user wants to plan"))
    }

    @Test
    fun `a long spoken list must come back as one task per item`() {
        for (available in listOf(true, false)) {
            val text = prompt(available)
            assertTrue(text.contains("LONG SPOKEN LISTS"))
            assertTrue(text.contains("Return EVERY item as its own task."))
            assertTrue(text.contains("A clarification never replaces tasks."))
        }
    }
}
