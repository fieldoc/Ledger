# moment-account findings

Reviewer: moment-account. Three moments followed end to end in wall and phone mode: completing a task and undoing it, the Google sign-in expiring, and first launch. Everything below was read from the code in this checkout. Nothing was built, run or tried on the tablet.

Paths are under `app/src/main/java/com/example/todowallapp/` unless they start with `docs/`.

## ACCOUNT-1: On the wall, clicking the next task within 5 seconds undoes the previous one instead
- Failure case: If he completes "Take out garbage", turns one detent to "Water plants" and clicks within 5 seconds, the wall puts "Take out garbage" back as not done and does nothing to "Water plants", instead of completing the second task. He believes he ticked two tasks and has ticked none.
- Where: ui/screens/TaskWallScreen.kt:978-984 (any click while the undo toast shows is an undo), :656-736 (turning never dismisses the toast), viewmodel/TaskWallViewModel.kt:813-820 (5 s timer)
- Promise broken: none listed directly (S2 only says undo lasts 5 s). It works against the project's own test of "does it remove mental overhead": he has to count to five between tasks.
- Trace:
  - `completeTask` calls `showUndo`, so `undoState != null` for 5 s (TaskWallViewModel.kt:731, 813-820).
  - MainActivity.kt:584 passes `undoVisible = undoState != null`.
  - In the key handler, `if (undoVisible && !isModalOverlayOpen && isClickDown)` runs `onUndo()` and returns before the focused task is looked at (TaskWallScreen.kt:978-984).
  - `navigateUp` and `navigateDown` only call `wakeUp()` and move focus; neither calls `onDismissUndo` (TaskWallScreen.kt:656-736).
  - The toast reads `Completed "…"  Undo  Dismiss` and neither word takes encoder focus, so nothing on screen says the next click means Undo while the coral glow sits on a different task.
- How sure: high. The only thing I could not check is how often he completes two tasks inside 5 seconds in real use.
- Fix idea: Let a turn of the encoder dismiss the undo toast (the gesture has moved on), so click-means-undo holds only while focus is still on the task just completed.

## ACCOUNT-2: A failed task fetch is shown as an empty list, with "Synced just now" and, when idle, "All clear."
- Failure case: If the list of lists loads but the tasks of one or more lists fail to load (a timeout, a 403 rate limit, a dropped connection part-way through), the wall shows those lists with no tasks and "Synced just now" instead of keeping the tasks it had. If every list fails, or the very first load fails, the wall shows "Nothing pending. Enjoy the calm or capture something new." and, 30 seconds later in quiet mode, "All clear." The phone does the same thing with no error at all.
- Where: viewmodel/TaskWallViewModel.kt:546-560, :510-524; ui/screens/TaskWallScreen.kt:1554-1557; ui/screens/TaskWallChrome.kt:252-258, :324-335; viewmodel/PhoneCaptureViewModel.kt:986
- Promise broken: none listed. It breaks the brief's "a wall he can't trust is worse than a missing feature".
- Trace:
  - `loadTasksForAllLists` turns each failed `getTasks` into `emptyList()` (TaskWallViewModel.kt:548-551), then sets `lastSyncTime = LocalDateTime.now()` even when there were errors (:556-560).
  - `loadTaskLists` writes that result into `allTaskLists`, replacing the tasks that were on screen (:500-507). `keepInFlightTasks` only protects tasks with a completion in flight.
  - The only sign is the error badge, which removes itself after 10 s (TaskWallChrome.kt:103-106) and is not drawn at all in quiet or sleep mode (TaskWallScreen.kt:1451).
  - When the first `getTaskLists` fails (not an auth error), `allTaskLists` stays empty and `isLoading` goes false (:516-521), so `taskLists.isEmpty()` shows `EmptyState` (TaskWallScreen.kt:1557).
  - Quiet mode builds its list from the same data and prints "All clear." when it is empty (TaskWallChrome.kt:252-258).
  - Phone: `tasksRepository.getTasks(list.id).getOrElse { emptyList() }` with no message (PhoneCaptureViewModel.kt:986).
- How sure: high on what the code does. I could not check how often a single list fails on the tablet's wifi; the Google client's default timeout is 20 s and no other timeout is set (data/repository/GoogleApiTransportFactory.kt:23-25).
- Fix idea: On a failed `getTasks`, keep that list's previous tasks and do not move `lastSyncTime`. Give the wall a distinct "couldn't load" state so an empty screen only ever means there is nothing to do.

## ACCOUNT-3: An auth failure while loading after sign-in is thrown out of the ViewModel and crashes the app, on every start
- Failure case: If Google accepts the sign-in but refuses the Tasks token (consent revoked or needing to be given again, a `UserRecoverableAuthIOException`, or a 401), the app closes instead of showing the sign-in screen. Because the same load runs at every start, it closes again each time he opens it.
- Where: viewmodel/TaskWallViewModel.kt:428-476 (`onSignedIn`), :510-515 and :541-544 (the throws), :395-422 (start-up path), :598-607 (re-auth path)
- Promise broken: S7 (repositories return `Result`; here a failure is turned back into a throw with nothing to catch it)
- Trace:
  - `loadTaskLists` rethrows an auth failure "so performRefresh can attempt re-auth" (:511-515), and `loadTasksForAllLists` does the same (:544).
  - `performRefresh` wraps its call in `suspendRunCatching` (:658), so that caller is safe.
  - `onSignedIn` calls `loadTaskLists(savedTaskListId)` directly inside `viewModelScope.launch { signInMutex.withLock { … } }` with no catch (:429-456).
  - `viewModelScope` has no exception handler, so the throw reaches the thread's default handler and the process dies.
  - `onSignedIn` is reached from `checkAuthState` at every start (:402, :416), from the sign-in result (MainActivity.kt:229) and from `attemptReauthAndRetry` after a successful silent sign-in (:605).
- How sure: high that the throw is uncaught. Medium on how often Google gives "sign-in fine, Tasks token refused"; I could not produce it without a device. A revoked consent more often fails the silent sign-in first, which lands in ACCOUNT-4 instead.
- Fix idea: Catch the auth failure inside `onSignedIn` and go to `NotAuthenticated` with a message, the same end state the failed silent sign-in uses.

## ACCOUNT-4: When the silent re-sign-in fails for any reason, the wall becomes a bare sign-in screen with no explanation and never recovers by itself
- Failure case: If a sync hits an auth error and the silent re-sign-in then fails, including for a passing reason such as no network at that second or Play services updating itself, the wall replaces all his tasks with the "Connect to Google Tasks" card instead of keeping the tasks and trying again. There is no "session expired" text, and it stays that way until someone taps "Sign in with Google" on the glass.
- Where: viewmodel/TaskWallViewModel.kt:598-618, :636-673, :1747-1757; MainActivity.kt:281-289; data/repository/GoogleTasksRepository.kt:245-252
- Promise broken: E1 in spirit (recovering needs touch: the account picker and consent screens belong to Google)
- Trace:
  - `isAuthError` counts `UserRecoverableAuthIOException` as an auth error (GoogleTasksRepository.kt:249). Its subclass `GooglePlayServicesAvailabilityIOException` is what the Google client throws while Play services is missing or updating.
  - `attemptReauthAndRetry` treats every `silentSignIn` failure the same: `authState = NotAuthenticated` and `error = "Session expired. Please sign in again."` (:608-614).
  - `MainActivity` draws `SignInScreen(error = signInError)` for `NotAuthenticated` (MainActivity.kt:281-283). `signInError` is a local variable; `uiState.error` is never shown on that screen, so the message is lost.
  - The auto-sync loop skips while not authenticated (:1752) and `observeConnectivity` only refreshes when authenticated (:302), so nothing tries again.
  - The `UserRecoverableAuthIOException` carries an intent that would let him re-consent in place. Nothing reads it.
  - Also: the "retry" passed to `attemptReauthAndRetry` from `performRefresh` is `performRefresh(...)` itself, called while `refreshMutex` is still held, so it returns at `if (refreshMutex.isLocked) return false` (:639, :663). Recovery after a successful re-sign-in works only because `onSignedIn` reloads everything.
  - A plain `GoogleAuthIOException` (for example the account removed from the tablet) is not counted as an auth error, so it shows as a 10-second "Failed to load task lists" badge and the old tasks stay up (see ACCOUNT-7).
- How sure: high on the code path. Medium on triggers: I could not check on the tablet whether "Sign in with Google" and Google's screens can be driven by the encoder's keys. `SignInScreen` has no key handling or focus request of its own (ui/screens/SignInScreen.kt:130-142).
- Fix idea: Only sign out on a definite "sign-in required" answer; for anything else keep the tasks, show "Can't reach Google, retrying", and retry on the sync timer. Pass the session-expired text to `SignInScreen`.

## ACCOUNT-5: A recurring task is duplicated by Undo, and stops recurring when completed from the phone or by voice
- Failure case (a): If he completes a recurring task on the wall and then undoes it, the wall shows two copies (the original, open again, and the next occurrence) instead of one.
- Failure case (b): If he completes a recurring task with the phone's checkbox, or by saying "complete …" on either device, no next occurrence is created, so the task never comes back.
- Where: viewmodel/TaskWallViewModel.kt:742-748, :766-781, :786-791, :998-1013; viewmodel/PhoneCaptureViewModel.kt:283-320, :449-459; capture/VoiceCommandExecutor.kt:91-92
- Promise broken: A2 in spirit (the shared voice path does not do what the encoder path does); otherwise none listed
- Trace:
  - `completeTask` success calls `spawnNextRecurrence` at once (:745-747), well inside the 5 s undo window.
  - `undoCompletion` only calls `uncompleteTask(undo.task)` (:791). Nothing deletes the task that was spawned.
  - `spawnNextRecurrence` is called from nowhere else. The phone's `toggleTaskCompletion` and both voice COMPLETE paths call `tasksRepository.completeTask` and stop.
  - Smaller: when the spawn fails the badge says "Recurring task created but next instance failed" for 10 s and the recurrence ends there (:776-779).
- How sure: high.
- Fix idea: Delay the spawn until the undo window closes (or remember the spawned id and delete it on undo), and move the spawn into one shared place that the phone and `VoiceCommandExecutor.complete` also use.

## ACCOUNT-6: When Undo's own API call fails, the wall shows the task as open although Google has it completed; the phone says nothing
- Failure case: If he clicks Undo and the un-complete call fails (offline at that moment, timeout), the wall shows the task back in the open list instead of leaving it in Completed, with a 10-second "Failed to uncomplete task" badge. The next sync silently moves it to Completed again. On the phone the failure is not reported at all: the task just stays completed.
- Where: viewmodel/TaskWallViewModel.kt:786-791, :833-857; viewmodel/PhoneCaptureViewModel.kt:322-331
- Promise broken: S1 (the revert on failure goes to the wrong state)
- Trace:
  - `undoCompletion` passes `undo.task`, the snapshot taken before completion, so it is an open task (:731, :791).
  - `uncompleteTask(task)` on failure runs `applyTaskUpdate(task.id) { task }` (:852). That is right when `task` is the completed card he clicked, but here `task` is the open snapshot, so the "revert" leaves it open.
  - Phone: `tasksRepository.uncompleteTask(...)` result is ignored, then a refresh (:328-329).
  - Related, voice delete: `undoCompletion`'s DELETE branch re-creates the task and has no failure branch (:794-806), so a failed undo of a spoken delete shows nothing.
- How sure: high.
- Fix idea: On failure put back the state that was on screen before the undo (completed), and surface the error on the phone.

## ACCOUNT-7: In quiet mode and in portrait the wall gives no sign that its tasks are old
- Failure case: If sync has been failing for hours for a reason that does not sign him out (a non-recoverable Google auth error, repeated 5xx or 403, a network that reports itself online but is not), the idle wall keeps showing the same next two or three tasks as if current. In portrait, even when awake, the only sign is a sage "online" dot.
- Where: ui/components/ClockHeader.kt:177, :190-206; ui/screens/TaskWallScreen.kt:1443, :1450-1451; viewmodel/TaskWallViewModel.kt:569-578
- Promise broken: none listed (C6 only says the dot is sage when online)
- Trace:
  - The sync line is drawn only when `!isAmbientMode` (ClockHeader.kt:177). The wall goes quiet after 30 s idle, which is its normal state.
  - With `compact = screenWidthDp < 720` (TaskWallScreen.kt:1443; portrait on this tablet is 600 dp) the "Stale: last sync 3h ago" text is dropped and only the dot stays (ClockHeader.kt:196). The dot's colour follows `isOnline` alone (:194).
  - `lastSyncSuccess` is passed into `ClockHeader` and never read there. The comment "keep failure visible so staleness is apparent" (TaskWallViewModel.kt:573) describes something the UI does not do.
  - The error badge lasts 10 s and is hidden in quiet mode.
- How sure: high on the code. I could not check which way up the tablet hangs; the code comments talk about portrait as a real case.
- Fix idea: In quiet mode and in compact mode, show a small amber "last synced 3h ago" once the data is older than about two sync intervals, and colour the dot from sync health as well as connectivity.

## ACCOUNT-8: After a cold start more than about an hour after the last sign-in, the wall can stop on the sign-in screen although the saved account still works
- Failure case: If the app is started fresh (after a crash, a reboot, a new release install) and Play services takes more than 3 seconds to answer, or the wifi is not up yet, he sees "Sign in with Google" instead of his tasks, and it stays there until he taps it.
- Where: auth/GoogleAuthManager.kt:66-70; viewmodel/TaskWallViewModel.kt:220, :395-422
- Promise broken: none listed
- Trace:
  - `isSignedIn()` returns false when `account.isExpired` (GoogleAuthManager.kt:68). That flag follows the sign-in's ID token, which lasts about an hour, not the Tasks grant.
  - `checkAuthState` then shows `NotAuthenticated` at once and tries `silentSignIn` under `withTimeout(3_000)` (:408-414).
  - On timeout or failure it sets `NotAuthenticated` again and stops (:417-419). Nothing retries when the network comes back (:302 needs `Authenticated`).
  - The saved account alone is enough for `GoogleAccountCredential`, which is all the repositories use (data/repository/GoogleTasksRepository.kt:35-40).
- How sure: medium. The control flow is certain. That `isExpired` turns true about an hour after sign-in is from my knowledge of the Google Sign-In library, not from a source in this repo, and I could not time a cold start on the tablet (2 GB, known to swap).
- Fix idea: Treat a saved account as signed in whether or not its ID token has expired, and let the first API call decide; keep the silent sign-in as a background refresh with a retry.

## ACCOUNT-9: On the phone, granting calendar access wipes the voice draft or the day plan that asked for it
- Failure case: If he says "plan my day" (or has a voice draft with a timed item) on the phone, is asked for calendar access and grants it, the sheet is closed and the request is gone instead of the plan carrying on.
- Where: MainActivity.kt:224-235, :268-272, :985; viewmodel/TaskWallViewModel.kt:437-442; viewmodel/PhoneCaptureViewModel.kt:217-229, :551-563
- Promise broken: O6 (the plan carries on once access is granted)
- Trace:
  - The grant returns through `handleSignInResult`, which calls `wallViewModel.onSignedIn(account)` (MainActivity.kt:229).
  - `onSignedIn` sets `isLoading = true` and `hasCalendarScope = true` in one update (TaskWallViewModel.kt:437-442).
  - `LaunchedEffect(authState, isLoading, selectedMode)` computes `sessionReady = Authenticated && !isLoading` = false and calls `setSessionReady(false)` (MainActivity.kt:268-270).
  - `setSessionReady(false)` replaces the whole phone state with a fresh `PhoneCaptureUiState`, so `showDayPlanSheet`, `dayPlanNeedsCalendar` and `showVoiceSheet` are all false (PhoneCaptureViewModel.kt:223-227). It also drops a scanned capture waiting for review (`parsedCapture`).
  - `LaunchedEffect(calendarAvailable)` then calls `onCalendarAccessChanged(true)`, which only resumes when `showDayPlanSheet && dayPlanNeedsCalendar` (:558). Both were just cleared. The first effect is declared in the parent and is dispatched first.
  - The same wipe happens whenever the wall ViewModel re-signs-in silently while he is using the phone.
- How sure: medium-high. The ordering of the two effects is by reasoning about Compose, not by running it. This sits in the day-planner reviewer's area too; I report it because it is part of the first-launch permission path.
- Fix idea: Do not tie the phone's session to the wall ViewModel's `isLoading`; reset phone state only on a real sign-out.

## ACCOUNT-10: On the phone, a checked task does not change until Google answers, and a failure leaves it unchanged with an error card
- Failure case: If he taps a checkbox on the phone on a slow connection, nothing changes on screen until the complete call and then a full reload of every list have both returned, instead of the task ticking at once. A second tap in that gap sends the same call again.
- Where: viewmodel/PhoneCaptureViewModel.kt:283-320; ui/components/PhoneTaskItem.kt:139-141
- Promise broken: S1 (updates the screen first and reverts on failure). CLAUDE.md states it for the app as a whole; only the wall does it.
- Trace:
  - `toggleTaskCompletion` calls the repository first (:293-297); the list on screen only changes inside `refreshTaskListsWithIndicator()` after success (:311).
  - `PhoneTaskItem` draws `task.isCompleted` straight from state, with no local pressed state (PhoneTaskItem.kt:139).
  - The undo snackbar also waits for the API call, and its 5 s start then (:302-309), which does match S2.
- How sure: high.
- Fix idea: Apply the change to `taskLists` before the call and put it back on failure, as the wall does. If the phone is meant to differ, the doc line needs to say so.

## ACCOUNT-11: After a completion, encoder focus rides down into the Completed section with the card
- Failure case: If he completes the first of ten open tasks, the glow follows that card to the bottom of the folder instead of resting on the next open task. The next open task is now nine detents back up, and a click where he is (once the undo toast has gone) un-completes the task he just finished.
- Where: ui/screens/TaskWallFocusModel.kt:163-171, :206-211; ui/screens/TaskWallScreen.kt:541-551, :771-776
- Promise broken: none listed (D1 describes the card drifting, not the focus)
- Trace:
  - A task's focus key is `task-<folder>-<id>` whether it is open or completed (TaskWallFocusModel.kt:64).
  - The newly completed task has the newest `completedAt`, so it is first in `shownCompletedTasks` (`take(5)`, :170) and gets a `COMPLETED_TASK` stop with the same key (:206-211).
  - `selectedFocusKey` is therefore still in `focusIndexByKey`, so the fallback that would pick another task never runs (TaskWallScreen.kt:541).
  - A click on a `COMPLETED_TASK` toggles it back (TaskWallScreen.kt:771-776).
  - One side effect is kind: a click that arrives just after the 5 s runs out still un-completes the same task, 350 ms later, so a late Undo does what he meant.
- How sure: high on where focus goes. Whether this is wanted is a design call I could not find written down.
- Fix idea: After a completion, move focus to the task that took the completed one's place, and leave Undo to the toast.

## ACCOUNT-12: Completing a parent leaves its open subtasks behind as loose top-level tasks
- Failure case: If he completes a parent task that still has three open subtasks, the parent drifts to Completed and the three subtasks stay in the list as ordinary un-indented tasks with no parent line and no parent in the breadcrumb, instead of going with the parent or staying visibly attached to it.
- Where: ui/screens/TaskWallFocusModel.kt:174-188; ui/screens/TaskWallScreen.kt:481-483; viewmodel/TaskWallViewModel.kt:726-748
- Promise broken: D3 (subtasks are indented under their parent with a connecting line, always visible)
- Trace:
  - `completeTask` changes only the one task (:733-737).
  - `buildPendingTaskGroups` takes parents from the pending tasks only (:175), so the children of a completed parent fall into the "orphan" branch and become groups of their own (:185-187).
  - The breadcrumb looks the parent up in `pendingGroups` and finds nothing (TaskWallScreen.kt:481-483).
  - Undo restores the picture, because the parent is pending again.
- How sure: medium. The local behaviour is certain. I could not check whether the Google Tasks API completes the children on its side when a parent is completed. If it does, the wall is wrong only until the next sync (up to 5 minutes, since a plain completion does not trigger a refresh), but then Undo re-opens only the parent and leaves the children completed.
- Fix idea: Decide the rule (complete the children with the parent, or keep them shown under the completed parent) and make undo reverse the same set.

## ACCOUNT-13: Completing a scheduled task from the calendar page offers no Undo, and leaves a hidden one armed
- Failure case: If he completes a task from an event's menu on the calendar page, he gets no undo toast, instead of 5 seconds to take it back. If he then switches to the tasks page inside those 5 seconds and clicks anything, that click undoes the completion.
- Where: MainActivity.kt:733; ui/screens/CalendarScreen.kt:630, :1004; ui/screens/TaskWallScreen.kt:1814-1819, :978-984
- Promise broken: S2 (undo lasts 5 s for a completion)
- Trace:
  - `onCompletePromotedTask = viewModel::completeTaskById` runs the normal `completeTask`, which sets `undoState` (TaskWallViewModel.kt:1378-1381, :731).
  - `UndoToast` is only composed inside `TaskWallScreen`; there is no undo anywhere in `CalendarScreen.kt` or `CalendarScreenOverlays.kt`.
  - `undoVisible` is still true if the tasks page comes to the front in time, and its key handler turns the first click into `onUndo()`.
- How sure: high.
- Fix idea: Draw the undo toast above the pager in `WallModeContent` so both pages share it.

## ACCOUNT-14: The wall cannot be set up, or signed in again, with the encoder alone
- Failure case: If he has only the encoder to hand, he cannot get past these steps: Google's account picker and consent screens (first sign-in, any re-sign-in, and the calendar grant), typing the Claude API key, and typing the weather key and location. Without the Claude key, voice still records but saves the raw sentence as one task ("No Claude API key — add one in Settings for smart parsing"), and Plan my day and "Add by voice" are hidden.
- Where: ui/screens/SignInScreen.kt:130-142; ui/components/SettingsPanel.kt:308-310; ui/screens/CalendarScreen.kt:686-693; capture/VoiceParsingCoordinator.kt:165-176; ui/screens/TaskWallChrome.kt:338-341
- Promise broken: E1 for the Claude key (it needs letter keys). The rest is Google's UI.
- Trace:
  - What the encoder can do: the mode selector (ui/screens/ModeSelectorScreen.kt:96-117), opening the calendar grant (CalendarScreen.kt:689-690), Switch mode and Sign out with a confirming second click (SettingsPanel.kt:254-272), every wall overlay I passed through.
  - What needs touch: the sign-in button has no key handling of its own, and what follows is Google's screen; the Claude and weather rows are "typed by touch" by the code's own comment (SettingsPanel.kt:308-310); "Sync now" on the empty state and the clock's tap-to-sync are touch only, so there is no encoder way to force a sync.
  - The microphone permission dialog is the system's. Whether the encoder can press Allow on Android 6 I could not check.
- How sure: high for the Claude key and the sync button. Not checkable from code for Google's screens and the system permission dialog.
- Fix idea: Accept this for first setup, but make sure nothing in day-to-day running leads back to these screens (ACCOUNT-4, ACCOUNT-8), and add Sync now as a settings row.

## ACCOUNT-15: Small things on the launch path
- Failure case (a): If he backs out of Google's account picker, the sign-in screen shows "Sign-in failed: 12501 - 12501: " instead of nothing or a plain sentence (auth/GoogleAuthManager.kt:97-99, MainActivity.kt:231-233).
- Failure case (b): If the saved mode takes longer to read than the sign-in check, every start shows "Choose your mode" for a moment before the wall, because the mode starts as null, which is also the value for "never chosen" (MainActivity.kt:191, :300-306). A click in that moment picks Wall.
- Failure case (c): If a calendar grant is cancelled or fails, nothing is shown: `signInError` is set, but the screen that draws it is not on screen (MainActivity.kt:243-247).
- Where: as above
- Promise broken: none listed
- Trace: (a) every `ApiException` is formatted as code plus message, and 12501 is "cancelled". (b) `collectAsStateWithLifecycle(initialValue = null)` and the `when (selectedMode) { null -> ModeSelectorScreen … }` branch. (c) `handleSignInResult` is shared by both launchers.
- How sure: high for (a) and (c). Medium for (b): I could not time DataStore against the auth check on the tablet.
- Fix idea: Treat 12501 as a quiet cancel; use a third "not loaded yet" value for the mode and draw nothing until it arrives.

## ACCOUNT-16: Undo clicked while the completion is still on its way can be overwritten by it
- Failure case: If he clicks Undo within about a second of the completion, while the complete call is still in flight, and the complete call's write lands after the un-complete call's write, the task ends up completed on Google and on the wall, instead of open as he asked.
- Where: viewmodel/TaskWallViewModel.kt:736-748, :839-848; data/repository/GoogleTasksRepository.kt:107-134
- Promise broken: S6 in spirit
- Trace: each call is a read then a write with no ordering between the two calls; `inFlightTaskIds` is a set, so the first call to finish removes the id while the other is still running (:743, :846); whichever result arrives last is written to the screen.
- How sure: low. It needs the first call's write to be slower than both of the second call's requests.
- Fix idea: Queue changes per task so the un-complete starts only after the complete has finished.

## Checked and fine
- E3 and E4: a single click on a task waits out the 350 ms window, and a turn, a wake or an overlay click cancels it. TaskWallScreen.kt:1341-1365, :1335-1340, :949-957; TaskWallFocusModel.kt:108-152.
- S1 on the wall: completion updates the screen first and reverts on failure, and the undo offer is withdrawn. TaskWallViewModel.kt:733-757.
- S2: 5 s on the wall (TaskWallViewModel.kt:221, :813-820) and 5 s as a snackbar on the phone (PhoneCaptureViewModel.kt:305-309; PhoneRoot.kt:129-140).
- S5: `getTasks` pages until there is no next page token. GoogleTasksRepository.kt:79-94.
- S6: a sync landing during a completion keeps the local copy. TaskWallViewModel.kt:486-490; TaskListOps.kt:33-47.
- S7: every repository call I followed returns `Result` and runs in `withContext(Dispatchers.IO)`. GoogleTasksRepository.kt:60-236; GoogleCalendarRepository.kt:69-144.
- A1: the auth manager and repositories are built only in `AppContainer`. di/AppContainer.kt:36-57.
- A5: immersive mode and keep-screen-on are re-applied in `onResume` and on window focus gained. MainActivity.kt:125-135, :137-167.
- Android 6 permission dialog against immersive mode: immersive is re-applied only when the window regains focus or resumes, never on a timer, so I found nothing that would hide or dismiss the microphone dialog while it is up. MainActivity.kt:130-135.
- The light sensor uses `Sensor.TYPE_LIGHT`, which needs no permission. The CAMERA permission in the manifest is for the phone's document scanner only. ui/screens/TaskWallAmbient.kt:242-266.
- Wrong mode chosen: he can get back. Wall: Settings, Switch mode, click twice within 3 s, all by encoder (SettingsPanel.kt:254-262; MainActivity.kt:313). Phone: Settings tab (MainActivity.kt:364).
- Mode selector works with rotate and click and has a visible focus state. ModeSelectorScreen.kt:96-117, :274-290.
- First launch on the wall starts focus on the view switcher, not the microphone. TaskWallScreen.kt:527-538.
- Zero lists or zero tasks: the three header stops always exist, so the encoder is never stranded. TaskWallFocusModel.kt:193-195.
- Sync recovers by itself once he signs in again: `onSignedIn` re-initializes both repositories, reloads and restarts the sync timer. TaskWallViewModel.kt:445-473.
- A plain expired access token is handled by `GoogleAccountCredential` itself, so the paths in ACCOUNT-3 and ACCOUNT-4 start only for revoked or blocked access. (From knowledge of the library; the app adds nothing here. GoogleTasksRepository.kt:35-40.)
- Claude key missing: voice falls back to a plain preview that he can cancel, with a message naming Settings. VoiceParsingCoordinator.kt:165-176. The planner gives a non-retry error. DayOrganizerCoordinator.kt:394-399.
- Claude key rejected (401 or 403): mapped to `BadApiKey`, not retried, shown as "Claude API key looks wrong — check Settings". ClaudeHttpClient.kt:30, :81-82; VoiceParsingCoordinator.kt:294-295.
- A key is saved only after it validates, on both modes. TaskWallViewModel.kt:2105-2117; PhoneCaptureViewModel.kt:745-761.
- Calendar scope missing: the calendar page shows an access card, and a click on it starts the grant. CalendarScreen.kt:686-693, :848-850.
- Phone shows how old its data is ("Updated … ago") and keeps a load error on screen until dismissed. PhoneTodayScreen.kt:171-176, :200-216.

## Hunches
- The phone has no sync timer of its own; I saw refreshes only at sign-in, after an action and on the refresh button. The wall ViewModel's 5-minute sync still runs in phone mode but feeds a state the phone does not draw (S4).
- If the wall dims during the 30 s a system permission dialog is up, voice then starts on a dimmed wall; I did not trace what the overlay looks like in that state.
- `deleteTask` on the phone ignores a failure (PhoneCaptureViewModel.kt:338-340).
- A completion that fails on an auth error reverts with no message, because `retryAfterAuthFailure` returns before the error is set (TaskWallViewModel.kt:755).
- If the first completion's API call fails after a second task has been completed by touch, the second task's undo is cleared with it (TaskWallViewModel.kt:753-754).
- The "Calendar access needed - press Enter to grant" text assumes he knows the encoder click is Enter (TaskWallViewModel.kt:464).
