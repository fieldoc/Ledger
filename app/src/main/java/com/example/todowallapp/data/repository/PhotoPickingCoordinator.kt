package com.example.todowallapp.data.repository

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.time.Instant

/** Where one run of picking photos from Google Photos has got to. */
sealed interface PhotoPickState {
    /** Nothing running. */
    data object Idle : PhotoPickState

    /** The owner has not given Ledger access to Google Photos yet. Ask, then call `start()` again. */
    data object NeedsPermission : PhotoPickState

    data object CreatingSession : PhotoPickState

    /**
     * Show [pickerUri] as a QR code. The owner scans it and picks photos on their phone.
     * [expiresAt] is when the wall stops waiting for the pick (the session's polling time from
     * its creation), or null when Google gave no time.
     */
    data class WaitingForPick(val pickerUri: String, val expiresAt: Instant?) : PhotoPickState

    /** Copying the picked photos onto the wall. [done] counts photos dealt with, saved or not. */
    data class Saving(val done: Int, val total: Int) : PhotoPickState

    data class Done(val savedCount: Int) : PhotoPickState

    /** [message] is plain English, ready to show. */
    data class Failed(val message: String) : PhotoPickState
}

/**
 * Drives one picking run from start to finish: open a session, wait for the owner to pick on
 * their phone, download the picks, swap them in, and close the session.
 *
 * It is one shared instance (see the app container), so [state] survives the screen that started
 * it. The session is always closed at the end, whether the run finished, failed or was cancelled.
 *
 * [hasPermission] says whether the Photos scope is already granted. [nowMs] is a steady clock in
 * milliseconds and [wallClock] the time of day; tests pass their own.
 */
class PhotoPickingCoordinator(
    private val scope: CoroutineScope,
    private val repository: PhotosPickerRepository,
    private val importer: PhotoImporter,
    private val hasPermission: () -> Boolean,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
    private val wallClock: () -> Instant = { Instant.now() }
) {

    private val _state = MutableStateFlow<PhotoPickState>(PhotoPickState.Idle)
    val state: StateFlow<PhotoPickState> = _state.asStateFlow()

    private var job: Job? = null

    /**
     * Starts a run. Does nothing while one is already going. Without permission the state becomes
     * [PhotoPickState.NeedsPermission] and nothing else happens; call this again once it is granted.
     */
    fun start() {
        if (job?.isActive == true) return
        if (!hasPermission()) {
            _state.value = PhotoPickState.NeedsPermission
            return
        }
        _state.value = PhotoPickState.CreatingSession
        job = scope.launch { run() }
    }

    /** Stops a run in progress, closes its session, and goes back to idle. Also clears Done and Failed. */
    fun cancel() {
        job?.cancel()
        job = null
        _state.value = PhotoPickState.Idle
    }

    private suspend fun run() {
        var sessionId: String? = null
        val outcome: PhotoPickState = try {
            drive { sessionId = it }
        } catch (e: CancellationException) {
            // Cancelled: the screen has already gone back to idle, so only the session is left.
            sessionId?.let { closeSession(it) }
            throw e
        } catch (e: Exception) {
            Log.w(PHOTOS_LOG_TAG, "Picking run failed: ${e.javaClass.name}: ${e.message}", e)
            PhotoPickState.Failed("Something went wrong while saving photos. Start again to retry.")
        }
        // The screen hears the result first. Closing the session can take up to ten seconds on a
        // bad connection and nobody should be left looking at a stuck screen for that.
        _state.value = outcome
        sessionId?.let { id -> scope.launch { closeSession(id) } }
    }

    private suspend fun drive(onSessionOpened: (String) -> Unit): PhotoPickState {
        val session = repository.createSession().getOrElse { return it.toState() }
        onSessionOpened(session.id)
        // Polling stops at timeoutIn, so that is the time the code is good for, counted from now
        // (the session was just made). Google's own expireTime can be much later.
        val pickerUri = session.pickerUri
            ?: return PhotoPickState.Failed("Google Photos didn't send a code to scan. Start again to retry.")
        _state.value = PhotoPickState.WaitingForPick(
            pickerUri,
            session.timeoutIn?.let { wallClock().plus(it) }
        )

        when (val waited = waitForPicking(session)) {
            is Wait.Failed -> return waited.state
            Wait.TimedOut -> return PhotoPickState.Failed(TIMED_OUT_MESSAGE)
            Wait.Picked -> Unit
        }

        val photos = repository.listMediaItems(session.id).getOrElse { return it.toState() }
        if (photos.isEmpty()) {
            return PhotoPickState.Failed("No photos were picked. Start again and choose at least one photo.")
        }

        _state.value = PhotoPickState.Saving(0, photos.size)
        val saved = importer.replaceWith(
            photos = photos,
            download = repository::downloadPhoto,
            onProgress = { done, total ->
                // Downloads finish on several threads, so never let the count go backwards.
                _state.update { current ->
                    if (current is PhotoPickState.Saving && done < current.done) current
                    else PhotoPickState.Saving(done, total)
                }
            }
        )
        return if (saved > 0) {
            PhotoPickState.Done(saved)
        } else {
            PhotoPickState.Failed(
                "None of the photos could be saved. Any photos picked earlier are unchanged. Start again to retry."
            )
        }
    }

    private sealed interface Wait {
        data object Picked : Wait
        data object TimedOut : Wait
        class Failed(val state: PhotoPickState) : Wait
    }

    /**
     * Asks the session again every poll interval until the owner has finished picking. Gives up
     * when the time Google allows for polling runs out. A few dropped connections in a row are
     * tolerated, since the wall's Wi-Fi may blink while the owner is picking.
     */
    private suspend fun waitForPicking(first: PickingSession): Wait {
        var current = first
        val startMs = nowMs()
        var allowedMs = (first.timeoutIn ?: DEFAULT_TIMEOUT).toMillis()
        var dropped = 0
        while (!current.mediaItemsSet) {
            val remainingMs = allowedMs - (nowMs() - startMs)
            if (remainingMs <= 0) return Wait.TimedOut
            val pauseMs = (current.pollInterval ?: DEFAULT_POLL_INTERVAL).toMillis().coerceAtLeast(MIN_POLL_MS)
            delay(minOf(pauseMs, remainingMs))

            val reply = repository.getSession(first.id)
            val next = reply.getOrNull()
            if (next != null) {
                dropped = 0
                current = next
                // Google may report the time left or the full time; the earlier end wins.
                next.timeoutIn?.let { allowedMs = minOf(allowedMs, (nowMs() - startMs) + it.toMillis()) }
            } else {
                val error = reply.exceptionOrNull()
                if (error !is PhotosPickerError.Network || ++dropped >= MAX_DROPPED_POLLS) {
                    return Wait.Failed(error.toState())
                }
            }
        }
        return Wait.Picked
    }

    /** Best effort: a session that cannot be closed expires by itself. */
    private suspend fun closeSession(id: String) {
        withContext(NonCancellable) {
            withTimeoutOrNull(CLOSE_TIMEOUT_MS) { repository.deleteSession(id) }
        }
    }

    private fun Throwable?.toState(): PhotoPickState = when (this) {
        // Ask for access only when it is really missing. If the scope is held and Google still said
        // no, asking again would open the same consent screen for ever.
        is PhotosPickerError.PermissionMissing ->
            if (hasPermission()) PhotoPickState.Failed(REFUSED_MESSAGE) else PhotoPickState.NeedsPermission
        is PhotosPickerError -> {
            Log.w(PHOTOS_LOG_TAG, "Picking run stopped: ${javaClass.simpleName}: $message", cause)
            PhotoPickState.Failed(message.orEmpty())
        }
        else -> PhotoPickState.Failed("Something went wrong talking to Google Photos. Start again to retry.")
    }

    private companion object {
        const val REFUSED_MESSAGE = "Google Photos access was refused. Try again, or sign out and back in."
        const val TIMED_OUT_MESSAGE = "The picking link timed out. Start again to get a new code."
        val DEFAULT_POLL_INTERVAL: Duration = Duration.ofSeconds(3)
        val DEFAULT_TIMEOUT: Duration = Duration.ofMinutes(10)
        const val MIN_POLL_MS = 1_000L
        const val MAX_DROPPED_POLLS = 5
        const val CLOSE_TIMEOUT_MS = 10_000L
    }
}
