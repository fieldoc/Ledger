package com.example.todowallapp.voice

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.example.todowallapp.capture.repository.ParsedVoiceResponse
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
    private val accumulatedText = StringBuilder()

    // Named listener field so restartRecognizer() can re-attach it
    private var activeListener: RecognitionListener? = null

    // Incremented by cancel() to invalidate any pending mainHandler.post from startListening().
    // The deferred post captures this value at call time and aborts if it has changed.
    private var sessionId = 0

    // Idle timeout: if no speech detected for 60s, auto-stop
    private var lastSpeechTimestamp = 0L

    private companion object {
        const val LISTENING_TIMEOUT_MS = 120_000L
        const val IDLE_TIMEOUT_MS = 60_000L
        const val IDLE_CHECK_INTERVAL_MS = 5_000L
        const val IDLE_RMS_THRESHOLD = 0.05f
        const val SILENCE_LENGTH_MS = 59_000
        // Pause before restarting after a recognizer error, so the old recognition
        // service has finished tearing down and the new one doesn't hit it mid-shutdown.
        const val ERROR_RESTART_DELAY_MS = 250L
    }

    private val timeoutRunnable = Runnable {
        speechRecognizer?.cancel()
        speechRecognizer?.destroy()
        speechRecognizer = null
        _state.value = VoiceInputState.Error("Listening timed out")
    }

    private val idleCheckRunnable = object : Runnable {
        override fun run() {
            val elapsed = System.currentTimeMillis() - lastSpeechTimestamp
            if (elapsed >= IDLE_TIMEOUT_MS) {
                // Idle timeout fired
                deliverAccumulatedText()
            } else {
                // Schedule next check
                mainHandler.postDelayed(this, IDLE_CHECK_INTERVAL_MS)
            }
        }
    }

    /**
     * Delivers accumulated text as a final result, or silently cancels if nothing
     * was captured. Used by both idle timeout and explicit stop paths.
     */
    private fun deliverAccumulatedText() {
        mainHandler.removeCallbacks(timeoutRunnable)
        mainHandler.removeCallbacks(idleCheckRunnable)
        unmuteBeep()
        speechRecognizer?.cancel()
        speechRecognizer?.destroy()
        speechRecognizer = null

        val finalText = accumulatedText.toString().trim()
        if (finalText.isNotEmpty()) {
            val callback = rawResultCallback
            if (callback != null) {
                _state.value = VoiceInputState.Processing
                callback(finalText)
            } else {
                showPreviewFallback(finalText)
            }
        } else {
            // Nothing captured — silently return to idle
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
        mainHandler.removeCallbacks(timeoutRunnable)
        // Keep streams muted across the restart — the session is still active,
        // so any early unmute lets the next segment-end chime play and the user
        // perceives it as being cut off. Unmute only when listening truly ends
        // (stopListening / cancel / deliverAccumulatedText / destroy).
        muteBeep()
        val listener = activeListener ?: return
        // Destroy the old recognizer before creating the new one. Creating first and
        // destroying after makes Google's recognizer disconnect the new session with
        // ERROR_SERVER_DISCONNECTED (11), which used to end listening mid-thought.
        speechRecognizer?.destroy()
        val newRecognizer = SpeechRecognizer.createSpeechRecognizer(context)
        newRecognizer.setRecognitionListener(listener)
        speechRecognizer = newRecognizer
        newRecognizer.startListening(buildSpeechIntent())
        mainHandler.postDelayed(timeoutRunnable, LISTENING_TIMEOUT_MS)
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
        mainHandler.post {
            // Bail out if cancel() was called between startListening() and this post executing.
            if (sessionId != capturedSessionId) return@post
            // Initialize state on the main thread so listener callbacks
            // reading these fields are always on the same thread.
            userRequestedStop = false
            accumulatedText.clear()
            lastSpeechTimestamp = System.currentTimeMillis()

            // Mute the music stream to suppress Android's recognizer start chime
            muteBeep()

            speechRecognizer?.destroy()
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context)

            var currentAmplitude = 0f
            var latestPartial: String? = null

            // Clear any previous listener before creating a new one
            activeListener = null

            activeListener = object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    currentAmplitude = 0f
                    latestPartial = null
                    _state.value = VoiceInputState.Listening(amplitudeLevel = 0f, partialText = null)
                }

                override fun onBeginningOfSpeech() {}

                override fun onRmsChanged(rmsdB: Float) {
                    // Normalize RMS to 0-1 range (typical RMS range is -2 to 10).
                    val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    currentAmplitude = normalized
                    // Track speech activity for idle timeout
                    if (normalized > IDLE_RMS_THRESHOLD) {
                        lastSpeechTimestamp = System.currentTimeMillis()
                    }
                    _state.value = VoiceInputState.Listening(
                        amplitudeLevel = currentAmplitude,
                        partialText = latestPartial
                    )
                }

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    // Always stay in Listening unless user tapped stop —
                    // the restart in onResults will seamlessly continue.
                    if (!userRequestedStop) {
                        return
                    }
                    _state.value = VoiceInputState.Processing
                }

                override fun onError(error: Int) {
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
                    if (recoverable && !userRequestedStop) {
                        // A recognizer that keeps failing is still bounded: with no speech
                        // coming through, the 60 s idle check ends the session.
                        restartRecognizerAfterError()
                        return
                    }

                    mainHandler.removeCallbacks(timeoutRunnable)
                    mainHandler.removeCallbacks(idleCheckRunnable)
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
                    speechRecognizer?.destroy()
                    speechRecognizer = null

                    if (accumulatedText.isNotEmpty()) {
                        unmuteBeep()
                        val finalText = accumulatedText.toString().trim()
                        val callback = rawResultCallback
                        if (callback != null) {
                            _state.value = VoiceInputState.Processing
                            callback(finalText)
                        } else {
                            showPreviewFallback(finalText, clarification = message)
                        }
                        return
                    }

                    unmuteBeep()
                    _state.value = VoiceInputState.Error(message)
                }

                override fun onResults(results: Bundle?) {
                    mainHandler.removeCallbacks(timeoutRunnable)
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val text = matches?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }

                    // Buffer this segment's text
                    if (text != null) {
                        if (accumulatedText.isNotEmpty()) accumulatedText.append(" ")
                        accumulatedText.append(text)
                    }
                    if (userRequestedStop) {
                        // Deliver final accumulated result
                        mainHandler.removeCallbacks(idleCheckRunnable)
                        val finalText = accumulatedText.toString().trim()
                        if (finalText.isNotEmpty()) {
                            val callback = rawResultCallback
                            if (callback != null) {
                                _state.value = VoiceInputState.Processing
                                callback(finalText)
                            } else {
                                showPreviewFallback(finalText)
                            }
                        } else {
                            _state.value = VoiceInputState.Error("Didn't catch that")
                        }
                    } else {
                        // Not stopped yet. Restart recognizer to keep listening.
                        // If we got text OR already have accumulation, keep going.
                        // If both are empty, restart anyway (keep waiting for speech)
                        // rather than erroring — the idle timeout will handle true silence.
                        _state.value = VoiceInputState.Listening(
                            amplitudeLevel = 0f,
                            partialText = accumulatedText.toString().ifEmpty { null }
                        )
                        restartRecognizer()
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                    latestPartial = partial
                    // Track speech activity for idle timeout
                    if (partial != null) {
                        lastSpeechTimestamp = System.currentTimeMillis()
                    }
                    _state.value = VoiceInputState.Listening(
                        amplitudeLevel = currentAmplitude,
                        partialText = latestPartial
                    )
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            }

            speechRecognizer?.setRecognitionListener(activeListener)
            speechRecognizer?.startListening(buildSpeechIntent())
            mainHandler.postDelayed(timeoutRunnable, LISTENING_TIMEOUT_MS)
            // Start idle check polling
            mainHandler.postDelayed(idleCheckRunnable, IDLE_CHECK_INTERVAL_MS)
        }
    }

    fun stopListening() {
        userRequestedStop = true
        unmuteBeep()
        mainHandler.removeCallbacks(idleCheckRunnable)
        speechRecognizer?.stopListening()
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
        unmuteBeep()
        speechRecognizer?.cancel()
        speechRecognizer?.destroy()
        speechRecognizer = null
        activeListener = null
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

    fun destroy() {
        mainHandler.removeCallbacks(timeoutRunnable)
        mainHandler.removeCallbacks(idleCheckRunnable)
        unmuteBeep()
        speechRecognizer?.destroy()
        speechRecognizer = null
        activeListener = null
    }
}
