package com.example.todowallapp.viewmodel

import com.example.todowallapp.data.model.TaskList
import com.example.todowallapp.data.model.TaskListWithTasks
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SyncRerunTest {

    @Test
    fun `a refresh asked for during a pass runs one more pass`() = runTest {
        val rerun = SyncRerun()
        var passes = 0

        runPassesWhileRequested(rerun, maxExtraPasses = 1, canRun = { true }) {
            passes++
            if (passes == 1) rerun.request()
        }

        assertEquals(2, passes)
    }

    @Test
    fun `with no request the pass runs once`() = runTest {
        var passes = 0
        runPassesWhileRequested(SyncRerun(), maxExtraPasses = 1, canRun = { true }) { passes++ }
        assertEquals(1, passes)
    }

    @Test
    fun `requests during the extra pass do not keep it going past the cap`() = runTest {
        val rerun = SyncRerun()
        var passes = 0

        runPassesWhileRequested(rerun, maxExtraPasses = 1, canRun = { true }) {
            passes++
            rerun.request()
        }

        assertEquals(2, passes)
        // The leftover request is dropped, so it cannot add a pass to the next sync.
        assertEquals(false, rerun.take())
    }

    @Test
    fun `no extra pass while offline`() = runTest {
        val rerun = SyncRerun()
        var passes = 0

        runPassesWhileRequested(rerun, maxExtraPasses = 1, canRun = { false }) {
            passes++
            rerun.request()
        }

        assertEquals(1, passes)
    }

    @Test
    fun `the result of the last pass is returned`() = runTest {
        val rerun = SyncRerun()
        var passes = 0
        val result = runPassesWhileRequested(rerun, maxExtraPasses = 1, canRun = { true }) {
            passes++
            if (passes == 1) rerun.request()
            passes
        }
        assertEquals(2, result)
    }

    private fun lists(vararg ids: String) = ids.map { TaskListWithTasks(TaskList(it, "List $it")) }

    @Test
    fun `the folder he moved to while the sync ran stays selected`() {
        assertEquals("B", pickSelectedTaskListId(currentId = "B", preferredId = "A", lists = lists("A", "B")))
    }

    @Test
    fun `the saved list is used when nothing valid is selected yet`() {
        assertEquals("A", pickSelectedTaskListId(null, "A", lists("A", "B")))
        assertEquals("A", pickSelectedTaskListId("gone", "A", lists("A", "B")))
    }

    @Test
    fun `the first list is used when neither exists, and null when there are none`() {
        assertEquals("A", pickSelectedTaskListId("gone", "alsoGone", lists("A", "B")))
        assertNull(pickSelectedTaskListId("x", "y", emptyList()))
    }
}
