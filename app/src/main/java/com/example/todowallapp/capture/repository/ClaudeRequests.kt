package com.example.todowallapp.capture.repository

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser

// Builds Messages API request bodies and reads the replies. No Android classes in here,
// so unit tests (and the live check) run it on a plain JVM.

/**
 * Builds one Messages API request body.
 *
 * [turns] are (role, text) pairs, "user" or "assistant", ending with a user turn. When [imageBase64]
 * is given it goes into the last user turn, ahead of that turn's text, as Claude expects.
 * [tools] is only for the web lookup. `temperature`, `top_p` and `top_k` are never sent: this
 * API version answers them with a 400.
 *
 * Sonnet 5.5 (the overload fallback) rejects `thinking: disabled`, so a request for that model
 * always sends `between_tools` instead.
 *
 * When [ClaudeCallSettings.promptCaching] is set, the body carries top-level automatic caching,
 * `"cache_control": {"type": "ephemeral"}`, which puts the cache point on the last block.
 */
internal fun buildClaudeRequestBody(
    model: String,
    system: String,
    turns: List<Pair<String, String>>,
    settings: ClaudeCallSettings,
    imageBase64: String? = null,
    tools: JsonArray? = null
): JsonObject {
    val thinking = if (model == CLAUDE_MODEL_FALLBACK && settings.thinking == ClaudeThinking.DISABLED) {
        ClaudeThinking.BETWEEN_TOOLS
    } else {
        settings.thinking
    }
    return JsonObject().apply {
        addProperty("model", model)
        addProperty("max_tokens", settings.maxTokens)
        addProperty("system", system)
        add("thinking", JsonObject().apply {
            addProperty(
                "type",
                when (thinking) {
                    ClaudeThinking.DISABLED -> "disabled"
                    ClaudeThinking.ADAPTIVE -> "adaptive"
                    ClaudeThinking.BETWEEN_TOOLS -> "between_tools"
                }
            )
        })
        add("output_config", JsonObject().apply {
            addProperty("effort", settings.effort)
            settings.outputSchema?.let { schema ->
                add("format", JsonObject().apply {
                    addProperty("type", "json_schema")
                    add("schema", schema)
                })
            }
        })
        add("messages", JsonArray().apply {
            turns.forEachIndexed { index, (role, text) ->
                val isLastUserTurn = index == turns.lastIndex && role == "user"
                add(JsonObject().apply {
                    addProperty("role", role)
                    if (imageBase64 != null && isLastUserTurn) {
                        add("content", JsonArray().apply {
                            add(JsonObject().apply {
                                addProperty("type", "image")
                                add("source", JsonObject().apply {
                                    addProperty("type", "base64")
                                    addProperty("media_type", "image/jpeg")
                                    addProperty("data", imageBase64)
                                })
                            })
                            add(JsonObject().apply {
                                addProperty("type", "text")
                                addProperty("text", text)
                            })
                        })
                    } else {
                        addProperty("content", text)
                    }
                })
            }
        })
        tools?.let { add("tools", it) }
        if (settings.promptCaching) {
            add("cache_control", JsonObject().apply { addProperty("type", "ephemeral") })
        }
    }
}

/**
 * Reads the answer text out of a Messages API response.
 *
 * Only `text` blocks count; `thinking`, `server_tool_use` and search-result blocks are skipped.
 * Any stop reason other than the ones in [okStopReasons] is an error, because a `max_tokens`
 * answer is cut off mid-JSON and a `refusal` has no answer in it. These are thrown as
 * [ClaudeError.BadResponse].
 */
internal fun extractClaudeText(
    responseBody: String,
    okStopReasons: Set<String> = setOf("end_turn")
): String {
    val root = try {
        JsonParser.parseString(responseBody).asJsonObject
    } catch (e: Exception) {
        throw ClaudeError.BadResponse("Claude reply was not JSON: ${e.message}")
    }

    val stopReason = root.get("stop_reason")?.takeUnless { it.isJsonNull }?.asString
    if (stopReason !in okStopReasons) {
        val detail = when (stopReason) {
            "max_tokens" -> "the answer was cut off (max_tokens)"
            "refusal" -> {
                val category = root.getAsJsonObject("stop_details")
                    ?.get("category")?.takeUnless { it.isJsonNull }?.asString
                "Claude declined to answer (refusal${category?.let { ", $it" }.orEmpty()})"
            }
            null -> "the reply had no stop reason"
            else -> "unexpected stop reason '$stopReason'"
        }
        throw ClaudeError.BadResponse("Claude did not finish: $detail")
    }

    val content = root.getAsJsonArray("content")
        ?: throw ClaudeError.BadResponse("Claude reply had no content")
    val text = buildString {
        content.forEach { element ->
            val block = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
            if (block.get("type")?.asString == "text") {
                block.get("text")?.takeUnless { it.isJsonNull }?.asString?.let(::append)
            }
        }
    }.trim()
    return text.takeIf { it.isNotEmpty() }
        ?: throw ClaudeError.BadResponse("Claude did not return text content")
}
