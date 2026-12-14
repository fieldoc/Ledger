# risk-timing findings

Reviewer: risk-timing. Scope: timing only (two things close together, or in an order the code did not expect). Read-only review of the checkout on branch `claude/code-review-process-65c10d`. Nothing was built or run; every claim below comes from reading the code paths named.

Paths are under `app/src/main/java/com/example/todowallapp/` unless they start with `docs/`.

## RISK-TIMING-1: Turning quickly through calendar days can leave the wrong days' events on screen
- Failure case: If the owner turns the encoder several detents in a row on the calendar (most easily in 3-day view, where every detent changes the date range), the calendar can end up showing empty columns for days that do have events, instead of those days' events. It stays that way until the next move or the next sync (up to 5 minutes).
- Where: `viewmodel/TaskWallViewModel.kt:1419-1425` (`selectCalendarDate`), `:1450-1452`, `:1454-1512` (`loadCalendarRangeInternal`, the write at `:1505-1511`), `:676-690` (sync uses the date it read at the start); `ui/screens/CalendarScreen.kt:702`, `:711`, `:738`, `:272`.
- Promise broken: none listed (closest is S8, one source of truth).
- Trace:
  1. Each detent calls `onSelectDate`, which is `selectCalendarDate` (CalendarScreen.kt:702/711/738).
  2. `selectCalendarDate` launches a new coroutine every time and never cancels the one before (`:1420`).
  3. Each coroutine fetches its own range and then writes `eventsForRange = grouped`, replacing the whole map (`:1506`). There is no check that the range it fetched is still the range on screen.
  4. Five quick detents mean five fetches running side by side on `Dispatchers.IO`. Whichever answer arrives last wins, and that need not be the last one asked for.
  5. The view reads `eventsForRange[date]`, so days outside the stale range show as empty.
  6. A sync has the same hole: it reads `selectedCalendarDate` once at the start (`:678`) and writes its result after the owner may have moved on.
- How sure: high that the code allows it. I could not measure how often the answers come back out of order on the tablet; with several requests in flight at once I expect it to be common, not rare.
- Fix idea: keep one calendar-load job and cancel it before starting the next, or tag each load with the range it asked for and drop the answer if the selected date or view has changed since.

## RISK-TIMING-2: Ticking off two tasks in a row undoes the first one
- Failure case: If the owner completes task A, turns to task B and clicks within 5 seconds, the wall puts A back as not done and leaves B untouched, instead of completing B.
- Where: `ui/screens/TaskWallScreen.kt:978-984` (undo intercept), `:1335-1340` (a turn does not dismiss the undo), `viewmodel/TaskWallViewModel.kt:813-820` (5 s timer), `:786-810`.
- Promise broken: none listed. E4 and design-philosophy line 85 say a click may be used for undo, so the intercept is on purpose; what is not covered is a click that follows a turn.
- Trace:
  1. Completing A calls `showUndo`, which holds `_undoState` for 5 s (`:813-820`).
  2. For those 5 s, `undoVisible` is true. Any click-down with no overlay open is taken as undo and returns before the task-click code runs (TaskWallScreen.kt:978-984).
  3. Turning the encoder moves focus but never calls `onDismissUndo` (`:1335-1340`, `navigateUp`/`navigateDown`).
  4. So the click meant for B runs `undoCompletion()` on A. B never reaches `EncoderClickDetector`.
- How sure: high on the code. I could not check on the device how often he clicks a second task inside 5 seconds, but doing two chores back to back is the obvious case.
- Fix idea: treat a turn as "moved on" and dismiss the undo offer on rotation, so a click is undo only while focus has not moved since the completion.

## RISK-TIMING-3: A sync that lands just after a completion is saved puts the task back as not done
- Failure case: If a sync is already running when the owner completes a task, and the save to Google finishes before the sync does, the task jumps back to not done on the wall instead of staying completed. Google has it completed. The wall stays wrong until the next sync (up to 5 minutes), and a second click on a recurring task creates a second "next" copy.
- Where: `viewmodel/TaskWallViewModel.kt:736-744` (protection added, then removed when the call returns), `:486-490` (the merge), `viewmodel/TaskListOps.kt:33-47`, `:531-538` (all lists fetched, then awaited together).
- Promise broken: S6 (and what fe18e19 claims).
- Trace:
  1. Sync fetches list L at time t1. The fetch still shows the task as open. The sync then waits for the other lists and pages (`awaitAll`, `:538`).
  2. Owner completes the task at t2: id added to `inFlightTaskIds`, screen updated (`:736-737`).
  3. The save returns at t3: id removed (`:743`), server copy applied (`:744`).
  4. The sync lands at t4 > t3. `inFlightTaskIds` is now empty, so `keepInFlightTasks` returns the fetched lists unchanged (TaskListOps.kt:38) and the t1 copy (not done) replaces the task.
  5. Nothing corrects it until the next sync. The protection only covers a sync that lands before the save returns (t4 < t3).
  6. The same applies to un-complete (`:839-847`) and "Skip this time" (`:2056-2062`).
- How sure: high on the logic. The window is the tail of one sync (roughly a second or two with several lists, each paged with completed tasks included), so for the 5-minute sync alone it is around one completion in a hundred. Syncs also run after voice commands, after a recurring completion (`:780`), after pin-to-top and when the connection returns. I could not time real syncs on the tablet.
- Fix idea: keep the id protected until a sync that started after the save returned has landed (for example, remember the save's finish time and ignore fetched copies from any sync that began before it).

## RISK-TIMING-4: Sync only protects complete and un-complete; delete, priority, recurrence and reorder are overwritten
- Failure case: If a sync lands while a delete is being saved, the deleted task reappears on the wall and stays there until the next sync, instead of staying gone. If a sync lands while a priority or recurrence change is being saved, the old value comes back on screen although Google has the new one. If a sync lands during reorder mode, the moves made so far are thrown away and the confirm click saves the old position.
- Where: `viewmodel/TaskWallViewModel.kt:859-876` (delete: no in-flight id, nothing done on success), `:1917-1934` (priority), `:2017-2046` (recurrence), `:1950-2002` (reorder), `:252-254` (the set's own comment says completion and un-completion only).
- Promise broken: S6.
- Trace, per kind of change:
  - Complete, un-complete, skip occurrence: protected while the call is in flight (see RISK-TIMING-3 for the gap after it returns).
  - Delete: `applyTaskRemoval` removes it locally (`:865`); a sync whose fetch ran before the delete reached Google writes it back (`:500-507`); on success the code does nothing (`:867-875`), so it is not removed again. Clicking the ghost then fails with "Failed to complete task".
  - Priority and recurrence: optimistic `applyTaskUpdate` (`:1922`, `:2022`, `:2037`), no in-flight id, and success applies nothing, so a stale sync result stands until the next sync.
  - Reorder: `moveReorder` swaps only in local state (`:1966-1978`). A sync re-sorts the list from the server (`:491`). `confirmReorder` reads the current state (`:1983-1994`), so it computes the old neighbour and the move is lost with no message.
  - Move to top: not optimistic, refreshes after success (`:2008`), so nothing to overwrite; but see RISK-TIMING-11.
  - Add (voice): not optimistic; see RISK-TIMING-11.
- How sure: high on the code. Same timing window as RISK-TIMING-3 for delete, priority and recurrence; reorder is exposed for as long as reorder mode is open.
- Fix idea: put delete, notes edits and reorder mode under the same in-flight rule (for delete, drop the id from fetched lists while the call is in flight and after it succeeds).

## RISK-TIMING-5: Dismissing a voice error after pressing Retry brings a draft card back later
- Failure case: If the owner clicks Retry on a voice error, sees nothing change, and then clicks Dismiss, the overlay closes, and some seconds later (up to 60) a draft card or a new error appears on its own, instead of the wall staying idle. The draft waits forever by design (D6), so the wall stays lit with a card nobody asked for.
- Where: `capture/VoiceParsingCoordinator.kt:127-140` (retry), `:142-161` (no state change before the parse), `:249-250` (shows the preview when it lands); `viewmodel/TaskWallViewModel.kt:909-911`, `:1142-1145` (`dismissVoiceError` does not cancel the parse); same in `viewmodel/PhoneCaptureViewModel.kt:388-401`.
- Promise broken: V4 in spirit (Retry works, but shows nothing), D6 side effect; none listed exactly.
- Trace:
  1. Error card is showing. Retry calls `retryLastParse()` → `handleRawTranscription`, which launches the parse but never moves the voice state to Processing. Only `finishSession` and `confirmVoiceTasks` do that.
  2. The Error card with Retry and Dismiss stays on screen for the whole Claude call.
  3. Dismiss calls `dismissVoiceError()`: `clearMetadata()` and `resetToIdle()`. It does not call `cancelParse()`.
  4. The parse finishes and calls `voiceCaptureManager.showPreview(...)` or `setRetryableError(...)` on an idle wall.
  5. A second Retry click instead restarts the parse (`parseJob?.cancel()`, `:160`), so the wait starts over each time.
- How sure: high on the code. Not run.
- Fix idea: have Retry set Processing before launching, and have `dismissVoiceError` cancel the parse.

## RISK-TIMING-6: Undoing a completion: recurring tasks end up doubled, and a fast undo can lose to the first save
- Failure case A: If the owner completes a recurring task and clicks undo, the original comes back as not done and the freshly created next occurrence stays as well, instead of one task. This happens every time, not only on a race.
- Failure case B: If he clicks undo before the completion has finished saving, the task shows not done, flips to Completed when the first call returns, then flips back when the undo returns. If the two calls overlap at Google, the last write wins: the task can end completed with the undo offer already gone.
- Where: `viewmodel/TaskWallViewModel.kt:742-748` (success applies the server copy and spawns the next occurrence without checking for an undo), `:786-791`, `:833-857`, `:254` (a set, not a count); `data/repository/GoogleTasksRepository.kt:107-134` (get, then full update, for both calls).
- Promise broken: S2 (undo should put things back as they were); S1 for the flicker.
- Trace:
  1. A: `completeTask` success calls `spawnNextRecurrence` (`:745-747`). `undoCompletion` only calls `uncompleteTask(undo.task)` (`:791`). Nothing removes the spawned task, and an undo that arrives before the save returns does not stop the spawn.
  2. B: complete and un-complete are two independent coroutines; each does a GET then a full PUT (GoogleTasksRepository.kt:110-116, 124-131). If the first call is slow (first request after idle), the PUTs can land in either order.
  3. The first call's success handler writes its server copy over the undo's optimistic state (`:744`).
  4. `inFlightTaskIds` is a set: the first call's return removes the id while the undo is still in flight (`:743`), so a sync landing then is not held off.
- How sure: A high. B medium: the order of two overlapping calls depends on the network, which I could not test.
- Fix idea: run changes to one task one after another (a per-task queue or mutex), skip or delete the spawned occurrence when the completion is undone, and count in-flight changes per id.

## RISK-TIMING-7: A failed delete rolls the whole wall back to how it was before the delete
- Failure case: If the owner deletes task A, completes task B while the delete is still being sent, and the delete then fails, B goes back to not done on the wall (and any list change a sync brought in is undone) instead of only A coming back. Google has B completed. It stays wrong until the next sync.
- Where: `viewmodel/TaskWallViewModel.kt:864` (snapshot of all lists), `:871` (restore).
- Promise broken: S1 (the revert should undo only the failed change), S8.
- Trace:
  1. `deleteTask` copies `allTaskLists` for every list before the call (`:864`).
  2. The call suspends. Other completions, edits and syncs change the lists meanwhile.
  3. On failure the whole old copy is written back (`:871`), wiping everything since.
- How sure: high on the code; needs a failed delete plus another change inside the same second or two.
- Fix idea: on failure, re-insert only the deleted task into the current lists (or just refresh).

## RISK-TIMING-8: The day planner's 60-second limit cannot interrupt the request, so the spinner can run about two minutes
- Failure case: If Claude is slow or the connection stalls while planning, the wall shows the planning spinner for up to about 120 seconds, with no encoder way to cancel, instead of giving up at 60. A plan that arrives after 61 to 120 seconds is thrown away and "Request timed out" is shown.
- Where: `capture/DayOrganizerCoordinator.kt:427-431`, `:508-517`, `:570-579`; `capture/repository/ClaudeCaptureRepository.kt:61-65` (30 s connect, 90 s read), `:513-520`; `capture/repository/ClaudeHttpClient.kt:115-116` (the request is blocking and is not stopped by cancel); key handling `ui/screens/TaskWallScreen.kt:1001-1003`, `ui/screens/CalendarScreen.kt:443`.
- Promise broken: O3.
- Trace:
  1. The call is `withContext(IO) { withTimeout(60 s) { callClaudeForDayPlan(...) } }`.
  2. `callClaudeForDayPlan` runs a blocking `HttpURLConnection` request. `withTimeout` can only act at a suspension point, so it waits for the blocking call to return.
  3. That call's own limits are 30 s to connect plus 90 s to read.
  4. When it returns after the 60 s mark, the result is discarded and `TimeoutCancellationException` is raised, so a good plan is lost.
  5. During Processing both pages ignore every key.
  6. The voice parser already solved this with `async` plus `withTimeoutOrNull` (`VoiceParsingCoordinator.kt:184-225`); the planner did not get the same fix.
- How sure: high on the code. Not run against a slow connection.
- Fix idea: use the voice parser's pattern in the three planner calls (run the request in a side `async`, wait with `withTimeoutOrNull`).

## RISK-TIMING-9: Sleep never ends by itself when the sleep hours end
- Failure case: If the wall went to sleep overnight, then at the end of the sleep hours (7:00 by default) it stays true black until someone touches the encoder, instead of returning to the quiet view with the next two or three tasks.
- Where: `ui/screens/TaskWallAmbient.kt:183-187` (`onIdleCheck` only leaves ACTIVE), `:224-231` (the once-a-minute check only moves QUIET to SLEEP), `:155-159` (only input leaves SLEEP).
- Promise broken: D9 (sleep is "on schedule"; quiet is the resting state outside it).
- Trace:
  1. The schedule check runs every 60 s and does one thing: QUIET becomes SLEEP inside the schedule.
  2. No code moves SLEEP to QUIET when the schedule ends.
  3. The only exit from SLEEP is `wakeUp`, called from key and touch handlers.
- How sure: high on the code. Whether a black wall until first touch is what he wants in the morning is his call; the design doc reads as if quiet should return.
- Fix idea: in the same 60 s check, move SLEEP to QUIET when the time is outside the schedule (and the room is not dark, if low light is meant to count).

## RISK-TIMING-10: A sync that lands while he moves to another folder points voice adds at the old folder
- Failure case: If the owner turns into folder B while a sync is running, then later dictates a task without naming a list, the task is saved into folder A (the one that was open when the sync started) instead of B, the folder open on the wall. It stays that way until he opens a different folder.
- Where: `viewmodel/TaskWallViewModel.kt:677` (id read at sync start), `:682`, `:493-506` (written back at the end), `:707-720`, `:957-962`; `ui/screens/TaskWallScreen.kt:513-515`; `capture/VoiceParentLookup.kt:51`.
- Promise broken: S8.
- Trace:
  1. `syncTasksAndCalendar` reads `selectedTaskListId` (A) before fetching.
  2. During the fetch, focus moves to folder B: `LaunchedEffect(expandedFolderId)` calls `selectTaskList(B)`.
  3. The sync lands and `loadTaskLists(A)` writes `selectedTaskListId = A` again (`:503`).
  4. `expandedFolderId` on screen is still B and did not change, so the effect does not fire again.
  5. `voiceAddOptions` uses `selectedTaskListId` as the default list (`:959`), and the planner uses its title as the focused list (`:1124`).
- How sure: high on the code; needs a folder change inside a sync's one to three seconds, so it is uncommon, but once it happens it persists.
- Fix idea: in `loadTaskLists`, prefer the id currently in state over the one captured before the fetch.

## RISK-TIMING-11: A refresh asked for while a sync is running is dropped, so a just-saved voice task can be missing for 5 minutes
- Failure case: If the owner confirms a voice add (or a voice complete or delete, which do not update the screen themselves) at the moment a sync is in progress, the overlay closes but the task does not appear (or the completed task still shows as open) until the next sync, instead of showing straight away. He may say it again and get a duplicate.
- Where: `viewmodel/TaskWallViewModel.kt:639` (`if (refreshMutex.isLocked) return false`), `:968`, `:1009`, `:1026`, `:806`, `:2008`, `:780`.
- Promise broken: none listed (V10 in spirit: it was saved but does not look saved).
- Trace:
  1. The running sync fetched the lists before the new task was created.
  2. `refresh()` after the save calls `performRefresh`, which returns at once because the mutex is held; nothing is queued.
  3. The running sync lands with the older lists. No further sync until the interval passes.
  4. The re-auth retry has the same problem: `attemptReauthAndRetry { performRefresh(...) }` is called while the mutex is still held (`:663`), so that retry always returns false.
- How sure: high on the code; the collision needs a sync in progress at that moment (about 1 in 100 for the periodic sync alone).
- Fix idea: when a refresh is asked for during a sync, set a "run again" flag and loop once more after the current pass.

## RISK-TIMING-12: The 120-second listening cap restarts every time the recognizer restarts
- Failure case: If voice is started and there is steady noise in the room (TV, music), listening does not end at 120 seconds as promised; it can go on indefinitely, with the wall held awake on the listening overlay and the tablet's music, alarm, ring and notification streams muted the whole time.
- Where: `voice/VoiceCaptureManager.kt:221-239` (`restartRecognizer` removes and re-posts the 120 s timer at `:222` and `:238`), `:314-322` (any sound above a low level resets the idle clock), `:361-365` and `:404` (restart after each error or segment), `:201-209` (streams muted).
- Promise broken: V6 (120 s cap).
- Trace:
  1. The cap is `timeoutRunnable`, posted for 120 s at start (`:436`).
  2. Every recognizer restart (after each segment's `onResults`, and after each recoverable error) cancels it and posts a new 120 s.
  3. The recognizer restarts every few seconds, so the cap is never reached.
  4. The only other automatic end is the 60 s idle check, and `onRmsChanged` resets that clock whenever the normalised level is above 0.05 (about -1.4 dB on the recognizer's scale).
- How sure: high that the cap is re-armed. Medium on the noisy-room outcome: I could not measure what level the tablet's microphone reports for background noise.
- Fix idea: record the session start time once and end the session when 120 s have passed since then, whatever the recognizer has done.

## RISK-TIMING-13: The page dots read the hour once, when the wall screen is first built
- Failure case: If the app starts during the sleep hours (an overnight restart or an evening update after 23:00), the page dots stay hidden all the next day instead of showing once the sleep hours end.
- Where: `MainActivity.kt:818-825` (`val currentHour = remember { LocalTime.now().hour }`).
- Promise broken: none listed.
- Trace:
  1. `currentHour` is remembered once and never refreshed.
  2. `inSleepSchedule` is computed from that frozen hour on every recomposition.
  3. The dots are drawn only when `!inSleepSchedule && !wallAsleep`.
- How sure: high.
- Fix idea: drop the frozen hour and rely on `wallAsleep`, or tick the hour once a minute as the theme check at `MainActivity.kt:249-266` does.

## RISK-TIMING-14: Accepting a day plan has no guard against a second click
- Failure case: If two click-downs reach the Accept row on the calendar page before the screen has redrawn (a bounced click, or a quick double-click from habit while the tablet is busy), every planned block is written to Google Calendar twice, and undo removes only some of them.
- Where: `capture/DayOrganizerCoordinator.kt:201-206` (no state check; `lastCreatedEventIds.clear()` at `:206`), `viewmodel/TaskWallViewModel.kt:1220-1222`, `viewmodel/PhoneCaptureViewModel.kt:607-609`, `ui/screens/CalendarScreen.kt:374-375`, `:463` (no click guard on this page); compare `ui/screens/TaskWallScreen.kt:969-974`, `:987-990` (the tasks page swallows a second click for 350 ms).
- Promise broken: S3 (undo deletes every event the plan created); V9 shows the same guard was added for voice confirm but not here.
- Trace:
  1. `acceptPlan()` runs whenever `currentPlan` is set; it never checks that the state is PlanReady.
  2. The calendar key handler decides from the `dayOrganizerState` it was composed with. Until recomposition a second key-down still sees PlanReady and calls `onAcceptDayPlan()` again.
  3. The second run clears `lastCreatedEventIds` while the first is still adding to it, then creates every block again.
  4. The plan is normally shown on the calendar page (`MainActivity.kt:617-623`), which has no 350 ms guard.
- How sure: medium. The missing guard is certain; whether two key-downs can arrive inside one redraw depends on the encoder's debounce and the tablet's frame time, which I could not test.
- Fix idea: make `acceptPlan` return early unless the state is PlanReady, and set Confirming before anything else (it already does the second half).

## RISK-TIMING-15: The delayed single click uses the focus list from the moment of the click
- Failure case: If a sync lands inside the 350 ms after a click on a task, and that sync removed the focused task (deleted or moved from the phone), the click completes the first task in the open folder instead of doing nothing.
- Where: `ui/screens/TaskWallScreen.kt:1354-1364` (deferred job), `:738-779` (`selectCurrent` reads `focusOrder` and `focusIndexByKey`), `:421-431` (both are plain values rebuilt on each recomposition), `:541-551` (fallback focus), `:882` (only `modalOverlayOpenNow` is read live).
- Promise broken: E3/E4 in spirit (a click must act only on the task that was glowing).
- Trace:
  1. The click arms the detector and launches a job that waits 350 ms, then calls `selectCurrent()` as captured by that composition.
  2. A sync changes `taskLists`; the screen recomposes with a new `focusOrder`. The focused key is gone, so the effect at `:541-551` moves `selectedFocusKey` to the first task in the folder.
  3. The waiting job's `selectCurrent` reads the new `selectedFocusKey` (it is state) but looks it up in the old `focusIndexByKey`, where the first task exists.
  4. It toggles that task.
- How sure: medium on the mechanism (read from the code, not run); it needs a sync that removes the focused task inside a 350 ms window, so it should be very rare. In the ordinary case (the focused task survives the sync) the key is stable and the right task is acted on.
- Fix idea: capture the focused task id at click time and have the delayed job act only if that id is still the focused one, looked up through `rememberUpdatedState`.

## RISK-TIMING-16: Left on the calendar page over midnight, the calendar stays on yesterday
- Failure case: If the wall is left on the calendar page overnight, in the morning the 3-day view still starts on yesterday and the selection sits on yesterday, instead of on today.
- Where: `MainActivity.kt:808-815` (snap to today only when the page is entered), `viewmodel/TaskWallViewModel.kt:93`, `:376-380`.
- Promise broken: none listed.
- Trace:
  1. `selectCalendarDate(LocalDate.now())` runs only in `LaunchedEffect(pagerState.currentPage, hasCalendarScope)`.
  2. Nothing else moves the selected date at midnight; the tasks page has a midnight tick (`TaskWallScreen.kt:258-266`) but the calendar has none.
  3. Each sync reloads the range anchored on the old date (`:678`, `:685`).
- How sure: high on the code. `CalendarScreenModel.kt:283` mentions "left open past midnight", so part of this may be known.
- Fix idea: a midnight tick in `WallModeContent` that calls `selectCalendarDate(today)` when the selection was on the old today.

## Checked and fine
- E2/E3: a single click acts only after the 350 ms window, and a second click inside it opens the menu and cancels the completion. `ui/screens/TaskWallFocusModel.kt:108-146`, `ui/screens/TaskWallScreen.kt:1344-1369`.
- E4: a turn drops a waiting first click, so it cannot complete the task the turn moved to. `TaskWallScreen.kt:1335-1340`, `TaskWallFocusModel.kt:149-151`.
- E4: clicks used by an overlay, undo or a wake start the 350 ms guard, and the key-up is swallowed. `TaskWallScreen.kt:949-990`.
- Focus is held by task id, not by position, so a sync that reorders the list does not move the click to another task while the focused task still exists. `TaskWallFocusModel.kt:64`, `TaskWallScreen.kt:1342`. (The exception is RISK-TIMING-15.)
- The context menu, detail overlay and recurrence picker hold the task they were opened for, and the ViewModel looks the list up by id, so a sync under an open overlay does not redirect the action to another task. `TaskWallScreen.kt:280`, `:1164-1167`, `viewmodel/TaskWallViewModel.kt:2086-2092`.
- E9: the wake check reads the tier at the moment of the key, on both pages, and brightness drops in the same frame as the tier change. `TaskWallScreen.kt:949-957`, `MainActivity.kt:464-470`, `:670-693`. A click-down just before the 30 s mark restarts the idle clock first (`TaskWallScreen.kt:962-966`), so an armed click is not dropped by the dim.
- E9/E10: overlays pause the idle timer on both pages, and the light sensor reads the live overlay flag. `ui/screens/TaskWallAmbient.kt:213-221`, `:237-260`, `MainActivity.kt:449-462`.
- State writes: every `_uiState` write in both ViewModels runs on the main thread with no suspension between read and write, so the `value = value.copy(...)` lines in `PhoneCaptureViewModel` and the `updateUiWithLists` snapshot pattern (`TaskWallViewModel.kt:1851-1864`) do not lose updates by themselves. (The one real stale snapshot is RISK-TIMING-7.)
- Undo timers: a new undo cancels the previous timer; undo cancels the timer and clears the state before launching, so the timer and the undo call cannot both act. `TaskWallViewModel.kt:786-820`, `:1257-1276`; phone `PhoneCaptureViewModel.kt:302-309`, `:322-330`, `:626-655`. A click that arrives just after the timer fired calls `undoCompletion`, which returns on the null state (`:787`).
- V6 (stop part): a stop during a recognizer restart or before the recognizer is ready ends the session through a posted `finishSession`; otherwise a 3 s watchdog does. `voice/VoiceCaptureManager.kt:448-467`.
- V7: every result goes through `finishSession`, which bumps `sessionId`; late recognizer callbacks and queued restarts check it. `VoiceCaptureManager.kt:134-160`, `:246-255`, `:295`.
- V8: streams are unmuted in stop, cancel, `finishSession` and destroy. `VoiceCaptureManager.kt:139`, `:451`, `:481`, `:553`.
- V5: the voice parse is given up at 60 s even though the request cannot be interrupted, and the timeout and a result cannot both be delivered. `capture/VoiceParsingCoordinator.kt:184-230`.
- V9: confirm leaves Preview synchronously before the first call, read from the StateFlow, so a second click cannot run it twice. `TaskWallViewModel.kt:925-931`, `PhoneCaptureViewModel.kt:409-419`.
- Cancelling the voice overlay cancels a running parse, so a normal cancel cannot bring a draft back. `TaskWallViewModel.kt:913-918`, `PhoneCaptureViewModel.kt:367-372`, `:392-396`.
- Day planner: a cancelled plan's late answer is ignored (job cancelled, plus an Idle check). `capture/DayOrganizerCoordinator.kt:311-335`, `:433`, `:519`, `:581`.
- Day planner jobs: `generatePlan`, `adjustPlan` and `answerQuestion` each check the state and set Processing synchronously, so two parses cannot run at once. `DayOrganizerCoordinator.kt:161`, `:179`, `:189`, `:387`, `:488`, `:553`.
- S4: the sync loop cancels the previous loop before starting a new one, and one sync at a time is enforced by the mutex. `TaskWallViewModel.kt:1747-1758`, `:653`.
- Midnight on the tasks page: urgency is recomputed at midnight plus 500 ms, and list sorting uses the current date at each sync. `TaskWallScreen.kt:256-266`, `TaskWallViewModel.kt:491`.

## Hunches
- Changes to one task are separate get-then-put calls (`GoogleTasksRepository.kt:107-134`, `:225-236`); a priority change and a completion of the same task inside a second could overwrite each other at Google. Not traced to a likely sequence on the wall.
- Cancelling the day planner by touch while it is listening for an answer leaves the recognizer running with the normal voice parser attached (`TaskWallViewModel.kt:1317-1320` does not cancel the voice manager; the phone's `cancelDayPlan` does at `PhoneCaptureViewModel.kt:665-670`). The encoder cannot reach this path.
- On the phone, two refreshes started close together can land out of order and leave the older list showing; the phone has no periodic sync to correct it (`PhoneCaptureViewModel.kt:258-281`).
- A completion that fails clears whichever undo is showing, even one for a different, later task (`TaskWallViewModel.kt:753-754`, `:2068-2069`).
- The first second after the wall dims, the content is still fading (1000 ms) while input is already swallowed. If the system brightness is already low, the brightness drop may not be noticeable and the swallowed click may feel wrong (`TaskWallScreen.kt:889-899`).
- Outside my scope, for the lead: the plan-undo toast is drawn only on the tasks page (`TaskWallScreen.kt:1798-1803`) and no key handler calls plan undo, while the planner normally runs on the calendar page (`MainActivity.kt:617-623`), so the 8 s undo may never be seen or reachable with the encoder. A retry after a partial failure also does not refresh the wall's plan-undo ids (`TaskWallViewModel.kt:1353-1367`).
- Outside my scope, for the lead: reorder mode swaps tasks in the list (`TaskWallViewModel.kt:1966-1978`), but the screen re-sorts by position when it builds the rows (`TaskWallFocusModel.kt:175`), so the moves may not show while turning, and nothing refreshes after a successful save.
