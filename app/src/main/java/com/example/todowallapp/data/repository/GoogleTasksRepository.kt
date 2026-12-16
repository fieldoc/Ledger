package com.example.todowallapp.data.repository

import android.accounts.Account
import android.content.Context
import android.util.Log
import com.example.todowallapp.data.model.LEDGER_LOG_LIST_TITLE
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskList
import com.example.todowallapp.data.model.TaskMetadata
import com.example.todowallapp.data.model.isLedgerLogList
import com.example.todowallapp.data.model.isLedgerLogListTitle
import com.example.todowallapp.data.model.sortTasksForDisplay
import com.example.todowallapp.data.model.withoutLedgerLog
import com.example.todowallapp.util.suspendRunCatching
import com.google.api.client.googleapis.extensions.android.gms.auth.GoogleAccountCredential
import com.google.api.client.googleapis.extensions.android.gms.auth.UserRecoverableAuthIOException
import com.google.api.client.json.gson.GsonFactory
import com.google.api.services.tasks.Tasks
import com.google.api.services.tasks.TasksScopes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * [TasksRepository] backed by the Google Tasks API.
 */
class GoogleTasksRepository(
    context: Context
) : TasksRepository {
    private val context = context.applicationContext
    private var tasksService: Tasks? = null

    override fun initialize(account: Account?) {
        val credential = GoogleAccountCredential.usingOAuth2(
            context,
            listOf(TasksScopes.TASKS)
        ).apply {
            selectedAccount = account
        }

        val transport = GoogleApiTransportFactory.createTransport()

        tasksService = Tasks.Builder(
            transport,
            GsonFactory.getDefaultInstance(),
            credential
        )
            .setApplicationName(GoogleApiTransportFactory.APP_NAME)
            .build()
    }

    private suspend inline fun <T> withTasksService(block: (Tasks) -> T): Result<T> {
        val service = tasksService ?: return Result.failure(
            IllegalStateException("Tasks service not initialized")
        )
        return suspendRunCatching { block(service) }
    }

    override suspend fun getTaskLists(): Result<List<TaskList>> = withContext(Dispatchers.IO) {
        withTasksService { service ->
            val taskLists = fetchAllTaskLists(service).withoutLedgerLog()
            Log.d(TAG, "Fetched ${taskLists.size} task lists")
            taskLists
        }
    }

    /** Every list on the account, the nightly log list included. Only [getTaskLists] and [getLedgerLogTasks] call it. */
    private fun fetchAllTaskLists(service: Tasks): List<TaskList> {
        val found = mutableListOf<TaskList>()
        var pageToken: String? = null
        do {
            val request = service.tasklists().list().setMaxResults(100)
            if (pageToken != null) request.setPageToken(pageToken)
            val response = request.execute()
            response.items?.forEach { googleTaskList ->
                found += TaskList(
                    id = googleTaskList.id,
                    title = googleTaskList.title ?: "",
                    updatedAt = parseDateTime(googleTaskList.updated) ?: LocalDateTime.MIN
                )
            }
            pageToken = response.nextPageToken
        } while (pageToken != null)
        return found
    }

    override suspend fun getLedgerLogTasks(): Result<List<Task>> = withContext(Dispatchers.IO) {
        withTasksService { service ->
            val logList = fetchAllTaskLists(service).firstOrNull { it.isLedgerLogList() }
                ?: return@withTasksService emptyList<Task>()
            val all = mutableListOf<com.google.api.services.tasks.model.Task>()
            var pageToken: String? = null
            do {
                // Completed and hidden are both on: each night's entry is a completed task, and
                // clearing completed tasks in Google's app only hides them.
                val request = service.tasks().list(logList.id)
                    .setShowCompleted(true)
                    .setShowHidden(true)
                    .setMaxResults(100)
                if (pageToken != null) request.setPageToken(pageToken)
                val response = request.execute()
                response.items?.let { all.addAll(it) }
                pageToken = response.nextPageToken
            } while (pageToken != null)
            all.filter { it.deleted != true }.map { it.toAppTask() }
        }
    }

    /**
     * Fetches every page of the list (100 tasks per request), skips deleted tasks and sorts
     * the rest for display.
     */
    override suspend fun getTasks(taskListId: String): Result<List<Task>> = withContext(Dispatchers.IO) {
        withTasksService { service ->
            val allGoogleTasks = mutableListOf<com.google.api.services.tasks.model.Task>()
            var pageToken: String? = null
            do {
                val request = service.tasks().list(taskListId)
                    .setShowCompleted(true)
                    .setShowHidden(false)
                    .setMaxResults(100)
                if (pageToken != null) {
                    request.setPageToken(pageToken)
                }
                val response = request.execute()
                response.items?.let { allGoogleTasks.addAll(it) }
                pageToken = response.nextPageToken
            } while (pageToken != null)

            val tasks = allGoogleTasks.mapNotNull { googleTask ->
                // Skip deleted tasks
                if (googleTask.deleted == true) return@mapNotNull null

                googleTask.toAppTask()
            }.let(::sortTasksForDisplay)
            Log.d(TAG, "Fetched ${tasks.size} tasks from list $taskListId")
            tasks
        }
    }

    override suspend fun completeTask(taskListId: String, taskId: String): Result<Task> =
        completeTaskChecked(taskListId, taskId).map { it.task }

    override suspend fun completeTaskChecked(taskListId: String, taskId: String): Result<CompleteOutcome> =
        withContext(Dispatchers.IO) {
            withTasksService { service ->
                // Get the current task
                val currentTask = service.tasks().get(taskListId, taskId).execute()

                // Already done on Google (ticked off on another screen): nothing to write, and the
                // caller must not treat this as a fresh completion.
                if (currentTask.status == "completed") {
                    return@withTasksService CompleteOutcome(currentTask.toAppTask(), wasAlreadyCompleted = true)
                }

                // Update status to completed
                currentTask.status = "completed"

                // Execute update
                val updatedTask = service.tasks().update(taskListId, taskId, currentTask).execute()
                CompleteOutcome(updatedTask.toAppTask(), wasAlreadyCompleted = false)
            }
        }

    override suspend fun uncompleteTask(taskListId: String, taskId: String): Result<Task> = withContext(Dispatchers.IO) {
        withTasksService { service ->
            // Get the current task
            val currentTask = service.tasks().get(taskListId, taskId).execute()

            // Update status to needsAction (not completed)
            currentTask.status = "needsAction"
            currentTask.completed = null

            // Execute update
            val updatedTask = service.tasks().update(taskListId, taskId, currentTask).execute()
            updatedTask.toAppTask()
        }
    }

    override suspend fun updateTaskDueDate(
        taskListId: String,
        taskId: String,
        dueDate: LocalDate?
    ): Result<Task> = withContext(Dispatchers.IO) {
        withTasksService { service ->
            val currentTask = service.tasks().get(taskListId, taskId).execute()
            if (dueDate != null) {
                val dueInstant = dueDate
                    .atStartOfDay()
                    .atOffset(ZoneOffset.UTC)
                    .toInstant()
                currentTask.due = dueInstant.toString()
            } else {
                currentTask.due = ""   // empty string clears the due date in Google Tasks API
            }
            val updatedTask = service.tasks().update(taskListId, taskId, currentTask).execute()
            updatedTask.toAppTask()
        }
    }

    override suspend fun deleteTask(taskListId: String, taskId: String): Result<Unit> = withContext(Dispatchers.IO) {
        withTasksService { service ->
            service.tasks().delete(taskListId, taskId).execute()
            Unit
        }
    }

    override suspend fun createTaskList(title: String): Result<TaskList> = withContext(Dispatchers.IO) {
        if (isLedgerLogListTitle(title)) {
            return@withContext Result.failure(
                IllegalArgumentException("\"$LEDGER_LOG_LIST_TITLE\" is kept for the nightly sorting job.")
            )
        }
        withTasksService { service ->
            val request = com.google.api.services.tasks.model.TaskList()
                .setTitle(title)
            val created = service.tasklists().insert(request).execute()

            TaskList(
                id = created.id,
                title = created.title ?: title,
                updatedAt = parseDateTime(created.updated) ?: LocalDateTime.MIN
            )
        }
    }

    override suspend fun createTask(
        taskListId: String,
        title: String,
        dueDate: LocalDate?,
        parentId: String?,
        notes: String?
    ): Result<Task> = withContext(Dispatchers.IO) {
        withTasksService { service ->
            val googleTask = com.google.api.services.tasks.model.Task()
                .setTitle(title)

            if (dueDate != null) {
                val dueInstant = dueDate
                    .atStartOfDay()
                    .atOffset(ZoneOffset.UTC)
                    .toInstant()
                googleTask.due = dueInstant.toString()
            }

            if (!notes.isNullOrEmpty()) {
                googleTask.notes = notes
            }

            val insertRequest = service.tasks().insert(taskListId, googleTask)
            if (parentId != null) {
                insertRequest.parent = parentId
            }
            val created = insertRequest.execute()
            created.toAppTask()
        }
    }

    override suspend fun moveTask(
        taskListId: String,
        taskId: String,
        previousTaskId: String?,
        parentTaskId: String?
    ): Result<Task> = withContext(Dispatchers.IO) {
        withTasksService { service ->
            val request = service.tasks().move(taskListId, taskId)
            if (previousTaskId != null) {
                request.previous = previousTaskId
            }
            if (parentTaskId != null) {
                request.parent = parentTaskId
            }
            val movedTask = request.execute()
            movedTask.toAppTask()
        }
    }

    override suspend fun updateTaskNotes(
        taskListId: String,
        taskId: String,
        notes: String
    ): Result<Task> = withContext(Dispatchers.IO) {
        withTasksService { service ->
            val currentTask = service.tasks().get(taskListId, taskId).execute()
            currentTask.notes = notes.ifEmpty { null }
            val updatedTask = service.tasks().update(taskListId, taskId, currentTask).execute()
            updatedTask.toAppTask()
        }
    }

    override suspend fun updateTaskTitle(
        taskListId: String,
        taskId: String,
        title: String
    ): Result<Task> = withContext(Dispatchers.IO) {
        withTasksService { service ->
            val currentTask = service.tasks().get(taskListId, taskId).execute()
            currentTask.title = title
            val updatedTask = service.tasks().update(taskListId, taskId, currentTask).execute()
            updatedTask.toAppTask()
        }
    }

    override suspend fun moveTaskToList(
        fromListId: String,
        taskId: String,
        toListId: String
    ): Result<Task> = withContext(Dispatchers.IO) {
        withTasksService { service ->
            // tasks.move with destinationTasklist (present in v1-rev20261201) moves the task
            // and its subtasks to the top of the other list in one call.
            val request = service.tasks().move(fromListId, taskId)
            request.destinationTasklist = toListId
            request.execute().toAppTask()
        }
    }

    companion object {
        private const val TAG = "TasksRepo"

        /**
         * Detect whether an exception represents an auth/token error (401, expired token, etc.)
         * Used by the ViewModel to decide whether to attempt silent re-authentication.
         */
        fun isAuthError(e: Exception): Boolean {
            return when {
                e is com.google.api.client.googleapis.json.GoogleJsonResponseException && e.statusCode == 401 -> true
                e is com.google.api.client.http.HttpResponseException && e.statusCode == 401 -> true
                e is UserRecoverableAuthIOException -> true
                else -> false
            }
        }

        /**
         * True when Google answered 404: the task or list is gone (deleted, or moved by someone
         * else), as opposed to a failure of the connection or the sign-in.
         */
        fun isNotFound(e: Throwable): Boolean =
            e is com.google.api.client.http.HttpResponseException && e.statusCode == 404
    }

    /**
     * Convert a Google Tasks API Task to our app's Task model.
     * Decodes ||...|| metadata tags from the notes field to populate
     * recurrenceRule, priority, and cleanNotes.
     */
    private fun com.google.api.services.tasks.model.Task.toAppTask(): Task {
        val decoded = TaskMetadata.decode(notes)
        return Task(
            id = id ?: "",
            title = title ?: "",
            notes = notes,
            isCompleted = status == "completed",
            dueDate = parseDueDate(due),
            position = position ?: "",
            parentId = parent,
            updatedAt = parseDateTime(updated) ?: LocalDateTime.MIN,
            completedAt = if (status == "completed") parseDateTime(completed) else null,
            recurrenceRule = decoded.recurrenceRule,
            priority = decoded.priority,
            cleanNotes = decoded.cleanNotes,
            preferredTime = decoded.preferredTime,
            purchase = decoded.purchase
        )
    }

    /**
     * Parse RFC 3339 timestamp to LocalDateTime, returning null for null or invalid input.
     */
    private fun parseDateTime(rfc3339: String?): LocalDateTime? {
        if (rfc3339 == null) return null
        return try {
            val instant = Instant.parse(rfc3339)
            LocalDateTime.ofInstant(instant, ZoneId.systemDefault())
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse datetime: ", e)
            null
        }
    }

    /**
     * Parse due date from Google Tasks (RFC 3339 date only)
     */
    private fun parseDueDate(due: String?): LocalDate? {
        if (due == null) return null
        return try {
            // Google Tasks due dates are in format "yyyy-MM-dd'T'00:00:00.000Z"
            LocalDate.parse(due.substring(0, 10), DateTimeFormatter.ISO_LOCAL_DATE)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse due date: ", e)
            null
        }
    }
}
