# Voice & AI Capture Pipeline

Load when touching `voice/`, `capture/`, `ClaudeCaptureRepository`, `VoiceParsingCoordinator`, `CaptureCommitOrchestrator`, or any voice overlay UI.

## Pipeline

`SpeechRecognizer` (continuous, with segment restart) → accumulated transcript text → text-only Claude call (`parseVoiceInputV2` with V2 prompt) parses NL into structured intent + slots, fills `rawTranscript` → `ListRouting` picks target list → draft preview → encoder click (or screen tap during the touch-fallback period) commits via `CaptureCommitOrchestrator` → Google Tasks API write.

Trigger: header voice button (encoder navigates to it, click starts; click again stops). On the wall, tapping the dimmed Listening overlay also stops capture (added 2026-04-26 while the encoder was unwired). Phone uses a Stop pill in `PhoneVoiceBottomSheet`. Flow: full-screen dim + amplitude waveform → "Processing…" → draft card → confirm/cancel.

**Why SpeechRecognizer (not MediaRecorder):** stays text-first, so Claude receives a small string instead of a base64 m4a blob — cheaper and faster for the common case. The trade-off is OEM "finished listening" chimes mid-sentence; mitigated by muting all chime-carrying streams across segment restarts (see Components below).

## Model fallback chain

`ClaudeCaptureRepository` runs voice parses through `withVoiceModelFallback`:

1. Try the primary `claude-haiku-5-5`, with thinking off and effort low.
2. If the per-call retry loop exhausts on `ClaudeError.Overloaded` (429, 500, 503 or 529), retry once against `claude-sonnet-5-5` with `thinking: {type: "between_tools"}` and effort low. Sonnet 5.5 rejects `thinking: disabled` with a 400, and `between_tools` takes no other field.
3. If the fallback also fails, the **primary** error is rethrown — its message is more recognizable to the user.

Other `ClaudeError` subtypes (`BadApiKey`, `BadResponse`, `NoNetwork`, `Unknown`) propagate immediately without trying the fallback — switching models won't fix them.

Model identifiers live as `internal const val` in `ClaudeModels.kt` (`CLAUDE_MODEL_PRIMARY`, `CLAUDE_MODEL_FALLBACK`), so `ClaudeRequestConfig.model` can default to the primary.

## How a Claude call is made

One plain `HttpURLConnection` POST to `https://api.anthropic.com/v1/messages` (`HttpClaudeApiClient`), with headers `x-api-key`, `anthropic-version: 2026-10-21` and `content-type`. No SDK. `buildClaudeRequestBody` and `extractClaudeText` in `ClaudeRequests.kt` build the request and read the reply. Never send `temperature`, `top_p` or `top_k`: this API version answers them with a 400.

| Call | Thinking | Effort | `max_tokens` | Read timeout |
|---|---|---|---|---|
| Voice parse, reschedule retry | disabled | low | 4000 | 35 s |
| Photo capture | disabled | low | 8000 | 60 s |
| Day plan and adjustments | adaptive | low | 8000 | 90 s (the coordinator gives up at 60 s and closes the request) |
| Web lookup for day planning (not called today) | disabled | low | 4000 | 60 s |

- Structured replies use `output_config.format = {type: "json_schema", schema}`. The three schemas are in `ClaudeCaptureRepository`, and every object in them sets `additionalProperties: false`. Claude rejects recursive schemas and numeric or length limits, so photo capture nests subtasks exactly two levels deep. The first call with a new schema is slow while Claude compiles it.
- The system prompt goes in the top-level `system` field. Multi-turn day plan adjustments use the roles `user` and `assistant`.
- Only day plan calls (the first plan, the answer to its question and each adjustment) send top-level `cache_control: {type: "ephemeral"}`, set by `ClaudeCallSettings.promptCaching`. Voice and photo calls never do.
- A photo is an `image` content block (base64 JPEG) placed before the text.
- The reply text is every `text` block joined together; `thinking` blocks are skipped. Any `stop_reason` other than `end_turn` (notably `max_tokens` and `refusal`) throws `ClaudeError.BadResponse`. Haiku 5.5 has no server-side refusal fallback.
- The web lookup (`fetchGroundingContext`) uses Claude's server-side web search tool, type `web_search_20260318` with `max_uses: 2`, in a single request. It returns plain text and fails silently to null. **Nothing calls it today** (only `ClaudeLiveTest` does): neither planner sets the coordinator's `groundingContextProvider`, so plans use no web information. The wall's "Web lookup" settings switch was removed for that reason; the saved `gemini_grounding_enabled` value and `setGroundingEnabled` stay in `WallSettingsRepository`.
- `ClaudeLiveTest` (unit tests folder) makes one real call of each kind. It is skipped unless `TODOWALL_LIVE_TEST=1` and `TODOWALL_CLAUDE_KEY` are set in the environment.

## Error categorization

`HttpClaudeApiClient` throws subclasses of the sealed `ClaudeError`:

| Subclass | HTTP / cause | User-facing message |
|---|---|---|
| `Overloaded(httpCode)` | 429, 500, 503, 529 | "Claude's busy — try again in a minute" |
| `BadApiKey` | 401, 403 | "Claude API key looks wrong — check Settings" |
| `NoNetwork` | IOException, timeout | "No connection — check the wall is online" (the phone says "check your connection") |
| `BadResponse` | 400, 413, malformed JSON, or a reply that stopped on `max_tokens` or `refusal` | "Claude sent something unexpected — try again" |
| `Unknown` | anything else | "Couldn't reach Claude — try again" |

The retry loop in `HttpClaudeApiClient.sendMessage` retries `Overloaded`, `NoNetwork`, and `Unknown`; `BadApiKey` and `BadResponse` propagate after the first attempt.

`VoiceParsingCoordinator.errorToMessage` maps the typed error to the user-facing string above and calls `voiceCaptureManager.setRetryableError(msg)`, which sets `VoiceInputState.Error(message, canRetry = true)`.

## Retry-without-rerecord

`VoiceParsingCoordinator` stashes `lastTranscript` on entry to `handleRawTranscription` and clears it on success / `destroy` / empty-input. `clearMetadata()` deliberately does NOT clear `lastTranscript` (different lifecycle — must survive parse failures so `retryLastParse()` can replay them). `retryLastParse()` shows Processing at once, and both `dismissVoiceError` functions cancel the parse, so a Dismiss during a retry leaves no draft to appear later. The wall Error overlay renders Retry + Dismiss rows (focus-toggle pattern matching Preview); the phone's Retry pill switches between "retry parse" (when canRetry) and "re-record" (Idle state) at runtime.

`onFailure` of the parse `Result.fold` rethrows `CancellationException` first (structured-concurrency cooperation) before mapping any other error into a retryable preview state.

## Components

- **`VoiceCaptureManager`** (`voice/`) wraps Android `SpeechRecognizer` in always-continuous mode: each segment that ends with `onResults` is buffered into `accumulatedText` and the recognizer is restarted, so the user never hits a hard segment boundary. Exposes `rawResultCallback: ((String) -> Unit)?` that fires with the trimmed accumulated transcript on user-stop or idle timeout. 120 s cap on the whole listening session (`LISTENING_TIMEOUT_MS`, set once when listening starts and not restarted by a new recognizer segment), 60 s no-speech idle timeout (`IDLE_TIMEOUT_MS`, polled every 5 s). Mutes `STREAM_MUSIC`, `STREAM_NOTIFICATION`, `STREAM_SYSTEM`, `STREAM_ALARM`, `STREAM_RING`, `STREAM_DTMF` for the entire session (across segment restarts) — single-stream muting isn't enough since OEMs route the chime through different streams.
- **`VoiceParsingCoordinator`** orchestrates transcript → `parseVoiceInputV2` → route → preview. Sets `voiceCaptureManager.rawResultCallback` in `configure()`. Call `configureDayPlanningContext()` after `loadSettings()` so calendar events / weather / wake-sleep hours flow into the prompt.
- **`ClaudeCaptureRepository`** — `parseVoiceInputV2(apiKey, rawText, …)` sends a text-only V2 prompt. Default `ClaudeRequestConfig`: 20 s connect, 35 s read. `VoiceIntent` enum: `ADD / COMPLETE / RESCHEDULE / DELETE / QUERY / AMEND / DAY_PLAN`.
- **`ListRouting`** assigns parsed tasks to the correct Google Tasks list.
- **`CaptureCommitOrchestrator`** writes to Tasks API after user confirmation.
- **`PendingCaptureStore`** holds the draft awaiting confirmation.

## Gotchas

- **`cancel()` vs `resetToIdle()`**: `cancel()` invalidates the pending session (via `sessionId++`), removes both timeout callbacks, unmutes streams, cancels + destroys the `SpeechRecognizer`, clears the listener, and flips state to Idle. `resetToIdle()` only flips the state flag — leaves the recognizer alive. Use `cancel()` on every teardown path; `resetToIdle()` is only for the day-organizer adjust hand-off where the recognizer's already done.
- **Stop vs cancel semantics**: `stopListening()` shows Processing at once, sets `userRequestedStop = true` and calls `SpeechRecognizer.stopListening()`; the next `onResults` or `onError` delivers the text via `rawResultCallback`. If the recognizer is between segments, or has not answered after 3 s (`STOP_RESULT_TIMEOUT_MS`), the words heard so far are delivered instead, so a stop can never leave the overlay on Listening. `cancel()` discards the buffer and never fires the callback.
- **Every session that ends with a result goes through `finishSession()`**: stop, the idle check, the 120 s session cap (posted once in `startListening()`, never re-armed by a recognizer restart), a fatal recognizer error and five failed recognizer starts in a row. It folds the current segment's partial text into the transcript, bumps `sessionId` so nothing can deliver twice, and hands the text to the callback. Do not add another ending path beside it.
- **One recognizer session holds many segments** (Google's recognizer, Samsung S741W, December 2026): it caps the silence extras at 10 s, keeps a single session open across pauses and cuts the speech up itself. Each finished piece arrives through `onPartialResults` holding only that piece, and the final `onResults` holds only the last one. `TranscriptAccumulator` (`voice/`, unit tested) collects the pieces; never go back to "the newest partial replaces the last". A 57 s capture of ten tasks once reached Claude as its last few words.
- **Every recognizer callback is logged** under the logcat tag `VoiceCapture`. The words themselves appear only in a debuggable build; a release build logs lengths.
- **Subtasks work the same on the wall and the phone.** Both ViewModels build their ADD options through `buildVoiceAddOptions` (`capture/VoiceParentLookup.kt`), and both send Claude the same open tasks (`openVoiceCommandRefs`): top-level tasks first, then open subtasks marked as `Subtask ... of "Parent"`, so voice can complete, delete or move a subtask by its own id. A subtask id is dropped when Claude gives it as the parent of a new task (Google Tasks has one level). The day planner keeps `openVoiceTaskRefs`, which has no subtasks. The default list is the one on screen if there is one, otherwise the first list. A subtask's parent is found by `findVoiceParent`: the id Claude gave if it is an open task, otherwise a task whose title equals `sharedParentName` (ignoring case and punctuation, the chosen list first), otherwise the only task whose title contains it or is contained in it (the shorter at least four characters). If nothing matches, the parent is made once in the chosen list. A found parent's list always wins over the list chosen for the child, because Google Tasks keeps a subtask in its parent's list. A `parentTaskId` that is not one of the tasks Claude was shown is dropped when the reply is parsed. Draft cards on both modes show subtasks indented under their parent.
- **Suggested new lists.** Claude may tag tasks that share one theme no list covers (a trip, an event, a project) with `suggestedListName`, but it never decides whether a new list is offered. `decideNewListOffer` (`capture/SuggestedListOffer.kt`, unit tested) does, in `VoiceParsingCoordinator`, so the wall and the phone get the same answer. It looks only at an add, groups tasks by the name, lets a subtask follow its parent, and keeps a group only if it has at least three tasks without a clock time. A group whose name matches an existing list goes to that list with no offer, and only the biggest of the rest is offered. The draft card then shows "New list: Camping trip", on by default: a row the encoder reaches by turning and switches with a click on the wall, and a chip on the phone. Left on, those tasks get the name as `newListName` when the executor saves them, so the list is made once. Switched off, they are saved where they would have gone with no offer.
- **`day_plan` is only for asking to plan.** Both modes get the same prompt. Claude answers `day_plan` only when the user explicitly asks to plan or organize the day ("plan my day", "organize my afternoon"). A spoken list of things to do, even with clock times in it, is `add` with one task per item (`dayPlanIntent` in `ClaudePrompts.kt`). On the wall a `day_plan` reply shows a "Plan your day" draft, and a click on "Start planning" runs the planner (it needs calendar access, and says so when it is missing). On the phone a `day_plan` reply goes straight to the planner sheet with no draft to confirm.
- **Partial text is kept when a segment dies**: a segment that ends in an error or timeout never sends `onResults`, so its last partial result is appended to the transcript. Dropping it lost whole phrases.
- **Listening shows immediately**: `startListening()` sets Listening before the recognizer is ready, so a second click in that gap stops the capture instead of starting over.
- **Recoverable errors restart, don't end**: `ERROR_NO_MATCH`, `ERROR_SPEECH_TIMEOUT`, `ERROR_NETWORK`, `ERROR_NETWORK_TIMEOUT`, `ERROR_SERVER`, `ERROR_CLIENT`, `ERROR_AUDIO`, `ERROR_RECOGNIZER_BUSY`, `ERROR_TOO_MANY_REQUESTS` (10) and `ERROR_SERVER_DISCONNECTED` (11) all restart the recognizer (still muted) after a 250 ms pause, unless the user already requested stop. Only an explicit stop, the 60 s idle check, or the 120 s session cap should ever terminate listening.
- **Restart order matters**: `restartRecognizer()` destroys the old `SpeechRecognizer` before creating the new one. Creating first made Google's recognizer (Samsung S741W, December 2026) fail the new session with error 11, which ended listening a few seconds after the last word.
- **Silence extras must be `Int`**: Google's recognizer reads `EXTRA_SPEECH_INPUT_*_SILENCE_LENGTH_MILLIS` with `getInt()`. A `Long` is dropped with a logcat warning ("expected Integer but value was a java.lang.Long") and its short default applies.
- **On the phone, leaving the app ends listening.** `PhoneModeContent` watches the activity's stop event and calls `cancelListeningWhenAppStops()`, which cancels a Listening session (so the streams unmute) and hands the recognizer back to the voice parser.
- **Mute persists across restarts**: `restartRecognizer()` deliberately keeps streams muted between segments. Unmuting in the gap lets the next segment-end chime play, which the user perceives as being cut off mid-thought. Streams unmute only on `stopListening` / `cancel` / `finishSession` / `destroy`.
- **Day organizer adjustment** swaps `rawResultCallback` temporarily (see `TaskWallViewModel.startDayPlannerVoiceAdjust`): captures the original callback, installs one that restores the original, calls `resetToIdle()`, and forwards `rawText` to `dayOrganizerCoordinator.adjustPlan(text)`. No second Claude call for transcription — `SpeechRecognizer` already produced text.
- **Reschedule retry**: arms `rescheduleRetryContext`, then on next transcript `VoiceParsingCoordinator` calls `parseRescheduleRetry` (text-only Claude call) instead of `parseVoiceInputV2`. Context is consumed on first use — one retry only.
- **`VoiceIntentRouter.kt` was deleted 2026-04-12** — Claude classifies all intents including `DAY_PLAN`. Do not reintroduce the router.
- **An empty transcript is an error, not a draft.** If a stop or the end of the session hears nothing, `VoiceCaptureManager` shows the Error state "Didn't catch that" (not retryable, because there is no transcript to replay). A silent 60 s idle ends the session quietly back to Idle. `showPreviewFallback` (a one-task draft holding the raw words) is used only in two cases: no Claude API key is saved (the draft says "No Claude API key — add one in Settings for smart parsing"), and a session that ends with no `rawResultCallback` set. Claude parse failure (any `ClaudeError` subtype) now produces a retryable Error UI via `setRetryableError` — see Error categorization above.
- **A parse is given up on after 60 s** (`PARSE_TIMEOUT_MS`) with a retryable error ("That took too long — try again"). The wall's voice Processing card has no Cancel row, and the retry loop plus the fallback model could otherwise run for minutes.
- **Confirm leaves Preview before saving** (`setProcessing()`), so a second click cannot run the command twice. Every branch of `confirmVoiceTasks` must then end in Idle, Error or a new Preview.
- **After a wall add, one line says where things went**, such as "Added 2 to Errands, 1 to calendar" (`VoiceAddSummary` and `voiceAddMessage` in `VoiceCommandExecutor.kt`, shown as the wall's transient message). It counts only what was really created, and shortens to "Added 5 across 4 places" past three places. The phone does not show it.
- **A save that saved nothing is never reported as done**: `VoiceCommandExecutor.add` returns `NothingToDo` when no task was created, and `Failed.unsaved` carries the tasks that failed so the ViewModels put only those back on the draft card for a retry.
- **A spoken clock time makes a calendar event.** Claude returns it in `startTime` ("HH:mm") and keeps it out of the title. `VoiceCommandExecutor.add` saves such an item as a one-hour event and puts it in no task list. The event goes to `VoiceAddOptions.calendarId`: the calendar the wall is set to show, or the primary calendar on the phone (no id). The wall's draft card says "saved as a task with the time in the title" instead of "calendar" when access is off. When the account has not granted calendar access (`VoiceAddOptions.calendarAvailable` false) it is saved as a task with the time on the end of the title, and the phone's draft sheet offers "Allow calendar access". Items with no clock time stay tasks; nothing is given an invented time. AMEND always saves a task.
- **Reschedule is shared.** Both modes move a task through `VoiceCommandExecutor.reschedule` (one `updateTaskDueDate` call) and show `voiceRescheduleMessage` ("Moved to Fri Dec 18"). The phone shows the new day on the draft and a snackbar after; only the wall auto-confirms a high-confidence move and offers the low-confidence Retry card.
- **"Book the ferry for Friday" is due today.** After a verb of arranging, the day belongs to the trip, so it stays in the title and the due date comes from the rest of the sentence.
- Up to 150 open tasks (`MAX_VOICE_TASK_REFS`), top-level ones first and subtasks in the room left, go to Claude; a task left out cannot be completed, deleted or moved by voice.
- Double-click on a focused task opens the context menu (configurable: `DOUBLE_CLICK_WINDOW_MS`).
