package com.example.todowallapp.voice

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.example.todowallapp.capture.repository.ParsedVoiceResponse
import com.example.todowallapp.capture.withEditedTitles
import com.example.todowallapp.capture.withNewListOfferToggled
import com.example.todowallapp.capture.withPurchaseToggled
import com.example.todowallapp.capture.repository.ParsedVoiceTaskItem
import com.example.todowallapp.capture.repository.VoiceIntent
import java.time.LocalDate
import java.util.Locale

sealed class VoiceInputState {
    object Idle : VoiceInputState()
    data class Listening(
        val amplitudeLevel: Float = 0f,
        val partialText: String? = null
    ) : VoiceInputState()
    object Processing : VoiceInputState()
    data class Preview(
        val response: ParsedVoiceResponse
    ) : VoiceInputState() {
        // Convenience accessors for backwards compatibility
        val transcribedText: String get() = response.tasks.firstOrNull()?.title ?: response.rawTranscript
        val dueDate: LocalDate? get() = response.tasks.firstOrNull()?.dueDate
        val targetListId: String? get() = response.tasks.firstOrNull()?.targetListId
        val clarification: String? get() = response.clarification
    }
    data class Error(val message: String, val canRetry: Boolean = false) : VoiceInputState()
}

class VoiceCaptureManager(private val context: Context) {
    private val _state = MutableStateFlow<VoiceInputState>(VoiceInputState.Idle)
    val state: StateFlow<VoiceInputState> = _state.asStateFlow()
    var rawResultCallback: ((String) -> Unit)? = null

    private var speechRecognizer: SpeechRecognizer? = null

    private val mainHandler = Handler(Looper.getMainLooper())

    // Always-continuous mode state
    private var userRequestedStop = false

    // Everything heard this session. The recognizer cuts long speech into segments inside
    // one recognition session and reports each as a partial result, so the pieces are
    // collected here; see [TranscriptAccumulator].
    private val transcript = TranscriptAccumulator()

    // The words themselves are logged only in a debuggable build.
    private val logWords =
        (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    // Named listener field so restartRecognizer() can re-attach it
    private var activeListener: RecognitionListener? = null

    // Incremented by cancel() and finishSession() to invalidate any pending mainHandler.post
    // and any late recognizer callback. Each one captures this value and aborts if it changed.
    private var sessionId = 0

    // Idle timeout: if no speech detected for 60s, auto-stop
    private var lastSpeechTimestamp = 0L

    // Recognizer starts in a row that failed before onReadyForSpeech. A recognizer that
    // cannot start at all must end with a message, not sit on "Listening" for a minute.
    private var failedStartsInARow = 0
    private var readySinceStart = false

    private companion object {
        const val LISTENING_TIMEOUT_MS = 120_000L
        const val IDLE_TIMEOUT_MS = 60_000L
        const val IDLE_CHECK_INTERVAL_MS = 5_000L
        const val IDLE_RMS_THRESHOLD = 0.05f
        const val SILENCE_LENGTH_MS = 59_000
        // Pause before restarting after a recognizer error, so the old recognition
        // service has finished tearing down and the new one doesn't hit it mid-shutdown.
        const val ERROR_RESTART_DELAY_MS = 250L
        // After the user stops, how long to wait for the recognizer's final result before
        // using what has been heard so far. Some engines never answer a stop at all.
        const val STOP_RESULT_TIMEOUT_MS = 3_000L
        const val MAX_FAILED_STARTS = 5
        const val TAG = "VoiceCapture"
        // Not a public constant: Google's recognizer sets it on the partial result that
        // closes a segment. Absent on other engines, where it simply reads as false.
        const val EXTRA_FINAL_RESULT = "final_result"
    }

    private val timeoutRunnable = Runnable { finishSession(emptyMessage = "Listening timed out") }

    private val stopWatchdogRunnable = Runnable { finishSession(emptyMessage = "Didn't catch that") }

    private val idleCheckRunnable = object : Runnable {
        override fun run() {
            val elapsed = System.currentTimeMillis() - lastSpeechTimestamp
            if (elapsed >= IDLE_TIMEOUT_MS) {
                // Idle timeout fired: deliver what was said, or go quietly back to idle.
                finishSession(emptyMessage = null)
            } else {
                // Schedule next check
                mainHandler.postDelayed(this, IDLE_CHECK_INTERVAL_MS)
            }
        }
    }

    /** Everything heard so far, confirmed or not, for the Listening overlay. */
    private fun heardSoFar(): String? = transcript.heardSoFar().ifEmpty { null }

    /** One line per recognizer callback, so a lost phrase can be traced in logcat. */
    private fun logHeard(event: String, text: String?, extra: String = "") {
        val shown = if (logWords) "\"${text.orEmpty()}\"" else "${text?.length ?: 0} chars"
        Log.d(TAG, "$event $shown $extra".trim())
    }

    /**
     * The one way a listening session ends with a result. Tears the recognizer down, then
     * hands everything heard (including words the recognizer never confirmed) to
     * [rawResultCallback]. With nothing heard it shows [emptyMessage] as an error, or goes
     * back to idle when [emptyMessage] is null. [clarification] is shown on the fallback
     * preview when there is no callback.
     *
     * Bumps [sessionId], so a late recognizer callback or a queued restart cannot deliver
     * the same transcript a second time.
     */
    private fun finishSession(emptyMessage: String?, clarification: String? = null) {
        sessionId++
        mainHandler.removeCallbacks(timeoutRunnable)
        mainHandler.removeCallbacks(idleCheckRunnable)
        mainHandler.removeCallbacks(stopWatchdogRunnable)
        unmuteBeep()
        speechRecognizer?.cancel()
        speechRecognizer?.destroy()
        speechRecognizer = null
        activeListener = null

        val finalText = transcript.finish()
        logHeard("finishSession", finalText)
        if (finalText.isNotEmpty()) {
            val callback = rawResultCallback
            if (callback != null) {
                _state.value = VoiceInputState.Processing
                callback(finalText)
            } else {
                showPreviewFallback(finalText, clarification = clarification)
            }
        } else if (emptyMessage != null) {
            _state.value = VoiceInputState.Error(emptyMessage)
        } else {
            _state.value = VoiceInputState.Idle
        }
    }

    private fun buildSpeechIntent(): Intent {
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            // Set silence thresholds very high so Android never triggers end-of-speech
            // before our own idle timeout. The app controls when to stop via tap-to-stop
            // or the 60-second idle check.
            // These must be Int, not Long: Google's recognizer reads them with getInt(),
            // so a Long is silently dropped and its short default applies instead.
            // Some engines cap or ignore them anyway; the segment restart covers that.
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, SILENCE_LENGTH_MS)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, SILENCE_LENGTH_MS)
        }
    }

    private val audioManager by lazy {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }

    /**
     * Streams that different OEMs route the recognizer start/stop chime through.
     * Muting only STREAM_MUSIC is not enough on most devices.
     */
    private val beepStreams = intArrayOf(
        AudioManager.STREAM_MUSIC,
        AudioManager.STREAM_NOTIFICATION,
        AudioManager.STREAM_SYSTEM,
        AudioManager.STREAM_ALARM,
        AudioManager.STREAM_RING,
        AudioManager.STREAM_DTMF
    )
    private var beepMuted = false

    /** Mute every stream the chime might play on. Idempotent. */
    private fun muteBeep() {
        if (beepMuted) return
        beepMuted = true
        for (stream in beepStreams) {
            try {
                audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, 0)
            } catch (_: Exception) { /* best-effort */ }
        }
    }

    private fun unmuteBeep() {
        if (!beepMuted) return
        beepMuted = false
        for (stream in beepStreams) {
            try {
                audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, 0)
            } catch (_: Exception) { /* best-effort */ }
        }
    }

    private fun restartRecognizer() {
        // The 120 s cap ([timeoutRunnable]) is posted once, in startListening(), and is not
        // touched here: restarting a segment must not give the session more time.
        // Keep streams muted across the restart — the session is still active,
        // so any early unmute lets the next segment-end chime play and the user
        // perceives it as being cut off. Unmute only when listening truly ends
        // (stopListening / cancel / finishSession / destroy).
        muteBeep()
        val listener = activeListener ?: return
        // Destroy the old recognizer before creating the new one. Creating first and
        // destroying after makes Google's recognizer disconnect the new session with
        // ERROR_SERVER_DISCONNECTED (11), which used to end listening mid-thought.
        speechRecognizer?.destroy()
        readySinceStart = false
        val newRecognizer = SpeechRecognizer.createSpeechRecognizer(context)
        newRecognizer.setRecognitionListener(listener)
        speechRecognizer = newRecognizer
        newRecognizer.startListening(buildSpeechIntent())
    }

    /**
     * Restart after a recoverable error, after a short pause so the failed recognition
     * service has finished shutting down. Skipped if the session was cancelled or the
     * user tapped stop in the meantime.
     */
    private fun restartRecognizerAfterError() {
        val capturedSessionId = sessionId
        speechRecognizer?.destroy()
        speechRecognizer = null
        mainHandler.postDelayed({
            if (sessionId == capturedSessionId && !userRequestedStop && activeListener != null) {
                restartRecognizer()
            }
        }, ERROR_RESTART_DELAY_MS)
    }

    fun startListening() {
        if (_state.value is VoiceInputState.Listening || _state.value is VoiceInputState.Processing) {
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            _state.value = VoiceInputState.Error("Speech recognition not available")
            return
        }

        val capturedSessionId = ++sessionId
        // Show Listening straight away. Waiting for onReadyForSpeech left the screen
        // unchanged for up to a second, and a second click in that gap started over
        // instead of stopping.
        _state.value = VoiceInputState.Listening(amplitudeLevel = 0f, partialText = null)
        mainHandler.post {
            // Bail out if cancel() was called between startListening() and this post executing.
            if (sessionId != capturedSessionId) return@post
            // Initialize state on the main thread so listener callbacks
            // reading these fields are always on the same thread.
            userRequestedStop = false
            transcript.clear()
            failedStartsInARow = 0
            readySinceStart = false
            lastSpeechTimestamp = System.currentTimeMillis()
            mainHandler.removeCallbacks(timeoutRunnable)
            mainHandler.removeCallbacks(idleCheckRunnable)
            mainHandler.removeCallbacks(stopWatchdogRunnable)

            // Mute the music stream to suppress Android's recognizer start chime
            muteBeep()

            speechRecognizer?.destroy()
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context)

            var currentAmplitude = 0f

            activeListener = object : RecognitionListener {
                /** True for a callback from a session that has already ended or been replaced. */
                private fun stale() = sessionId != capturedSessionId

                override fun onReadyForSpeech(params: Bundle?) {
                    if (stale()) return
                    readySinceStart = true
                    failedStartsInARow = 0
                    currentAmplitude = 0f
                    if (userRequestedStop) return
                    _state.value = VoiceInputState.Listening(amplitudeLevel = 0f, partialText = heardSoFar())
                }

                override fun onBeginningOfSpeech() {
                    if (stale()) return
                    // Speech starting again inside one recognizer session means the words
                    // before it are a finished segment, not a draft to be overwritten.
                    transcript.onSpeechStart()
                    Log.d(TAG, "onBeginningOfSpeech")
                }

                override fun onRmsChanged(rmsdB: Float) {
                    if (stale() || userRequestedStop) return
                    // Normalize RMS to 0-1 range (typical RMS range is -2 to 10).
                    val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    currentAmplitude = normalized
                    // Track speech activity for idle timeout
                    if (normalized > IDLE_RMS_THRESHOLD) {
                        lastSpeechTimestamp = System.currentTimeMillis()
                    }
                    _state.value = VoiceInputState.Listening(
                        amplitudeLevel = currentAmplitude,
                        partialText = heardSoFar()
                    )
                }

                override fun onBufferReceived(buffer: ByteArray?) {}

                // Nothing to do: before a stop the restart in onResults carries on, and
                // after a stop stopListening() has already shown Processing.
                override fun onEndOfSpeech() {}

                override fun onError(error: Int) {
                    if (stale()) return
                    // Recoverable errors should NOT end the session. The user
                    // hates being cut off mid-thought. Keep the recognizer
                    // alive by restarting; only the 60s idle check or an
                    // explicit stop should ever terminate listening.
                    val recoverable = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                        SpeechRecognizer.ERROR_SERVER,
                        SpeechRecognizer.ERROR_CLIENT,
                        SpeechRecognizer.ERROR_AUDIO,
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                        // API 31 constants; compile-time ints, so safe to reference on older devices.
                        SpeechRecognizer.ERROR_TOO_MANY_REQUESTS,
                        SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> true
                        else -> false
                    }
                    // The segment died before onResults, so its partial text is the only
                    // record of what was just said. Keep it.
                    transcript.endRecognizerSession()
                    Log.d(TAG, "onError $error")
                    if (!readySinceStart) failedStartsInARow++

                    if (recoverable && !userRequestedStop && failedStartsInARow < MAX_FAILED_STARTS) {
                        // A recognizer that keeps failing is still bounded: with no speech
                        // coming through, the 60 s idle check ends the session.
                        restartRecognizerAfterError()
                        return
                    }

                    val message = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that"
                        SpeechRecognizer.ERROR_NETWORK -> "Network error (code 2)"
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network timeout (code 1)"
                        SpeechRecognizer.ERROR_AUDIO -> "Audio error (code 3)"
                        SpeechRecognizer.ERROR_SERVER -> "Server error (code 4)"
                        SpeechRecognizer.ERROR_CLIENT -> "Client error (code 5)"
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected (code 6)"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Mic permission denied (code 9)"
                        else -> "Voice input failed (code $error)"
                    }
                    finishSession(emptyMessage = message, clarification = message)
                }

                override fun onResults(results: Bundle?) {
                    if (stale()) return
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val text = matches?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }

                    // The final result confirms the segment being spoken. It must not wipe
                    // out earlier segments of the same recognizer session, and if the
                    // engine sent an empty final the partial is the best there is.
                    logHeard("onResults", text)
                    transcript.onFinal(text)
                    if (userRequestedStop) {
                        finishSession(emptyMessage = "Didn't catch that")
                    } else {
                        // Not stopped yet. Restart recognizer to keep listening.
                        // If we got text OR already have accumulation, keep going.
                        // If both are empty, restart anyway (keep waiting for speech)
                        // rather than erroring — the idle timeout will handle true silence.
                        _state.value = VoiceInputState.Listening(
                            amplitudeLevel = 0f,
                            partialText = heardSoFar()
                        )
                        restartRecognizer()
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    if (stale()) return
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                    // An empty partial does not erase words already heard in this segment.
                    if (partial != null) {
                        // Google marks the last partial of a segment with this extra.
                        val segmentFinal = partialResults?.getBoolean(EXTRA_FINAL_RESULT, false) == true
                        logHeard("onPartialResults", partial, "segmentFinal=$segmentFinal")
                        transcript.onPartial(partial, segmentFinal)
                        // Track speech activity for idle timeout
                        lastSpeechTimestamp = System.currentTimeMillis()
                    }
                    if (userRequestedStop) return
                    _state.value = VoiceInputState.Listening(
                        amplitudeLevel = currentAmplitude,
                        partialText = heardSoFar()
                    )
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            }

            speechRecognizer?.setRecognitionListener(activeListener)
            speechRecognizer?.startListening(buildSpeechIntent())
            // One timer for the whole session, started here and never re-armed.
            mainHandler.postDelayed(timeoutRunnable, LISTENING_TIMEOUT_MS)
            // Start idle check polling
            mainHandler.postDelayed(idleCheckRunnable, IDLE_CHECK_INTERVAL_MS)
        }
    }

    /**
     * The user is done talking. Shows Processing at once and asks the recognizer for its
     * final result. If the recognizer is between segments, or does not answer within
     * [STOP_RESULT_TIMEOUT_MS], the words heard so far are used instead, so a stop can
     * never leave the overlay stuck on Listening.
     */
    fun stopListening() {
        if (_state.value !is VoiceInputState.Listening) return
        userRequestedStop = true
        unmuteBeep()
        mainHandler.removeCallbacks(idleCheckRunnable)
        mainHandler.removeCallbacks(timeoutRunnable)
        _state.value = VoiceInputState.Processing
        val recognizer = speechRecognizer
        if (recognizer == null || !readySinceStart) {
            // No live segment to wait for (restart gap, or the recognizer never got ready).
            // Posted so a stop that lands before startListening's own post still runs after it.
            val capturedSessionId = sessionId
            mainHandler.post {
                if (sessionId == capturedSessionId) finishSession(emptyMessage = "Didn't catch that")
            }
            return
        }
        recognizer.stopListening()
        mainHandler.postDelayed(stopWatchdogRunnable, STOP_RESULT_TIMEOUT_MS)
    }

    /**
     * Full teardown of the current listening session. Invalidates a pending
     * [startListening] post (via [sessionId]), removes both timeout callbacks, unmutes
     * the beep streams, cancels and destroys the recognizer, clears the listener and
     * flips to Idle. The buffered transcript is discarded and [rawResultCallback] never
     * fires. Use this on every teardown path; compare [resetToIdle].
     */
    fun cancel() {
        sessionId++  // invalidate any pending mainHandler.post from startListening()
        mainHandler.removeCallbacks(timeoutRunnable)
        mainHandler.removeCallbacks(idleCheckRunnable)
        mainHandler.removeCallbacks(stopWatchdogRunnable)
        unmuteBeep()
        speechRecognizer?.cancel()
        speechRecognizer?.destroy()
        speechRecognizer = null
        activeListener = null
        transcript.clear()
        _state.value = VoiceInputState.Idle
    }

    /**
     * Only flips the state to Idle and leaves the recognizer alive. For the day-organizer
     * adjustment hand-off, where the recognizer has already produced its text; anywhere
     * else use [cancel].
     */
    fun resetToIdle() {
        _state.value = VoiceInputState.Idle
    }

    fun showPreview(response: ParsedVoiceResponse) {
        _state.value = VoiceInputState.Preview(response = response)
    }

    /**
     * Switches the draft's "New list: …" offer on or off. Does nothing unless a draft with a
     * visible offer is showing.
     */
    fun toggleNewListOffer() {
        val preview = _state.value as? VoiceInputState.Preview ?: return
        val toggled = preview.response.withNewListOfferToggled()
        if (toggled != preview.response) _state.value = VoiceInputState.Preview(response = toggled)
    }

    /**
     * Switches a purchase draft between the Purchases list and an ordinary task in the default
     * list. Does nothing unless a draft holding a purchase is showing.
     */
    fun togglePurchaseDestination() {
        val preview = _state.value as? VoiceInputState.Preview ?: return
        val toggled = preview.response.withPurchaseToggled()
        if (toggled != preview.response) _state.value = VoiceInputState.Preview(response = toggled)
    }

    /**
     * Puts the titles typed on the phone's draft sheet into the draft, keyed by task index.
     * Does nothing unless a draft is showing.
     */
    fun editTaskTitles(edits: Map<Int, String>) {
        val preview = _state.value as? VoiceInputState.Preview ?: return
        val edited = preview.response.withEditedTitles(edits)
        if (edited != preview.response) _state.value = VoiceInputState.Preview(response = edited)
    }

    fun showPreviewFallback(rawText: String, clarification: String? = null) {
        showPreview(
            ParsedVoiceResponse(
                intent = VoiceIntent.ADD,
                tasks = listOf(
                    ParsedVoiceTaskItem(
                        title = rawText,
                        dueDate = null,
                        preferredTime = null,
                        targetListId = null,
                        newListName = null,
                        parentTaskId = null,
                        confidence = 0f,
                        duplicateOf = null
                    )
                ),
                clarification = clarification,
                rawTranscript = rawText
            )
        )
    }

    fun setError(message: String) {
        _state.value = VoiceInputState.Error(message)
    }

    fun setRetryableError(message: String) {
        _state.value = VoiceInputState.Error(message, canRetry = true)
    }

    /** Shows the Processing overlay while a confirmed command is being saved. */
    fun setProcessing() {
        _state.value = VoiceInputState.Processing
    }

    fun destroy() {
        sessionId++
        mainHandler.removeCallbacks(timeoutRunnable)
        mainHandler.removeCallbacks(idleCheckRunnable)
        mainHandler.removeCallbacks(stopWatchdogRunnable)
        unmuteBeep()
        speechRecognizer?.destroy()
        speechRecognizer = null
        activeListener = null
    }
}
