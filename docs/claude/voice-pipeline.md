# Voice & AI Capture Pipeline

Load when touching `voice/`, `capture/`, `GeminiCaptureRepository`, `VoiceParsingCoordinator`, `CaptureCommitOrchestrator`, or any voice overlay UI.

## Pipeline

`SpeechRecognizer` (continuous, with segment restart) → accumulated transcript text → text-only Gemini call (`parseVoiceInputV2` with V2 prompt) parses NL into structured intent + slots, fills `rawTranscript` → `ListRouting` picks target list → draft preview → encoder click (or screen tap during the touch-fallback period) commits via `CaptureCommitOrchestrator` → Google Tasks API write.

Trigger: header voice button (encoder navigates to it, click starts; click again stops). On the wall, tapping the dimmed Listening overlay also stops capture (added 2026-04-26 while the encoder was unwired). Phone uses a Stop pill in `PhoneVoiceBottomSheet`. Flow: full-screen dim + amplitude waveform → "Processing…" → draft card → confirm/cancel.

**Why SpeechRecognizer (not MediaRecorder):** stays text-first, so Gemini receives a small string instead of a base64 m4a blob — cheaper and faster for the common case. The trade-off is OEM "finished listening" chimes mid-sentence; mitigated by muting all chime-carrying streams across segment restarts (see Components below).

## Model fallback chain

`GeminiCaptureRepository` runs voice parses through `withVoiceModelFallback`:

1. Try the primary `gemini-3.1-flash-lite-preview` (free-tier preview, 15 RPM / 500 RPD on the user's account).
2. If the per-call retry loop exhausts on `GeminiError.Overloaded` (429/500/503), retry once against the stable `gemini-2.5-flash` (5 RPM / 20 RPD).
3. If the fallback also fails, the **primary** error is rethrown — its message is more recognizable to the user.

Other `GeminiError` subtypes (`BadApiKey`, `BadResponse`, `NoNetwork`, `Unknown`) propagate immediately without trying the fallback — switching models won't fix them.

Model identifiers live as `internal const val` at file scope (`GEMINI_MODEL_PRIMARY`, `GEMINI_MODEL_FALLBACK`) so `GeminiRequestConfig.model` can default to the primary without a circular ordering dependency.

## Error categorization

`HttpGeminiApiClient` throws subclasses of the sealed `GeminiError`:

| Subclass | HTTP / cause | User-facing message |
|---|---|---|
| `Overloaded(httpCode)` | 429, 500, 503 | "Gemini's busy — try again in a minute" |
| `BadApiKey` | 401, 403 | "Gemini API key looks wrong — check Settings" |
| `NoNetwork` | IOException, timeout | "No connection — check the wall is online" |
| `BadResponse` | 400, malformed JSON | "Gemini sent something unexpected — try again" |
| `Unknown` | anything else | "Couldn't reach Gemini — try again" |

The retry loop in `HttpGeminiApiClient.generateContent` retries `Overloaded`, `NoNetwork`, and `Unknown`; `BadApiKey` and `BadResponse` propagate after the first attempt.

`VoiceParsingCoordinator.errorToMessage` maps the typed error to the user-facing string above and calls `voiceCaptureManager.setRetryableError(msg)`, which sets `VoiceInputState.Error(message, canRetry = true)`.

## Retry-without-rerecord

`VoiceParsingCoordinator` stashes `lastTranscript` on entry to `handleRawTranscription` and clears it on success / `destroy` / empty-input. `clearMetadata()` deliberately does NOT clear `lastTranscript` (different lifecycle — must survive parse failures so `retryLastParse()` can replay them). The wall Error overlay renders Retry + Dismiss rows (focus-toggle pattern matching Preview); the phone's Retry pill switches between "retry parse" (when canRetry) and "re-record" (Idle state) at runtime.

`onFailure` of the parse `Result.fold` rethrows `CancellationException` first (structured-concurrency cooperation) before mapping any other error into a retryable preview state.

## Components

- **`VoiceCaptureManager`** (`voice/`) wraps Android `SpeechRecognizer` in always-continuous mode: each segment that ends with `onResults` is buffered into `accumulatedText` and the recognizer is restarted, so the user never hits a hard segment boundary. Exposes `rawResultCallback: ((String) -> Unit)?` that fires with the trimmed accumulated transcript on user-stop or idle timeout. 120 s hard cap (`LISTENING_TIMEOUT_MS`), 60 s no-speech idle timeout (`IDLE_TIMEOUT_MS`, polled every 5 s). Mutes `STREAM_MUSIC`, `STREAM_NOTIFICATION`, `STREAM_SYSTEM`, `STREAM_ALARM`, `STREAM_RING`, `STREAM_DTMF` for the entire session (across segment restarts) — single-stream muting isn't enough since OEMs route the chime through different streams.
- **`VoiceParsingCoordinator`** orchestrates transcript → `parseVoiceInputV2` → route → preview. Sets `voiceCaptureManager.rawResultCallback` in `configure()`. Call `configureDayPlanningContext()` after `loadSettings()` so calendar events / weather / wake-sleep hours flow into the prompt.
- **`GeminiCaptureRepository`** — `parseVoiceInputV2(apiKey, rawText, …)` sends a text-only V2 prompt. Default `GeminiRequestConfig`: 20 s connect, 35 s read. `VoiceIntent` enum: `ADD / COMPLETE / RESCHEDULE / DELETE / QUERY / AMEND / DAY_PLAN`.
- **`ListRouting`** assigns parsed tasks to the correct Google Tasks list.
- **`CaptureCommitOrchestrator`** writes to Tasks API after user confirmation.
- **`PendingCaptureStore`** holds the draft awaiting confirmation.

## Gotchas

- **`cancel()` vs `resetToIdle()`**: `cancel()` invalidates the pending session (via `sessionId++`), removes both timeout callbacks, unmutes streams, cancels + destroys the `SpeechRecognizer`, clears the listener, and flips state to Idle. `resetToIdle()` only flips the state flag — leaves the recognizer alive. Use `cancel()` on every teardown path; `resetToIdle()` is only for the day-organizer adjust hand-off where the recognizer's already done.
- **Stop vs cancel semantics**: `stopListening()` sets `userRequestedStop = true` and calls `SpeechRecognizer.stopListening()`; the next `onResults` (or recoverable `onError` with non-empty buffer) delivers the accumulated text via `rawResultCallback`. `cancel()` discards the buffer and never fires the callback.
- **Recoverable errors restart, don't end**: `ERROR_NO_MATCH`, `ERROR_SPEECH_TIMEOUT`, `ERROR_NETWORK`, `ERROR_NETWORK_TIMEOUT`, `ERROR_SERVER`, `ERROR_CLIENT`, `ERROR_AUDIO` all restart the recognizer (still muted) unless the user already requested stop. Only an explicit stop, the 60 s idle check, or the 120 s hard cap should ever terminate listening.
- **Mute persists across restarts**: `restartRecognizer()` deliberately keeps streams muted between segments. Unmuting in the gap lets the next segment-end chime play, which the user perceives as being cut off mid-thought. Streams unmute only on `stopListening` / `cancel` / `deliverAccumulatedText` / `destroy`.
- **Day organizer adjustment** swaps `rawResultCallback` temporarily (see `TaskWallViewModel.startDayPlannerVoiceAdjust`): captures the original callback, installs one that restores the original, calls `resetToIdle()`, and forwards `rawText` to `dayOrganizerCoordinator.adjustPlan(text)`. No second Gemini call for transcription — `SpeechRecognizer` already produced text.
- **Reschedule retry**: arms `rescheduleRetryContext`, then on next transcript `VoiceParsingCoordinator` calls `parseRescheduleRetry` (text-only Gemini call) instead of `parseVoiceInputV2`. Context is consumed on first use — one retry only.
- **`VoiceIntentRouter.kt` was deleted 2026-04-12** — Gemini classifies all intents including `DAY_PLAN`. Do not reintroduce the router.
- Empty transcription falls back to preview via `showPreviewFallback("(couldn't transcribe audio)")` so the user can confirm/cancel the empty draft. Gemini parse failure (any `GeminiError` subtype) now produces a retryable Error UI via `setRetryableError` — see Error categorization above.
- Double-click on a focused task opens the context menu (configurable: `DOUBLE_CLICK_WINDOW_MS`).
