# Verdicts: moment-voice and risk-timing

Second review of `docs/review/findings/moment-voice.md` and `docs/review/findings/risk-timing.md`. Read-only: nothing was built or run. Paths are under `app/src/main/java/com/example/todowallapp/` unless they start with `docs/`. Findings that share one root cause are judged once, with both ids in the heading.

## MOMENT-VOICE-1 and RISK-TIMING-5: Retry on the voice error card shows nothing happening, and Dismiss during it lets a draft appear later
- Verdict: CONFIRMED
- Matters: medium
- Why: `retryVoiceParse` only calls `retryLastParse` (viewmodel/TaskWallViewModel.kt:909-911, viewmodel/PhoneCaptureViewModel.kt:388-390), which goes to `handleRawTranscription` and launches the parse (capture/VoiceParsingCoordinator.kt:160-161) without touching the voice state. The only places that set Processing are `finishSession` (voice/VoiceCaptureManager.kt:150) and the two `confirmVoiceTasks` (TaskWallViewModel.kt:931, PhoneCaptureViewModel.kt:419), so the card stays on Error, Retry highlighted, for the whole call. `dismissVoiceError` calls `clearMetadata()` and `resetToIdle()` only (TaskWallViewModel.kt:1142-1145, PhoneCaptureViewModel.kt:398-401), so it never cancels `parseJob`. When the parse lands, `showPreview` (VoiceParsingCoordinator.kt:250) or `setRetryableError` (:255) runs on an idle wall. The wall then resets focus to Confirm for the new draft (ui/screens/TaskWallScreen.kt:915-918), and the draft waits forever by design, so the next click saves tasks he had just dismissed. A second Retry does cancel and restart the parse (:160), as the finding says. On the phone the sheet stays open after Dismiss (it goes to "Start listening"), so the draft pops up inside it.
- Every step holds on the main thread: the retry launches in `viewModelScope`, and the dismiss and the late `showPreview` are both main-thread state writes, so there is no ordering problem.

## MOMENT-VOICE-2: Granting calendar access from the phone's draft sheet throws the draft away
- Verdict: CONFIRMED
- Matters: medium (it happens once per install, but it loses what he just said, at the exact moment the app invites him to tap)
- Why: Both the sign-in and the calendar grant end in `handleSignInResult`, which calls `wallViewModel.onSignedIn` (MainActivity.kt:224-229, 243-247). `onSignedIn` sets `isLoading = true` and `hasCalendarScope` together (viewmodel/TaskWallViewModel.kt:437-442), and `isLoading` stays true through `tasksRepository.initialize`, `loadCalendars` and the task fetch until `loadTaskLists` writes `isLoading = false` (:506). That is several network calls, so the main thread certainly composes with `isLoading` true. `LaunchedEffect(authState, isLoading, selectedMode)` then calls `setSessionReady(false)` (MainActivity.kt:268-270), which replaces the whole phone state with a fresh `PhoneCaptureUiState` (PhoneCaptureViewModel.kt:217-228). `showVoiceSheet` is false in the new state, so the sheet closes. The voice state in `VoiceCaptureManager` stays on Preview with nothing showing it. The next mic tap runs `startListening` over it. `isLoading = true` is set nowhere else in the wall view model (grep), so a normal sync cannot do this.
- Corrected failure case: the day-planner half is only partly proven. `onCalendarAccessChanged(true)` runs from `LaunchedEffect(calendarAvailable)` (MainActivity.kt:985) in the same composition as the reset. Whether it runs before or after the reset depends on effect order, which I cannot settle from the code. Either order breaks the plan: run first, the plan starts and then its sheet is wiped; run second, `showDayPlanSheet` is already false (PhoneCaptureViewModel.kt:558) and the waiting plan is dropped. What would settle which one he sees is one run on the phone.

## MOMENT-VOICE-3: On the phone, Cancel or a swipe during the save does not stop the save
- Verdict: CONFIRMED (cases a and b); case c CONFIRMED, NARROWER
- Matters: medium
- Why: The Processing state offers Cancel (ui/components/PhoneVoiceBottomSheet.kt:190-192). It is wired to `cancelVoiceInput` (MainActivity.kt:1069), which cancels the parse job, clears metadata and calls `voiceCaptureManager.cancel()` (PhoneCaptureViewModel.kt:392-396). The save is a separate `viewModelScope.launch` whose job is not kept (:421), so nothing stops it. A swipe calls `hideVoiceSheet` (:367-372), which has the same gap. (a) holds: the tasks save, then `finishVoiceCommand` closes the sheet. (b) holds: a `Failed` result with unsaved tasks calls `showPreview` regardless of `showVoiceSheet` (:429-443), and the next mic tap overwrites it, so that task is silently lost. This needs a failed write plus a swipe inside the save, so it is rare.
- Corrected failure case: (c) needs Cancel, then "Start listening", all inside one save of roughly one to three seconds. When it does happen, `closeVoiceSheet` calls only `resetToIdle` (:714-718), so the recognizer keeps running. The next `onRmsChanged` writes Listening again (voice/VoiceCaptureManager.kt:323), with no sheet showing it. It ends only when the idle or stop path runs.

## MOMENT-VOICE-4 and RISK-TIMING-12: The 120 s listening cap restarts with every recognizer restart, so there is no overall limit
- Verdict: CONFIRMED, NARROWER
- Matters: medium
- Why: Timer by timer, from `VoiceCaptureManager`. The 120 s `timeoutRunnable` is posted at start (:436). It is removed in `onResults` (:384) and again at the top of `restartRecognizer` (:222), and re-posted for another 120 s at its end (:238). `onResults` restarts the recognizer whenever the user has not asked to stop (:404). `restartRecognizerAfterError` calls the same `restartRecognizer` after 250 ms (:250-253), so every recoverable error re-arms it too. It is only removed for good by `finishSession`, `stopListening`, `cancel` and `destroy`. The 60 s idle check (:102-113) compares against `lastSpeechTimestamp`, which is refreshed by any partial result (:422) and by any `onRmsChanged` above 0.05 (:317-321), which is about -1.4 dB on the recognizer's scale. So the 120 s cap really is a per-segment cap, not a session cap, and the doc's "hard cap" wording is wrong either way (see MOMENT-VOICE-12).
- Corrected failure case: the timer logic is certain, but the outcome only happens if the recognizer keeps restarting (steady recognizer errors or segment ends) and the microphone keeps reporting more than -1.4 dB. I cannot tell from the code how loud a room has to be for that. With a quiet room the 60 s idle check still ends the session. What would settle it is logcat tag `VoiceCapture` on the tablet with a TV on and an accidental click on Voice. Also note a click always ends it, so this traps nobody for good; the cost is a wall held awake and the music, alarm, ring and notification streams muted until someone clicks.

## MOMENT-VOICE-5: A long draft on the wall cannot be read with the encoder
- Verdict: CONFIRMED, NARROWER
- Matters: medium
- Why: The task column has `weight(1f, fill = false)` and its own `verticalScroll(rememberScrollState())` (ui/screens/TaskWallVoiceOverlay.kt:175-179). The Preview key handler maps every rotation to `nextVoicePreviewFocus` and nothing scrolls that column (ui/screens/TaskWallScreen.kt:1089-1115). So anything past the card's height is clipped and out of reach of the three inputs. The card has no height cap other than the screen, so the clipping starts only when the tasks (each about a title line plus a due line) exceed what fits above the Confirm and Cancel rows. voice-pipeline.md line 80 records a ten-task dictation as a real case, and I count about five rows on an 8 inch screen, so ten tasks clip. I did not render it.
- Corrected failure case: all of the clipped tasks are still saved on Confirm. He just cannot read them first. This is also not strictly a break of E5 (the task lines are not focus rows); it is the purpose of the card (D6) that is weakened.

## MOMENT-VOICE-6: A voice event always goes to the primary calendar
- Verdict: CONFIRMED, NARROWER
- Matters: low
- Why: `VoiceCommandExecutor.add` calls `calendar.createEvent(title, start, end)` with no calendar id (capture/VoiceCommandExecutor.kt:141-145), and the interface default is `PRIMARY_CALENDAR_ID` (data/repository/CalendarRepository.kt:42-48). The wall loads `selectedCalendarId` (viewmodel/TaskWallViewModel.kt:1458), and the planner writes there (`DayOrganizerCoordinator.kt:212-216`). voice-pipeline.md line 98 says "primary calendar", so the code matches its doc. It only bites if he has switched the wall's calendar page to another calendar.

## MOMENT-VOICE-7 and RISK-TIMING-11: A refresh asked for while a sync is running is dropped
- Verdict: CONFIRMED, NARROWER
- Matters: low
- Why: `performRefresh` returns at once when `refreshMutex.isLocked` (viewmodel/TaskWallViewModel.kt:639), and nothing queues another pass. The voice add, complete and delete paths call `refresh()` after the save (:968, :1009, :1026), and none of them updates the screen itself, so a sync that fetched before the save lands with the old lists and the new task is missing until the next sync (5 minutes). The window is only a sync that is in flight at that exact moment (about one to three seconds in every 300), so roughly one in a hundred or fewer.
- Corrected failure case: the sub-claim in RISK-TIMING-11 about re-auth is true but harmless. `attemptReauthAndRetry { performRefresh(...) }` runs inside `refreshMutex.withLock` (:653, :663), so that inner call returns false at :639. But it calls `onSignedIn(account)` first (:605), which reloads the task lists by itself, so the lists still refresh.

## MOMENT-VOICE-8: Nothing tells him where the items went after a wall voice add
- Verdict: CONFIRMED (as an observation)
- Matters: low
- Why: The Done branch of `addTasksFromVoice` calls `finishVoiceCommand()` and `refresh()` and sets no message (viewmodel/TaskWallViewModel.kt:966-974); other branches do set one (:982). This is a design choice with no promise broken, and the wall is meant to stay quiet. Whether one line is worth it is his call.

## MOMENT-VOICE-9: The wall's draft card says "calendar" even when the item will be saved as a task
- Verdict: CONFIRMED
- Matters: low
- Why: The label depends only on `startTime` (ui/screens/TaskWallVoiceOverlay.kt:207), and `TaskWallVoiceOverlay` takes no calendar-access value (its parameters, :69-78). With no access, `calendarAvailable` is false at confirm time (viewmodel/TaskWallViewModel.kt:957-962) and the executor saves a task with the time on the title (capture/VoiceCommandExecutor.kt:262-269). The phone sheet does say the truth (PhoneVoiceBottomSheet.kt:200-216). It only matters on a wall that has not been given calendar access.

## MOMENT-VOICE-10: The voice prompt gives a spoken list as its example of a day plan, and the phone skips the draft for it
- Verdict: NOT PROVEN
- Matters: medium (if real, he loses the chance to say "just add them")
- Why: The contradiction is in the prompt. The `day_plan` description uses "I need to exercise, have a meeting at 2, and do groceries" as an example (capture/repository/ClaudePrompts.kt:303-304), while the long-list rules treat lists with times as adds (:329-340). The phone does hand a `DAY_PLAN` result straight to the planner when the voice sheet is open (viewmodel/PhoneCaptureViewModel.kt:184-195). What I cannot settle is what Claude returns for "buy brake cleaner tomorrow and call the dentist at 3".
- What would settle it: run a handful of ordinary spoken lists through `parseVoiceInputV2` with `ClaudeLiveTest` (needs `TODOWALL_LIVE_TEST=1` and a key) and look at the intent each time.

## MOMENT-VOICE-11: Leaving the phone app while it is listening keeps the phone's sound muted
- Verdict: CONFIRMED, NARROWER
- Matters: low
- Why: Nothing in `MainActivity.kt` or `PhoneCaptureViewModel.kt` observes stop or pause for voice (grep for onStop, onPause, ON_STOP finds none), and `onCleared` is the only teardown (PhoneCaptureViewModel.kt:1000-1005). So `cancel()` is not called when the app leaves the screen. The mute lasts until the manager's own timers end the session (voice/VoiceCaptureManager.kt:104-107). In a background app the microphone probably delivers silence, in which case the 60 s idle check ends it and the mute is about a minute. I cannot say what Android does to a recognizer whose app is backgrounded on his phone, and a frozen background process could hold the mute longer.
- Corrected failure case: expect up to about a minute of muted ringer, alarm and notifications, not an indefinite mute, unless the process is frozen first.

## MOMENT-VOICE-12: voice-pipeline.md is out of date in three places
- Verdict: DOC ONLY
- Matters: low
- Why: (1) V14: no `dayPlanAvailable` exists in the code (grep), and the phone sends `DAY_PLAN` to the planner (PhoneCaptureViewModel.kt:184-195, 490-496). voice-pipeline.md line 84 is wrong and day-organizer.md is right. (2) V15: an empty transcript becomes a non-retryable Error, "Didn't catch that" (voice/VoiceCaptureManager.kt:155-156, capture/VoiceParsingCoordinator.kt:150-157); `showPreviewFallback` runs only with no callback or no Claude key (:153, VoiceParsingCoordinator.kt:171). Line 94 is wrong; the code is the better behaviour. (3) V6: the 120 s limit is per recognizer segment, so lines 68 and 87 ("hard cap") are wrong, line 79 ("segment cap") is right. Whether the code should be changed to match the doc is MOMENT-VOICE-4.

## RISK-TIMING-1: Turning quickly through calendar days can leave the wrong days' events on screen
- Verdict: CONFIRMED, NARROWER
- Matters: medium (the calendar shows empty days that have events; it heals on the next move or sync)
- Why: `selectCalendarDate` launches a new coroutine every call and never cancels the previous one (viewmodel/TaskWallViewModel.kt:1419-1424). Each runs `loadCalendarRangeInternal`, whose write replaces `eventsForRange` with its own range and has no check that the range is still the one on screen (:1505-1511). The fetches run on `Dispatchers.IO` (data/repository/GoogleCalendarRepository.kt:92), so answers can arrive in any order and the last to arrive wins.
- Corrected failure case: the finding says every detent changes the date range in 3-day view. It does not. In 3-day view a detent only moves the half-hour cursor, and `onSelectDate` runs only when the cursor runs off the last row of the third column (ui/screens/CalendarScreen.kt:731-737). In Month and Week the date moves on every detent (:700-712) but the fetched range changes only at a month or week edge, and two requests for the same range are harmless. So the race needs two range-changing detents closer together than one Google Calendar answer, which means spinning the encoder fast across an edge. The code allows it; it is rarer than written.

## RISK-TIMING-2: Ticking off two tasks in a row undoes the first one
- Verdict: CONFIRMED
- Matters: medium
- Why: Completing a task calls `showUndo` before the API call, which holds the undo state for 5 s (viewmodel/TaskWallViewModel.kt:731, 813-820). While `undoVisible` is true and no overlay is open, any click-down is taken as undo and returns before the task-click code (ui/screens/TaskWallScreen.kt:978-984). A turn calls `cancelPendingClickJob`, `cancelArmed` and `navigateUp/Down` and never `onDismissUndo` (:1335-1340; the only caller of `onDismissUndo` is the toast's own dismiss, :1818). So click on A, turn, click on B within 5 s undoes A and B is untouched. The intercept is deliberate (the comment at :975-977 and design-philosophy.md line 85), but nothing says a click after a turn should still be undo, and ticking off two chores in a row is the normal use.

## RISK-TIMING-3: A sync that lands just after a completion is saved puts the task back as not done
- Verdict: CONFIRMED, NARROWER
- Matters: medium (wrong state for up to 5 minutes, but a small window)
- Why: Order of events. `loadTaskLists` reads `inFlightTaskIds` only after `loadTasksForAllLists` has returned (viewmodel/TaskWallViewModel.kt:486-490; the arguments are evaluated in order, fetch first). `completeTask` adds the id (:736) and removes it when the save returns (:743). So if the sync fetched the task's list before the server change, and the save returns before the sync's last list or page finishes, the set is empty at :489 and `keepInFlightTasks` returns the stale copy unchanged (viewmodel/TaskListOps.kt:38). Both run on separate coroutines and the state writes are on the main thread, so the order is possible. The unit tests (`TaskListOpsTest`) only pin the pure function, not this gap.
- Corrected failure case: the window is smaller than "the tail of a sync". The save is a GET then a PUT (data/repository/GoogleTasksRepository.kt:107-118), roughly half a second to a second, so the click has to land after this list's fetch finished and early enough that its save also finishes before the last list does. That is a fraction of one sync's one to three seconds every 300. The recurring-task duplicate is real but needs a second click on the ghost: the second `completeTask` runs `spawnNextRecurrence` again (:745-747).

## RISK-TIMING-4: Sync only protects complete and un-complete
- Verdict: CONFIRMED, NARROWER
- Matters: low
- Why: `inFlightTaskIds` is written only by `completeTask` and `uncompleteTask` (the comment at :252-254 says so). `deleteTask` removes locally (:865) and does nothing on success (:867-875). `setTaskPriority` and `setTaskRecurrence` update locally and apply nothing from the server (:1922-1932, :2022-2030). `moveReorder` swaps in local state only (:1966-1978), and `confirmReorder` reads whatever the state is at that moment (:1983-1994). A sync landing in the same gap as RISK-TIMING-3 overwrites any of these with the older server copy (:500-507). The promise S6 says "a pending change", and the code covers only two kinds, so it is a real gap.
- Corrected failure case: for delete, priority and recurrence the window is the length of the save plus the sync tail, so it is as narrow as RISK-TIMING-3. Reorder is the most exposed, because reorder mode stays open for as long as he is turning (several seconds) and any sync in that time wipes the moves made so far. Even there it needs a sync inside that time, around a few percent of reorders. I did not check whether the screen re-sorts reorder results (the lead's note at the end of the findings).

## RISK-TIMING-6: Undoing a completion: recurring tasks double, and a fast undo can lose to the first save
- Verdict: CONFIRMED (case A); case B NOT PROVEN
- Matters: medium
- Why: Case A. `completeTask` success calls `spawnNextRecurrence` (viewmodel/TaskWallViewModel.kt:745-747), which creates a new task with the next due date (:766-779). `undoCompletion` only calls `uncompleteTask(undo.task)` (:786-791, :833-857), and nothing deletes the spawned task. So undo of a recurring completion leaves two. Case B. A fast undo does start a second coroutine while the first is in flight, and the first's success handler then writes its server copy over the optimistic state (:744), so the flicker is real. Whether the two PUTs land out of order at Google depends on the network (both are GET then PUT on `Dispatchers.IO`, GoogleTasksRepository.kt:107-134). The undo toast is shown before the save returns, but a human taps it after about half a second or more, which is about when a save returns.
- What would settle case B: a log of the two calls' request times when undo is tapped inside one second of completion.

## RISK-TIMING-7: A failed delete rolls the whole wall back
- Verdict: CONFIRMED, NARROWER
- Matters: low
- Why: `deleteTask` copies `allTaskLists` before the call (viewmodel/TaskWallViewModel.kt:864) and on failure writes that whole copy back (:871), so anything that changed in between (another completion, a sync) is undone on screen. It needs a failed delete plus another change inside the call. A failed delete is typically a slow one (a timeout), so the gap can be long when it does happen. Only the screen goes wrong; Google keeps the true state until the next sync.

## RISK-TIMING-8: The day planner's 60-second limit cannot interrupt the request
- Verdict: CONFIRMED, NARROWER
- Matters: low
- Why: The plan call is `withContext(IO) { withTimeout(60 s) { callClaudeForDayPlan(...) } }` (capture/DayOrganizerCoordinator.kt:426-430, also :508-517 and :570-579). The client says outright that cancelling "stops the retry waits, but not a request that is already in flight" (capture/repository/ClaudeHttpClient.kt, the class comment), and the request is a blocking `HttpURLConnection` with 30 s connect and 90 s read limits (ClaudeCaptureRepository.kt:61-65). A coroutine timeout cannot stop a blocking read, so the timeout only takes effect when the call returns. A plan that returns after 60 s is discarded and the timeout raised. The Processing state ignores all keys (ui/screens/TaskWallScreen.kt:1001-1003). The voice parser's `async` plus `withTimeoutOrNull` is the fix already in the repo (VoiceParsingCoordinator.kt:184-225).
- Corrected failure case: this only shows when Claude or the connection stalls. Day plans normally take about 12 s (ClaudeCaptureRepository.kt:58-59). The retry waits are cancellable (ClaudeHttpClient.kt `delay`), so after the first stalled attempt returns, the next retry does not start. The worst case is therefore one attempt, about 90 s of read plus connect time, not three, and a stalled connect and read could add up toward the finding's two minutes. O3 as written ("gives up at 60 s") is not true in that case.

## RISK-TIMING-9: Sleep never ends by itself when the sleep hours end
- Verdict: CONFIRMED, NARROWER
- Matters: medium
- Why: Nothing moves SLEEP to anything else. `onIdleCheck` returns when the tier is not ACTIVE (ui/screens/TaskWallAmbient.kt:184), the once-a-minute check only turns QUIET into SLEEP (:224-231), the light sensor listener also returns when not ACTIVE (:251), and the only exit is `wakeUp` from input (:155-159). So after the 7:00 end of the sleep hours the wall stays true black until he touches the encoder; the same is true after a dark spell ends.
- Corrected failure case: decision 9 (docs/claude/design-decisions.md lines 55-59) says sleep is triggered by schedule or light and that the encoder wakes it. It does not say sleep ends at the schedule's end, so this is a gap in the design rather than a broken promise. Whether he wants the quiet view back at 7:00 is his call.

## RISK-TIMING-10: A sync that lands while he moves to another folder points voice adds at the old folder
- Verdict: CONFIRMED, NARROWER
- Matters: low
- Why: `syncTasksAndCalendar` reads `selectedTaskListId` at its start (viewmodel/TaskWallViewModel.kt:677) and passes it to `loadTaskLists`, which writes it back at the end (:493-503). If `selectTaskList(B)` ran in between (:707-720), the sync overwrites it with the old id A. The screen's `LaunchedEffect(expandedFolderId)` (ui/screens/TaskWallScreen.kt:513-515) fires only when the expanded folder changes, so it does not correct it. `voiceAddOptions` uses `selectedTaskListId` as the on-screen list (:959). It needs a folder change inside one sync's one to three seconds, and it fixes itself when he opens another folder.

## RISK-TIMING-13: The page dots read the hour once
- Verdict: CONFIRMED
- Matters: low
- Why: `val currentHour = remember { LocalTime.now().hour }` (MainActivity.kt:818) is never refreshed, and `inSleepSchedule` is computed from it (:819-823). If the wall screen is first composed inside the sleep hours, the dots stay hidden until the screen is composed again. Cosmetic, and only after a restart overnight.

## RISK-TIMING-14: Accepting a day plan has no guard against a second click
- Verdict: NOT PROVEN
- Matters: low
- Why: The missing guard is real: `acceptPlan` does not check the state (capture/DayOrganizerCoordinator.kt:201-206) and the calendar page has no 350 ms swallow. But the first accept sets `Confirming` synchronously before its first suspension (`viewModelScope` runs on Main.immediate, and the state write at :203 comes before the first `createEvent`). The calendar key handler reads `orgState` from the last composition (ui/screens/CalendarScreen.kt:443-465), so a second click is only dangerous if it reaches the handler before the next frame redraws, about 16 ms. A person's double-click is far slower than that and would see Confirming, which does nothing.
- What would settle it: log the timestamps of the encoder's key events from the ESP32 for one click. If it ever sends two key-downs within 16 ms (switch bounce), this is real and each accept writes every block twice.

## RISK-TIMING-15: The delayed single click uses the focus list from the moment of the click
- Verdict: CONFIRMED, NARROWER
- Matters: low
- Why: The job launched at ui/screens/TaskWallScreen.kt:1354-1364 calls the `selectCurrent` of the composition that handled the key. That function reads `focusIndexByKey` and `focusOrder` as plain values of that composition (:738-779), while `selectedFocusKey` is live state. If a sync removes the focused task inside the 350 ms, the effect at :541-551 moves `selectedFocusKey` to the first task of the open folder, and the old maps still contain that task, so the click toggles it. The trigger is a sync that removes exactly the focused task inside 350 ms, so it is very rare. The completion is also undoable for 5 s.

## RISK-TIMING-16: Left on the calendar page over midnight, the calendar stays on yesterday
- Verdict: CONFIRMED
- Matters: low
- Why: `selectCalendarDate(LocalDate.now())` runs only when the page is entered (MainActivity.kt:808-815), and I found no midnight tick for the calendar and nothing that returns the wall to the tasks page. `CalendarScreenModel.kt:277-283` says a new view opens on today even past midnight, so a view-mode change is already handled, but the selected date and the anchored range are not. It matters only if he leaves the calendar page up overnight.

## Found while checking
- None serious beyond what is noted in MOMENT-VOICE-7 (the re-auth retry is a no-op but harmless).
