package com.example.todowallapp.viewmodel

import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.repository.PutBackFake
import com.example.todowallapp.data.repository.SAMPLE_MOVE
import com.google.api.client.http.HttpHeaders
import com.google.api.client.http.HttpResponseException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class NightlyLogViewModelTest {

    private val repo = PutBackFake()
    private val notes = "Moved \"Brake cleaner\" from Inbox to Purchases\n--- undo ---\n" +
        """{"op":"move","taskId":"t1-new","title":"Brake cleaner","fromListId":"inbox","fromListTitle":"Inbox","toListId":"purchases","toListTitle":"Purchases"}"""

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        repo.logTasks = Result.success(
            listOf(Task(id = "e1", title = "Nightly 2026-12-16: filed 0, linked 0, moved 1, merged 0", notes = notes, isCompleted = true))
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun opened(): NightlyLogViewModel = NightlyLogViewModel(repo).also { it.open() }

    @Test
    fun `opening reads the log into entries`() {
        val vm = opened()

        val state = vm.uiState.value
        assertEquals(NightlyLogPhase.READY, state.phase)
        assertEquals(1, state.entries.size)
        assertEquals(listOf(SAMPLE_MOVE), state.entries.single().moves)
    }

    @Test
    fun `no log list gives a ready screen with no entries`() {
        repo.logTasks = Result.success(emptyList())

        val state = opened().uiState.value

        assertEquals(NightlyLogPhase.READY, state.phase)
        assertTrue(state.entries.isEmpty())
    }

    @Test
    fun `a failed read says so, and trying again reads it`() {
        repo.logTasks = Result.failure(IOException("offline"))
        val vm = opened()
        assertEquals(NightlyLogPhase.FAILED, vm.uiState.value.phase)

        repo.logTasks = Result.success(
            listOf(Task(id = "e1", title = "Nightly 2026-12-16: filed 1", notes = notes, isCompleted = true))
        )
        vm.retry()

        assertEquals(NightlyLogPhase.READY, vm.uiState.value.phase)
        assertEquals(1, vm.uiState.value.entries.size)
    }

    @Test
    fun `put back moves the task, shows it as done and says where it went`() {
        val vm = opened()
        var refreshed = 0

        vm.putBack("e1", SAMPLE_MOVE) { refreshed++ }

        assertEquals(listOf(Triple("purchases", "t1-new", "inbox")), repo.moves)
        val state = vm.uiState.value
        assertTrue(nightlyMoveKey("e1", SAMPLE_MOVE) in state.putBack)
        assertTrue(state.working.isEmpty())
        assertEquals("Put back in Inbox", state.message)
        assertEquals(1, refreshed)
    }

    @Test
    fun `a move already put back is not moved again`() {
        val vm = opened()
        vm.putBack("e1", SAMPLE_MOVE)

        vm.putBack("e1", SAMPLE_MOVE)

        assertEquals(1, repo.moves.size)
    }

    @Test
    fun `a task that is no longer there gets a message and stays available`() {
        repo.failMove = HttpResponseException.Builder(404, "Not Found", HttpHeaders()).build()
        val vm = opened()
        var refreshed = 0

        vm.putBack("e1", SAMPLE_MOVE) { refreshed++ }

        val state = vm.uiState.value
        assertEquals("That task is no longer there.", state.message)
        assertFalse(nightlyMoveKey("e1", SAMPLE_MOVE) in state.putBack)
        assertEquals(0, refreshed)
    }

    @Test
    fun `another failure says the connection and leaves the move available`() {
        repo.failMove = IOException("offline")
        val vm = opened()

        vm.putBack("e1", SAMPLE_MOVE)

        val state = vm.uiState.value
        assertEquals("Couldn't put it back. Check the connection and try again.", state.message)
        assertTrue(state.putBack.isEmpty())
        vm.messageShown()
        assertNull(vm.uiState.value.message)
    }

    @Test
    fun `opening again starts a new visit with nothing shown as put back`() {
        val vm = opened()
        vm.putBack("e1", SAMPLE_MOVE)
        assertTrue(vm.uiState.value.putBack.isNotEmpty())

        vm.open()

        assertTrue(vm.uiState.value.putBack.isEmpty())
    }
}
