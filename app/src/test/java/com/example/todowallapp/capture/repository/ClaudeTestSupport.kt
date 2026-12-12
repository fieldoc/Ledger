package com.example.todowallapp.capture.repository

import com.google.gson.JsonArray
import com.google.gson.JsonObject

/** A Messages API reply made of one text block, as Claude sends it. */
internal fun claudeTextResponse(text: String, stopReason: String = "end_turn"): String =
    claudeResponse(listOf(textBlock(text)), stopReason)

internal fun textBlock(text: String): JsonObject = JsonObject().apply {
    addProperty("type", "text")
    addProperty("text", text)
}

/** A Messages API reply with the given content blocks. */
internal fun claudeResponse(
    blocks: List<JsonObject>,
    stopReason: String? = "end_turn",
    extra: JsonObject.() -> Unit = {}
): String = JsonObject().apply {
    addProperty("id", "msg_test")
    addProperty("type", "message")
    addProperty("role", "assistant")
    add("content", JsonArray().apply { blocks.forEach(::add) })
    if (stopReason != null) addProperty("stop_reason", stopReason)
    extra()
}.toString()
