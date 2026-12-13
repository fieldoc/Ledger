package com.example.todowallapp.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.todowallapp.TodoWallApplication
import com.example.todowallapp.capture.VoiceAddOptions
import com.example.todowallapp.auth.AuthManager
import com.example.todowallapp.capture.VoiceCommandExecutor
import com.example.todowallapp.data.repository.CalendarRepository
import com.example.todowallapp.capture.MAX_VOICE_TASK_REFS
import com.example.todowallapp.capture.VoiceOutcome
import com.example.todowallapp.capture.VoiceParsingCoordinator
import com.example.todowallapp.capture.model.CaptureCommitSummary
import com.example.todowallapp.capture.model.ListTarget
import com.example.todowallapp.capture.model.ParsedCapture
import com.example.todowallapp.capture.model.ParsedListDraft
import com.example.todowallapp.capture.model.ParsedTaskDraft
import com.example.todowallapp.capture.repository.CaptureCommitOrchestrator
import com.example.todowallapp.capture.repository.ExistingListRef
import com.example.todowallapp.capture.repository.ExistingTaskRef
import com.example.todowallapp.capture.repository.ClaudeCaptureRepository
import com.example.todowallapp.capture.repository.VoiceIntent
import com.example.todowallapp.capture.repository.PendingCaptureRecord
import com.example.todowallapp.capture.repository.PendingCaptureStore
import com.example.todowallapp.capture.repository.TaskCommitGateway
import com.example.todowallapp.data.model.Task
import com.example.todowallapp.data.model.TaskList
import com.example.todowallapp.data.model.TaskListWithTasks
import com.example.todowallapp.data.model.sortTasksForDisplay
import com.example.todowallapp.data.repository.TasksRepository
import com.example.todowallapp.security.ClaudeKeyStore
import com.example.todowallapp.util.ConnectivityMonitor
import com.example.todowallapp.util.suspendRunCatching
import com.example.todowallapp.voice.VoiceCaptureManager
import com.example.todowallapp.voice.VoiceInputState
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

data class PhoneCaptureUiState(
    val sessionReady: Boolean = false,
    val isLoading: Boolean = false,
    val isSyncing: Boolean = false,
    val isParsingCapture: Boolean = false,
    val isCommittingCapture: Boolean = false,
    val isValidatingKey: Boolean = false,
    val taskLists: List<TaskListWithTasks> = emptyList(),
    val expandedListIds: Set<String> = emptySet(),
    val parsedCapture: ParsedCapture? = null,
    val pendingCaptures: List<PendingCaptureRecord> = emptyList(),
    val claudeKeyPresent: Boolean = false,
    val showVoiceSheet: Boolean = false,
    val error: String? = null,
    val infoMessage: String? = null,
    val undoTask: Task? = null,
    /** When the task lists last loaded successfully (epoch ms), or null before the first sync. */
    val lastSyncedAtMillis: Long? = null
)

class PhoneCaptureViewModel(
    private val tasksRepository: TasksRepository,
    private val claudeRepository: ClaudeCaptureRepository,
    private val claudeKeyStore: ClaudeKeyStore,
    private val pendingCaptureStore: PendingCaptureStore,
    private val voiceCaptureManager: VoiceCaptureManager,
    private val connectivityMonitor: ConnectivityMonitor,
    private val calendarRepository: CalendarRepository,
    private val authManager: AuthManager,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        PhoneCaptureUiState(
            claudeKeyPresent = claudeKeyStore.hasApiKey()
        )
    )
    val uiState: StateFlow<PhoneCaptureUiState> = _uiState.asStateFlow()

    val voiceState: StateFlow<VoiceInputState> = voiceCaptureManager.state

    val isOnline: StateFlow<Boolean> = connectivityMonitor.isOnline

    private val voiceCommandExecutor = VoiceCommandExecutor(tasksRepository, calendarRepository)

    private var lastCapturedImageBytes: ByteArray? = null
    private var activePendingCaptureId: String? = null

    private val voiceParsingCoordinator = VoiceParsingCoordinator(
        voiceCaptureManager, claudeRepository, claudeKeyStore
    )

    private data class PhoneUndoState(val task: Task, val taskListId: String)
    private val _undoState = MutableStateFlow<PhoneUndoState?>(null)
    private var undoTimeoutJob: Job? = null

    private val commitOrchestrator = CaptureCommitOrchestrator(
        gateway = object : TaskCommitGateway {
            override suspend fun createTaskList(title: String): Result<TaskList> {
                return tasksRepository.createTaskList(title)
            }

            override suspend fun createTask(
                taskListId: String,
                title: String,
                dueDateIso: java.time.LocalDate?,
                parentId: String?
            ): Result<Task> {
                return tasksRepository.createTask(
                    taskListId = taskListId,
                    title = title,
                    dueDate = dueDateIso,
                    parentId = parentId
                )
            }
        }
    )

    init {
        loadPendingCaptures()
        voiceParsingCoordinator.configure(
            scope = viewModelScope,
            listProvider = {
                _uiState.value.taskLists.map { listWithTasks ->
                    ExistingListRef(id = listWithTasks.taskList.id, title = listWithTasks.taskList.title)
                }
            },
            taskProvider = {
                _uiState.value.taskLists.flatMap { list ->
                    list.tasks.filter { it.parentId == null && !it.isCompleted }.map {
                        ExistingTaskRef(id = it.id, title = it.title, listId = list.taskList.id)
                    }
                }.take(MAX_VOICE_TASK_REFS)
            },
            listIdValidator = ::resolveKnownTaskListId
        )
        voiceParsingCoordinator.dayPlanAvailable = false
        voiceParsingCoordinator.subtasksAvailable = false
        voiceParsingCoordinator.configureDayPlanningContext(
            calendarEventsProvider = { emptyList() },
            weatherSummaryProvider = null,
            wakeHour = 7,
            sleepHour = 23
        )
    }

    fun setSessionReady(isReady: Boolean) {
        if (_uiState.value.sessionReady == isReady) return
        _uiState.value = _uiState.value.copy(sessionReady = isReady)
        if (isReady) {
            refreshTaskLists()
        } else {
            _uiState.value = PhoneCaptureUiState(
                sessionReady = false,
                pendingCaptures = _uiState.value.pendingCaptures,
                claudeKeyPresent = claudeKeyStore.hasApiKey()
            )
        }
    }

    fun refreshTaskLists() {
        if (!_uiState.value.sessionReady) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            val result = loadTaskLists()
            result.fold(
                onSuccess = { loaded ->
                    _uiState.value = _uiState.value.copy(
                        taskLists = loaded,
                        isLoading = false,
                        isSyncing = false,
                        claudeKeyPresent = claudeKeyStore.hasApiKey(),
                        lastSyncedAtMillis = System.currentTimeMillis()
                    )
                },
                onFailure = { error ->
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        isSyncing = false,
                        error = "Failed to load tasks: ${error.message ?: error.javaClass.simpleName}"
                    )
                }
            )
        }
    }

    fun refreshTaskListsWithIndicator() {
        if (!_uiState.value.sessionReady) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSyncing = true, error = null)
            val result = loadTaskLists()
            result.fold(
                onSuccess = { loaded ->
                    _uiState.value = _uiState.value.copy(
                        taskLists = loaded,
                        isSyncing = false,
                        claudeKeyPresent = claudeKeyStore.hasApiKey(),
                        lastSyncedAtMillis = System.currentTimeMillis()
                    )
                },
                onFailure = { error ->
                    _uiState.value = _uiState.value.copy(
                        isSyncing = false,
                        error = "Failed to refresh tasks: ${error.message ?: error.javaClass.simpleName}"
                    )
                }
            )
        }
    }

    fun toggleTaskCompletion(task: Task) {
        val taskListId = _uiState.value.taskLists
            .firstOrNull { list -> list.tasks.any { it.id == task.id } }
            ?.taskList
            ?.id
            ?: return

        val isCompleting = !task.isCompleted

        viewModelScope.launch {
            val result = if (task.isCompleted) {
                tasksRepository.uncompleteTask(taskListId, task.id)
            } else {
                tasksRepository.completeTask(taskListId, task.id)
            }

            result.fold(
                onSuccess = {
                    if (isCompleting) {
                        _undoState.value = PhoneUndoState(task, taskListId)
                        _uiState.value = _uiState.value.copy(undoTask = task)
                        undoTimeoutJob?.cancel()
                        undoTimeoutJob = viewModelScope.launch {
                            delay(5_000)
                            _undoState.value = null
                            _uiState.value = _uiState.value.copy(undoTask = null)
                        }
                    }
                    refreshTaskListsWithIndicator()
                },
                onFailure = { error ->
                    _uiState.value = _uiState.value.copy(
                        error = "Failed to update task: ${error.message ?: error.javaClass.simpleName}"
                    )
                }
            )
        }
    }

    fun undoCompletion() {
        val undo = _undoState.value ?: return
        undoTimeoutJob?.cancel()
        _undoState.value = null
        _uiState.value = _uiState.value.copy(undoTask = null)
        viewModelScope.launch {
            tasksRepository.uncompleteTask(undo.taskListId, undo.task.id)
            refreshTaskListsWithIndicator()
        }
    }

    fun deleteTask(task: Task) {
        viewModelScope.launch {
            val taskListId = _uiState.value.taskLists
                .firstOrNull { tl -> tl.tasks.any { it.id == task.id } }
                ?.taskList?.id ?: return@launch
            tasksRepository.deleteTask(taskListId, task.id).onSuccess {
                refreshTaskListsWithIndicator()
            }
        }
    }

    fun toggleListExpanded(listId: String) {
        _uiState.value = _uiState.value.let { state ->
            val current = state.expandedListIds
            state.copy(
                expandedListIds = if (listId in current) current - listId else current + listId
            )
        }
    }

    fun showVoiceSheet() {
        if (!isOnline.value) {
            _uiState.value = _uiState.value.copy(
                error = "No internet connection — voice input requires network access."
            )
            return
        }
        _uiState.value = _uiState.value.copy(showVoiceSheet = true)
        // Immediately start listening — no redundant "Start Listening" tap
        voiceParsingCoordinator.cancelParse()
        voiceParsingCoordinator.clearMetadata()
        voiceCaptureManager.startListening()
    }

    fun hideVoiceSheet() {
        voiceParsingCoordinator.cancelParse()
        voiceParsingCoordinator.clearMetadata()
        voiceCaptureManager.cancel()
        _uiState.value = _uiState.value.copy(showVoiceSheet = false)
    }

    fun startVoiceInput() {
        if (!isOnline.value) {
            _uiState.value = _uiState.value.copy(
                error = "No internet connection — voice input requires network access."
            )
            return
        }
        voiceCaptureManager.startListening()
    }

    fun stopVoiceInput() {
        voiceCaptureManager.stopListening()
    }

    fun retryVoiceParse() {
        voiceParsingCoordinator.retryLastParse()
    }

    fun cancelVoiceInput() {
        voiceParsingCoordinator.cancelParse()
        voiceParsingCoordinator.clearMetadata()
        voiceCaptureManager.cancel()
    }

    fun dismissVoiceError() {
        voiceParsingCoordinator.clearMetadata()
        voiceCaptureManager.resetToIdle()
    }

    fun confirmVoiceTasks(overrideListId: String? = null) {
        val voicePreview = voiceCaptureManager.state.value as? VoiceInputState.Preview ?: return
        val response = voicePreview.response
        val defaultListId = _uiState.value.taskLists.firstOrNull()?.taskList?.id
        val addOptions = VoiceAddOptions(
            overrideListId = overrideListId,
            defaultListId = defaultListId,
            resolveKnownListId = ::resolveKnownTaskListId,
            // Read at confirm time: access may have been granted from the draft itself.
            calendarAvailable = authManager.hasCalendarScope()
        )
        // Leave Preview before the first API call, so a second tap cannot save everything twice.
        voiceCaptureManager.setProcessing()

        viewModelScope.launch {
            when (response.intent) {
                VoiceIntent.ADD -> {
                    when (val outcome = voiceCommandExecutor.add(response, addOptions)) {
                        VoiceOutcome.Done -> finishVoiceCommand()
                        VoiceOutcome.NothingToDo -> voiceCaptureManager.setError(
                            "Nothing was saved — your task lists haven't loaded yet"
                        )
                        is VoiceOutcome.Failed -> {
                            if (outcome.unsaved.isEmpty()) {
                                // Every task saved; only a new list could not be made.
                                finishVoiceCommand()
                            } else {
                                // Put the unsaved tasks back on the card so the next tap
                                // retries just those.
                                refreshTaskListsWithIndicator()
                                val total = response.tasks.count { it.title.isNotBlank() }
                                voiceCaptureManager.showPreview(
                                    response.copy(
                                        tasks = outcome.unsaved,
                                        clarification = "Couldn't save ${outcome.unsaved.size} of $total — tap to try again"
                                    )
                                )
                            }
                        }
                    }
                }

                VoiceIntent.COMPLETE -> {
                    val target = voiceCommandExecutor.resolveTarget(response, ::findTaskListId)
                        ?: run {
                            voiceCaptureManager.setError("Couldn't tell which task you meant — try its name again")
                            return@launch
                        }
                    when (voiceCommandExecutor.complete(target)) {
                        is VoiceOutcome.Failed -> voiceCaptureManager.setError("Failed to complete task")
                        else -> finishVoiceCommand()
                    }
                }

                VoiceIntent.DELETE -> {
                    val target = voiceCommandExecutor.resolveTarget(response, ::findTaskListId)
                        ?: run {
                            voiceCaptureManager.setError("Couldn't tell which task you meant — try its name again")
                            return@launch
                        }
                    when (voiceCommandExecutor.delete(target)) {
                        is VoiceOutcome.Failed -> voiceCaptureManager.setError("Failed to delete task")
                        else -> finishVoiceCommand()
                    }
                }

                VoiceIntent.RESCHEDULE -> {
                    voiceCaptureManager.setError("Rescheduling not yet supported")
                }

                VoiceIntent.QUERY -> {
                    closeVoiceSheet()
                }

                VoiceIntent.AMEND -> {
                    when (voiceCommandExecutor.amend(response, addOptions)) {
                        is VoiceOutcome.Done -> finishVoiceCommand()
                        is VoiceOutcome.Failed -> voiceCaptureManager.setError("Failed to save task")
                        is VoiceOutcome.NothingToDo ->
                            voiceCaptureManager.setError("Nothing was saved — try again")
                    }
                }

                VoiceIntent.DAY_PLAN -> {
                    // Day planning is only available in wall mode. Surface a message instead
                    // of silently dropping the user's utterance.
                    voiceCaptureManager.setError(
                        "Day planning is only available in wall mode. Open the wall display to plan your day."
                    )
                }
            }
        }
    }

    /** Clears the voice state and closes the sheet, without reloading the lists. */
    private fun closeVoiceSheet() {
        voiceParsingCoordinator.clearMetadata()
        voiceCaptureManager.resetToIdle()
        _uiState.update { it.copy(showVoiceSheet = false) }
    }

    private fun finishVoiceCommand() {
        closeVoiceSheet()
        refreshTaskListsWithIndicator()
    }

    private fun findTaskListId(taskId: String): String? {
        return _uiState.value.taskLists
            .firstOrNull { list -> list.tasks.any { it.id == taskId } }
            ?.taskList?.id
    }

    private fun resolveKnownTaskListId(candidateId: String?): String? {
        return candidateId?.takeIf { id ->
            _uiState.value.taskLists.any { it.taskList.id == id }
        }
    }

    fun validateAndSaveClaudeKey(rawKey: String) {
        val key = rawKey.trim()
        if (key.isBlank()) {
            _uiState.value = _uiState.value.copy(error = "Claude key cannot be blank")
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isValidatingKey = true, error = null, infoMessage = null)
            val validation = claudeRepository.validateApiKey(key)
            validation.fold(
                onSuccess = {
                    claudeKeyStore.setApiKey(key)
                    _uiState.value = _uiState.value.copy(
                        isValidatingKey = false,
                        claudeKeyPresent = true,
                        infoMessage = "Claude key saved"
                    )
                },
                onFailure = { error ->
                    _uiState.value = _uiState.value.copy(
                        isValidatingKey = false,
                        claudeKeyPresent = claudeKeyStore.hasApiKey(),
                        error = "Claude key validation failed: ${error.message ?: error.javaClass.simpleName}"
                    )
                }
            )
        }
    }

    fun clearClaudeKey() {
        claudeKeyStore.clearApiKey()
        _uiState.value = _uiState.value.copy(
            claudeKeyPresent = false,
            infoMessage = "Claude key removed"
        )
    }

    fun parseCapturedImage(imageBytes: ByteArray, pendingCaptureId: String? = null) {
        if (!_uiState.value.sessionReady) return

        val apiKey = claudeKeyStore.getApiKey()
        if (apiKey.isNullOrBlank()) {
            _uiState.value = _uiState.value.copy(
                error = "Add a Claude API key in settings before scanning",
                claudeKeyPresent = false
            )
            return
        }

        viewModelScope.launch {
            activePendingCaptureId = pendingCaptureId
            lastCapturedImageBytes = imageBytes
            _uiState.value = _uiState.value.copy(isParsingCapture = true, error = null, infoMessage = null)
            val existingLists = _uiState.value.taskLists.map { ExistingListRef(it.taskList.id, it.taskList.title) }
            val parseResult = claudeRepository.parseCapture(
                apiKey = apiKey,
                imageJpegBytes = imageBytes,
                existingLists = existingLists
            )

            parseResult.fold(
                onSuccess = { parsed ->
                    pendingCaptureId?.let { pendingCaptureStore.updateError(it, null) }
                    _uiState.value = _uiState.value.copy(
                        parsedCapture = parsed,
                        isParsingCapture = false
                    )
                },
                onFailure = { error ->
                    pendingCaptureId?.let { pendingCaptureStore.updateError(it, error.message) }
                    loadPendingCaptures()
                    _uiState.value = _uiState.value.copy(
                        isParsingCapture = false,
                        error = "Failed to parse capture: ${error.message ?: error.javaClass.simpleName}"
                    )
                }
            )
        }
    }

    fun saveLastCaptureForRetry() {
        val bytes = lastCapturedImageBytes ?: return
        val saved = pendingCaptureStore.saveCapture(bytes)
        saved.fold(
            onSuccess = {
                loadPendingCaptures()
                _uiState.value = _uiState.value.copy(
                    error = null,
                    infoMessage = "Saved for retry later"
                )
                lastCapturedImageBytes = null
            },
            onFailure = { error ->
                _uiState.value = _uiState.value.copy(
                    error = "Failed to save pending capture: ${error.message ?: error.javaClass.simpleName}"
                )
            }
        )
    }

    fun retryPendingCapture(recordId: String) {
        val bytes = pendingCaptureStore.readCaptureBytes(recordId)
        bytes.fold(
            onSuccess = { image ->
                _uiState.value = _uiState.value.copy(error = null)
                parseCapturedImage(image, pendingCaptureId = recordId)
            },
            onFailure = { error ->
                _uiState.value = _uiState.value.copy(
                    error = "Failed to read pending capture: ${error.message ?: error.javaClass.simpleName}"
                )
            }
        )
    }

    fun removePendingCapture(recordId: String) {
        pendingCaptureStore.removeCapture(recordId)
        loadPendingCaptures()
    }

    fun dismissParsedCapture() {
        _uiState.value = _uiState.value.copy(parsedCapture = null, error = null)
        lastCapturedImageBytes = null
    }

    fun updateParsedListName(listLocalId: String, newName: String) {
        val parsed = _uiState.value.parsedCapture ?: return
        val updated = parsed.lists.map { list ->
            if (list.localId == listLocalId) {
                list.copy(name = newName)
            } else {
                list
            }
        }
        _uiState.value = _uiState.value.copy(parsedCapture = parsed.copy(lists = updated))
    }

    fun assignParsedListToExisting(listLocalId: String, existingListId: String?) {
        val parsed = _uiState.value.parsedCapture ?: return
        val taskListNameById = _uiState.value.taskLists.associate { it.taskList.id to it.taskList.title }
        val updated = parsed.lists.map { list ->
            if (list.localId != listLocalId) {
                list
            } else if (existingListId == null) {
                list.copy(target = ListTarget.NEW_LIST, existingListId = null)
            } else {
                list.copy(
                    target = ListTarget.EXISTING,
                    existingListId = existingListId,
                    name = taskListNameById[existingListId] ?: list.name
                )
            }
        }
        _uiState.value = _uiState.value.copy(parsedCapture = parsed.copy(lists = updated))
    }

    fun updateParsedTaskTitle(taskLocalId: String, newTitle: String) {
        val parsed = _uiState.value.parsedCapture ?: return
        val updatedLists = parsed.lists.map { list ->
            list.copy(tasks = list.tasks.mapTasksRecursively { task ->
                if (task.localId == taskLocalId) task.copy(title = newTitle) else task
            })
        }
        _uiState.value = _uiState.value.copy(parsedCapture = parsed.copy(lists = updatedLists))
    }

    fun removeParsedTask(taskLocalId: String) {
        val parsed = _uiState.value.parsedCapture ?: return
        val updatedLists = parsed.lists.map { list ->
            list.copy(tasks = list.tasks.removeTaskRecursively(taskLocalId))
        }.filter { it.tasks.isNotEmpty() }

        _uiState.value = _uiState.value.copy(
            parsedCapture = parsed.copy(lists = updatedLists)
        )
    }

    fun commitParsedCapture() {
        val parsed = _uiState.value.parsedCapture ?: return
        val existingLists = _uiState.value.taskLists.map { ExistingListRef(it.taskList.id, it.taskList.title) }

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isCommittingCapture = true,
                error = null,
                infoMessage = null
            )
            val summary = suspendRunCatching {
                commitOrchestrator.commit(parsed, existingLists)
            }

            summary.fold(
                onSuccess = { commit ->
                    onCommitSucceeded(commit)
                },
                onFailure = { error ->
                    _uiState.value = _uiState.value.copy(
                        isCommittingCapture = false,
                        error = "Failed to commit tasks: ${error.message ?: error.javaClass.simpleName}"
                    )
                }
            )
        }
    }

    private fun onCommitSucceeded(summary: CaptureCommitSummary) {
        val createdListsText = if (summary.createdLists.isEmpty()) {
            "0 lists"
        } else {
            "${summary.createdLists.size} lists"
        }
        val failureText = if (summary.failures.isEmpty()) {
            ""
        } else {
            ", ${summary.failures.size} failed"
        }

        val pendingId = activePendingCaptureId
        if (pendingId != null) {
            pendingCaptureStore.removeCapture(pendingId)
            activePendingCaptureId = null
            loadPendingCaptures()
        }

        _uiState.value = _uiState.value.copy(
            isCommittingCapture = false,
            parsedCapture = null,
            infoMessage = "Added ${summary.createdTasksCount} tasks, $createdListsText$failureText"
        )
        refreshTaskListsWithIndicator()
    }

    fun clearMessage() {
        _uiState.value = _uiState.value.copy(error = null, infoMessage = null)
        lastCapturedImageBytes = null
    }

    private fun loadPendingCaptures() {
        _uiState.value = _uiState.value.copy(
            pendingCaptures = pendingCaptureStore.listPendingCaptures()
        )
    }

    private suspend fun loadTaskLists(): Result<List<TaskListWithTasks>> {
        return suspendRunCatching {
            val lists = tasksRepository.getTaskLists().getOrThrow()
            val tasksByList = coroutineScope {
                lists.map { list ->
                    async {
                        val tasks = tasksRepository.getTasks(list.id).getOrElse { emptyList() }
                        TaskListWithTasks(
                            taskList = list,
                            tasks = sortTasksForDisplay(tasks)
                        )
                    }
                }
            }.awaitAll()

            tasksByList
                .sortedWith(compareBy<TaskListWithTasks> { it.tasks.none { task -> !task.isCompleted } }.thenBy { it.taskList.title.lowercase() })
        }
    }

    override fun onCleared() {
        voiceParsingCoordinator.destroy()
        voiceCaptureManager.destroy()
        connectivityMonitor.destroy()
    }

    companion object {
        /** Builds the ViewModel from the app-wide [com.example.todowallapp.di.AppContainer]. */
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[APPLICATION_KEY] as TodoWallApplication).container
                PhoneCaptureViewModel(
                    tasksRepository = container.tasksRepository,
                    claudeRepository = container.claudeCaptureRepository,
                    claudeKeyStore = container.claudeKeyStore,
                    pendingCaptureStore = container.pendingCaptureStore,
                    voiceCaptureManager = container.createVoiceCaptureManager(),
                    connectivityMonitor = container.createConnectivityMonitor(),
                    calendarRepository = container.calendarRepository,
                    authManager = container.authManager
                )
            }
        }
    }
}

private fun List<ParsedTaskDraft>.mapTasksRecursively(transform: (ParsedTaskDraft) -> ParsedTaskDraft): List<ParsedTaskDraft> {
    return map { task ->
        val transformed = transform(task)
        transformed.copy(
            subtasks = transformed.subtasks.mapTasksRecursively(transform)
        )
    }
}

private fun List<ParsedTaskDraft>.removeTaskRecursively(taskLocalId: String): List<ParsedTaskDraft> {
    return mapNotNull { task ->
        if (task.localId == taskLocalId) {
            null
        } else {
            task.copy(
                subtasks = task.subtasks.removeTaskRecursively(taskLocalId)
            )
        }
    }
}
