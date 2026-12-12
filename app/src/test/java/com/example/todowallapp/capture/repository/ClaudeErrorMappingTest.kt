package com.example.todowallapp.capture.repository

import com.google.gson.JsonObject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class ClaudeErrorMappingTest {

    private fun repo(client: ClaudeApiClient) = ClaudeCaptureRepository(
        apiClient = client,
        imageEncoder = { "x" }
    )

    private fun voiceCall(repo: ClaudeCaptureRepository) = runBlocking {
        repo.parseVoiceInputV2(
            apiKey = "k",
            rawText = "hello",
            existingLists = emptyList(),
            existingTasks = emptyList(),
            todayDate = LocalDate.parse("2026-04-26"),
            currentTime = LocalTime.NOON
        )
    }

    @Test
    fun `529 surfaces as ClaudeError Overloaded after retries`() {
        val client = object : ClaudeApiClient {
            override suspend fun sendMessage(apiKey: String, requestBody: JsonObject, config: ClaudeRequestConfig): String {
                throw ClaudeError.Overloaded(529, "model overloaded")
            }
        }
        val result = voiceCall(repo(client))
        assertTrue(result.isFailure)
        val ex = result.exceptionOrNull()
        assertTrue("expected Overloaded but got $ex", ex is ClaudeError.Overloaded)
    }

    @Test
    fun `401 surfaces as ClaudeError BadApiKey without retries`() {
        var calls = 0
        val client = object : ClaudeApiClient {
            override suspend fun sendMessage(apiKey: String, requestBody: JsonObject, config: ClaudeRequestConfig): String {
                calls++
                throw ClaudeError.BadApiKey("bad key")
            }
        }
        val result = voiceCall(repo(client))
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is ClaudeError.BadApiKey)
        assertEquals("BadApiKey must NOT retry", 1, calls)
    }

    @Test
    fun `mapResponseCodeToError covers all branches`() {
        assertTrue(mapResponseCodeToError(400, "x") is ClaudeError.BadResponse)
        assertTrue(mapResponseCodeToError(401, "x") is ClaudeError.BadApiKey)
        assertTrue(mapResponseCodeToError(403, "x") is ClaudeError.BadApiKey)
        assertTrue(mapResponseCodeToError(429, "x") is ClaudeError.Overloaded)
        assertTrue(mapResponseCodeToError(500, "x") is ClaudeError.Overloaded)  // 500 is transient, retryable
        assertTrue(mapResponseCodeToError(503, "x") is ClaudeError.Overloaded)
        assertTrue(mapResponseCodeToError(529, "x") is ClaudeError.Overloaded)  // Anthropic "overloaded_error"
        assertTrue(mapResponseCodeToError(413, "x") is ClaudeError.BadResponse)  // request too large
        assertTrue(mapResponseCodeToError(418, "x") is ClaudeError.Unknown)
        assertEquals(503, (mapResponseCodeToError(503, "x") as ClaudeError.Overloaded).httpCode)
    }

    @Test
    fun `sanitizeErrorMessage hides the api key and leaves a blank key alone`() {
        assertEquals("key *** rejected", sanitizeErrorMessage("key SECRET rejected", "SECRET"))
        assertEquals("nothing to hide", sanitizeErrorMessage("nothing to hide", ""))
    }
}
