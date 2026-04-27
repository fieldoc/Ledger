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
            override fun generateContent(apiKey: String, requestBody: JsonObject, config: GeminiRequestConfig): String {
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
            override fun generateContent(apiKey: String, requestBody: JsonObject, config: GeminiRequestConfig): String {
                calls++
                throw GeminiError.BadApiKey("bad key")
            }
        }
        val result = voiceCall(repo(client))
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is GeminiError.BadApiKey)
        assertEquals("BadApiKey must NOT retry", 1, calls)
    }
}
