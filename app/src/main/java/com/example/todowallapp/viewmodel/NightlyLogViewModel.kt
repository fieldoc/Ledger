package com.example.todowallapp.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.todowallapp.TodoWallApplication
import com.example.todowallapp.data.model.NightlyLogEntry
import com.example.todowallapp.data.model.NightlyMove
import com.example.todowallapp.data.model.nightlyLogEntries
import com.example.todowallapp.data.repository.PutBackResult
import com.example.todowallapp.data.repository.TasksRepository
import com.example.todowallapp.data.repository.putBack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Where reading the log stands. */
enum class NightlyLogPhase { LOADING, READY, FAILED }

/**
 * What the nightly sorting screen shows. [putBack] holds the moves put back since the screen was
 * opened (by [nightlyMoveKey]); [working] the ones being put back right now. [message] is a
 * one-time snackbar line, cleared by [NightlyLogViewModel.messageShown].
 */
data class NightlyLogUiState(
    val phase: NightlyLogPhase = NightlyLogPhase.LOADING,
    val entries: List<NightlyLogEntry> = emptyList(),
    val putBack: Set<String> = emptySet(),
    val working: Set<String> = emptySet(),
    val message: String? = null
)

/** Names one move of one log entry, so the screen can tell which were put back. */
fun nightlyMoveKey(entryId: String, move: NightlyMove): String = "$entryId/${move.key}"

/**
 * The phone's nightly sorting screen: reads the "Ledger log" list and puts the job's moves back.
 * A visit starts with [open], which reads the log again and forgets what was put back last time.
 */
class NightlyLogViewModel(
    private val tasksRepository: TasksRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(NightlyLogUiState())
    val uiState: StateFlow<NightlyLogUiState> = _uiState.asStateFlow()

    /** Starts a visit: reads the log afresh and clears the moves shown as put back. */
    fun open() {
        _uiState.value = NightlyLogUiState()
        load()
    }

    /** Reads the log again after a failure. */
    fun retry() {
        _uiState.update { it.copy(phase = NightlyLogPhase.LOADING) }
        load()
    }

    private fun load() {
        viewModelScope.launch {
            tasksRepository.getLedgerLogTasks().fold(
                onSuccess = { tasks ->
                    _uiState.update {
                        it.copy(phase = NightlyLogPhase.READY, entries = nightlyLogEntries(tasks))
                    }
                },
                onFailure = {
                    _uiState.update { it.copy(phase = NightlyLogPhase.FAILED, entries = emptyList()) }
                }
            )
        }
    }

    /**
     * Puts [move], from the entry [entryId], back where it came from. [onMoved] runs after it worked, so
     * the lists on the phone can be read again. A move already put back or being put back is ignored.
     */
    fun putBack(entryId: String, move: NightlyMove, onMoved: () -> Unit = {}) {
        val key = nightlyMoveKey(entryId, move)
        val state = _uiState.value
        if (key in state.putBack || key in state.working) return
        _uiState.update { it.copy(working = it.working + key) }
        viewModelScope.launch {
            val result = tasksRepository.putBack(move)
            _uiState.update { current ->
                current.copy(
                    working = current.working - key,
                    putBack = if (result is PutBackResult.Done) current.putBack + key else current.putBack,
                    message = when (result) {
                        is PutBackResult.Done -> "Put back in ${move.fromListTitle.ifBlank { "its list" }}"
                        is PutBackResult.TaskGone -> "That task is no longer there."
                        is PutBackResult.Failed -> "Couldn't put it back. Check the connection and try again."
                    }
                )
            }
            if (result is PutBackResult.Done) onMoved()
        }
    }

    fun messageShown() {
        _uiState.update { it.copy(message = null) }
    }

    companion object {
        /** Builds the ViewModel from the app-wide [com.example.todowallapp.di.AppContainer]. */
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[APPLICATION_KEY] as TodoWallApplication).container
                NightlyLogViewModel(tasksRepository = container.tasksRepository)
            }
        }
    }
}
