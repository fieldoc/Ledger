package com.example.todowallapp.capture

import com.example.todowallapp.capture.repository.ParsedVoiceResponse
import com.example.todowallapp.capture.repository.VoiceIntent
import com.example.todowallapp.capture.repository.normalizeForMatching
import com.example.todowallapp.data.model.TaskListWithTasks
import com.example.todowallapp.data.model.isLedgerLogListTitle
import com.example.todowallapp.data.repository.findPurchasesList

/** Where one item of a voice draft will be saved, as the draft sheet names it. */
sealed interface DraftDestination {
    data class ExistingList(val id: String, val title: String) : DraftDestination
    data class NewList(val name: String) : DraftDestination
    data object Calendar : DraftDestination
}

/**
 * Where each titled item of an add or amend will land, keyed by task index, worked out the way
 * [VoiceCommandExecutor] decides it, so the sheet can show the list before anything is saved:
 *
 * 1. An add with a clock time goes on the calendar when it can be written.
 * 2. Otherwise the list picked on the sheet ([overrideListId]), then the list Claude matched,
 *    then a new list (Claude's own, or the "New list" offer while it is on), then the first list.
 * 3. A spoken purchase (see [withPurchasesApplied]) goes to the Purchases list, or to a new list
 *    called Purchases when there is none, unless its switch is off or another list was picked;
 *    then it is an ordinary task and follows rule 2 like any other.
 * 4. A subtask goes where its parent is: an open task it was matched to, or the item of the
 *    same draft it names.
 *
 * Complete, delete, move and the other intents act on a task already matched, so they get none.
 */
fun draftDestinations(
    response: ParsedVoiceResponse,
    lists: List<TaskListWithTasks>,
    calendarAvailable: Boolean,
    overrideListId: String? = null,
): Map<Int, DraftDestination> {
    if (response.intent != VoiceIntent.ADD && response.intent != VoiceIntent.AMEND) return emptyMap()
    val byId = lists.associate { it.taskList.id to it.taskList.title }
    fun known(id: String?): DraftDestination? =
        id?.let { byId[it] }?.let { DraftDestination.ExistingList(id, it) }
    val default = lists.firstOrNull()?.taskList?.let { DraftDestination.ExistingList(it.id, it.title) }
    val openTasks = openTopLevelTasks(lists)
    // The same tasks the executor sees, with the "New list" offer folded in when it is on.
    val tasks = response.withNewListOfferApplied()
        .withPurchasesApplied(overrideListId, findPurchasesList(lists.map { it.taskList })?.id)
        .tasks

    val own: List<DraftDestination?> = tasks.map { task ->
        when {
            task.title.isBlank() -> null
            response.intent == VoiceIntent.ADD && task.startTime != null && calendarAvailable ->
                DraftDestination.Calendar
            else -> known(overrideListId)
                ?: known(task.targetListId)
                ?: task.newListName?.takeIf { it.isNotBlank() && !isLedgerLogListTitle(it) }?.let { DraftDestination.NewList(it.trim()) }
                ?: default
        }
    }

    // Top-level items of this draft by title, so a child naming one follows it.
    val draftParents = tasks.indices
        .filter { tasks[it].title.isNotBlank() && tasks[it].sharedParentName.isNullOrBlank() }
        .associateBy { normalizeForMatching(tasks[it].title) }

    val result = linkedMapOf<Int, DraftDestination>()
    tasks.forEachIndexed { index, task ->
        val mine = own[index] ?: return@forEachIndexed
        if (mine == DraftDestination.Calendar) {
            result[index] = mine
            return@forEachIndexed
        }
        val parentKey = task.sharedParentName?.let(::normalizeForMatching)?.takeIf { it.isNotEmpty() }
        val fromDraft = parentKey?.let { draftParents[it] }
            ?.takeIf { it != index }
            ?.let { own[it] }
            ?.takeIf { it != DraftDestination.Calendar }
        val fromOpenTask = if (fromDraft == null && (task.parentTaskId != null || parentKey != null)) {
            val chosenId = (mine as? DraftDestination.ExistingList)?.id.orEmpty()
            findVoiceParent(task.parentTaskId, task.sharedParentName, chosenId, openTasks)
                ?.let { known(it.listId) }
        } else {
            null
        }
        result[index] = fromDraft ?: fromOpenTask ?: mine
    }
    return result
}

/**
 * The line under the draft naming where it goes: "Goes to Home", "Goes to Home and Errands",
 * "Goes to a new list, Camping trip". Calendar items are left out, since the sheet already
 * says items with a time go on the calendar. Null when nothing goes to a list.
 */
fun draftDestinationLine(destinations: Map<Int, DraftDestination>): String? {
    val names = destinations.values
        .filter { it != DraftDestination.Calendar }
        .map {
            when (it) {
                is DraftDestination.ExistingList -> it.title
                is DraftDestination.NewList -> "a new list, ${it.name}"
                DraftDestination.Calendar -> ""
            }
        }
        .distinct()
    if (names.isEmpty()) return null
    val joined = when (names.size) {
        1 -> names[0]
        2 -> "${names[0]} and ${names[1]}"
        else -> names.dropLast(1).joinToString(", ") + " and " + names.last()
    }
    return "Goes to $joined"
}
