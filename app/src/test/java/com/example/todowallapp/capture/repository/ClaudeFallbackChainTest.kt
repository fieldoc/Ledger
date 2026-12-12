package com.example.todowallapp.capture.repository

import com.google.gson.JsonObject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class ClaudeFallbackChainTest {

    private val happyResponse = claudeTextResponse(
        """{"intent":"ADD","tasks":[{"title":"hi","dueDate":null,"preferredTime":null,"targetListId":null,"newListName":null,"parentTaskId":null,"confidence":1.0,"duplicateOf":null,"priority":"normal"}],"clarification":null}"""
    )

    private suspend fun voiceCall(repo: ClaudeCaptureRepository) = repo.parseVoiceInputV2(
        apiKey = "k",
        rawText = "hi",
        existingLists = emptyList(),
        existingTasks = emptyList(),
        todayDate = LocalDate.parse("2026-04-26"),
        currentTime = LocalTime.NOON
    )

    @Test
    fun `Overloaded on primary triggers fallback to Sonnet with between_tools thinking`() = runBlocking {
        val modelsCalled = mutableListOf<String>()
        val thinkingSent = mutableListOf<JsonObject>()
        val client = object : ClaudeApiClient {
            override suspend fun sendMessage(apiKey: String, requestBody: JsonObject, config: ClaudeRequestConfig): String {
                modelsCalled += config.model
                assertEquals("the body names the same model as the config", config.model, requestBody.get("model").asString)
                thinkingSent += requestBody.getAsJsonObject("thinking")
                return if (config.model == CLAUDE_MODEL_PRIMARY) {
                    throw ClaudeError.Overloaded(529, "busy")
                } else {
                    happyResponse
                }
            }
        }
        val result = voiceCall(ClaudeCaptureRepository(apiClient = client, imageEncoder = { "x" }))
        assertTrue("expected success, got ${result.exceptionOrNull()}", result.isSuccess)
        assertEquals(listOf("claude-haiku-5-5", "claude-sonnet-5-5"), modelsCalled)
        assertEquals("disabled", thinkingSent[0].get("type").asString)
        assertEquals("between_tools", thinkingSent[1].get("type").asString)
        assertEquals("between_tools takes no other field", 1, thinkingSent[1].size())
    }

    @Test
    fun `BadApiKey on primary does NOT trigger fallback`() = runBlocking {
        val modelsCalled = mutableListOf<String>()
        val client = object : ClaudeApiClient {
            override suspend fun sendMessage(apiKey: String, requestBody: JsonObject, config: ClaudeRequestConfig): String {
                modelsCalled += config.model
                throw ClaudeError.BadApiKey("bad key")
            }
        }
        val result = voiceCall(ClaudeCaptureRepository(apiClient = client, imageEncoder = { "x" }))
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is ClaudeError.BadApiKey)
        assertEquals(listOf("claude-haiku-5-5"), modelsCalled)
    }

    @Test
    fun `a refusal from the primary does NOT trigger fallback`() = runBlocking {
        val modelsCalled = mutableListOf<String>()
        val client = object : ClaudeApiClient {
            override suspend fun sendMessage(apiKey: String, requestBody: JsonObject, config: ClaudeRequestConfig): String {
                modelsCalled += config.model
                return claudeResponse(emptyList(), stopReason = "refusal")
            }
        }
        val result = voiceCall(ClaudeCaptureRepository(apiClient = client, imageEncoder = { "x" }))
        assertTrue(result.exceptionOrNull() is ClaudeError.BadResponse)
        assertEquals(listOf("claude-haiku-5-5"), modelsCalled)
    }

    @Test
    fun `Overloaded on both primary and fallback surfaces primary error`() = runBlocking {
        val client = object : ClaudeApiClient {
            override suspend fun sendMessage(apiKey: String, requestBody: JsonObject, config: ClaudeRequestConfig): String {
                throw ClaudeError.Overloaded(529, "busy on ${config.model}")
            }
        }
        val result = voiceCall(ClaudeCaptureRepository(apiClient = client, imageEncoder = { "x" }))
        assertTrue(result.isFailure)
        val ex = result.exceptionOrNull() as? ClaudeError.Overloaded
        assertTrue("expected Overloaded, got $ex", ex != null)
        // The primary's error message should win (more recognizable)
        assertTrue(ex!!.message!!.contains("claude-haiku-5-5"))
        assertFalse(ex.message!!.contains("claude-sonnet-5-5"))
    }
}
