package com.example.todowallapp.capture.repository

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ClaudeRequestsTest {

    private val voiceSettings = ClaudeCallSettings(
        thinking = ClaudeThinking.DISABLED,
        maxTokens = 4000,
        outputSchema = ClaudeCaptureRepository.VOICE_RESPONSE_SCHEMA
    )

    private fun body(
        model: String = CLAUDE_MODEL_PRIMARY,
        settings: ClaudeCallSettings = voiceSettings,
        turns: List<Pair<String, String>> = listOf("user" to "hello"),
        image: String? = null,
        tools: JsonArray? = null
    ) = buildClaudeRequestBody(model, "be brief", turns, settings, image, tools)

    // ── Request building ──────────────────────────────────────────────

    @Test
    fun `voice request uses haiku, disabled thinking, low effort and a json schema`() {
        val b = body()
        assertEquals("claude-haiku-5-5", b.get("model").asString)
        assertEquals(4000, b.get("max_tokens").asInt)
        assertEquals("be brief", b.get("system").asString)
        assertEquals("disabled", b.getAsJsonObject("thinking").get("type").asString)
        val config = b.getAsJsonObject("output_config")
        assertEquals("low", config.get("effort").asString)
        assertEquals("json_schema", config.getAsJsonObject("format").get("type").asString)
        assertTrue(config.getAsJsonObject("format").getAsJsonObject("schema").has("properties"))
        assertNull("no tools on a voice call", b.get("tools"))
    }

    @Test
    fun `no request ever carries temperature, top_p or top_k`() {
        val bodies = listOf(
            body(),
            body(settings = DAY_PLAN_SETTINGS),
            body(model = CLAUDE_MODEL_FALLBACK),
            body(settings = CAPTURE_SETTINGS, image = "abc")
        )
        bodies.forEach { b ->
            listOf("temperature", "top_p", "top_k").forEach { key ->
                assertFalse("$key must not be sent", b.has(key))
            }
        }
    }

    @Test
    fun `every prompt builder uses the agreed thinking and token settings`() {
        assertEquals(ClaudeThinking.DISABLED, VOICE_SETTINGS.thinking)
        assertEquals(4000, VOICE_SETTINGS.maxTokens)
        assertEquals(ClaudeThinking.DISABLED, CAPTURE_SETTINGS.thinking)
        assertEquals(8000, CAPTURE_SETTINGS.maxTokens)
        assertEquals(ClaudeThinking.ADAPTIVE, DAY_PLAN_SETTINGS.thinking)
        assertEquals(8000, DAY_PLAN_SETTINGS.maxTokens)
        listOf(VOICE_SETTINGS, CAPTURE_SETTINGS, DAY_PLAN_SETTINGS).forEach { assertEquals("low", it.effort) }
    }

    @Test
    fun `day plan request asks for adaptive thinking`() {
        val b = body(settings = DAY_PLAN_SETTINGS)
        assertEquals("adaptive", b.getAsJsonObject("thinking").get("type").asString)
        assertEquals(8000, b.get("max_tokens").asInt)
    }

    @Test
    fun `the Sonnet fallback sends between_tools with no other thinking field`() {
        val thinking = body(model = CLAUDE_MODEL_FALLBACK).getAsJsonObject("thinking")
        assertEquals("between_tools", thinking.get("type").asString)
        assertEquals(1, thinking.size())
        assertEquals("low", body(model = CLAUDE_MODEL_FALLBACK).getAsJsonObject("output_config").get("effort").asString)
    }

    @Test
    fun `multi-turn request keeps user and assistant roles in order`() {
        val b = body(
            settings = DAY_PLAN_SETTINGS,
            turns = listOf("user" to "plan", "assistant" to "{}", "user" to "move lunch")
        )
        val roles = b.getAsJsonArray("messages").map { it.asJsonObject.get("role").asString }
        assertEquals(listOf("user", "assistant", "user"), roles)
        assertEquals("move lunch", b.getAsJsonArray("messages")[2].asJsonObject.get("content").asString)
    }

    @Test
    fun `photo goes before the text in the last user message`() {
        val b = body(settings = CAPTURE_SETTINGS, image = "BASE64DATA")
        val content = b.getAsJsonArray("messages")[0].asJsonObject.getAsJsonArray("content")
        assertEquals(2, content.size())
        val image = content[0].asJsonObject
        assertEquals("image", image.get("type").asString)
        assertEquals("base64", image.getAsJsonObject("source").get("type").asString)
        assertEquals("image/jpeg", image.getAsJsonObject("source").get("media_type").asString)
        assertEquals("BASE64DATA", image.getAsJsonObject("source").get("data").asString)
        assertEquals("text", content[1].asJsonObject.get("type").asString)
    }

    @Test
    fun `a plain text call has no format block`() {
        val b = body(settings = ClaudeCallSettings(ClaudeThinking.DISABLED, 4000, outputSchema = null))
        assertFalse(b.getAsJsonObject("output_config").has("format"))
    }

    // ── Schemas ───────────────────────────────────────────────────────

    private val schemas = listOf(
        "day plan" to ClaudeCaptureRepository.DAY_PLAN_SCHEMA,
        "voice" to ClaudeCaptureRepository.VOICE_RESPONSE_SCHEMA,
        "list capture" to ClaudeCaptureRepository.LIST_CAPTURE_SCHEMA
    )

    /** Walks every schema node and hands each object schema to [check]. */
    private fun walk(node: com.google.gson.JsonElement, check: (JsonObject) -> Unit) {
        when {
            node.isJsonObject -> {
                val obj = node.asJsonObject
                check(obj)
                obj.entrySet().forEach { walk(it.value, check) }
            }
            node.isJsonArray -> node.asJsonArray.forEach { walk(it, check) }
        }
    }

    @Test
    fun `every object in every schema forbids extra properties`() {
        schemas.forEach { (name, schema) ->
            walk(schema) { node ->
                val type = node.get("type")
                if (type != null && type.isJsonPrimitive && type.asString == "object" && node.has("properties")) {
                    assertEquals("$name: object without additionalProperties=false", false, node.get("additionalProperties")?.asBoolean)
                }
            }
        }
    }

    @Test
    fun `schemas use lowercase types and none of the keywords Claude rejects`() {
        val banned = setOf("nullable", "minimum", "maximum", "minLength", "maxLength", "minItems", "maxItems", "\$ref", "\$defs")
        val gemini = setOf("OBJECT", "STRING", "ARRAY", "NUMBER", "INTEGER", "BOOLEAN")
        schemas.forEach { (name, schema) ->
            walk(schema) { node ->
                banned.forEach { assertFalse("$name uses '$it'", node.has(it)) }
                val type = node.get("type")
                if (type != null && type.isJsonPrimitive) assertFalse("$name has upper-case type ${type.asString}", type.asString in gemini)
            }
        }
    }

    @Test
    fun `nullable fields are type lists with null and recurrence is anyOf object or null`() {
        val task = ClaudeCaptureRepository.VOICE_RESPONSE_SCHEMA
            .getAsJsonObject("properties").getAsJsonObject("tasks")
            .getAsJsonObject("items").getAsJsonObject("properties")
        assertEquals(JsonParser.parseString("""["string","null"]"""), task.getAsJsonObject("dueDate").get("type"))
        assertEquals(JsonParser.parseString("""["string","null"]"""), task.getAsJsonObject("suggestedListName").get("type"))
        val anyOf = task.getAsJsonObject("recurrence").getAsJsonArray("anyOf")
        assertEquals("object", anyOf[0].asJsonObject.get("type").asString)
        assertEquals("null", anyOf[1].asJsonObject.get("type").asString)
    }

    @Test
    fun `list capture schema nests subtasks exactly two levels deep`() {
        val task = ClaudeCaptureRepository.LIST_CAPTURE_SCHEMA
            .getAsJsonObject("properties").getAsJsonObject("lists").getAsJsonObject("items")
            .getAsJsonObject("properties").getAsJsonObject("tasks").getAsJsonObject("items")
        val sub = task.getAsJsonObject("properties").getAsJsonObject("subtasks").getAsJsonObject("items")
        val leaf = sub.getAsJsonObject("properties").getAsJsonObject("subtasks").getAsJsonObject("items")
        assertTrue(leaf.getAsJsonObject("properties").has("title"))
        assertFalse("the last level has no further subtasks", leaf.getAsJsonObject("properties").has("subtasks"))
    }

    // ── Reading replies ───────────────────────────────────────────────

    @Test
    fun `text comes from text blocks and thinking blocks are skipped`() {
        val thinking = JsonObject().apply {
            addProperty("type", "thinking")
            addProperty("thinking", "")
            addProperty("signature", "sig")
        }
        val text = extractClaudeText(claudeResponse(listOf(thinking, textBlock("""{"ok":true}"""))))
        assertEquals("""{"ok":true}""", text)
    }

    @Test
    fun `server tool blocks are skipped and split text blocks are joined`() {
        val search = JsonObject().apply { addProperty("type", "server_tool_use"); addProperty("name", "web_search") }
        val result = JsonObject().apply { addProperty("type", "web_search_tool_result") }
        val text = extractClaudeText(claudeResponse(listOf(search, result, textBlock("Sunny. "), textBlock("High of 12."))))
        assertEquals("Sunny. High of 12.", text)
    }

    @Test
    fun `max_tokens is an error, not a half answer`() {
        val e = runCatching { extractClaudeText(claudeResponse(listOf(textBlock("{\"intent\":\"ad")), stopReason = "max_tokens")) }
            .exceptionOrNull()
        assertTrue("got $e", e is ClaudeError.BadResponse)
        assertTrue(e!!.message!!.contains("max_tokens"))
    }

    @Test
    fun `refusal is an error and names the category`() {
        val raw = claudeResponse(emptyList(), stopReason = "refusal") {
            add("stop_details", JsonObject().apply { addProperty("type", "refusal"); addProperty("category", "cyber") })
        }
        val e = runCatching { extractClaudeText(raw) }.exceptionOrNull()
        assertTrue("got $e", e is ClaudeError.BadResponse)
        assertTrue(e!!.message!!.contains("refusal") && e.message!!.contains("cyber"))
    }

    @Test
    fun `pause_turn is an error unless the caller allows it`() {
        val raw = claudeResponse(listOf(textBlock("partial")), stopReason = "pause_turn")
        assertTrue(runCatching { extractClaudeText(raw) }.exceptionOrNull() is ClaudeError.BadResponse)
        assertEquals("partial", extractClaudeText(raw, setOf("end_turn", "pause_turn")))
    }

    @Test
    fun `a reply with no text, no stop reason or no json is a BadResponse`() {
        listOf(
            claudeResponse(emptyList()),
            claudeResponse(listOf(textBlock("x")), stopReason = null),
            "not json at all"
        ).forEach { raw ->
            try {
                extractClaudeText(raw)
                fail("expected BadResponse for $raw")
            } catch (e: ClaudeError.BadResponse) {
                // expected
            }
        }
    }

    // ── Prompt caching ────────────────────────────────────────────────

    @Test
    fun `caching flag adds top-level ephemeral cache_control`() {
        val b = body(settings = voiceSettings.copy(promptCaching = true))
        val cache = b.getAsJsonObject("cache_control")
        assertEquals("ephemeral", cache.get("type").asString)
        assertEquals(1, cache.size())
        b.getAsJsonArray("messages").forEach { m ->
            assertTrue("cache_control is top-level only", m.asJsonObject.get("content").isJsonPrimitive)
        }
    }

    @Test
    fun `without the caching flag there is no cache_control`() {
        assertFalse(body(settings = voiceSettings.copy(promptCaching = false)).has("cache_control"))
    }

    @Test
    fun `day plan calls cache and voice and photo calls do not`() {
        assertTrue(body(settings = DAY_PLAN_SETTINGS).has("cache_control"))
        assertTrue(
            "the answer and adjustment turns reuse the day plan settings",
            body(
                settings = DAY_PLAN_SETTINGS,
                turns = listOf("user" to "plan", "assistant" to "{}", "user" to "My answer: a wash")
            ).has("cache_control")
        )
        assertFalse(body(settings = VOICE_SETTINGS).has("cache_control"))
        assertFalse(body(settings = CAPTURE_SETTINGS, image = "abc").has("cache_control"))
    }
}
