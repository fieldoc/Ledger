package com.example.todowallapp.data.model

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.random.Random

/** The sort works each task's keys out once; it must still give exactly the order of [taskDisplayComparator]. */
class TaskSortEquivalenceTest {

    private val today = LocalDate.of(2026, 3, 29)

    @Test
    fun `sortTasksForDisplay gives the same order as the comparator on many random lists`() {
        val random = Random(42)
        val positions = listOf("", "00000000000000000001", "00000000000000000002", "00000000000000000010")
        val updates = (0 until 4).map { LocalDateTime.of(2026, 3, 20 + it, 9, 0) }
        repeat(200) { round ->
            val tasks = (0 until random.nextInt(0, 40)).map { i ->
                Task(
                    id = "r$round-$i",
                    title = "t$i",
                    dueDate = if (random.nextInt(3) == 0) null else today.plusDays(random.nextLong(-5, 8)),
                    isCompleted = random.nextInt(4) == 0,
                    position = positions[random.nextInt(positions.size)],
                    updatedAt = updates[random.nextInt(updates.size)],
                    priority = TaskPriority.values()[random.nextInt(3)]
                )
            }
            val expected = tasks.sortedWith(taskDisplayComparator(today)).map { it.id }
            assertEquals("round $round", expected, sortTasksForDisplay(tasks, today).map { it.id })
        }
    }
}
