package com.example.todowallapp.viewmodel

import com.example.todowallapp.capture.model.ParsedListDraft
import com.example.todowallapp.capture.model.ParsedTaskDraft
import com.example.todowallapp.capture.repository.VoiceIntent
import com.example.todowallapp.capture.voiceRescheduleMessage
import com.example.todowallapp.voice.VoiceInputState
import java.time.LocalDate

/*
 * What the phone says when a save ends. A voice save cannot be stopped half way, because what is
 * already in Google cannot be taken back, so Cancel on the sheet lets it finish and the result
 * arrives afterwards. These pure pieces decide where that result is shown.
 */

/** Where the items a voice save could not store are shown. */
internal enum class UnsavedPlacement {
    /** The sheet is still waiting on this save: put them back on its draft card. */
    STAY_ON_SHEET,

    /** He cancelled or closed the sheet: open it again with a draft of just those items. */
    REOPEN_DRAFT,

    /** He has started listening again, so the sheet is busy: name the items in a snackbar. */
    SNACKBAR
}

internal fun placeUnsavedVoiceItems(abandoned: Boolean, voice: VoiceInputState): UnsavedPlacement = when {
    !abandoned -> UnsavedPlacement.STAY_ON_SHEET
    voice is VoiceInputState.Listening || voice is VoiceInputState.Processing -> UnsavedPlacement.SNACKBAR
    else -> UnsavedPlacement.REOPEN_DRAFT
}

/** The one line for a command that finished after he had cancelled or closed the sheet. */
internal fun voiceFinishedAfterCancelMessage(intent: VoiceIntent, dueDate: LocalDate?): String = when (intent) {
    VoiceIntent.ADD, VoiceIntent.AMEND -> "Saved. Cancel came too late to stop it."
    VoiceIntent.COMPLETE -> "Marked done. Cancel came too late to stop it."
    VoiceIntent.DELETE -> "Deleted. Cancel came too late to stop it."
    VoiceIntent.RESCHEDULE -> "${voiceRescheduleMessage(dueDate)}. Cancel came too late to stop it."
    // A question answers into the snackbar and a plan goes to the planner sheet, so neither
    // finishes a save that was cancelled; the line only keeps this exhaustive.
    VoiceIntent.QUERY, VoiceIntent.DAY_PLAN -> "Done."
}

/** Names what did not save, for when the sheet is busy and cannot show a draft. */
internal fun voiceUnsavedMessage(titles: List<String>, total: Int): String {
    val named = titles.filter { it.isNotBlank() }
    val shown = named.take(3).joinToString(", ") { "\"$it\"" }
    val more = if (named.size > 3) " and ${named.size - 3} more" else ""
    return "Couldn't save ${titles.size} of $total: $shown$more. Say them again to add them."
}

/** How many tasks, subtasks included, the lists hold. */
internal fun countDraftTasks(lists: List<ParsedListDraft>): Int {
    fun count(tasks: List<ParsedTaskDraft>): Int = tasks.sumOf { 1 + count(it.subtasks) }
    return lists.sumOf { count(it.tasks) }
}

/** The line after a scanned list is saved. Says what did not save and that it is back on screen. */
internal fun photoCommitMessage(createdTasks: Int, createdLists: Int, unsavedTasks: Int): String {
    val added = when {
        createdTasks == 0 && createdLists == 0 -> null
        else -> buildString {
            append("Added ")
            append(if (createdTasks == 1) "1 task" else "$createdTasks tasks")
            if (createdLists > 0) append(if (createdLists == 1) ", 1 new list" else ", $createdLists new lists")
        }
    }
    if (unsavedTasks == 0) return added ?: "Nothing was added"
    val left = if (unsavedTasks == 1) "1 task didn't save" else "$unsavedTasks tasks didn't save"
    val back = "so they're back on the list to try again"
    return if (added == null) "$left, $back." else "$added. $left, $back."
}
