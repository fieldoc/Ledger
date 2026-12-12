package com.example.todowallapp.capture.repository

import com.google.gson.JsonObject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class GeminiFallbackChainTest {

    private val happyResponse = """
        {
          "candidates": [
            {"content": {"parts": [{"text": "{\"intent\":\"ADD\",\"tasks\":[{\"title\":\"hi\",\"dueDate\":null,\"preferredTime\":null,\"targetListId\":null,\"newListName\":null,\"parentTaskId\":null,\"confidence\":1.0,\"duplicateOf\":null}],\"clarification\":null,\"rawTranscript\":\"hi\"}"}]}}
          ]
        }
    """.trimIndent()

    @Test
    fun `Overloaded on primary triggers fallback to gemini-2_5-flash`() = runBlocking {
        val modelsCalled = mutableListOf<String>()
        val client = object : GeminiApiClient {
            override suspend fun generateContent(apiKey: String, requestBody: JsonObject, config: GeminiRequestConfig): String {
                modelsCalled += config.model
                return if (config.model == "gemini-3.1-flash-lite-preview") {
                    throw GeminiError.Overloaded(503, "busy")
                } else {
                    happyResponse
                }
            }
        }
        val repo = GeminiCaptureRepository(apiClient = client, imageEncoder = { "x" })
        val result = repo.parseVoiceInputV2(
            apiKey = "k",
            rawText = "hi",
            existingLists = emptyList(),
            existingTasks = emptyList(),
            todayDate = LocalDate.parse("2026-04-26"),
            currentTime = LocalTime.NOON
        )
        assertTrue("expected success, got ${result.exceptionOrNull()}", result.isSuccess)
        assertEquals(listOf("gemini-3.1-flash-lite-preview", "gemini-2.5-flash"), modelsCalled)
    }

    @Test
    fun `BadApiKey on primary does NOT trigger fallback`() = runBlocking {
        val modelsCalled = mutableListOf<String>()
        val client = object : GeminiApiClient {
            override suspend fun generateContent(apiKey: String, requestBody: JsonObject, config: GeminiRequestConfig): String {
                modelsCalled += config.model
                throw GeminiError.BadApiKey("bad key")
            }
        }
        val repo = GeminiCaptureRepository(apiClient = client, imageEncoder = { "x" })
        val result = repo.parseVoiceInputV2(
            apiKey = "k",
            rawText = "hi",
            existingLists = emptyList(),
            existingTasks = emptyList(),
            todayDate = LocalDate.parse("2026-04-26"),
            currentTime = LocalTime.NOON
        )
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is GeminiError.BadApiKey)
        assertEquals(listOf("gemini-3.1-flash-lite-preview"), modelsCalled)
    }

    @Test
    fun `Overloaded on both primary and fallback surfaces primary error`() = runBlocking {
        val client = object : GeminiApiClient {
            override suspend fun generateContent(apiKey: String, requestBody: JsonObject, config: GeminiRequestConfig): String {
                throw GeminiError.Overloaded(503, "busy on ${config.model}")
            }
        }
        val repo = GeminiCaptureRepository(apiClient = client, imageEncoder = { "x" })
        val result = repo.parseVoiceInputV2(
            apiKey = "k",
            rawText = "hi",
            existingLists = emptyList(),
            existingTasks = emptyList(),
            todayDate = LocalDate.parse("2026-04-26"),
            currentTime = LocalTime.NOON
        )
        assertTrue(result.isFailure)
        val ex = result.exceptionOrNull() as? GeminiError.Overloaded
        assertTrue("expected Overloaded, got $ex", ex != null)
        // The primary's error message should win (more recognizable)
        assertTrue(ex!!.message!!.contains("gemini-3.1-flash-lite-preview"))
    }
}
