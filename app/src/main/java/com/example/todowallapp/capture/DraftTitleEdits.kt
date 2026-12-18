package com.example.todowallapp.capture

import com.example.todowallapp.capture.repository.ParsedVoiceResponse
import com.example.todowallapp.capture.repository.VoiceIntent
import com.example.todowallapp.capture.repository.normalizeForMatching

/**
 * True when the draft's titles may be typed over on the phone. Only adds (and an amend, which
 * also saves a new task) qualify: in a complete, delete or move the title names an existing
 * task that was already matched, so changing the words would not change which task is hit.
 */
fun ParsedVoiceResponse.allowsTitleEdits(): Boolean =
    (intent == VoiceIntent.ADD || intent == VoiceIntent.AMEND) &&
        tasks.any { it.title.isNotBlank() }

/**
 * The draft with the titles at the given task indexes replaced by what was typed, trimmed.
 * A blank edit or an unknown index is ignored. A child that named a renamed task as its
 * parent (`sharedParentName`) follows the new title, so the pair still saves as parent and
 * subtask. Any change clears the clarification question, since the user has now said what
 * they meant.
 */
fun ParsedVoiceResponse.withEditedTitles(edits: Map<Int, String>): ParsedVoiceResponse {
    val renames = edits.mapNotNull { (index, raw) ->
        val old = tasks.getOrNull(index)?.title ?: return@mapNotNull null
        val new = raw.trim()
        if (new.isEmpty() || new == old) null else index to (old to new)
    }.toMap()
    if (renames.isEmpty()) return this

    val parentRenames = renames.values
        .associate { (old, new) -> normalizeForMatching(old) to new }
        .filterKeys { it.isNotEmpty() }

    val edited = tasks.mapIndexed { index, task ->
        val title = renames[index]?.second ?: task.title
        val parent = task.sharedParentName
        val newParent = parent?.let { parentRenames[normalizeForMatching(it)] } ?: parent
        task.copy(title = title, sharedParentName = newParent)
    }
    return copy(tasks = edited, clarification = null)
}
