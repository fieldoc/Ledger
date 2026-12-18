# Findings: moment-voice

Two moments were followed end to end by reading the code: adding "buy brake cleaner tomorrow and call the dentist at 3" by voice on the phone, and the same sentence on the wall with the encoder. Nothing was run. Paths are relative to `app/src/main/java/com/example/todowallapp/`.

## MOMENT-VOICE-1: Retry on the voice error card gives no sign it is working, and a Dismiss during it lets a draft pop up later
- Failure case: If Claude is busy and he clicks Retry on the wall's error card, the card stays exactly as it was (same message, Retry still highlighted) for as long as the retry takes, instead of showing "Processing...". If he then turns to Dismiss and clicks because nothing seemed to happen, the overlay closes, and a few seconds later the draft card appears on its own with Confirm focused, so his next click saves tasks he had just dismissed. On the phone the sheet stays on "Something went wrong" with the Retry button, then flips to the draft.
- Where: capture/VoiceParsingCoordinator.kt:127-140 and 142-161 (retry starts the parse and never changes the voice state); voice/VoiceCaptureManager.kt:150 (Processing is only set on the first pass, in `finishSession`); viewmodel/TaskWallViewModel.kt:909-911 and 1142-1145; viewmodel/PhoneCaptureViewModel.kt:388-390 and 398-401; ui/screens/TaskWallScreen.kt:1116-1135.
- Promise broken: V3 and V4 (Retry works, but looks dead), and D6 in spirit (a draft appears that he did not ask for).
- Trace:
  1. A parse failure ends in `setRetryableError` (VoiceParsingCoordinator.kt:255), so the state is `Error(canRetry = true)`.
  2. Click on Retry calls `retryVoiceParse` → `retryLastParse` → `handleRawTranscription`, which launches the parse job (line 161) without calling `setProcessing()`.
  3. The state stays `Error` for the whole Claude call: three tries on Haiku with 2 s and 4 s waits, then the fallback model, up to the 60 s limit.
  4. A second click on Retry cancels and restarts the parse (line 160). A click on Dismiss calls `dismissVoiceError`, which clears metadata and flips to Idle but does not call `cancelParse()`.
  5. The parse then finishes and calls `showPreview` (line 250) with nothing on screen having asked for it. The wall resets focus to Confirm for a new draft (TaskWallScreen.kt:915-918).
- How sure: High on the code path. I did not run it.
- Fix idea: Call `voiceCaptureManager.setProcessing()` at the top of `retryLastParse`, and make both `dismissVoiceError` functions call `cancelParse()`.

## MOMENT-VOICE-2: Granting calendar access from the phone's draft sheet throws the draft away
- Failure case: If calendar access is off and he taps "Allow calendar access" on the draft sheet, then approves it on Google's screen, he comes back to the Today tab with the sheet closed and the draft gone, instead of the same draft with "Items with a time go on your calendar." He has to tap the mic and say the whole thing again.
- Where: MainActivity.kt:224-235 and 268-272; viewmodel/TaskWallViewModel.kt:437-442; viewmodel/PhoneCaptureViewModel.kt:217-229; ui/components/PhoneVoiceBottomSheet.kt:211-215; the comment at PhoneCaptureViewModel.kt:415-416 shows the grant-then-confirm path was intended to work.
- Promise broken: V11 (the phone's offer of calendar access from the draft), and very likely O6 (the day plan "carries on once granted").
- Trace:
  1. The consent result goes to `handleSignInResult`, which calls `wallViewModel.onSignedIn(account)` (MainActivity.kt:229).
  2. `onSignedIn` sets `isLoading = true` in the wall state (TaskWallViewModel.kt:439) and keeps it true through network calls until `loadTaskLists` finishes (line 506).
  3. `LaunchedEffect(wallUiState.authState, wallUiState.isLoading, selectedMode)` reruns with `sessionReady = false` and calls `phoneViewModel.setSessionReady(false)` (MainActivity.kt:268-270).
  4. `setSessionReady(false)` replaces the whole phone state with a fresh `PhoneCaptureUiState` (PhoneCaptureViewModel.kt:223-227), so `showVoiceSheet`, `showDayPlanSheet`, `dayPlanNeedsCalendar` and `taskLists` are all reset. The voice state is still Preview, but no sheet shows it.
  5. For the planner, `onCalendarAccessChanged(true)` then finds `showDayPlanSheet` false (line 558) and does not carry on with the waiting plan.
- How sure: Medium-high. The reset itself is certain. What I could not check without a device is the order of the two effects in step 5, and whether the load is ever quick enough to skip a frame with `isLoading` true (it makes several network calls, so I doubt it).
- Fix idea: Do not reset the phone state when the wall state is only reloading for an account that is already signed in; reset it on sign-out only.

## MOMENT-VOICE-3: On the phone, Cancel or a swipe during the save does not stop the save, and the late result is then lost or lands on the wrong screen
- Failure case (a): If he taps "Add all" and then Cancel while the sheet says "Thinking", the sheet goes back to "Voice capture / Start listening", but both items are saved anyway and the sheet then closes by itself. He was told it was cancelled and it was not.
- Failure case (b): If he swipes the sheet down during the save and one of the two writes fails, the unsaved item is put back on a draft that no sheet is showing. He sees nothing, and the next tap on the mic replaces it. The brake cleaner task is silently lost.
- Failure case (c): If he taps Cancel during the save and then "Start listening", the save finishing closes the sheet with `resetToIdle()`, which leaves the recognizer running with the music, notification, alarm and ring streams muted until the 60 s idle check ends it.
- Where: ui/components/PhoneVoiceBottomSheet.kt:190-192 (Cancel is offered in Processing); viewmodel/PhoneCaptureViewModel.kt:392-396 and 367-372 (neither can stop the save coroutine started at line 421); lines 425-445 (results applied whatever the sheet is doing); lines 714-718 (`closeVoiceSheet` uses `resetToIdle`, not `cancel`).
- Promise broken: V10 (failed tasks go back on the draft card, but the card is not on screen), V8 for case (c).
- Trace:
  1. `confirmVoiceTasks` sets Processing and launches the save in `viewModelScope` (lines 419-421). The job is not kept, so nothing can cancel it.
  2. Cancel calls `cancelVoiceInput`: `cancelParse()` (no parse is running) and `voiceCaptureManager.cancel()`, which only flips the state to Idle.
  3. The save carries on. `Done` calls `finishVoiceCommand` (closes the sheet, refreshes). `Failed` with unsaved tasks calls `showPreview` (line 438) even when `showVoiceSheet` is false.
  4. `showVoiceSheet()` later calls `startListening()`, which overwrites the hidden Preview.
- How sure: High for (a) and (b). Medium for (c), which needs three taps inside one save.
- Fix idea: Hide Cancel while saving (or label the state "Saving"), and when a save ends with unsaved tasks while the sheet is closed, reopen the sheet or show the Today tab's error card.

## MOMENT-VOICE-4: Listening has no overall time limit, so in a noisy room the wall can stay on "Listening" until someone clicks
- Failure case: If he clicks Voice by accident and walks away while a TV or radio is on, the wall stays on the Listening overlay, awake at full brightness with its audio streams muted, for as long as the noise lasts, instead of ending after 60 s of no speech or at the 120 s cap. When someone finally clicks, everything the recognizer heard is sent to Claude.
- Where: voice/VoiceCaptureManager.kt:222 and 238 (`restartRecognizer` removes and re-posts the 120 s timer on every restart, so it only limits one recognizer segment); lines 83 and 317-322 (any sound above 0.05 on the normalized scale, about -1.4 dB RMS, counts as speech and resets the idle clock); lines 102-113.
- Promise broken: V6.
- Trace:
  1. The idle check ends the session only when `lastSpeechTimestamp` is 60 s old (line 104).
  2. `onRmsChanged` refreshes `lastSpeechTimestamp` on any sound above the threshold, not only on recognized words (line 320).
  3. The recognizer ends a segment (`onResults`, or a recoverable `onError`) and `restartRecognizer` starts a new one and a fresh 120 s timer (lines 222, 238).
  4. Nothing counts time since `startListening()`, so neither limit is reached while there is sound.
- How sure: Medium. The code path is certain. I could not measure what RMS values the tablet's recognizer reports for room noise, so I cannot say how loud the room has to be.
- Fix idea: Post one session-long timer in `startListening()` that `restartRecognizer` does not touch, and count only partial results as speech for the idle check.

## MOMENT-VOICE-5: A long draft on the wall cannot be read with the encoder
- Failure case: If he dictates ten tasks on the wall, the draft card shows the first few and the rest are below the fold. Turning the encoder only moves between New list, Confirm and Cancel, so he cannot see the lower tasks before he clicks "Add all", instead of the list scrolling as he turns.
- Where: ui/screens/TaskWallVoiceOverlay.kt:175-179 (the task lines sit in a `verticalScroll` column that only touch can move); ui/screens/TaskWallScreen.kt:1089-1115 (rotation only changes `voicePreviewFocus`).
- Promise broken: E5 (overlay lists scroll to follow focus), and D6 in spirit, since the card exists so he can check before committing.
- Trace:
  1. The card's task column has `weight(1f, fill = false)` and its own scroll state, so Confirm and Cancel stay visible and the tasks clip.
  2. The key handler for Preview maps every direction key to `nextVoicePreviewFocus` and nothing else.
  3. No code scrolls that column from a key event.
- How sure: Medium. I could not check how many tasks fit on the 8 inch screen; with a due line under each, I would expect about five. The calendar page's draft card was not checked for the same thing.
- Fix idea: Let rotation scroll the task column first (a page per detent) before focus reaches the action rows, or auto-scroll when focus sits on Confirm.

## MOMENT-VOICE-6: A voice event always goes to the primary calendar, even when the wall is showing another one
- Failure case: If the wall's calendar page is set to a calendar other than his primary one, he says "call the dentist at 3", the card says "3:00 PM · calendar", he confirms, and the event never appears on the wall's calendar page. It is not in any task list either, so on the wall it looks as if it was dropped.
- Where: capture/VoiceCommandExecutor.kt:139-145 (no `calendarId` passed); data/repository/CalendarRepository.kt:42-48 (default is `primary`); viewmodel/TaskWallViewModel.kt:1458 (the page loads `selectedCalendarId`). The day planner on the wall does write to the selected calendar (TaskWallViewModel.kt:1120).
- Promise broken: None listed. voice-pipeline.md says "the primary calendar", so the code matches the doc; the gap is between that choice and what the wall shows.
- Trace:
  1. `add` calls `calendar.createEvent(title, start, end)` and the interface default sends it to `primary`.
  2. On Done the wall reloads the calendar range for `selectedCalendarId` (lines 971-973), which does not include the new event.
- How sure: High on the code, and it only matters if he ever selects a non-primary calendar on the wall.
- Fix idea: Add a calendar id to `VoiceAddOptions`; the wall passes `selectedCalendarId`, the phone keeps primary.

## MOMENT-VOICE-7: After a wall voice add, the refresh is skipped if a sync is already running
- Failure case: If the 5-minute sync (or the sync that follows the connection coming back) is in progress at the moment he clicks Confirm, the overlay closes and the new task does not appear until the next sync, up to 5 minutes later, instead of straight away.
- Where: viewmodel/TaskWallViewModel.kt:639 (`if (refreshMutex.isLocked) return false`), called from lines 968 and 978.
- Promise broken: None listed (the brief asks that the new task is visible after commit).
- Trace:
  1. `addTasksFromVoice` saves, then calls `refresh()`.
  2. `performRefresh` returns at once when the mutex is held.
  3. The sync that holds it may have fetched the lists before the save landed, and nothing asks for another.
  4. Voice add has no on-screen insert of its own, so the refresh is the only way the task shows.
- How sure: High on the code. The window is short (one sync every 5 minutes), so it will be rare, and it will look random when it happens.
- Fix idea: Have the post-save refresh wait for the mutex (`withLock`) instead of giving up.

## MOMENT-VOICE-8: Nothing tells him where the items went after a wall voice add
- Failure case: If Claude routes "buy brake cleaner" to a list whose folder is collapsed and the dentist item goes to the calendar page, then after his click the overlay fades and the tasks page looks the same as before. He has to open folders and switch pages to learn whether it worked, instead of seeing one line such as "Added 1 task to Garage, 1 event at 3:00 PM".
- Where: viewmodel/TaskWallViewModel.kt:966-974 (the Done branch sets no message; compare line 982 "Saved, but not grouped the way you asked" and line 1053 "Moved to ..."). The phone's Done branch is the same (viewmodel/PhoneCaptureViewModel.kt:425 and 720-723), though the phone's Today tab does show an item due within two days and today's remaining events.
- Promise broken: None listed. It goes against the app's stated purpose (a wall he can trust).
- Trace:
  1. Done calls `finishVoiceCommand()` and `refresh()` only.
  2. The list is chosen per task (VoiceCommandExecutor.kt:154-169): Claude's list wins over the open folder.
  3. Focus stays on the Voice button, and the expanded folder is unchanged.
- How sure: High on the code. Whether it bothers him is his call.
- Fix idea: Set a transient message on Done that names the list or lists and counts events.

## MOMENT-VOICE-9: The wall's draft card says "calendar" even when the item will be saved as a task
- Failure case: If the wall account has not granted calendar access, the card shows "3:00 PM · calendar" under "Call the dentist", but the confirm saves a task titled "Call the dentist 3:00 PM", instead of the card saying it will be a task.
- Where: ui/screens/TaskWallVoiceOverlay.kt:207 (the label depends only on `startTime`); viewmodel/TaskWallViewModel.kt:957-962 (`calendarAvailable = hasCalendarScope`). The phone sheet does tell the truth (ui/components/PhoneVoiceBottomSheet.kt:200-216).
- Promise broken: None listed (V11 itself holds).
- Trace: The overlay is not given `hasCalendarScope`, so it cannot tell the two cases apart.
- How sure: High.
- Fix idea: Pass calendar availability to the overlay and show "saved as a task" when it is off.

## MOMENT-VOICE-10: The voice prompt now gives a spoken list as its example of a day plan, and on the phone a day plan skips the draft
- Failure case: If Claude reads "buy brake cleaner tomorrow and call the dentist at 3" as `day_plan`, the phone closes the voice sheet and opens the planner with no draft and no way to say "just add them". Cancelling the planner throws the words away and he has to speak again. On the wall he at least gets a "Plan your day" card with Cancel.
- Where: capture/repository/ClaudePrompts.kt:303-304 (the day_plan example is "I need to exercise, have a meeting at 2, and do groceries") against lines 329-340 (a spoken list like "today I want to..." is an add); viewmodel/PhoneCaptureViewModel.kt:184-195.
- Promise broken: V14 as written. Commit 3f5890d told the phone's prompt to turn such a list into tasks; commit ff96c0f removed that when the phone got a planner, and left the two instructions side by side for both modes.
- Trace: The prompt offers both readings for the same kind of sentence, and the phone acts on `day_plan` the moment the Preview arrives.
- How sure: Low. It depends on what Claude returns, which I could not test. The contradiction in the prompt is certain.
- Fix idea: Tighten the day_plan description to requests that ask for arranging ("plan", "organize", "what should I do"), and drop the list example.

## MOMENT-VOICE-11: Leaving the phone app while it is listening keeps the phone's sound muted
- Failure case: If he taps the mic and then switches to another app, the recognizer keeps running and music, notifications, alarms and the ringer stay muted until the session ends on its own (60 s of quiet, or longer with sound around, see MOMENT-VOICE-4), instead of listening being cancelled when the app leaves the screen.
- Where: voice/VoiceCaptureManager.kt:190-209 (six streams muted for the whole session); MainActivity.kt has `onResume` only (line 125) and no stop or pause handling for voice; `PhoneModeContent` (MainActivity.kt:927-1099) has none either.
- Promise broken: V8 in spirit: every exit path in the manager unmutes, but leaving the app is not an exit path.
- Trace: Nothing observes the lifecycle for voice, so `cancel()` is never called on background; the session ends only through the manager's own timers.
- How sure: Medium. I could not check whether Android stops the recognizer for a backgrounded app on his phone, or whether muting the ring stream is refused without Do Not Disturb access (the code swallows that error).
- Fix idea: Cancel a Listening session when the activity stops.

## MOMENT-VOICE-12: voice-pipeline.md is out of date in three places (V14 settled)
- Failure case: If someone works from voice-pipeline.md, they will believe the phone never gets `day_plan`, that an empty transcript shows a draft, and that there is a 120 s hard cap. None of the three is what the code does.
- Where and verdict:
  1. V14. The code sends the same prompt in both modes and `dayPlanAvailable` no longer exists anywhere (removed in commit ff96c0f). The phone watches for a `DAY_PLAN` preview and hands it straight to the planner (viewmodel/PhoneCaptureViewModel.kt:184-195, and 490-496 as a backstop). **day-organizer.md is right; voice-pipeline.md line 84 is wrong.**
  2. V15. An empty transcript gives a non-retryable error, "Didn't catch that", not a preview (voice/VoiceCaptureManager.kt:155-156; capture/VoiceParsingCoordinator.kt:150-157). `showPreviewFallback` is now used only when there is no Claude key. The code's behaviour is the better one; voice-pipeline.md line 94 is wrong.
  3. V6. Lines 68 and 87 call 120 s a "hard cap"; line 79 calls it a "segment cap". The code makes it per segment (see MOMENT-VOICE-4).
- Promise broken: V14, V15 (docs only).
- How sure: High.
- Fix idea: Correct the three lines; decide for MOMENT-VOICE-4 whether the cap should be per session.

## Checked and fine
- Mic permission on the phone: checked before the sheet opens, and a refusal shows a toast and opens nothing (MainActivity.kt:952-967). Same on the wall (ui/screens/TaskWallScreen.kt:377-398).
- Recognizer unavailable: a non-retryable error; the phone offers Retry (listen again) and Dismiss, the wall offers "Click to dismiss" and a click closes it (voice/VoiceCaptureManager.kt:261-264; ui/components/PhoneVoiceBottomSheet.kt:225-228; ui/screens/TaskWallScreen.kt:1125-1130).
- Offline at the start: a message and no listening, in both modes (viewmodel/PhoneCaptureViewModel.kt:354-359; viewmodel/TaskWallViewModel.kt:895-898).
- V1: Haiku first, one go on Sonnet only after `Overloaded`, the primary error rethrown if that fails (capture/repository/ClaudeCaptureRepository.kt:372-383). A 529 three times then a fallback success costs about 6 s of waits and shows a normal draft. Sonnet gets `between_tools` (capture/repository/ClaudeRequests.kt:32-36).
- V2: no `temperature`, `top_p` or `top_k` anywhere in `capture/`; version `2026-10-21` (capture/repository/ClaudeModels.kt:28).
- V3 messages match the table (capture/VoiceParsingCoordinator.kt:291-302). The wall error card has Retry and Dismiss, rotation toggles them, click acts (ui/screens/TaskWallScreen.kt:1116-1135).
- V4: the transcript is kept across a failure and a timeout, and cleared on success (capture/VoiceParsingCoordinator.kt:158, 226-229, 236).
- V5: 60 s limit with a retryable error (capture/VoiceParsingCoordinator.kt:221-230, 285).
- V7: every ending with a result goes through `finishSession`, which bumps `sessionId` first (voice/VoiceCaptureManager.kt:134-160); a stop before the recognizer is ready, and a recognizer that never answers a stop, both end through it (lines 456-466).
- V8 inside the manager: stop, cancel, finishSession and destroy all unmute (voice/VoiceCaptureManager.kt:139, 451, 481, 553).
- V9: both modes leave Preview before the first API call (viewmodel/TaskWallViewModel.kt:931; viewmodel/PhoneCaptureViewModel.kt:419), and every branch ends in Idle, Error or a new Preview. The repositories return `Result` and do not throw (data/repository/GoogleTasksRepository.kt:53-58; data/repository/GoogleCalendarRepository.kt:62-67), so the wall cannot be left on Processing by an exception.
- V10: `NothingToDo` is reported as an error, never as done, and unsaved tasks come back on the card when it is showing (capture/VoiceCommandExecutor.kt:227-231; viewmodel/TaskWallViewModel.kt:975-993; viewmodel/PhoneCaptureViewModel.kt:426-445). A failed event is retried as an event, a failed task keeps its list and parent (capture/VoiceCommandExecutor.kt:147-150, 215-225).
- V11: a clock time makes a one-hour event at the spoken day or today, in the system time zone; without calendar access it is a task with the time on the title (capture/VoiceCommandExecutor.kt:138-152, 264; data/repository/GoogleCalendarRepository.kt:196-204). The phone reads calendar access at confirm time (viewmodel/PhoneCaptureViewModel.kt:416).
- V12: both modes build options through `buildVoiceAddOptions` and send `openVoiceTaskRefs` (viewmodel/TaskWallViewModel.kt:351, 957-962; viewmodel/PhoneCaptureViewModel.kt:212, 411-417).
- V13: three untimed tasks needed, on by default, one offer (capture/SuggestedListOffer.kt:18, 79-81, 95-108). On the wall the row is first in the turn order, a click toggles it, and focus stays on it after the toggle (ui/screens/TaskWallVoiceOverlay.kt:474-483; ui/screens/TaskWallScreen.kt:912-919, 1105-1109). The calendar page handles the row too (ui/screens/CalendarScreen.kt:389-409).
- V16: 150 tasks (capture/VoiceParsingCoordinator.kt:24; capture/VoiceParentLookup.kt:33-34).
- Claude key missing: the whole sentence comes back as one draft task with "No Claude API key — add one in Settings for smart parsing", and it can be saved or cancelled (capture/VoiceParsingCoordinator.kt:165-176).
- Sheet swiped down or Cancel tapped during the parse (before the draft): the parse job is cancelled and no draft appears later (viewmodel/PhoneCaptureViewModel.kt:367-372, 392-396; capture/VoiceParsingCoordinator.kt:221-225).
- App put in the background during the parse or the save: the work runs in `viewModelScope` and the result is on screen when he comes back; nothing is tied to the activity.
- Wall encoder path: a click on Voice is consumed so a bounce cannot stop the capture at once (ui/screens/TaskWallScreen.kt:1376-1378, 969-974); Listening shows before the recognizer is ready, and a click stops it (voice/VoiceCaptureManager.kt:270; ui/screens/TaskWallScreen.kt:1141-1146); Processing swallows input; the draft waits with no timeout (D6); Cancel is reachable by rotation.
- After a wall commit, focus stays on the Voice button, which is still in the focus order, so the next click starts another capture and nothing is completed by accident.
- Phone after a full save: the sheet closes, lists and today's schedule reload (viewmodel/PhoneCaptureViewModel.kt:720-723, 258-260). A task due tomorrow shows under "Coming up" on Today, and a 3 pm event shows in "Today's schedule" while it is still ahead.
- D5: Listening shows the waveform and no transcript text in both modes (ui/screens/TaskWallVoiceOverlay.kt:101-131; ui/components/PhoneVoiceBottomSheet.kt:104-110).
- A2: add, complete, delete and amend go through `VoiceCommandExecutor` in both modes.

## Hunches
- After a partial failure, a very quick second confirm (before the refresh lands) can put a task that was headed for a just-created list into the default list, because the new list id is not yet among the known lists (capture/VoiceCommandExecutor.kt:154-155; capture/VoiceParentLookup.kt:48-52).
- The phone's list load turns a failed fetch of one list into an empty list and still stamps "Updated just now" (viewmodel/PhoneCaptureViewModel.kt:986), so after a save one list could look empty.
- If the app's process is killed while listening, the mute set with `ADJUST_MUTE` may outlive it, since `destroy()` never runs.
- On the wall, losing the connection while listening makes the recognizer restart in a loop, and the overlay stays on "Listening" with no hint for up to 60 s.
- "At 3" said after 3 pm depends on Claude choosing 15:00 today or another day; the app accepts whatever comes back, including an event already in the past.
- A phone user who has permanently refused the mic permission only ever gets the toast, with no route to the system setting.
- The wall fetches today's calendar from the network before every voice parse (viewmodel/TaskWallViewModel.kt:326-330), which adds to the wait on "Processing...".
