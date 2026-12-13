package com.example.todowallapp.capture

import com.example.todowallapp.capture.repository.ExistingListRef
import com.example.todowallapp.capture.repository.ListRoutingResolver
import com.example.todowallapp.capture.repository.NewListOffer
import com.example.todowallapp.capture.repository.ParsedVoiceResponse
import com.example.todowallapp.capture.repository.ParsedVoiceTaskItem
import com.example.todowallapp.capture.repository.VoiceIntent
import com.example.todowallapp.capture.repository.normalizeForMatching

/*
 * Suggested new lists. Claude may tag tasks of one capture that share a theme with
 * `suggestedListName`; whether the draft card offers "New list: Camping trip" is decided here,
 * by fixed rules, never by Claude. Shared by the wall and the phone.
 */

/** The fewest tasks a suggested group needs before a new list is offered for it. */
internal const val MIN_SUGGESTED_LIST_SIZE = 3

/**
 * Turns Claude's `suggestedListName` hints into at most one offer.
 *
 * 1. ADD only. Any other intent comes back with no offer and no hints.
 * 2. A task can join a group only if it has a title, no `newListName` (the user asked for a
 *    list), no `targetListId` (Claude found a fitting list) and no `parentTaskId` (a subtask of
 *    an existing task must stay in that task's list). Tasks are grouped by the normalized name.
 * 3. Children follow the parent: an untagged task whose `sharedParentName` names a task of the
 *    group, or the parent a tagged child names, joins that group.
 * 4. A group counts only its tasks without a clock time, since those go to the calendar.
 *    Groups under [MIN_SUGGESTED_LIST_SIZE] are dropped.
 * 5. A kept group whose name matches an existing list (exact, then fuzzy, as
 *    [ListRoutingResolver.findExistingList]) is routed to that list and not offered.
 * 6. Of the rest, only the biggest is offered (the first one heard on a tie).
 *
 * In the result only the offered group's tasks keep `suggestedListName`, set to the offer's
 * name exactly, so the draft card and [withNewListOfferApplied] can find them.
 */
fun decideNewListOffer(
    response: ParsedVoiceResponse,
    existingLists: List<ExistingListRef>,
    resolver: ListRoutingResolver = ListRoutingResolver(),
): ParsedVoiceResponse {
    val cleared = response.tasks.map { it.copy(suggestedListName = null) }
    if (response.intent != VoiceIntent.ADD) {
        return response.copy(tasks = cleared, newListOffer = null)
    }

    fun canJoin(task: ParsedVoiceTaskItem) = task.title.isNotBlank() &&
        task.newListName.isNullOrBlank() && task.targetListId == null && task.parentTaskId == null

    // Normalized name -> indices of its tasks, in the order they were heard.
    val groups = linkedMapOf<String, MutableList<Int>>()
    val displayNames = mutableMapOf<String, String>()
    response.tasks.forEachIndexed { index, task ->
        val raw = task.suggestedListName?.trim().orEmpty()
        val key = normalizeForMatching(raw)
        if (key.isEmpty() || !canJoin(task)) return@forEachIndexed
        groups.getOrPut(key) { mutableListOf() } += index
        displayNames.getOrPut(key) { raw.replaceFirstChar { it.uppercaseChar() } }
    }
    if (groups.isEmpty()) return response.copy(tasks = cleared, newListOffer = null)

    // Children follow their parent into its group.
    val grouped = groups.values.flatten().toMutableSet()
    for (members in groups.values) {
        val parentNames = members.flatMap { index ->
            val task = response.tasks[index]
            listOfNotNull(task.title, task.sharedParentName)
        }.map(::normalizeForMatching).filter { it.isNotEmpty() }.toSet()
        response.tasks.forEachIndexed { index, task ->
            val parentKey = task.sharedParentName?.let(::normalizeForMatching)
            if (index !in grouped && canJoin(task) && parentKey != null && parentKey in parentNames) {
                members += index
                grouped += index
            }
        }
    }

    val kept = groups.filterValues { members ->
        members.count { response.tasks[it].startTime == null } >= MIN_SUGGESTED_LIST_SIZE
    }

    val routed = mutableMapOf<Int, String>()
    val offerable = mutableListOf<Pair<String, List<Int>>>()
    for ((key, members) in kept) {
        val existing = resolver.findExistingList(displayNames.getValue(key), existingLists)
        if (existing != null) {
            members.forEach { routed[it] = existing.id }
        } else {
            offerable += key to members
        }
    }

    // maxByOrNull keeps the first of equal groups, so a tie goes to the one heard first.
    val offered = offerable.maxByOrNull { (_, members) ->
        members.count { response.tasks[it].startTime == null }
    }
    val offerName = offered?.let { displayNames.getValue(it.first) }
    val offeredMembers = offered?.second?.toSet().orEmpty()

    val tasks = cleared.mapIndexed { index, task ->
        when {
            index in routed -> task.copy(targetListId = routed.getValue(index))
            index in offeredMembers -> task.copy(suggestedListName = offerName)
            else -> task
        }
    }
    return response.copy(tasks = tasks, newListOffer = offerName?.let { NewListOffer(it) })
}

/**
 * The offer the draft card should show: [ParsedVoiceResponse.newListOffer] while at least one
 * task still belongs to it. A draft put back after a failed save keeps only the unsaved tasks,
 * which no longer carry the hint, so the row disappears with them.
 */
fun ParsedVoiceResponse.visibleNewListOffer(): NewListOffer? =
    newListOffer?.takeIf { offer -> tasks.any { it.suggestedListName == offer.name } }

/** The same draft with its new-list offer switched on or off; unchanged when there is none. */
fun ParsedVoiceResponse.withNewListOfferToggled(): ParsedVoiceResponse {
    val offer = visibleNewListOffer() ?: return this
    return copy(newListOffer = offer.copy(enabled = !offer.enabled))
}

/**
 * What the executor saves. With the offer on, its tasks get `newListName` set to the offer's
 * name (the executor makes that list once) and lose any `targetListId`. With it off, or with
 * no offer, they are saved as they would have been without one. The hints and the offer are
 * dropped either way, so a retry of unsaved tasks can never make the list a second time.
 */
fun ParsedVoiceResponse.withNewListOfferApplied(): ParsedVoiceResponse {
    val offer = visibleNewListOffer()
    val tasks = tasks.map { task ->
        if (offer != null && offer.enabled && task.suggestedListName == offer.name) {
            task.copy(newListName = offer.name, targetListId = null, suggestedListName = null)
        } else {
            task.copy(suggestedListName = null)
        }
    }
    return copy(tasks = tasks, newListOffer = null)
}
