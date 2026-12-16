package com.example.todowallapp.capture

import com.example.todowallapp.capture.repository.ExistingTaskRef
import com.example.todowallapp.capture.repository.ParsedVoiceResponse
import com.example.todowallapp.capture.repository.ParsedVoiceTaskItem
import com.example.todowallapp.capture.repository.normalizeForMatching
import com.example.todowallapp.data.model.PurchaseInfo
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskMetadata
import com.example.todowallapp.data.model.isPurchasesListTitle
import com.example.todowallapp.data.repository.findPurchasesList
import com.example.todowallapp.data.repository.CalendarRepository
import com.example.todowallapp.data.repository.TasksRepository
import java.time.Duration
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** What happened when a voice command was run against the Tasks API. */
sealed interface VoiceOutcome {
    /** Every Tasks API call the command needed succeeded. */
    data object Done : VoiceOutcome

    /**
     * At least one call failed. [error] is the first failure, or null if none carried one.
     * [unsaved] holds the tasks that were not created, each already pointed at the list and
     * parent it was headed for, so running ADD again with only these retries the failures
     * without duplicating what did save. It is empty when every task was saved and only a
     * list or parent creation failed.
     */
    data class Failed(
        val error: Throwable?,
        val unsaved: List<ParsedVoiceTaskItem> = emptyList(),
    ) : VoiceOutcome

    /**
     * Nothing was saved and nothing failed: the command named nothing usable (a blank title),
     * or there was no list to put it in.
     */
    data object NothingToDo : VoiceOutcome
}

/** A task a COMPLETE or DELETE command points at, with the list it lives in. */
data class VoiceTarget(val taskId: String, val taskListId: String)

/**
 * How an ADD or AMEND command picks lists and builds each task. The wall and the phone build
 * it the same way, through [buildVoiceAddOptions], so the executor stays free of either
 * ViewModel's state.
 *
 * @property overrideListId a list the user picked on screen, tried before anything Claude chose.
 * @property defaultListId the list to fall back to when nothing else resolves.
 * @property resolveKnownListId returns the id back if the list exists on screen, otherwise null.
 *   Called for every task, so it may read live state.
 * @property openTasks the unfinished top-level tasks in every list, which a spoken subtask can
 *   be saved under (see [findVoiceParent]).
 * @property calendarAvailable true when the signed-in account lets the app write calendar
 *   events. An item with a clock time is then saved as an event; without it the item is saved
 *   as a task with the time on the end of its title.
 * @property calendarId the calendar a voice-made event is written to: the one the wall is set
 *   to show. Null means the primary calendar, which is what the phone uses.
 * @property purchasesListId the id of the Purchases list when the account has one. A spoken
 *   purchase is saved as a purchase only when no list was picked, or the list picked is this one
 *   (see [withPurchasesApplied]).
 */
data class VoiceAddOptions(
    val overrideListId: String?,
    val defaultListId: String?,
    val resolveKnownListId: (String?) -> String?,
    val openTasks: List<ExistingTaskRef> = emptyList(),
    val calendarAvailable: Boolean = false,
    val calendarId: String? = null,
    val purchasesListId: String? = null,
)

/** A reschedule's new day as it is written on screen, such as "Fri Dec 18". */
fun voiceRescheduleDateLabel(dueDate: LocalDate): String =
    dueDate.format(DateTimeFormatter.ofPattern("EEE MMM d"))

/** The short line shown after a voice reschedule, on the wall and the phone alike. */
fun voiceRescheduleMessage(dueDate: LocalDate?): String =
    if (dueDate == null) "Due date cleared" else "Moved to ${voiceRescheduleDateLabel(dueDate)}"

/**
 * Where an ADD put what it saved, for the one calm line the wall shows afterwards. Pass one to
 * [VoiceCommandExecutor.add]; it counts only what was really created.
 */
class VoiceAddSummary {
    /** Tasks created per list id, in the order the lists were first used. */
    val tasksPerList: MutableMap<String, Int> = linkedMapOf()

    /** Names of the lists this ADD made, by list id (they are not on screen yet). */
    val createdListNames: MutableMap<String, String> = mutableMapOf()

    /** Calendar events created. */
    var events: Int = 0

    /**
     * Every task this ADD created, with its real id, so "Save and plan my day" can hand them to
     * the planner and each planned block can link to its task.
     */
    val savedTasks: MutableList<ExistingTaskRef> = mutableListOf()

    internal fun taskSaved(listId: String, task: ExistingTaskRef? = null) {
        tasksPerList[listId] = (tasksPerList[listId] ?: 0) + 1
        if (task != null) savedTasks += task
    }
}

/**
 * The line shown after a voice add, such as "Added 2 to Errands, 1 to calendar". [titleOf]
 * gives a list's name from its id (null when unknown). More than three places is shortened to
 * a count so the line stays short.
 */
fun voiceAddMessage(summary: VoiceAddSummary, titleOf: (String) -> String?): String? {
    val parts = buildList {
        summary.tasksPerList.forEach { (listId, count) ->
            val title = summary.createdListNames[listId] ?: titleOf(listId) ?: "your tasks"
            add(count to title)
        }
        if (summary.events > 0) add(summary.events to "calendar")
    }
    if (parts.isEmpty()) return null
    if (parts.size > 3) {
        return "Added ${parts.sumOf { it.first }} across ${parts.size} places"
    }
    return "Added " + parts.joinToString(", ") { (count, title) -> "$count to $title" }
}

/**
 * Runs the Tasks API side of a voice command for both the wall and phone ViewModels, and
 * the one Calendar write: an added item that was given a clock time becomes an event.
 *
 * It makes only the API calls and reports an outcome. Each ViewModel keeps what is specific to
 * its mode: on-screen messages, optimistic updates, undo and closing the voice sheet. RESCHEDULE,
 * QUERY and DAY_PLAN are not shared and stay in the ViewModels.
 */
class VoiceCommandExecutor(
    private val tasks: TasksRepository,
    private val calendar: CalendarRepository? = null,
) {

    /**
     * Finds the task a COMPLETE or DELETE command points at: the first task's `parentTaskId`
     * holds the id Claude matched. Returns null when the response names no task, or when
     * [findListId] cannot place it in a list.
     */
    fun resolveTarget(
        response: ParsedVoiceResponse,
        findListId: (taskId: String) -> String?,
    ): VoiceTarget? {
        val taskId = response.tasks.firstOrNull()?.parentTaskId ?: return null
        val taskListId = findListId(taskId) ?: return null
        return VoiceTarget(taskId, taskListId)
    }

    /**
     * Completes the target. Pass the [task] itself when it is known, so a repeating task gets
     * its next occurrence the same way a tap does ([completeWithNextCopy]). Without it the task
     * is completed and nothing more.
     */
    suspend fun complete(target: VoiceTarget, task: Task? = null): Result<CompletionResult> =
        if (task == null) {
            tasks.completeTask(target.taskListId, target.taskId).map { CompletionResult(it) }
        } else {
            tasks.completeWithNextCopy(target.taskListId, task)
        }

    suspend fun delete(target: VoiceTarget): VoiceOutcome =
        tasks.deleteTask(target.taskListId, target.taskId).toOutcome()

    /** RESCHEDULE: sets the target's due date, or clears it when [dueDate] is null. */
    suspend fun reschedule(target: VoiceTarget, dueDate: LocalDate?): VoiceOutcome =
        tasks.updateTaskDueDate(target.taskListId, target.taskId, dueDate).toOutcome()

    /**
     * ADD: creates each task in turn, in an existing list or a new one, with its subtasks.
     *
     * A suggested new list the user left on is applied first ([withNewListOfferApplied]), then
     * the purchase rule ([withPurchasesApplied]): a spoken purchase is saved as a purchase in the
     * Purchases list, or as an ordinary task with the full sentence when it was switched off or
     * another list was picked.
     *
     * A list is chosen per task: the override, then the list Claude named, then a new list
     * (created once per name, even when several tasks share it), then the default. A task
     * that other tasks name as their parent, and that already exists as an open task, is not
     * made again: its children go under the existing one. A task with no list at all is
     * skipped. A failed list creation falls through to the default list but
     * still makes the whole outcome [VoiceOutcome.Failed], as does any failed task creation.
     * When not one task was created and nothing failed, the outcome is
     * [VoiceOutcome.NothingToDo], never Done: the caller must not tell the user it saved.
     */
    suspend fun add(
        draft: ParsedVoiceResponse,
        options: VoiceAddOptions,
        summary: VoiceAddSummary? = null,
    ): VoiceOutcome {
        val response = draft.withNewListOfferApplied()
            .withPurchasesApplied(options.overrideListId, options.purchasesListId)
        var firstError: Throwable? = null
        var anyFailed = false
        fun recordFailure(error: Throwable) {
            if (!anyFailed) firstError = error
            anyFailed = true
        }

        // Newly created lists: newListName -> created list id
        val createdLists = mutableMapOf<String, String>()
        // Parents made or found for this capture: normalized name -> parent. A task saved
        // earlier in this capture is also entered here, so a child finds it by its title.
        val createdParents = mutableMapOf<String, VoiceParent>()
        val unsaved = mutableListOf<ParsedVoiceTaskItem>()
        var savedCount = 0
        // Names that some task of this capture gives as its parent.
        val namedParents = response.tasks
            .mapNotNull { it.sharedParentName?.let(::normalizeForMatching) }
            .filter { it.isNotEmpty() }
            .toSet()

        for (task in parentsFirst(response.tasks)) {
            if (task.title.isBlank()) continue

            // A clock time makes it an appointment, which belongs on the calendar and in
            // no task list. It runs for an hour, since nobody says how long drinks will be.
            val startTime = task.startTime
            if (startTime != null && calendar != null && options.calendarAvailable) {
                val startAt = (task.dueDate ?: LocalDate.now()).atTime(startTime)
                calendar.createEvent(
                    title = task.title,
                    startDateTime = startAt,
                    endDateTime = startAt.plus(DEFAULT_EVENT_LENGTH),
                    calendarId = options.calendarId ?: CalendarRepository.PRIMARY_CALENDAR_ID
                )
                    .onSuccess {
                        savedCount++
                        summary?.let { s -> s.events++ }
                    }
                    .onFailure {
                        recordFailure(it)
                        unsaved += task
                    }
                continue
            }

            val chosenListId = options.resolveKnownListId(options.overrideListId)
                ?: options.resolveKnownListId(task.targetListId)
                ?: task.newListName?.takeIf { it.isNotBlank() }?.let { name ->
                    createdLists[name] ?: existingPurchasesListId(name)?.also { createdLists[name] = it }
                    ?: tasks.createTaskList(name).fold(
                        onSuccess = { created ->
                            createdLists[name] = created.id
                            summary?.createdListNames?.put(created.id, name)
                            created.id
                        },
                        onFailure = {
                            recordFailure(it)
                            null
                        }
                    )
                }
                ?: options.defaultListId
                ?: continue

            val parentKey = task.sharedParentName?.let(::normalizeForMatching)?.takeIf { it.isNotEmpty() }
            var parent = if (task.parentTaskId == null && parentKey != null) createdParents[parentKey] else null
            if (parent == null) {
                parent = findVoiceParent(task.parentTaskId, task.sharedParentName, chosenListId, options.openTasks)
            }
            if (parent == null && parentKey != null) {
                // No such task yet: make it once, in the list chosen for the child.
                parent = tasks.createTask(taskListId = chosenListId, title = task.sharedParentName.orEmpty().trim()).fold(
                    onSuccess = { created ->
                        summary?.taskSaved(chosenListId)
                        VoiceParent(created.id, chosenListId)
                    },
                    onFailure = {
                        recordFailure(it)
                        null
                    }
                )
            }
            if (parent != null && parentKey != null) createdParents[parentKey] = parent

            // Claude often returns the parent as its own item as well. When that parent is
            // already an open task, its children go under the existing one and no copy is made.
            if (parent == null && task.parentTaskId == null) {
                val titleKey = normalizeForMatching(task.title)
                if (titleKey in namedParents && titleKey !in createdParents) {
                    val existing = findVoiceParent(null, task.title, chosenListId, options.openTasks)
                    if (existing != null) {
                        createdParents[titleKey] = existing
                        continue
                    }
                }
            }
            // A subtask must be in its parent's list, whatever list was chosen for it.
            val listId = parent?.listId ?: chosenListId
            val parentId = parent?.id

            createTask(listId, task, parentId)
                .onSuccess { created ->
                    savedCount++
                    summary?.taskSaved(
                        listId,
                        ExistingTaskRef(
                            id = created.id,
                            title = created.title.ifBlank { task.title },
                            listId = listId,
                            dueDate = task.dueDate,
                            priority = task.priority,
                            preferredTime = task.preferredTime?.name,
                            parentId = parentId
                        )
                    )
                    if (parentId == null) {
                        // Later children that name this task as their parent reuse it.
                        createdParents.putIfAbsent(
                            normalizeForMatching(created.title.ifBlank { task.title }),
                            VoiceParent(created.id, listId)
                        )
                    }
                }
                .onFailure {
                    recordFailure(it)
                    // Pin the list and parent already worked out, so a retry neither makes
                    // the list or parent a second time nor lands somewhere else.
                    unsaved += task.copy(
                        targetListId = listId,
                        newListName = null,
                        parentTaskId = parentId,
                        sharedParentName = null
                    )
                }
        }
        return when {
            anyFailed -> VoiceOutcome.Failed(firstError, unsaved)
            savedCount == 0 -> VoiceOutcome.NothingToDo
            else -> VoiceOutcome.Done
        }
    }

    /**
     * AMEND: saves the corrected task as one new task. Unlike [add], a failed list creation is
     * not an error here; the task goes to the default list instead. Returns
     * [VoiceOutcome.NothingToDo] when the response has no titled task or no list can be found.
     */
    suspend fun amend(response: ParsedVoiceResponse, options: VoiceAddOptions): VoiceOutcome {
        val task = response.tasks.firstOrNull()?.takeIf { it.title.isNotBlank() }
            ?: return VoiceOutcome.NothingToDo
        val listId = options.resolveKnownListId(options.overrideListId)
            ?: options.resolveKnownListId(task.targetListId)
            ?: task.newListName?.let { name -> tasks.createTaskList(name).getOrNull()?.id }
            ?: options.defaultListId
            ?: return VoiceOutcome.NothingToDo
        return createTask(listId, task, task.parentTaskId).toOutcome()
    }

    private suspend fun createTask(
        listId: String,
        task: ParsedVoiceTaskItem,
        parentId: String?,
    ): Result<Task> {
        // Recurrence, priority and preferred time ride in the notes, which both modes strip
        // again when they read a task back. A spoken purchase (still set here only when it is
        // going to the Purchases list) carries its quantity as a tag and nothing else: not
        // processed, no category, no link, a need. That is what "unsorted" means.
        val notes = TaskMetadata.encode(
            null, task.recurrenceRule, task.priority, task.preferredTime?.name,
            task.purchase?.let { PurchaseInfo(quantity = it.quantity) }
        ).ifEmpty { null }
        return tasks.createTask(
            taskListId = listId,
            // Reached with a clock time only when the calendar cannot be written. A task
            // has no time field, so the time rides on the title rather than being lost.
            title = task.titleWithTime(),
            dueDate = task.dueDate,
            parentId = parentId,
            notes = notes
        )
    }

    /**
     * Puts a task that other tasks name as their parent ahead of them, so the children find it
     * instead of making a second copy. Everything else keeps its order.
     */
    private fun parentsFirst(items: List<ParsedVoiceTaskItem>): List<ParsedVoiceTaskItem> {
        val parentNames = items.mapNotNull { it.sharedParentName?.let(::normalizeForMatching) }
            .filter { it.isNotEmpty() }
            .toSet()
        if (parentNames.isEmpty()) return items
        return items.sortedBy { item ->
            val isParent = item.sharedParentName.isNullOrBlank() &&
                normalizeForMatching(item.title) in parentNames
            if (isParent) 0 else 1
        }
    }

    /**
     * The Purchases list that already exists in Google Tasks, when [name] is its name. A draft
     * made before the lists had loaded asks for a new list called Purchases; this keeps that
     * from making a second one. Null when [name] is another list or none exists.
     */
    private suspend fun existingPurchasesListId(name: String): String? {
        if (!isPurchasesListTitle(name)) return null
        return tasks.getTaskLists().getOrNull()?.let(::findPurchasesList)?.id
    }

    private companion object {
        val DEFAULT_EVENT_LENGTH: Duration = Duration.ofHours(1)
    }

    private fun Result<*>.toOutcome(): VoiceOutcome =
        fold(onSuccess = { VoiceOutcome.Done }, onFailure = { VoiceOutcome.Failed(it) })
}
