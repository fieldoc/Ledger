package com.example.todowallapp.capture

import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import com.example.todowallapp.capture.repository.ClaudeApiClient
import com.example.todowallapp.capture.repository.ClaudeCaptureRepository
import com.example.todowallapp.capture.repository.ClaudeRequestConfig
import com.example.todowallapp.capture.repository.ExistingListRef
import com.example.todowallapp.capture.repository.VoiceIntent
import com.example.todowallapp.security.ClaudeKeyStore
import com.example.todowallapp.security.KeyValueStore
import com.example.todowallapp.voice.VoiceCaptureManager
import com.example.todowallapp.voice.VoiceInputState
import com.google.gson.JsonObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A spoken purchase makes its draft at once in plain code: no API key check, no Claude call, and
 * so no network. Anything else still goes the old way.
 */
class VoiceParsingCoordinatorPurchaseTest {

    /** Fails the moment anything asks it to send a request. */
    private class ForbiddenClaude : ClaudeApiClient {
        var calls = 0
        override suspend fun sendMessage(apiKey: String, requestBody: JsonObject, config: ClaudeRequestConfig): String {
            calls++
            throw AssertionError("a purchase must not call Claude")
        }
    }

    private class MemoryStore(key: String?) : KeyValueStore {
        private val map = mutableMapOf<String, String>().also { if (key != null) it["claude_api_key"] = key }
        override fun getString(key: String) = map[key]
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
    }

    /** A context that is only asked whether the app is debuggable. */
    private class StubContext : ContextWrapper(null) {
        override fun getApplicationInfo(): ApplicationInfo = ApplicationInfo()
    }

    private val claude = ForbiddenClaude()
    private val manager = VoiceCaptureManager(StubContext())
    private val scope = CoroutineScope(Job() + Dispatchers.Unconfined)

    @After
    fun tearDown() = scope.coroutineContext[Job]!!.cancel()

    private var lists = listOf(ExistingListRef("home", "Home"), ExistingListRef("p1", "Purchases"))

    private fun coordinator(apiKey: String?): VoiceParsingCoordinator {
        val coordinator = VoiceParsingCoordinator(
            manager,
            ClaudeCaptureRepository(apiClient = claude),
            ClaudeKeyStore(MemoryStore(apiKey))
        )
        coordinator.configure(scope, listProvider = { lists }, listIdValidator = { it })
        return coordinator
    }

    private fun hear(text: String) = manager.rawResultCallback!!.invoke(text)

    private fun preview(): VoiceInputState.Preview =
        manager.state.value as VoiceInputState.Preview

    @Test
    fun `a purchase gets its draft at once with no Claude call, with an API key saved`() {
        val coordinator = coordinator(apiKey = "test-key")
        hear("I need to buy 2 brake pads")

        val response = preview().response
        assertEquals(VoiceIntent.ADD, response.intent)
        val task = response.tasks.single()
        assertEquals("Brake pads", task.title)
        assertEquals("p1", task.targetListId)
        assertNull(task.newListName)
        assertNull(task.dueDate)
        assertEquals(2, task.purchase?.quantity)
        assertEquals("I need to buy 2 brake pads", task.purchase?.sentence)
        assertEquals(0, claude.calls)
        assertEquals(response, coordinator.lastResponse)
    }

    @Test
    fun `a purchase works with no API key and no network`() {
        coordinator(apiKey = null)
        hear("buy milk")

        val task = preview().response.tasks.single()
        assertEquals("Milk", task.title)
        assertNotNull(task.purchase)
        // No "add a key" note and nothing that looks like a failure.
        assertNull(preview().clarification)
        assertEquals(0, claude.calls)
    }

    @Test
    fun `with no Purchases list yet the draft asks for one to be made`() {
        lists = listOf(ExistingListRef("home", "Home"))
        coordinator(apiKey = null)
        hear("order a new fuel filter")

        val task = preview().response.tasks.single()
        assertNull(task.targetListId)
        assertEquals("Purchases", task.newListName)
        assertEquals("A new fuel filter", task.title)
    }

    @Test
    fun `a purchase leaves nothing stashed for a retry`() {
        val coordinator = coordinator(apiKey = null)
        // A first, ordinary capture with no key shows the old fallback draft.
        hear("call the plumber")
        assertTrue(preview().clarification!!.contains("No Claude API key"))

        hear("buy milk")
        assertNull(preview().clarification)
        // Nothing to replay: a retry does not turn the purchase draft into anything else.
        val before = manager.state.value
        coordinator.retryLastParse()
        assertEquals(before, manager.state.value)
    }

    @Test
    fun `words that are not a purchase still take the old route`() {
        coordinator(apiKey = null)
        hear("border collie food")

        val response = preview().response
        assertNull(response.tasks.single().purchase)
        assertEquals("border collie food", response.tasks.single().title)
        assertTrue(preview().clarification!!.contains("No Claude API key"))
    }

    @Test
    fun `a pending reschedule retry is not taken for a purchase`() {
        val coordinator = coordinator(apiKey = null)
        coordinator.armRescheduleRetry(
            RescheduleRetryContext("move the dentist", "Dentist", "task-1", null)
        )
        hear("buy milk")

        // The retry path is untouched: with no key it falls back as before and keeps no purchase.
        assertNull(preview().response.tasks.single().purchase)
        assertTrue(preview().clarification!!.contains("No Claude API key"))
    }
}
