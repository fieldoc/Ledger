package com.example.todowallapp.capture.repository

import com.google.gson.JsonObject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class GeminiErrorMappingTest {

    private fun repo(client: GeminiApiClient) = GeminiCaptureRepository(
        apiClient = client,
        imageEncoder = { "x" }
    )

    private fun voiceCall(repo: GeminiCaptureRepository) = runBlocking {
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
    fun `503 surfaces as GeminiError Overloaded after retries`() {
        val client = object : GeminiApiClient {
            override suspend fun generateContent(apiKey: String, requestBody: JsonObject, config: GeminiRequestConfig): String {
                throw GeminiError.Overloaded(503, "model overloaded")
            }
        }
        val result = voiceCall(repo(client))
        assertTrue(result.isFailure)
        val ex = result.exceptionOrNull()
        assertTrue("expected Overloaded but got $ex", ex is GeminiError.Overloaded)
    }

    @Test
    fun `401 surfaces as GeminiError BadApiKey without retries`() {
        var calls = 0
        val client = object : GeminiApiClient {
            override suspend fun generateContent(apiKey: String, requestBody: JsonObject, config: GeminiRequestConfig): String {
                calls++
                throw GeminiError.BadApiKey("bad key")
            }
        }
        val result = voiceCall(repo(client))
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is GeminiError.BadApiKey)
        assertEquals("BadApiKey must NOT retry", 1, calls)
    }

    @Test
    fun `mapResponseCodeToError covers all branches`() {
        assertTrue(mapResponseCodeToError(400, "x") is GeminiError.BadResponse)
        assertTrue(mapResponseCodeToError(401, "x") is GeminiError.BadApiKey)
        assertTrue(mapResponseCodeToError(403, "x") is GeminiError.BadApiKey)
        assertTrue(mapResponseCodeToError(429, "x") is GeminiError.Overloaded)
        assertTrue(mapResponseCodeToError(500, "x") is GeminiError.Overloaded)  // 500 is transient, retryable
        assertTrue(mapResponseCodeToError(503, "x") is GeminiError.Overloaded)
        assertTrue(mapResponseCodeToError(418, "x") is GeminiError.Unknown)
        assertEquals(503, (mapResponseCodeToError(503, "x") as GeminiError.Overloaded).httpCode)
    }

    @Test
    fun `sanitizeErrorMessage hides the api key and leaves a blank key alone`() {
        assertEquals("key *** rejected", sanitizeErrorMessage("key SECRET rejected", "SECRET"))
        assertEquals("nothing to hide", sanitizeErrorMessage("nothing to hide", ""))
    }
}
