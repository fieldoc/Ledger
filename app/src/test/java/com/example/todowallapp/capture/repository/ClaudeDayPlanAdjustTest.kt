package com.example.todowallapp.capture.repository

import com.example.todowallapp.capture.PLAN_ADJUST_EXAMPLES
import com.example.todowallapp.capture.PLAN_ADJUST_HINT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** A spoken change to a plan can drop, add, move and mark done, several at once. */
class ClaudeDayPlanAdjustTest {

    private val system = createDayPlanClaudePrompt(
        rawTranscription = "plan tomorrow",
        existingEvents = emptyList(),
        existingTasks = emptyList(),
        targetDate = LocalDate.parse("2026-12-19"),
        currentTime = LocalTime.of(23, 30)
    ).systemInstruction

    @Test
    fun `prompt tells Claude how to read a change`() {
        assertTrue(system.contains("CHANGES TO THE PLAN"))
        // The coordinator starts each change turn with these words; the prompt must name them.
        assertTrue(system.contains("\"Adjust the plan:\""))
        assertTrue(system.contains("already done or already bought"))
        assertTrue(system.contains("Add each new item"))
        assertTrue(system.contains("Keep every other block at its time"))
        assertTrue(system.contains("late in the evening, \"tomorrow\" usually is"))
    }

    @Test
    fun `the change rules sit before the response format`() {
        assertTrue(system.indexOf("CHANGES TO THE PLAN") < system.indexOf("RESPONSE FORMAT"))
    }

    @Test
    fun `the hint names every kind of change`() {
        listOf("add", "drop", "move", "already done").forEach {
            assertTrue(it, PLAN_ADJUST_HINT.contains(it))
        }
        assertEquals(4, PLAN_ADJUST_EXAMPLES.size)
    }
}
