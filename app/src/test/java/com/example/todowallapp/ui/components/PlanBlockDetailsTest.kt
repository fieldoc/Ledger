package com.example.todowallapp.ui.components

import com.example.todowallapp.data.model.BlockCategory
import com.example.todowallapp.data.model.Flexibility
import com.example.todowallapp.data.model.PlanBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class PlanBlockDetailsTest {

    private val nine = LocalDateTime.of(2026, 12, 15, 9, 0)

    private fun block(
        existing: Boolean = false,
        notes: String? = null,
        taskId: String? = null,
        confidence: Float = 1f,
        flexibility: Flexibility = Flexibility.FLEXIBLE
    ) = PlanBlock(
        title = "Write report",
        startTime = nine,
        endTime = nine.plusHours(1),
        category = if (existing) BlockCategory.EXISTING_EVENT else BlockCategory.ACTIVE,
        isExistingEvent = existing,
        notes = notes,
        sourceTaskId = taskId,
        confidence = confidence,
        flexibility = flexibility
    )

    @Test
    fun `a plain block adds nothing`() {
        assertNull(planBlockDetails(block(), emptyMap()))
    }

    @Test
    fun `an existing event never gets details`() {
        assertNull(planBlockDetails(block(existing = true, notes = "x", confidence = 0.1f), emptyMap()))
    }

    @Test
    fun `fixed, linked task, note and low confidence all show, in that order`() {
        val details = planBlockDetails(
            block(notes = " Before lunch ", taskId = "t1", confidence = 0.4f, flexibility = Flexibility.RIGID),
            mapOf("t1" to "Q4 report")
        )
        assertEquals(
            "Fixed time · From: Q4 report · Before lunch · Claude isn't sure of this one",
            details
        )
    }

    @Test
    fun `a linked task with the block's own title is not repeated`() {
        assertNull(planBlockDetails(block(taskId = "t1"), mapOf("t1" to "Write report")))
    }
}
