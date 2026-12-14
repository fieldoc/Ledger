package com.example.todowallapp.capture

import com.example.todowallapp.data.model.BlockCategory
import com.example.todowallapp.data.model.PlanBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class PlanRemovalsTest {

    private fun block(
        title: String,
        hour: Int = 10,
        taskId: String? = null,
        eventId: String? = null
    ) = PlanBlock(
        title = title,
        startTime = LocalDateTime.of(2026, 12, 14, hour, 0),
        endTime = LocalDateTime.of(2026, 12, 14, hour + 1, 0),
        category = BlockCategory.ACTIVE,
        isExistingEvent = eventId != null,
        existingEventId = eventId,
        sourceTaskId = taskId
    )

    @Test
    fun `nothing removed adds nothing to the request`() {
        assertEquals("", removedBlocksNote(emptyList()))
    }

    @Test
    fun `the request names each removed block with its time`() {
        val note = removedBlocksNote(listOf(block("Wash the car", 10), block("Laundry", 13)))
        assertTrue(note.contains("- Wash the car (10:00-11:00)"))
        assertTrue(note.contains("- Laundry (13:00-14:00)"))
    }

    @Test
    fun `a returned block with the same title and start is dropped`() {
        val kept = dropRemovedBlocks(
            listOf(block("wash the car "), block("Laundry", 13)),
            removed = listOf(block("Wash the car"))
        )
        assertEquals(listOf("Laundry"), kept.map { it.title })
    }

    @Test
    fun `the same task at a new time is dropped too`() {
        val kept = dropRemovedBlocks(
            listOf(block("Call the dentist", hour = 15, taskId = "t1"), block("Laundry", 13)),
            removed = listOf(block("Dentist call", hour = 9, taskId = "t1"))
        )
        assertEquals(listOf("Laundry"), kept.map { it.title })
    }

    @Test
    fun `a different block with the same title at another time stays`() {
        val kept = dropRemovedBlocks(listOf(block("Break", 15)), removed = listOf(block("Break", 10)))
        assertEquals(1, kept.size)
    }

    @Test
    fun `focus goes to the next block, then the previous, then Cancel`() {
        // Removed the middle of three: the block that slid into its place.
        assertEquals(1, focusAfterRemoval(removedIndex = 1, remainingBlocks = 2, rowsAfterBlocks = 3))
        // Removed the last of three: the one before it.
        assertEquals(1, focusAfterRemoval(removedIndex = 2, remainingBlocks = 2, rowsAfterBlocks = 3))
        // Removed the only block: Adjust and Cancel are left, and focus lands on Cancel.
        assertEquals(1, focusAfterRemoval(removedIndex = 0, remainingBlocks = 0, rowsAfterBlocks = 2))
    }
}
