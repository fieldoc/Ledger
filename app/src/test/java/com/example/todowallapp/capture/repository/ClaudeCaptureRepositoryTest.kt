package com.example.todowallapp.capture.repository

import com.google.gson.JsonObject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.util.ArrayDeque

class ClaudeCaptureRepositoryTest {

    @Test
    fun `retries with stricter prompt after malformed response`() = runBlocking {
        val prompts = mutableListOf<String>()
        val responses = ArrayDeque(
            listOf(
                claudeTextResponse("not actually json"),
                claudeTextResponse(
                    """
                    {
                      "lists": [
                        {
                          "name": "Renovation",
                          "target": "new_list",
                          "tasks": [
                            {"title":"Paint walls","dueDate":null,"subtasks":[]}
                          ]
                        }
                      ]
                    }
                    """.trimIndent()
                )
            )
        )

        val repository = ClaudeCaptureRepository(
            apiClient = object : ClaudeApiClient {
                override suspend fun sendMessage(apiKey: String, requestBody: JsonObject, config: ClaudeRequestConfig): String {
                    prompts += extractPromptText(requestBody)
                    return responses.removeFirst()
                }
            },
            imageEncoder = { "encoded-image" }
        )

        val parsed = repository.parseCapture(
            apiKey = "test-key",
            imageJpegBytes = byteArrayOf(1, 2, 3),
            existingLists = emptyList(),
            todayDate = LocalDate.parse("2026-03-09")
        ).getOrThrow()

        assertEquals(2, prompts.size)
        assertTrue(prompts.first().contains("Return only JSON."))
        assertTrue(prompts.last().contains("previous output was malformed"))
        assertEquals("Renovation", parsed.lists.first().name)
    }

    @Test
    fun `accepts commentary wrapped json from claude response`() = runBlocking {
        val repository = ClaudeCaptureRepository(
            apiClient = object : ClaudeApiClient {
                override suspend fun sendMessage(apiKey: String, requestBody: JsonObject, config: ClaudeRequestConfig): String = claudeTextResponse(
                    """
                    Here is the parsed result:
                    ```json
                    {
                      "lists": [
                        {
                          "name": "Groceries",
                          "target": "new_list",
                          "tasks": [
                            {"title":"Buy milk","dueDate":null,"subtasks":[]}
                          ]
                        }
                      ]
                    }
                    ```
                    """.trimIndent()
                )
            },
            imageEncoder = { "encoded-image" }
        )

        val parsed = repository.parseCapture(
            apiKey = "test-key",
            imageJpegBytes = byteArrayOf(9, 9, 9),
            existingLists = emptyList(),
            todayDate = LocalDate.parse("2026-03-09")
        ).getOrThrow()

        assertEquals("Groceries", parsed.lists.first().name)
        assertEquals("Buy milk", parsed.lists.first().tasks.first().title)
    }

    @Test
    fun `voice parsing groups hierarchical tasks with sharedParentName`() = runBlocking {
        // Simulate Claude returning a parent + children with sharedParentName
        // for "remind me tomorrow to go to the grocery store and buy bananas and apples"
        val claudeResponse = claudeTextResponse(
            """
            {
              "intent": "add",
              "tasks": [
                {
                  "title": "Go to grocery store",
                  "dueDate": "2026-04-03",
                  "preferredTime": null,
                  "targetListId": null,
                  "newListName": null,
                  "parentTaskId": null,
                  "sharedParentName": null,
                  "confidence": 0.9,
                  "duplicateOf": null,
                  "recurrence": null,
                  "priority": "normal"
                },
                {
                  "title": "Buy bananas",
                  "dueDate": "2026-04-03",
                  "preferredTime": null,
                  "targetListId": null,
                  "newListName": null,
                  "parentTaskId": null,
                  "sharedParentName": "Go to grocery store",
                  "confidence": 0.9,
                  "duplicateOf": null,
                  "recurrence": null,
                  "priority": "normal"
                },
                {
                  "title": "Buy apples",
                  "dueDate": "2026-04-03",
                  "preferredTime": null,
                  "targetListId": null,
                  "newListName": null,
                  "parentTaskId": null,
                  "sharedParentName": "Go to grocery store",
                  "confidence": 0.9,
                  "duplicateOf": null,
                  "recurrence": null,
                  "priority": "normal"
                }
              ],
              "clarification": null
            }
            """.trimIndent()
        )

        val repository = ClaudeCaptureRepository(
            apiClient = object : ClaudeApiClient {
                override suspend fun sendMessage(apiKey: String, requestBody: JsonObject, config: ClaudeRequestConfig): String = claudeResponse
            }
        )

        val result = repository.parseVoiceInputV2(
            apiKey = "test-key",
            rawText = "remind me tomorrow to go to the grocery store and buy bananas and apples",
            existingLists = listOf(ExistingListRef("list1", "Shopping")),
            todayDate = LocalDate.parse("2026-04-02"),
            currentTime = LocalTime.of(10, 0)
        ).getOrThrow()

        assertEquals(VoiceIntent.ADD, result.intent)
        assertEquals(3, result.tasks.size)

        // Parent task has no sharedParentName
        val parent = result.tasks[0]
        assertEquals("Go to grocery store", parent.title)
        assertNull(parent.sharedParentName)
        assertEquals(LocalDate.parse("2026-04-03"), parent.dueDate)

        // Children reference parent via sharedParentName
        val child1 = result.tasks[1]
        assertEquals("Buy bananas", child1.title)
        assertEquals("Go to grocery store", child1.sharedParentName)

        val child2 = result.tasks[2]
        assertEquals("Buy apples", child2.title)
        assertEquals("Go to grocery store", child2.sharedParentName)
    }

    @Test
    fun `voice parsing drops a parentTaskId that is not one of the tasks Claude was shown`() = runBlocking {
        fun child(title: String, parentId: String) = """
            {
              "title": "$title", "dueDate": null, "preferredTime": null, "targetListId": null,
              "newListName": null, "parentTaskId": "$parentId", "sharedParentName": "Packing",
              "confidence": 0.9, "duplicateOf": null, "recurrence": null, "priority": "normal"
            }
        """.trimIndent()
        val claudeResponse = claudeTextResponse(
            """{"intent": "add", "tasks": [${child("Socks", "real-1")}, ${child("Shirts", "made-up")}], "clarification": null}"""
        )
        val repository = ClaudeCaptureRepository(
            apiClient = object : ClaudeApiClient {
                override suspend fun sendMessage(apiKey: String, requestBody: JsonObject, config: ClaudeRequestConfig): String = claudeResponse
            }
        )

        val result = repository.parseVoiceInputV2(
            apiKey = "test-key",
            rawText = "pack socks and shirts",
            existingLists = listOf(ExistingListRef("list1", "Home")),
            existingTasks = listOf(ExistingTaskRef("real-1", "Packing", "list1")),
            todayDate = LocalDate.parse("2026-04-02"),
            currentTime = LocalTime.of(10, 0)
        ).getOrThrow()

        assertEquals("real-1", result.tasks[0].parentTaskId)
        assertNull(result.tasks[1].parentTaskId)
        assertEquals("Packing", result.tasks[1].sharedParentName)
    }

    @Test
    fun `a voice reply that is not valid JSON is a BadResponse, not an unknown error`() = runBlocking {
        val repository = ClaudeCaptureRepository(
            apiClient = object : ClaudeApiClient {
                override suspend fun sendMessage(apiKey: String, requestBody: JsonObject, config: ClaudeRequestConfig): String =
                    claudeTextResponse("Sure, I added that for you.")
            }
        )

        val error = repository.parseVoiceInputV2(
            apiKey = "test-key",
            rawText = "buy milk",
            existingLists = listOf(ExistingListRef("list1", "Home")),
            todayDate = LocalDate.parse("2026-04-02"),
            currentTime = LocalTime.of(10, 0)
        ).exceptionOrNull()

        assertTrue("got $error", error is ClaudeError.BadResponse)
    }

    @Test
    fun `a subtask id is kept as the target of a complete but dropped as the parent of an add`() = runBlocking {
        fun reply(intent: String) = claudeTextResponse(
            """{"intent": "$intent", "tasks": [{
              "title": "Buy wood screws", "dueDate": null, "preferredTime": null, "targetListId": null,
              "newListName": null, "parentTaskId": "kid", "sharedParentName": null,
              "confidence": 0.9, "duplicateOf": null, "recurrence": null, "priority": "normal"
            }], "clarification": null}"""
        )
        fun parentTaskId(intent: String): String? = runBlocking {
            ClaudeCaptureRepository(
                apiClient = object : ClaudeApiClient {
                    override suspend fun sendMessage(apiKey: String, requestBody: JsonObject, config: ClaudeRequestConfig): String = reply(intent)
                }
            ).parseVoiceInputV2(
                apiKey = "test-key",
                rawText = "buy wood screws",
                existingLists = listOf(ExistingListRef("list1", "Home")),
                existingTasks = listOf(
                    ExistingTaskRef("p", "Go to hardware store", "list1"),
                    ExistingTaskRef("kid", "Buy wood screws", "list1", parentId = "p", parentTitle = "Go to hardware store")
                ),
                todayDate = LocalDate.parse("2026-04-02"),
                currentTime = LocalTime.of(10, 0)
            ).getOrThrow().tasks.single().parentTaskId
        }

        assertEquals("kid", parentTaskId("complete"))
        assertEquals("kid", parentTaskId("delete"))
        assertEquals("kid", parentTaskId("reschedule"))
        assertNull(parentTaskId("add"))
    }

    @Test
    fun `voice parsing reads suggestedListName and treats blank as none`() = runBlocking {
        fun task(title: String, suggested: String?) = """
            {
              "title": "$title", "dueDate": null, "preferredTime": null, "targetListId": null,
              "newListName": null, "parentTaskId": null, "sharedParentName": null,
              "suggestedListName": ${suggested?.let { "\"$it\"" } ?: "null"},
              "confidence": 0.9, "duplicateOf": null, "recurrence": null, "priority": "normal"
            }
        """.trimIndent()
        val claudeResponse = claudeTextResponse(
            """{"intent": "add", "tasks": [${task("Tent", " Camping trip ")}, ${task("Stove", "  ")}, ${task("Milk", null)}], "clarification": null}"""
        )
        val repository = ClaudeCaptureRepository(
            apiClient = object : ClaudeApiClient {
                override suspend fun sendMessage(apiKey: String, requestBody: JsonObject, config: ClaudeRequestConfig): String = claudeResponse
            }
        )

        val result = repository.parseVoiceInputV2(
            apiKey = "test-key",
            rawText = "tent stove milk",
            existingLists = listOf(ExistingListRef("list1", "Home")),
            existingTasks = emptyList(),
            todayDate = LocalDate.parse("2026-04-02"),
            currentTime = LocalTime.of(10, 0)
        ).getOrThrow()

        assertEquals(listOf("Camping trip", null, null), result.tasks.map { it.suggestedListName })
    }

    @Test
    fun `voice parsing keeps independent tasks without sharedParentName`() = runBlocking {
        // "Buy milk and call the dentist" should remain independent
        val claudeResponse = claudeTextResponse(
            """
            {
              "intent": "add",
              "tasks": [
                {
                  "title": "Buy milk",
                  "dueDate": null,
                  "preferredTime": null,
                  "targetListId": null,
                  "newListName": null,
                  "parentTaskId": null,
                  "sharedParentName": null,
                  "confidence": 0.9,
                  "duplicateOf": null,
                  "recurrence": null,
                  "priority": "normal"
                },
                {
                  "title": "Call the dentist",
                  "dueDate": null,
                  "preferredTime": null,
                  "targetListId": null,
                  "newListName": null,
                  "parentTaskId": null,
                  "sharedParentName": null,
                  "confidence": 0.9,
                  "duplicateOf": null,
                  "recurrence": null,
                  "priority": "normal"
                }
              ],
              "clarification": null
            }
            """.trimIndent()
        )

        val repository = ClaudeCaptureRepository(
            apiClient = object : ClaudeApiClient {
                override suspend fun sendMessage(apiKey: String, requestBody: JsonObject, config: ClaudeRequestConfig): String = claudeResponse
            }
        )

        val result = repository.parseVoiceInputV2(
            apiKey = "test-key",
            rawText = "buy milk and call the dentist",
            existingLists = emptyList(),
            todayDate = LocalDate.parse("2026-04-02"),
            currentTime = LocalTime.of(10, 0)
        ).getOrThrow()

        assertEquals(2, result.tasks.size)
        assertNull(result.tasks[0].sharedParentName)
        assertNull(result.tasks[1].sharedParentName)
    }

    @Test
    fun `voice prompt contains hierarchical subtask grouping instructions`() = runBlocking {
        var capturedPrompt = ""
        val repository = ClaudeCaptureRepository(
            apiClient = object : ClaudeApiClient {
                override suspend fun sendMessage(apiKey: String, requestBody: JsonObject, config: ClaudeRequestConfig): String {
                    capturedPrompt = extractSystemInstruction(requestBody)
                    return claudeTextResponse("""{"intent":"add","tasks":[{"title":"Test","confidence":0.9,"priority":"normal"}]}""")
                }
            }
        )

        repository.parseVoiceInputV2(
            apiKey = "test-key",
            rawText = "test",
            existingLists = emptyList(),
            todayDate = LocalDate.parse("2026-04-02"),
            currentTime = LocalTime.of(10, 0)
        )

        assertTrue(
            "Prompt should contain hierarchical vs flat detection guidance",
            capturedPrompt.contains("HIERARCHICAL") && capturedPrompt.contains("FLAT")
        )
        assertTrue(
            "Prompt should explain sharedParentName for child tasks",
            capturedPrompt.contains("sharedParentName")
        )
        assertTrue(
            "Prompt should contain examples of location/activity grouping",
            capturedPrompt.contains("grocery store") || capturedPrompt.contains("Location/venue grouping")
        )
    }

    @Test
    fun `an add with no titled task keeps the words as spoken`() = runBlocking {
        val repository = ClaudeCaptureRepository(
            apiClient = object : ClaudeApiClient {
                override suspend fun sendMessage(apiKey: String, requestBody: JsonObject, config: ClaudeRequestConfig): String =
                    claudeTextResponse("""{"intent":"add","tasks":[{"title":"  ","confidence":0.2,"priority":"normal"}]}""")
            }
        )

        val result = repository.parseVoiceInputV2(
            apiKey = "test-key",
            rawText = "the thing for the place",
            existingLists = emptyList(),
            todayDate = LocalDate.parse("2026-04-02"),
            currentTime = LocalTime.of(10, 0)
        ).getOrThrow()

        assertEquals(listOf("the thing for the place"), result.tasks.map { it.title })
        assertTrue(result.clarification != null)
    }

    private fun extractSystemInstruction(requestBody: JsonObject): String =
        requestBody.get("system").asString

    private fun extractPromptText(requestBody: JsonObject): String {
        val content = requestBody.getAsJsonArray("messages").get(0).asJsonObject.get("content")
        return if (content.isJsonPrimitive) content.asString else content.asJsonArray.last().asJsonObject.get("text").asString
    }

}
