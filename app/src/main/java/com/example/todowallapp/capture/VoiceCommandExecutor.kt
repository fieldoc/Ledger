package com.example.todowallapp.capture

import com.example.todowallapp.capture.repository.ParsedVoiceResponse
import com.example.todowallapp.capture.repository.ParsedVoiceTaskItem
import com.example.todowallapp.data.model.TaskMetadata
import com.example.todowallapp.data.repository.CalendarRepository
import com.example.todowallapp.data.repository.TasksRepository
import java.time.Duration
import java.time.LocalDate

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
 * How an ADD or AMEND command picks lists and builds each task. The wall and the phone differ
 * only here, so the executor stays free of either ViewModel's state.
 *
 * @property overrideListId a list the user picked on screen, tried before anything Claude chose.
 * @property defaultListId the list to fall back to when nothing else resolves.
 * @property resolveKnownListId returns the id back if the list exists on screen, otherwise null.
 *   Called for every task, so it may read live state.
 * @property findOpenParentId looks up an unfinished task called the given title in the given
 *   list, for tasks that share a parent. Null turns shared-parent grouping off (phone mode).
 * @property encodeMetadata writes recurrence, priority and preferred time into the task's notes
 *   (wall mode). Phone mode leaves the notes empty.
 * @property calendarAvailable true when the signed-in account lets the app write calendar
 *   events. An item with a clock time is then saved as an event; without it the item is saved
 *   as a task with the time on the end of its title.
 */
data class VoiceAddOptions(
    val overrideListId: String?,
    val defaultListId: String?,
    val resolveKnownListId: (String?) -> String?,
    val findOpenParentId: ((listId: String, title: String) -> String?)? = null,
    val encodeMetadata: Boolean = false,
    val calendarAvailable: Boolean = false,
)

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

    suspend fun complete(target: VoiceTarget): VoiceOutcome =
        tasks.completeTask(target.taskListId, target.taskId).toOutcome()

    suspend fun delete(target: VoiceTarget): VoiceOutcome =
        tasks.deleteTask(target.taskListId, target.taskId).toOutcome()

    /**
     * ADD: creates each task in turn, in an existing list or a new one, with its subtasks.
     *
     * A list is chosen per task: the override, then the list Claude named, then a new list
     * (created once per name, even when several tasks share it), then the default. A task with
     * no list at all is skipped. A failed list creation falls through to the default list but
     * still makes the whole outcome [VoiceOutcome.Failed], as does any failed task creation.
     * When not one task was created and nothing failed, the outcome is
     * [VoiceOutcome.NothingToDo], never Done: the caller must not tell the user it saved.
     */
    suspend fun add(response: ParsedVoiceResponse, options: VoiceAddOptions): VoiceOutcome {
        var firstError: Throwable? = null
        var anyFailed = false
        fun recordFailure(error: Throwable) {
            if (!anyFailed) firstError = error
            anyFailed = true
        }

        // Newly created lists: newListName -> created list id
        val createdLists = mutableMapOf<String, String>()
        // Parent tasks created for sharedParentName: name -> created task id
        val createdParents = mutableMapOf<String, String>()
        val unsaved = mutableListOf<ParsedVoiceTaskItem>()
        var savedCount = 0

        for (task in response.tasks) {
            if (task.title.isBlank()) continue

            // A clock time makes it an appointment, which belongs on the calendar and in
            // no task list. It runs for an hour, since nobody says how long drinks will be.
            val startTime = task.startTime
            if (startTime != null && calendar != null && options.calendarAvailable) {
                val startAt = (task.dueDate ?: LocalDate.now()).atTime(startTime)
                calendar.createEvent(
                    title = task.title,
                    startDateTime = startAt,
                    endDateTime = startAt.plus(DEFAULT_EVENT_LENGTH)
                )
                    .onSuccess { savedCount++ }
                    .onFailure {
                        recordFailure(it)
                        unsaved += task
                    }
                continue
            }

            val listId = options.resolveKnownListId(options.overrideListId)
                ?: options.resolveKnownListId(task.targetListId)
                ?: task.newListName?.let { name ->
                    createdLists[name] ?: tasks.createTaskList(name).fold(
                        onSuccess = { created ->
                            createdLists[name] = created.id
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

            val parentId = task.parentTaskId
                ?: options.findOpenParentId?.let { findOpenParentId ->
                    task.sharedParentName?.let { parentName ->
                        createdParents[parentName] ?: run {
                            val existingId = findOpenParentId(listId, parentName)
                            if (existingId != null) {
                                createdParents[parentName] = existingId
                                existingId
                            } else {
                                tasks.createTask(taskListId = listId, title = parentName).fold(
                                    onSuccess = { created ->
                                        createdParents[parentName] = created.id
                                        created.id
                                    },
                                    onFailure = {
                                        recordFailure(it)
                                        null
                                    }
                                )
                            }
                        }
                    }
                }

            createTask(listId, task, parentId, options.encodeMetadata)
                .onSuccess { savedCount++ }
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
        return createTask(listId, task, task.parentTaskId, options.encodeMetadata).toOutcome()
    }

    private suspend fun createTask(
        listId: String,
        task: ParsedVoiceTaskItem,
        parentId: String?,
        encodeMetadata: Boolean,
    ): Result<*> {
        val notes = if (encodeMetadata) {
            TaskMetadata.encode(
                null, task.recurrenceRule, task.priority, task.preferredTime?.name
            ).ifEmpty { null }
        } else {
            null
        }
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

    private companion object {
        val DEFAULT_EVENT_LENGTH: Duration = Duration.ofHours(1)
    }

    private fun Result<*>.toOutcome(): VoiceOutcome =
        fold(onSuccess = { VoiceOutcome.Done }, onFailure = { VoiceOutcome.Failed(it) })
}
