package com.example.todowallapp.viewmodel

import com.example.todowallapp.data.model.PurchaseInfo
import com.example.todowallapp.data.model.PurchaseKind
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

    @Test
    fun `a task with a save in flight keeps its ticked state when an older refresh lands`() {
        // The refresh read the list before the tick was saved, so Google still says open.
        val local = listOf(TaskListWithTasks(list("a"), listOf(task("t1", done = true), task("t2"))))
        val fetched = listOf(FetchedList(list("a"), tasks = listOf(task("t1", done = false), task("t2"))))

        val shown = buildPhoneLists(fetched, local, inFlightIds = setOf("t1"))

        assertTrue(shown.single().tasks.first { it.id == "t1" }.isCompleted)
        assertFalse(shown.single().tasks.first { it.id == "t2" }.isCompleted)
    }

    @Test
    fun `a task nothing is saving takes the fetched state`() {
        val local = listOf(TaskListWithTasks(list("a"), listOf(task("t1", done = true))))
        val fetched = listOf(FetchedList(list("a"), tasks = listOf(task("t1", done = false))))

        val shown = buildPhoneLists(fetched, local, inFlightIds = emptySet())

        assertFalse(shown.single().tasks.single().isCompleted)
    }

    @Test
    fun `a protected task Google no longer has is not put back`() {
        val local = listOf(TaskListWithTasks(list("a"), listOf(task("gone", done = true))))
        val fetched = listOf(FetchedList(list("a"), tasks = listOf(task("other"))))

        val shown = buildPhoneLists(fetched, local, inFlightIds = setOf("gone"))

        assertEquals(listOf("other"), shown.single().tasks.map { it.id })
    }

    @Test
    fun `a ticked task is sorted among the done ones after the merge`() {
        val local = listOf(TaskListWithTasks(list("a"), listOf(task("t1", done = true), task("t2"))))
        val fetched = listOf(FetchedList(list("a"), tasks = listOf(task("t1"), task("t2"))))

        val shown = buildPhoneLists(fetched, local, inFlightIds = setOf("t1"))

        assertEquals(listOf("t2", "t1"), shown.single().tasks.map { it.id })
    }

    private fun purchase(
        id: String,
        done: Boolean = false,
        wish: Boolean = false,
        ordered: Boolean = false
    ) = Task(
        id = id,
        title = id,
        isCompleted = done,
        purchase = PurchaseInfo(kind = if (wish) PurchaseKind.WISH else PurchaseKind.NEED, ordered = ordered)
    )

    @Test
    fun `the purchases list orders needs, then wishes, then bought, not ordered before ordered`() {
        val fetched = listOf(
            FetchedList(
                list("p", "Purchases"),
                tasks = listOf(
                    purchase("bought", done = true),
                    purchase("wish-ordered", wish = true, ordered = true),
                    purchase("need-ordered", ordered = true),
                    purchase("wish", wish = true),
                    purchase("need")
                )
            )
        )

        val shown = buildPhoneLists(fetched, local = emptyList())

        assertEquals(
            listOf("need", "need-ordered", "wish", "wish-ordered", "bought"),
            shown.single().tasks.map { it.id }
        )
    }

    @Test
    fun `another list keeps the normal order even when its tasks carry purchase tags`() {
        val fetched = listOf(
            FetchedList(list("a", "Car repair"), tasks = listOf(purchase("wish", wish = true), purchase("need")))
        )

        val shown = buildPhoneLists(fetched, local = emptyList())

        assertEquals(listOf("wish", "need"), shown.single().tasks.map { it.id })
    }

    @Test
    fun `the purchases list sorts last even with open items and a title early in the alphabet`() {
        val fetched = listOf(
            FetchedList(list("p", "Purchases"), tasks = listOf(purchase("need"))),
            FetchedList(list("z", "Zzz"), tasks = listOf(task("o"))),
            FetchedList(list("d", "Done"), tasks = listOf(task("d", done = true)))
        )

        val shown = buildPhoneLists(fetched, local = emptyList())

        assertEquals(listOf("z", "d", "p"), shown.map { it.taskList.id })
    }

    @Test
    fun `an ordered flag set while a save is in flight survives an older refresh and keeps its place`() {
        val local = listOf(
            TaskListWithTasks(list("p", "Purchases"), listOf(purchase("a", ordered = true), purchase("b")))
        )
        val fetched = listOf(FetchedList(list("p", "Purchases"), tasks = listOf(purchase("a"), purchase("b"))))

        val shown = buildPhoneLists(fetched, local, inFlightIds = setOf("a"))

        assertEquals(listOf("b", "a"), shown.single().tasks.map { it.id })
        assertTrue(shown.single().tasks.first { it.id == "a" }.purchase.ordered)
    }
}
