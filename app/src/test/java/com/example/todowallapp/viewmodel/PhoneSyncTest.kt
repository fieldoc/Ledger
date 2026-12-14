package com.example.todowallapp.viewmodel

import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskList
import com.example.todowallapp.data.model.TaskListWithTasks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneSyncTest {

    private fun list(id: String, title: String = id) = TaskList(id = id, title = title)
    private fun task(id: String, done: Boolean = false) = Task(id = id, title = id, isCompleted = done)

    @Test
    fun `a list that failed to load keeps the tasks the phone already had`() {
        val local = listOf(TaskListWithTasks(list("a"), listOf(task("t1"), task("t2"))))
        val fetched = listOf(FetchedList(list("a"), tasks = null))

        val shown = buildPhoneLists(fetched, local)

        assertEquals(listOf("t1", "t2"), shown.single().tasks.map { it.id })
    }

    @Test
    fun `a list that failed and was never loaded is left out, not shown empty`() {
        val fetched = listOf(
            FetchedList(list("a"), tasks = listOf(task("t1"))),
            FetchedList(list("b"), tasks = null)
        )

        val shown = buildPhoneLists(fetched, local = emptyList())

        assertEquals(listOf("a"), shown.map { it.taskList.id })
    }

    @Test
    fun `a list that loaded empty is shown empty`() {
        val fetched = listOf(FetchedList(list("a"), tasks = emptyList()))

        val shown = buildPhoneLists(fetched, local = listOf(TaskListWithTasks(list("a"), listOf(task("old")))))

        assertEquals(1, shown.size)
        assertTrue(shown.single().tasks.isEmpty())
    }

    @Test
    fun `lists with open tasks come before lists with none`() {
        val fetched = listOf(
            FetchedList(list("done", "Aaa"), tasks = listOf(task("d", done = true))),
            FetchedList(list("open", "Zzz"), tasks = listOf(task("o")))
        )

        val shown = buildPhoneLists(fetched, local = emptyList())

        assertEquals(listOf("open", "done"), shown.map { it.taskList.id })
    }

    @Test
    fun `the quiet line names the clock time of the last good refresh`() {
        assertEquals(
            "Couldn't update. Showing tasks from 6:40 a.m.",
            syncProblemLine("6:40 a.m.")
        )
    }

    @Test
    fun `a 24 hour time gets its full stop`() {
        assertEquals("Couldn't update. Showing tasks from 6:40.", syncProblemLine("6:40"))
    }

    @Test
    fun `before any refresh worked the line says tasks could not be loaded yet`() {
        assertTrue(syncProblemLine(null).startsWith("Couldn't load your tasks yet"))
    }

    @Test
    fun `an automatic refresh waits while one runs and right after a good one`() {
        assertFalse(shouldRefreshNow(lastGoodSyncMillis = null, nowMillis = 100_000L, minGapMillis = 30_000L, busy = true))
        assertFalse(shouldRefreshNow(lastGoodSyncMillis = 90_000L, nowMillis = 100_000L, minGapMillis = 30_000L, busy = false))
        assertTrue(shouldRefreshNow(lastGoodSyncMillis = 60_000L, nowMillis = 100_000L, minGapMillis = 30_000L, busy = false))
        assertTrue(shouldRefreshNow(lastGoodSyncMillis = null, nowMillis = 100_000L, minGapMillis = 30_000L, busy = false))
    }
}
