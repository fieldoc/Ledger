# risk-failure: failure handling

Reviewer lens: an error that is dropped, swallowed, logged and forgotten, shown wrongly, or shown as success. Read-only review of the code as it stands on 13 Dec 2026. Nothing was run. Paths are under `app/src/main/java/com/example/todowallapp/`.

## RISK-FAILURE-1: A failed load is shown as an empty wall ("Nothing pending", "All clear", "Synced just now")
- Failure case: If one list's task fetch fails during a sync (a timeout, a 503, a rate limit on one of the parallel requests), the wall shows that folder with no tasks in it and the header says "Synced just now", instead of keeping the tasks it had and saying the list is out of date. If the very first load after a restart fails, the wall shows a check mark with "Nothing pending. Enjoy the calm or capture something new.", and after 30 s idle "All clear.", instead of saying it could not load.
- Where: `viewmodel/TaskWallViewModel.kt:546-560` (failed list becomes `emptyList()`, `lastSyncTime` set regardless), `:510-524` (first-load failure leaves `allTaskLists` empty), `ui/screens/TaskWallScreen.kt:1557`, `ui/screens/TaskWallChrome.kt:252-254` and `:325-332`, `ui/components/ClockHeader.kt:120-129`. Phone: `viewmodel/PhoneCaptureViewModel.kt:986`.
- Promise broken: none listed by id. It goes against the brief's "a wall he can't trust is worse than a missing feature", and against the intent of S5 and S6.
- Trace:
  - `loadTasksForAllLists` fetches every list in parallel. For a failed list it records a message and uses `emptyList()` (`:548-551`), then sets `lastSyncTime = now` and `error = errors.firstOrNull()` (`:556-560`).
  - `keepInFlightTasks` only protects tasks with a completion in flight (`TaskListOps.kt:33-47`), so the old copy of the failed list is thrown away at `:500-507`.
  - The only sign is the header error pill, which removes itself after 10 s (`TaskWallChrome.kt:103-106`) and is not drawn at all in quiet or sleep mode (`TaskWallScreen.kt:1451`).
  - `lastSyncSuccess` is passed to `ClockHeader` but never read there (`ClockHeader.kt:61` is its only use), so the header text comes from `lastSyncTime` alone and reads "Synced just now".
  - The sync counts as failed (`:693-698`), so the next automatic sync is pushed out to 10 minutes. The folder stays empty until then.
  - Paging: a failure on page 3 of `getTasks` fails the whole list (`GoogleTasksRepository.kt:83-94` is inside one `suspendRunCatching`), so he never sees a silently shorter list. He sees an empty one, which is this finding.
  - Phone: `tasksRepository.getTasks(list.id).getOrElse { emptyList() }` with no message at all, then "Updated just now" (`:244`, `PhoneTodayScreen.kt:171-175`) and "Nothing due today" or "No tasks yet" (`PhoneTodayScreen.kt:247-262`).
- How sure: high on the code path. I did not check how an empty folder is drawn in `TaskWallFolderSection.kt` beyond confirming every list becomes a folder (`TaskWallFocusModel.kt:163-171`).
- Fix idea: When a list's fetch fails, keep the previous copy of that list and mark the sync as failed without moving `lastSyncTime`. Give the first-load failure its own state ("Couldn't load your tasks", with Sync now) rather than the empty state.

## RISK-FAILURE-2: An expired or revoked Google sign-in crashes the app during the first load instead of asking him to sign in
- Failure case: If Google answers the first task-list request after sign-in with a 401 or a "needs consent" error (access revoked, password changed), the app crashes, and crashes again on every launch, instead of showing "Session expired. Please sign in again."
- Where: `viewmodel/TaskWallViewModel.kt:511-515` and `:541-544` (rethrow), `:428-476` (`onSignedIn`, no catch), `:605` (re-auth calls `onSignedIn` again).
- Promise broken: none listed.
- Trace:
  - `loadTaskLists` and `loadTasksForAllLists` rethrow an auth failure on purpose so `performRefresh` can catch it (`:658-668`).
  - `onSignedIn` calls `loadTaskLists(savedTaskListId)` directly at `:456` inside `viewModelScope.launch`, with no `try` and no `suspendRunCatching`.
  - `viewModelScope` has no exception handler, so the rethrown exception goes to the thread's default handler and the process dies.
  - `checkAuthState` runs `onSignedIn` at every start when a cached account exists (`:399-402`), so the crash repeats.
  - The sync path has the same hole one step later: `attemptReauthAndRetry` calls `onSignedIn(account)` when the silent sign-in succeeds (`:603-607`), and that new coroutine hits the same unguarded `loadTaskLists`.
- How sure: high that the exception is uncaught. Medium on how often Google returns these errors here, because `GoogleAccountCredential` retries a plain 401 once by itself. I could not run it.
- Fix idea: Wrap the load in `onSignedIn` in `suspendRunCatching` and treat an auth failure there as "Session expired", the same as a failed silent sign-in.

## RISK-FAILURE-3: Phone photo capture: one slow request leaves "Adding tasks" spinning forever with some tasks saved
- Failure case: If any single create call takes longer than 15 s while committing a scanned list, the review screen stays on its progress row with the Add button disabled for good, with no message, instead of reporting which tasks were saved and which were not. The tasks created before that point are already in Google, so cancelling and trying again duplicates them.
- Where: `capture/repository/CaptureCommitOrchestrator.kt:42-44` and `:88-95` (`withTimeout`), `viewmodel/PhoneCaptureViewModel.kt:918-939`, `ui/screens/ParsedCapturePreviewScreen.kt:144-167`.
- Promise broken: none listed. This is the swallowed-cancellation case the brief asks about.
- Trace:
  - `withTimeout` throws `TimeoutCancellationException`, which is a `CancellationException`. Nothing in `commit()` catches it.
  - `commitParsedCapture` wraps `commit` in `suspendRunCatching`, which rethrows every `CancellationException` (`util/ResultExt.kt:18-19`). Neither `onSuccess` nor `onFailure` runs.
  - A `launch` that ends with a `CancellationException` ends quietly. `isCommittingCapture` was set true at `:919-923` and is never set back.
  - The Google client's own timeouts are 20 s to connect and 20 s to read (no override in `GoogleApiTransportFactory.kt:23-25`), so a stalled request always passes the 15 s limit before it fails by itself.
- How sure: high on the control flow. Not run.
- Fix idea: Catch `TimeoutCancellationException` inside the orchestrator and record it as a failure for that task, so the summary is always produced.

## RISK-FAILURE-4: Phone: a failed delete and a failed Undo say nothing, and other errors only show on the Today tab
- Failure case: If he deletes a task on the phone and the call fails, the task simply stays and nothing is said. If he taps Undo on "Task completed" and the call fails, the snackbar goes away and the task stays completed, with no message. If he ticks a task on the Lists tab while offline, nothing changes on that tab at all, instead of an error where he is looking.
- Where: `viewmodel/PhoneCaptureViewModel.kt:333-342` (delete has only `onSuccess`), `:322-331` (undo ignores the `Result`), `:313-317` (error text), `ui/screens/PhoneTodayScreen.kt:200-216` (the only place `uiState.error` is drawn besides Settings, `MainActivity.kt:1043`).
- Promise broken: S2 in spirit (undo exists but can fail silently).
- Trace:
  - `deleteTask`: `tasksRepository.deleteTask(...).onSuccess { refresh }` and nothing else.
  - `undoCompletion`: clears the undo state first, calls `uncompleteTask`, drops the result, refreshes.
  - `toggleTaskCompletion` does set `error`, but `PhoneListsScreen.kt` never reads `uiState.error` (no match in that file).
  - The error card always offers "Save for later" (`PhoneTodayScreen.kt:211`), which only means something for a failed photo scan.
- How sure: high.
- Fix idea: Add `onFailure` to both calls, and show `uiState.error` as a snackbar from `PhoneRoot` so it appears on whichever tab is in front.

## RISK-FAILURE-5: Wall messages are drawn on one page only, so many failures are invisible on the page where they happen
- Failure case: If he clicks Plan Day or Voice on the calendar page while offline, nothing visible happens, instead of "No internet connection". If he schedules a task from the tasks page and the calendar write fails, the sheet closes exactly as it does on success, instead of saying it failed. If he marks a scheduled task done from the calendar page and it fails, nothing is said on that page.
- Where: `MainActivity.kt:577`, `:632`, `:651` (task error, transient message and plan undo go only to `TaskWallScreen`), `:713` (`calendarError` goes only to `CalendarScreen`), `viewmodel/TaskWallViewModel.kt:894-898`, `:1209-1212`, `:1656-1668`.
- Promise broken: none listed.
- Trace:
  - `transientMessage` is rendered only in `TaskWallScreen.kt:1769-1795`. `CalendarScreen` has no such parameter. Plan Day from the tasks page first scrolls to the calendar page (`MainActivity.kt:617-624`), so its offline refusal (`:1210`) is never seen from either page. The same goes for "Removed N events", "Saved, but not grouped the way you asked", "Moved to Fri Dec 18" and the spoken-query answer (`:1082`) when voice is used from the calendar page, and each lasts only 2 s.
  - `confirmPromotion` on failure sets `promotionDraft = null` and `calendarError` (`:1662-1667`). `calendarError` is drawn only at `CalendarScreen.kt:861-870`, and the next sync clears it (`:1457`).
  - `completeTaskById` (`MainActivity.kt:733`) reports through `uiState.error`, which only the tasks page draws.
- How sure: high. Confirmed by searching every `ui/screens/Calendar*.kt` file for `transientMessage` and `Undo` (no matches).
- Fix idea: Draw the transient message, the task error and the calendar error once in `WallModeContent`, above the pager, so they show on both pages.

## RISK-FAILURE-6: The next sync erases an action's error, so a recurring task can stop recurring without a word
- Failure case: If he completes a recurring task and creating the next occurrence fails once, the message is wiped within about a second and the chore never comes back, instead of the wall telling him or trying again. If saving a reorder fails, the task jumps back to its old place and the "Failed to save position" message is wiped the same way.
- Where: `viewmodel/TaskWallViewModel.kt:776-780` (recurrence), `:1997-2000` (reorder), `:556-560` (the wipe).
- Promise broken: none listed.
- Trace:
  - `spawnNextRecurrence` sets `error` in `onFailure`, then calls `performRefresh` on the next line.
  - A refresh that succeeds runs `loadTasksForAllLists`, which sets `error = errors.firstOrNull()`, that is `null`.
  - Nothing retries the create. The completed original stays completed, so there is no open copy left.
  - The wording is also wrong: "Recurring task created but next instance failed" (`:778`) when the task was completed, not created.
  - Any other action error (complete, delete, priority) is erased the same way by whichever sync lands next, sometimes before the 10 s is up.
  - Voice completion (`VoiceCommandExecutor.kt:91-92`) never creates the next occurrence at all (see Hunches).
- How sure: high on the ordering. The message survives only when the refresh itself is skipped or fails.
- Fix idea: Keep action errors in their own field that a sync does not clear, and retry the next-occurrence create (or leave the task open) when it fails.

## RISK-FAILURE-7: The day planner plans as if the calendar were empty when the calendar fetch fails
- Failure case: If reading today's events fails at the moment he asks for a plan, Claude is told there are no events and the plan is laid over his real appointments, instead of the planner saying it could not read the calendar.
- Where: `viewmodel/TaskWallViewModel.kt:326-330` (`getOrElse { emptyMap() }`), `viewmodel/PhoneCaptureViewModel.kt:540` (`getOrElse { emptyList() }`), `capture/DayOrganizerCoordinator.kt:401`.
- Promise broken: none listed. `day-organizer.md` describes the plan as arranged around the calendar.
- Trace:
  - `generatePlan` calls `eventsProvider` once at `:401` and passes the list into the prompt.
  - Both ViewModels turn a failed `getEventsForDateRange` into an empty list with no log and no flag.
  - The plan then shows no "existing event" blocks, and Accept writes the new blocks over real ones.
  - The wall also reads only the selected calendar (`:329`), so events on his other calendars are never seen by the planner. That is outside my lens; noted for whoever reviews planning.
- How sure: high on the code. Low on frequency: the Claude call needs the network too, so this takes a Calendar-only failure.
- Fix idea: Let the provider return a `Result` and stop with a retryable error when it fails.

## RISK-FAILURE-8: Undo of a day plan reports failure as "Removed 0 events" and cannot be retried
- Failure case: If he taps Undo on an accepted plan and the deletes fail, the wall says "Removed 0 events from calendar" (or "Removed 3 events" when 5 were written), instead of saying some blocks are still on his calendar. The undo is already gone, so the events stay.
- Where: `viewmodel/TaskWallViewModel.kt:1257-1271`, `viewmodel/PhoneCaptureViewModel.kt:640-655`.
- Promise broken: S3 (undo deletes every event the plan created).
- Trace:
  - Both functions clear the undo state first, then loop over `deleteEvent`, counting only successes.
  - The count is shown as a plain success message. On the wall it lasts 2 s and is drawn on the tasks page only (see RISK-FAILURE-5).
  - On the wall, a partial accept followed by "Retry failed" adds ids inside the coordinator (`DayOrganizerCoordinator.kt:274`), but `retryFailedDayPlanBlocks` (`:1353-1367`) never refreshes `_planUndoState`, so the retried events are not covered by any undo. The phone does refresh it (`:619`).
- How sure: high.
- Fix idea: When any delete fails, keep the undo open with the ids that remain and say how many are still on the calendar.

## RISK-FAILURE-9: Wall: Undo of a voice delete can fail silently
- Failure case: If he deletes a task by voice, clicks Undo, and re-creating the task fails, the undo toast disappears and the task is gone for good with no message.
- Where: `viewmodel/TaskWallViewModel.kt:792-808`.
- Promise broken: none listed.
- Trace: `undoCompletion` clears `_undoState` at `:789`, then for `UndoAction.DELETE` calls `createTask(...).onSuccess { refresh() }` with no `onFailure`.
- How sure: high.
- Fix idea: On failure, set an error and put the undo state back so one more click tries again.

## RISK-FAILURE-10: Day planner errors show raw exception text, and the wall's only way out of an error throws the plan away
- Failure case: If Claude is overloaded during a plan, the wall shows "Claude rate limit or unavailable (529): overloaded_error: Overloaded" instead of "Claude's busy — try again in a minute". If every calendar write fails on Accept, the overlay says "Failed to create any events (4 error(s))." with only "Click to try again", and that click discards the finished plan and turns the microphone on, instead of retrying the writes.
- Where: `capture/DayOrganizerCoordinator.kt:455-458`, `:533-535`, `:602-605` (raw `e.message`), `:238-244` (all-failed accept), `viewmodel/TaskWallViewModel.kt:1322-1325`, `ui/components/DayOrganizerOverlay.kt:720-742`, `ui/screens/TaskWallScreen.kt:1076-1082`, `ui/components/PhoneDayPlanSheet.kt:230-235`.
- Promise broken: O5 for the all-failed case (only a partial failure keeps a retry). E5 is strained: with the encoder a retryable planner error cannot be closed, only retried.
- Trace:
  - Planner failures use `e.message` directly. `VoiceParsingCoordinator.errorToMessage` is not used here, so a bad key, no network, `max_tokens`, a refusal or a JSON parse error all show their internal text (for example "Not a JSON Object: ..." or "Text '9:00' could not be parsed at index 0").
  - Adjustment failures go to an Android toast with the same raw text (`MainActivity.kt:496-500`).
  - `acceptPlan` with zero successes sets `Error(canRetry = true)`. On the wall a click runs `retryDayOrganizer`, which is `cancelDayOrganizer()` (clears `currentPlan`) followed by `startDayOrganizer()` (starts listening).
  - In the Error state the wall handles only click and Escape/Back (`TaskWallScreen.kt:1076-1082`). There is no Dismiss row, so leaving takes: click (now listening), click (stop), click (dismiss "Didn't catch that").
  - On the phone the same state offers "Start over" and "Close"; both drop the plan.
- How sure: high.
- Fix idea: Map planner errors through the same message table as voice. Treat an all-failed accept like a partial one (keep the blocks, retry the writes), and give the wall's error card Retry and Dismiss rows like the voice error card.

## RISK-FAILURE-11: Wall: when Undo of a completion fails, the task is shown open although Google has it completed
- Failure case: If he completes a task, clicks Undo, and the un-complete call fails, the wall shows the task as open (with a 10 s error) instead of putting it back under Completed. At the next sync it silently moves to Completed.
- Where: `viewmodel/TaskWallViewModel.kt:786-791` and `:833-856`.
- Promise broken: S1 in spirit (the revert goes to the wrong state).
- Trace:
  - `undoCompletion` calls `uncompleteTask(undo.task)`, where `undo.task` is the copy saved before completing (`:731`), so it is an open task.
  - On failure `uncompleteTask` "reverts" with `applyTaskUpdate(task.id) { task }` (`:852`), which writes that same open copy.
  - The same function is correct when called from `toggleTaskCompletion`, where `task` is the completed one.
- How sure: high.
- Fix idea: Read the current task before the optimistic change and revert to that, not to the parameter.

## RISK-FAILURE-12: The phone tells him to "check the wall is online"
- Failure case: If the phone has no connection when a voice command is parsed, the voice sheet says "No connection — check the wall is online" instead of wording that fits a phone.
- Where: `capture/VoiceParsingCoordinator.kt:296-297`, shown as is at `ui/components/PhoneVoiceBottomSheet.kt:166` and `ui/components/PhoneDayPlanSheet.kt:136`.
- Promise broken: V3 gives this exact text, so the code matches the doc; the doc and the code are both wrong for the phone.
- Trace: `errorToMessage` is a companion function with no knowledge of the mode. Both ViewModels build the same coordinator (`PhoneCaptureViewModel.kt:114-116`), and the sheet prints `voiceState.message`. The unit test `VoiceErrorMessageTest.kt:27-29` pins the wall wording.
- How sure: high.
- Fix idea: Say "No connection — try again when you're online" for both modes.

## RISK-FAILURE-13: Offline writes are not refused, nothing is queued, and the message is raw text in a small pill for 10 s
- Failure case: If he completes a task while the wifi is up but the internet is not, the task shows completed for up to about 40 s, then jumps back with "Failed to complete task: Unable to resolve host "tasks.googleapis.com": No address associated with hostname" in the header's smallest text for 10 s, instead of a plain "Not saved — the wall is offline". The undo toast has already timed out by then.
- Where: `viewmodel/TaskWallViewModel.kt:726-758` (no `isOnline` check), `:756`, `:854`, `:873`, `:1931`, `:2028` (raw `error.message`), `:516-518` ("Failed to load task lists: UnknownHostException: ..."), `ui/screens/TaskWallChrome.kt:101-125`, `data/repository/GoogleTasksRepository.kt:107-119`.
- Promise broken: none listed.
- Trace:
  - Only voice, the planner and a manual sync check `isOnline` first (`:895`, `:1209`, `:641`).
  - `completeTask` is a get followed by an update, each with the client's default 20 s timeouts, so the revert can come 40 s after the click.
  - The pill prints the string with no line limit in `labelSmall`, and is not drawn in quiet or sleep mode.
  - There is no queue anywhere in the code. The one text that touches on it, "Offline: waiting for connection to sync" (`:645`), can be read as a promise that his changes will be sent later. They will not.
  - A 403 on the calendar shows "Calendar API denied access (403). Verify Calendar API is enabled for your OAuth client. ..." (`:1829`), which is a note to a developer.
- How sure: high on the text and the missing check. The 40 s figure is from library defaults, not measured.
- Fix idea: Refuse writes up front when `isOnline` is false with one plain sentence, and map exceptions to a few plain messages instead of printing `error.message`.

## RISK-FAILURE-14: The day planner's 60 s limit cannot interrupt a stalled request
- Failure case: If Claude accepts a plan request and then stalls, the wall stays on "Processing" for up to about 90 s (120 s with a slow connect) with no way to cancel by encoder, instead of giving up at 60 s.
- Where: `capture/DayOrganizerCoordinator.kt:427-431`, `:508-517`, `:570-579`, `capture/repository/ClaudeCaptureRepository.kt:61-65` (90 s read timeout), `capture/repository/ClaudeHttpClient.kt:135-183` (blocking call).
- Promise broken: O3.
- Trace:
  - `withTimeout(60 s)` wraps a blocking `HttpURLConnection` call. A coroutine timeout only takes effect at a suspension point, and there is none until the call returns.
  - The call returns when its own read timeout (90 s) fires. The retry loop's `delay` then throws the pending timeout, and the Error state appears.
  - The voice parser avoids this by running the call in a separate `async` and abandoning it (`VoiceParsingCoordinator.kt:184-225`). The planner does not.
  - `ui/screens/CalendarScreen.kt:443` and `TaskWallScreen.kt:1083` take no key action during Processing.
- How sure: medium. This follows from how `withTimeout` works with blocking code; I did not run it.
- Fix idea: Use the same `async` plus `withTimeoutOrNull` pattern as the voice parser.

## RISK-FAILURE-15: Any failure of the silent re-sign-in, including a network drop, signs the wall out
- Failure case: If a sync gets an auth error and the silent sign-in that follows fails for any reason (no network for that moment, Play Services busy), the wall drops to the sign-in screen with every task gone and stays there until someone touches it, instead of keeping the tasks on screen and trying again at the next sync.
- Where: `viewmodel/TaskWallViewModel.kt:598-618`, `:1747-1758`.
- Promise broken: none listed.
- Trace:
  - `attemptReauthAndRetry` sets `authState = NotAuthenticated` on every `onFailure`, without looking at the error.
  - The auto-sync loop skips while not authenticated (`:1752`), and `checkAuthState` runs only at start, so nothing tries again.
  - Signing in needs Google's account picker, which the encoder cannot drive.
- How sure: medium. The path is clear; how often an auth error is followed by a failed silent sign-in is unknown.
- Fix idea: Sign out only when the failure says sign-in is required. For anything else keep the session, show the wall as stale and retry.

## RISK-FAILURE-16: A reply Claude finished but that is not valid JSON is reported as "Couldn't reach Claude"
- Failure case: If Claude's voice reply ends normally but its text does not parse, the overlay says "Couldn't reach Claude — try again" instead of "Claude sent something unexpected — try again".
- Where: `capture/repository/ClaudeCaptureRepository.kt:626` and `:641`, `capture/VoiceParsingCoordinator.kt:291-302`.
- Promise broken: V3 (the table lists malformed JSON under `BadResponse`). The doc is right; the code is slightly off.
- Trace: `extractClaudeText` turns a bad envelope, `max_tokens` and `refusal` into `ClaudeError.BadResponse` (`ClaudeRequests.kt:105-124`), but `parseVoiceResponseJson` parses the inner text with `JsonParser.parseString(...).asJsonObject`, which throws a Gson exception. That is not a `ClaudeError`, so `errorToMessage` falls to its `else`.
- How sure: high on the mapping, low on it ever happening, since the call uses a JSON schema.
- Fix idea: Catch parse exceptions in `parseVoiceResponseJson` and rethrow them as `ClaudeError.BadResponse`.

## RISK-FAILURE-17: Phone photo capture drops the tasks that failed to save
- Failure case: If 2 of 7 scanned tasks fail to save, the phone shows "Added 5 tasks, 0 lists, 2 failed" once and closes the review, instead of keeping the 2 so he can try them again or at least naming them.
- Where: `viewmodel/PhoneCaptureViewModel.kt:942-967`.
- Promise broken: none listed (V10 covers voice only, and voice does this properly).
- Trace: `onCommitSucceeded` builds the count text from `summary.failures.size`, sets `parsedCapture = null`, removes the saved photo if there was one (`:954-959`), and never reads the failures' titles or reasons.
- How sure: high.
- Fix idea: When `failures` is not empty, keep the review open with only the failed tasks, as the voice draft does.

## Answers to the lead's questions

**Writes: does the screen revert, and is he told?** "n/a" means the screen is not changed before the call, so there is nothing to revert.

| Action | Wall: reverts | Wall: told | Phone: reverts | Phone: told |
|---|---|---|---|---|
| Complete | yes (`TaskWallViewModel.kt:752`) | yes, 10 s pill, tasks page only, raw text | n/a | yes, Today tab only |
| Un-complete (click a completed task) | yes (`:852`) | yes | n/a | yes, Today tab only |
| Undo a completion | to the wrong state (RISK-FAILURE-11) | yes | n/a | no (RISK-FAILURE-4) |
| Delete | yes (`:871`) | yes | n/a | no (RISK-FAILURE-4) |
| Undo a voice delete | n/a | no (RISK-FAILURE-9) | not offered | not offered |
| Priority | yes (`:1930`) | yes | no such action | |
| Set or remove recurrence | yes (`:2027`, `:2042`) | yes | no such action | |
| Skip occurrence | yes (`:2067`) | yes | no such action | |
| Next occurrence after completing | n/a | no, erased (RISK-FAILURE-6) | never created | |
| Reorder | yes, by a refresh (`:1999`) | no, erased by that refresh | no such action | |
| Pin to top | n/a | yes | no such action | |
| Voice add | n/a | yes, unsaved tasks return to the draft (`:984-992`) | n/a | yes (`:434-443`) |
| New list from voice fails | n/a, tasks go to the default list | yes, 2 s, tasks page only | n/a | no (`:430-432`) |
| Voice complete, delete, amend, reschedule | n/a | yes, Dismiss only, he must say it again | n/a | yes |
| Schedule a task (calendar event) | sheet closes | only on the calendar page (RISK-FAILURE-5) | no such action | |
| Delete calendar event | n/a | yes, calendar page | no such action | |
| Accept plan | partial keeps a retry; all-failed loses the plan (RISK-FAILURE-10) | yes | same | yes |
| Undo plan | n/a | wrongly, as "Removed 0 events" (RISK-FAILURE-8) | n/a | wrongly, same text |
| Photo commit | no such action | | n/a | count only, or hangs (RISK-FAILURE-3, -17) |

Editing a title, notes or a due date by hand, and moving a task between lists, have no code path in either ViewModel.

**Offline.** Refused up front on the wall: voice (`:895`), the planner (`:1209`), a manual sync (`:641`); the message for the first two is invisible on the calendar page. Refused up front on the phone: voice (`PhoneCaptureViewModel.kt:354`, `:375`), the planner (`:505`, `:682`). Everything else fails after the fact. Appears to work and is lost: undo of a voice delete (wall), delete and undo (phone), the next occurrence of a recurring task when only that call fails. Nothing is queued anywhere, and no text says so.

**Claude.** Fallback order and the error shown hold (V1). Messages and Retry/Dismiss hold for voice (V3) except RISK-FAILURE-12 and -16. The 60 s give-up holds for voice (V5) and not for the planner (RISK-FAILURE-14). `max_tokens` and a refusal become `BadResponse` and are not retried. A bad key shows "Claude API key looks wrong — check Settings" for voice and raw text for the planner (RISK-FAILURE-10).

**`suspendRunCatching`.** It rethrows `CancellationException` in its one definition, so every use is covered. The harm is the reverse case in RISK-FAILURE-3, where the rethrown exception is a timeout nobody catches.

**Partial success.** Paging and one-list failures: RISK-FAILURE-1. Calendars: the wall loads one calendar at a time, so there is no some-but-not-others case. Multi-task voice add: handled well.

**Weather.** A failed fetch returns an empty map and the tints go away; a stale forecast is not shown as current, with one small exception under Hunches.

**Wall errors and the encoder.** The header pill and the calendar error text cannot be reached by the encoder; the pill clears itself after 10 s and the calendar text clears at the next calendar load. The voice error card works with rotate and click. The planner error card does not offer Dismiss (RISK-FAILURE-10).

## Checked and fine
- S1, completing reverts on failure and clears the undo: `viewmodel/TaskWallViewModel.kt:749-757`.
- S5, `getTasks` reads every page, and a failed page fails the whole call rather than returning a short list: `data/repository/GoogleTasksRepository.kt:83-94`.
- A sync that fails outright keeps the lists already on screen, and the header turns to "Stale: last sync ..." after 30 minutes: `viewmodel/TaskWallViewModel.kt:510-524`, `ui/components/ClockHeader.kt:120-139`.
- A sync starts as soon as the connection returns, and the backoff is reset: `viewmodel/TaskWallViewModel.kt:296-308`.
- `suspendRunCatching` rethrows cancellation: `util/ResultExt.kt:18-19`. So do the Claude retry loop (`capture/repository/ClaudeHttpClient.kt:79-80`), the web lookup (`ClaudeCaptureRepository.kt:610-611`) and the parse result handler (`capture/VoiceParsingCoordinator.kt:253`).
- V1, fallback only on `Overloaded`, once, and the primary error is rethrown: `capture/repository/ClaudeCaptureRepository.kt:372-383`. 429, 500, 503 and 529 map to `Overloaded`: `ClaudeHttpClient.kt:31`.
- V3, the five messages match the table: `capture/VoiceParsingCoordinator.kt:291-302`. Retry and Dismiss rows on the wall: `ui/screens/TaskWallVoiceOverlay.kt:333-381`, keys at `ui/screens/TaskWallScreen.kt:1116-1135`. The calendar page's copy at `CalendarScreenOverlays.kt:407` was not read in full.
- V4, Retry replays the stored transcript: `capture/VoiceParsingCoordinator.kt:127-140`. It survives a failure because `clearMetadata` leaves it alone (`:262-268`).
- V5, the voice parse is abandoned at 60 s with a retryable error, and this one does work against a blocking call: `capture/VoiceParsingCoordinator.kt:184-230`.
- `max_tokens` and `refusal` become `BadResponse` (`capture/repository/ClaudeRequests.kt:111-124`) and are not retried (`ClaudeHttpClient.kt:84-86`).
- V10, a save that saved nothing is never Done, and failed tasks go back on the draft: `capture/VoiceCommandExecutor.kt:227-231`, wall `TaskWallViewModel.kt:975-993`, phone `PhoneCaptureViewModel.kt:426-444`.
- O5 for a partial failure: `capture/DayOrganizerCoordinator.kt:245-251`; the wall keeps the overlay and the phone keeps the sheet (`PhoneCaptureViewModel.kt:611`).
- No Claude key: the words are kept in a draft with a note, nothing is lost: `capture/VoiceParsingCoordinator.kt:165-176`.
- A key that fails validation is not saved and the old one stays: `viewmodel/TaskWallViewModel.kt:2105-2117`.
- Weather failure returns nothing rather than old data, and the cache is keyed by date and ignored after 3 hours: `data/repository/WeatherRepository.kt:53-56`, `:207-210`.
- A delete that fails puts the task back: `viewmodel/TaskWallViewModel.kt:869-874`.

## Hunches
- Voice completion on the wall and every completion on the phone never create the next occurrence of a recurring task (`VoiceCommandExecutor.kt:91-92`, `PhoneCaptureViewModel.kt:293-297`). Outside my lens, but it loses a chore silently.
- The plan undo toast is drawn only on the tasks page and the encoder's undo click only handles task undo (`TaskWallScreen.kt:978-983`, `:1798-1803`), so plan undo may not be usable by encoder at all. For the planning reviewer.
- `voice-pipeline.md` says the phone coordinator has `dayPlanAvailable = false`; no such field exists in the code, and the phone hands DAY_PLAN to the planner (`PhoneCaptureViewModel.kt:184-195`). The doc is out of date (V14).
- `voice-pipeline.md` says an empty transcription falls back to a preview; the code shows a "Didn't catch that" error with Dismiss only (`VoiceParsingCoordinator.kt:150-156`). The doc is out of date (V15).
- Calendar events are read with `setMaxResults(500)` and no paging (`GoogleCalendarRepository.kt:98-105`); a range with more than 500 events would be cut short silently.
- A calendar load that fails with an exception whose message is null sets `calendarError = null`, so nothing is shown (`TaskWallViewModel.kt:1519-1522`).
- When a calendar load fails after moving to another month, the old month's events stay in state and the new month draws empty with only one line of secondary text.
- DataStore writes run in bare `viewModelScope.launch` blocks (`TaskWallViewModel.kt:719`, `:1422`, `:1706`, `:1721`, `:1739`); a disk error there would crash the app. So would `settingsRepository.selectedTaskListId()` at `:453` and `authManager.signOut()` at `:1695`.
- On Android 6, `ConnectivityMonitor.onAvailable` sets online without checking that the network is validated (`util/ConnectivityMonitor.kt:25-27`), so the green dot can show with no internet. For the Android 6 reviewer.
- A wrong weather key or a city that cannot be found gives no weather and no message (`WeatherRepository.kt:53-66`).
- While syncs keep failing, the forecast in memory is never refreshed (`TaskWallViewModel.kt:700`), so after a day offline today's tint comes from yesterday's forecast.
- A very long dictation that hits `max_tokens` shows "try again", and Retry replays the same words into the same limit; the only way out is Dismiss, which loses the dictation.
- `isCalendarForbidden` treats any error whose text contains "403" as a permission problem (`TaskWallViewModel.kt:1799-1807`).
- The phone has no periodic sync and no refresh on resume (`PhoneCaptureViewModel.kt:231`, only manual and after actions); the "Updated ..." line does show its age.
