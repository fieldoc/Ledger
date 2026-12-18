package com.example.todowallapp.capture

import com.example.todowallapp.capture.repository.ExistingTaskRef
import com.example.todowallapp.capture.repository.ParsedVoiceResponse
import com.example.todowallapp.capture.repository.VoiceIntent
import com.example.todowallapp.capture.repository.normalizeForMatching
import com.example.todowallapp.data.model.TaskListWithTasks
import com.example.todowallapp.data.repository.findPurchasesList

/*
 * The voice rules that must be the same on the wall and the phone: which tasks Claude is told
 * about, how the default list is picked, and which existing task a spoken subtask belongs to.
 * Both ViewModels build their options through [buildVoiceAddOptions], so neither can drift.
 */

/** A task that a new subtask will be saved under, with the list it lives in. */
internal data class VoiceParent(val id: String, val listId: String)

/** The shortest title length at which one title may "contain" another and still count as a match. */
private const val MIN_CONTAINS_LENGTH = 4

/**
 * Every unfinished top-level task in [lists]: the only tasks that can be a parent, and the
 * ones Claude is shown (after [MAX_VOICE_TASK_REFS] is applied by [openVoiceTaskRefs]).
 */
internal fun openTopLevelTasks(lists: List<TaskListWithTasks>): List<ExistingTaskRef> =
    lists.flatMap { list ->
        list.tasks
            .filter { it.parentId == null && !it.isCompleted }
            .map { ExistingTaskRef(id = it.id, title = it.title, listId = list.taskList.id) }
    }

/** The open top-level tasks sent to Claude with every voice capture, capped at [MAX_VOICE_TASK_REFS]. */
fun openVoiceTaskRefs(lists: List<TaskListWithTasks>): List<ExistingTaskRef> =
    openTopLevelTasks(lists).take(MAX_VOICE_TASK_REFS)

/**
 * The open tasks sent to Claude with a voice capture: the top-level tasks first (see
 * [openVoiceTaskRefs]), then open subtasks in whatever room is left under [MAX_VOICE_TASK_REFS].
 * Each subtask carries its parent, so Claude can complete, delete or move the subtask itself
 * and is not offered it as a parent for new tasks. The day planner keeps using
 * [openVoiceTaskRefs], which has no subtasks.
 */
fun openVoiceCommandRefs(lists: List<TaskListWithTasks>): List<ExistingTaskRef> {
    val topLevel = openVoiceTaskRefs(lists)
    val room = MAX_VOICE_TASK_REFS - topLevel.size
    if (room <= 0) return topLevel
    val subtasks = lists.flatMap { list ->
        val titleById = list.tasks.associate { it.id to it.title }
        list.tasks
            .filter { it.parentId != null && !it.isCompleted }
            .map {
                ExistingTaskRef(
                    id = it.id,
                    title = it.title,
                    listId = list.taskList.id,
                    parentId = it.parentId,
                    parentTitle = titleById[it.parentId]
                )
            }
    }.take(room)
    return topLevel + subtasks
}

/**
 * Builds the options for ADD and AMEND from the task lists, the same way in both modes.
 *
 * @param onScreenListId the list the user is looking at, if the mode has one. It is the default
 *   list when it still exists; otherwise the first list is.
 */
fun buildVoiceAddOptions(
    lists: List<TaskListWithTasks>,
    onScreenListId: String?,
    overrideListId: String?,
    calendarAvailable: Boolean,
    calendarId: String? = null,
): VoiceAddOptions {
    val knownIds = lists.map { it.taskList.id }.toSet()
    return VoiceAddOptions(
        overrideListId = overrideListId,
        defaultListId = onScreenListId?.takeIf { it in knownIds } ?: lists.firstOrNull()?.taskList?.id,
        resolveKnownListId = { id -> id?.takeIf { it in knownIds } },
        openTasks = openTopLevelTasks(lists),
        calendarAvailable = calendarAvailable,
        calendarId = calendarId,
        purchasesListId = findPurchasesList(lists.map { it.taskList })?.id,
    )
}

/**
 * The title of the list a voice add falls back to: the one on screen when it still exists,
 * otherwise the first list (the same choice [buildVoiceAddOptions] makes). Null with no lists.
 * The wall's purchase row names it when the item is switched off.
 */
fun defaultVoiceListTitle(lists: List<TaskListWithTasks>, onScreenListId: String?): String? =
    (lists.firstOrNull { it.taskList.id == onScreenListId } ?: lists.firstOrNull())?.taskList?.title

/**
 * Finds the existing task a spoken subtask belongs under, or null when none is found and the
 * caller should create the parent.
 *
 * 1. [parentTaskId], the id Claude matched. The parse step has already dropped an id that is
 *    not one of the tasks Claude was shown. If the task is in [openTasks], its list is used. If
 *    it is not (a retry whose parent was just created), the id is kept in [chosenListId].
 * 2. [sharedParentName], compared with [normalizeForMatching]: an equal title first (in
 *    [chosenListId], then in any list), then a title that contains or is contained by the
 *    name, only when exactly one task does and the shorter of the two is at least four
 *    characters.
 *
 * The parent's own list is returned, and it wins over the list chosen for the child: Google
 * Tasks only allows a subtask in its parent's list.
 */
internal fun findVoiceParent(
    parentTaskId: String?,
    sharedParentName: String?,
    chosenListId: String,
    openTasks: List<ExistingTaskRef>,
): VoiceParent? {
    if (parentTaskId != null) {
        val known = openTasks.firstOrNull { it.id == parentTaskId }
        return VoiceParent(parentTaskId, known?.listId ?: chosenListId)
    }
    val wanted = sharedParentName?.let(::normalizeForMatching)?.takeIf { it.isNotEmpty() }
        ?: return null

    val exact = openTasks.filter { normalizeForMatching(it.title) == wanted }
    val exactMatch = exact.firstOrNull { it.listId == chosenListId } ?: exact.firstOrNull()
    if (exactMatch != null) return VoiceParent(exactMatch.id, exactMatch.listId)

    val containing = openTasks.filter { task ->
        val title = normalizeForMatching(task.title)
        minOf(title.length, wanted.length) >= MIN_CONTAINS_LENGTH &&
            (title.contains(wanted) || wanted.contains(title))
    }
    return containing.singleOrNull()?.let { VoiceParent(it.id, it.listId) }
}

/**
 * For each task of an ADD draft, whether it is a subtask and so shown indented under its
 * parent. Other intents use `parentTaskId` to name the task being acted on, so none of their
 * rows is indented.
 */
fun ParsedVoiceResponse.subtaskFlags(): List<Boolean> = tasks.map { task ->
    intent == VoiceIntent.ADD &&
        (task.parentTaskId != null || !task.sharedParentName.isNullOrBlank())
}
