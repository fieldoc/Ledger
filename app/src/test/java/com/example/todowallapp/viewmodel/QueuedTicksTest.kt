package com.example.todowallapp.viewmodel

import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskList
import com.example.todowallapp.data.model.TaskListWithTasks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class QueuedTicksTest {

    private val purchases = TaskList("p", "Purchases")
    private val other = TaskList("o", "Car repair")
    private val now = LocalDateTime.of(2026, 12, 16, 14, 5)

    private fun task(id: String, done: Boolean = false) = Task(id = id, title = id, isCompleted = done)

    private fun fetched(vararg tasks: Task) = listOf(FetchedList(purchases, tasks.toList()))

    private fun shown(lists: List<TaskListWithTasks>, id: String) =
        lists.flatMap { it.tasks }.first { it.id == id }

    @Test
    fun `a tick made offline still shows after a refresh that returns the item open`() {
        // The phone ticked "pads" with no signal; Google still has it open.
        val local = listOf(TaskListWithTasks(purchases, listOf(task("pads", done = true))))

        val result = buildPhoneLists(
            fetched = fetched(task("pads"), task("ties")),
            local = local,
            queuedTicks = mapOf("pads" to true)
        )

        assertTrue(shown(result, "pads").isCompleted)
        assertFalse(shown(result, "ties").isCompleted)
    }

    @Test
    fun `a queued untick shows the item open although Google returned it done`() {
        val result = buildPhoneLists(
            fetched = fetched(task("pads", done = true)),
            local = emptyList(),
            queuedTicks = mapOf("pads" to false)
        )

        val pads = shown(result, "pads")
        assertFalse(pads.isCompleted)
        assertNull(pads.completedAt)
    }

    @Test
    fun `once the tick has been sent the refresh shows what Google returned`() {
        val result = buildPhoneLists(
            fetched = fetched(task("pads", done = true)),
            local = emptyList(),
            queuedTicks = emptyMap()
        )

        assertTrue(shown(result, "pads").isCompleted)
    }

    @Test
    fun `a ticked purchase is sorted with the bought ones`() {
        val result = buildPhoneLists(
            fetched = fetched(task("a"), task("b")),
            local = emptyList(),
            queuedTicks = mapOf("a" to true)
        )

        assertEquals(listOf("b", "a"), result.single().tasks.map { it.id })
    }

    @Test
    fun `ticks only change the tasks they name, in any list`() {
        val lists = listOf(
            TaskListWithTasks(purchases, listOf(task("a"), task("b"))),
            TaskListWithTasks(other, listOf(task("c")))
        )

        val result = applyQueuedTicks(lists, mapOf("b" to true), now)

        assertSame(lists[1], result[1])
        assertFalse(shown(result, "a").isCompleted)
        assertTrue(shown(result, "b").isCompleted)
        assertEquals(now, shown(result, "b").completedAt)
    }

    @Test
    fun `a list with nothing to change comes back as the same object`() {
        val lists = listOf(TaskListWithTasks(purchases, listOf(task("a", done = true))))

        assertEquals(lists, applyQueuedTicks(lists, mapOf("a" to true), now))
        assertSame(lists, applyQueuedTicks(lists, emptyMap(), now))
    }

    @Test
    fun `the saved Purchases list is added only when there is none on screen`() {
        val saved = TaskListWithTasks(purchases, listOf(task("a")))
        val car = TaskListWithTasks(other, listOf(task("c")))

        assertEquals(listOf("o", "p"), localWithCachedPurchases(listOf(car), saved).map { it.taskList.id })
        assertEquals(listOf("p"), localWithCachedPurchases(emptyList(), saved).map { it.taskList.id })
        val onScreen = listOf(car, TaskListWithTasks(purchases, listOf(task("fresh"))))
        assertSame(onScreen, localWithCachedPurchases(onScreen, saved))
        val noCache = listOf(car)
        assertSame(noCache, localWithCachedPurchases(noCache, null))
    }

    @Test
    fun `the saved copy shown offline carries the waiting ticks`() {
        // What the phone does when nothing loads: the saved list stands in as local, no list could be fetched.
        val saved = TaskListWithTasks(purchases, listOf(task("pads"), task("ties")))
        val shownLists = localWithCachedPurchases(emptyList(), saved)

        val result = buildPhoneLists(
            fetched = shownLists.map { FetchedList(it.taskList, null) },
            local = shownLists,
            queuedTicks = mapOf("pads" to true)
        )

        assertNotNull(result.singleOrNull())
        assertTrue(shown(result, "pads").isCompleted)
        assertFalse(shown(result, "ties").isCompleted)
    }
}
