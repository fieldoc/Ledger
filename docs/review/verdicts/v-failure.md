# v-failure verdicts

Second reviewer for `findings/moment-account.md` (ACCOUNT-n) and `findings/risk-failure.md` (RISK-FAILURE-n). Read-only: nothing was built or run. Paths are under `app/src/main/java/com/example/todowallapp/` unless they start with `docs/`.

Where both files describe the same root cause I judged it once and put both ids in the heading. Overlaps: ACCOUNT-2 = RISK-FAILURE-1, ACCOUNT-3 = RISK-FAILURE-2, ACCOUNT-4 = RISK-FAILURE-15, ACCOUNT-6 = RISK-FAILURE-11. Related but with different root causes, so judged separately: ACCOUNT-5 and RISK-FAILURE-6, ACCOUNT-13 and RISK-FAILURE-5, ACCOUNT-6 and RISK-FAILURE-4.

## ACCOUNT-1: A click within 5 s of a completion is treated as Undo
- Verdict: CONFIRMED
- Matters: medium
- Why: `viewmodel/TaskWallViewModel.kt:731, 813-820` keeps `undoState` set for 5 s. `ui/screens/TaskWallScreen.kt:978-984` runs `onUndo()` for any click-down when `undoVisible && !isModalOverlayOpen`, before the focused task is looked at. `navigateUp` and `navigateDown` (`:656-736`) never call `onDismissUndo`, and `dismissUndo` is only wired to the toast's own button (`MainActivity.kt:592`). There is a comment at `:975-977` saying this is intended, so it is a design choice with a cost, not an accident. The cost is real: nothing on screen tells him the next click means Undo while the coral glow sits on another task.
- Corrected failure case: It is broader than "the next task". Any click on the tasks page while the toast shows is Undo, including a click on the Voice button, Search, Settings or the view switcher. It is not Undo when the wall is dimmed (that click only wakes it, `:950-957`), when the tail of a double-click is being swallowed (`:965-971`), or when any overlay is open, including the voice overlay and the day planner (`isModalOverlayOpen`, `:830-832`). Undo also covers a spoken completion (`:1005-1008`), and a spoken delete, so the same click rule applies there.

## ACCOUNT-2 / RISK-FAILURE-1: A failed task fetch is shown as an empty list, "Synced just now" and "All clear."
- Verdict: CONFIRMED, NARROWER
- Matters: high
- Why: `viewmodel/TaskWallViewModel.kt:546-560` turns a failed `getTasks` into `emptyList()` and sets `lastSyncTime = now` and `lastSyncSuccess = false`. `:500-507` replaces the list on screen, and `keepInFlightTasks` (`viewmodel/TaskListOps.kt:33-47`) keeps only tasks with a completion in flight. `ClockHeader` receives `lastSyncSuccess` but never reads it (only `ui/components/ClockHeader.kt:61` and previews), so the header says "Synced just now" (`:123`). The error pill removes itself after 10 s (`ui/screens/TaskWallChrome.kt:103-106`) and is not drawn in quiet mode (`TaskWallScreen.kt:1451`). A failed list also counts as a failed sync (`:693-698`), so the next automatic sync moves to 10 minutes (`TaskListOps.kt:221-225`). Phone: `PhoneCaptureViewModel.kt:986` uses `getOrElse { emptyList() }` with no message, then stamps "Updated just now".
- Corrected failure case: "Nothing pending. Enjoy the calm..." appears only when the list of lists itself fails on the very first load (`:516-521` leaves `allTaskLists` empty, `TaskWallScreen.kt:1557`). When the lists load but their tasks fail, the wall shows the folders with nothing in them, and quiet mode prints "All clear." (`TaskWallChrome.kt:252-258`). Whether an empty folder looks empty or just collapsed I did not check. How often one list fails on the tablet's wifi I could not check either.

## ACCOUNT-3 / RISK-FAILURE-2: An auth error while loading after sign-in crashes the app
- Verdict: CONFIRMED
- Matters: high
- Why: I looked for anything that catches it. `loadTaskLists` throws on an auth failure (`viewmodel/TaskWallViewModel.kt:511-515`) and so does `loadTasksForAllLists` (`:541-544`), on purpose, for `performRefresh` to catch (`:658-668`). But `onSignedIn` calls `loadTaskLists(savedTaskListId)` at `:456` inside a bare `viewModelScope.launch { signInMutex.withLock { ... } }` with no try and no `suspendRunCatching`. A search of the whole app source for `CoroutineExceptionHandler`, `setDefaultUncaughtExceptionHandler` and `UncaughtExceptionHandler` finds nothing. `viewModelScope` has no handler of its own, so the exception reaches the thread's default handler and the process ends. Callers: `checkAuthState` (`:402`, `:416`), `MainActivity.kt:229`, and `attemptReauthAndRetry` (`:605`), which starts a fresh coroutine with the same hole. `suspendRunCatching`'s own comment (`util/ResultExt.kt:8-12`) shows the author wanted these kept from crashing the ViewModel scope.
- Corrected failure case: Real but needs a narrow trigger. The error must be a 401 or a `UserRecoverableAuthIOException` (`data/repository/GoogleTasksRepository.kt:245-252`) coming back on the first load, which `GoogleAccountCredential` makes rare (it retries a plain 401 itself; from library knowledge). It crashes again on each start only while Google keeps answering that way, and only through paths that reach `onSignedIn`: a still-valid cached account, or a silent sign-in that succeeds. I could not produce the Google answer without a device.

## ACCOUNT-4 / RISK-FAILURE-15: A failed silent re-sign-in signs the wall out, with no message and no retry
- Verdict: CONFIRMED, NARROWER
- Matters: high
- Why: `viewmodel/TaskWallViewModel.kt:608-614` sets `NotAuthenticated` on any silent sign-in failure without looking at the error. `MainActivity.kt:281-283` draws `SignInScreen(error = signInError)`; `signInError` is a local variable set only by the sign-in launchers (`:228-232`), so the "Session expired" text put in `uiState.error` is never shown. Nothing retries: the sync loop skips unless Authenticated (`:1752`), `observeConnectivity` refreshes only when Authenticated (`:302`), and `checkAuthState` is called only from `init` (`:290`). The `performRefresh` retry runs while `refreshMutex` is held and returns at `:639` (`if (refreshMutex.isLocked) return false`); recovery after a good re-sign-in works only because `onSignedIn` reloads everything. A plain `GoogleAuthIOException` is not an auth error (`GoogleTasksRepository.kt:245-252`), so it gives the 10 s "Failed to load" pill and keeps the old tasks.
- Corrected failure case: The claim that the sign-in screen is touch-only is NOT PROVEN, and probably wrong. The encoder sends arrow and Enter keys (`TaskWallScreen.kt:1010-1046`), `SignInScreen` is an ordinary Compose Button, and nothing in `MainActivity` intercepts keys outside the wall pages (the only `onPreviewKeyEvent` is at `:670`). Compose moves focus on arrow keys and clicks on Enter by default. What would settle it: press rotate and click on the real tablet at the sign-in screen, and again inside Google's account picker. Also needs an auth error first (401 or `UserRecoverableAuthIOException`), so the trigger is rare. `GooglePlayServicesAvailabilityIOException` being a subclass of `UserRecoverableAuthIOException` is from my memory of the library, not checked here.

## ACCOUNT-5: A recurring task is duplicated by Undo, and stops recurring when completed from the phone or by voice
- Verdict: CONFIRMED
- Matters: high for (b), medium for (a)
- Why: (a) `completeTask` calls `spawnNextRecurrence` as soon as the API returns (`viewmodel/TaskWallViewModel.kt:745-747`), inside the 5 s undo window. `undoCompletion` only calls `uncompleteTask(undo.task)` (`:791`), which deletes nothing, so the original is open again beside the new copy. (b) `spawnNextRecurrence` has one caller (`:746`). The phone checkbox (`PhoneCaptureViewModel.kt:293-297`), the phone's voice complete (`:449-459`), the wall's voice complete (`TaskWallViewModel.kt:998-1008`) and `VoiceCommandExecutor.complete` (`capture/VoiceCommandExecutor.kt:91-92`) all call `completeTask` and stop. Google Tasks has no recurrence of its own; the rule lives in the notes text, so nothing else makes the next copy. The wall's "skip occurrence" stops the spawn on purpose (`:2063`).
- Corrected failure case: none. Case (b) is the worse one: a chore he expects back never returns, and nothing says so.

## RISK-FAILURE-6: The next sync erases the error, so a recurring task can stop recurring without a word
- Verdict: CONFIRMED, NARROWER
- Matters: medium
- Why: `spawnNextRecurrence` sets `error` in `onFailure` and then calls `performRefresh` (`viewmodel/TaskWallViewModel.kt:776-780`). A fully successful load sets `error = errors.firstOrNull()`, which is null (`:556-560`). The wrong wording is real: "Recurring task created but next instance failed" at `:778` when a task was completed. The reorder failure does the same (`:1997-2000`).
- Corrected failure case: The message is wiped only when the refresh runs and succeeds. If the create failed because the wall is offline, `performRefresh` returns at the offline check (`:641`) before the load, and the message stays its 10 s. So it bites on a transient failure while still online. Nothing retries the create either way.

## ACCOUNT-6 / RISK-FAILURE-11: When Undo's own call fails, the wall shows the task open although Google has it completed
- Verdict: CONFIRMED
- Matters: medium
- Why: `undoCompletion` passes `undo.task`, the snapshot from before the completion (`viewmodel/TaskWallViewModel.kt:731, 791`). On failure `uncompleteTask` "reverts" with `applyTaskUpdate(task.id) { task }` (`:852`), which writes that same open copy, so the wrong state stays on screen with a 10 s error. The next successful sync moves it back to Completed. The phone ignores the result (`PhoneCaptureViewModel.kt:322-331`); there the task stays completed on screen, so it is honest but silent. The voice-delete undo branch has no failure branch (`TaskWallViewModel.kt:794-806`), which is RISK-FAILURE-9.

## ACCOUNT-7: Quiet mode and portrait give no sign that the tasks are old
- Verdict: CONFIRMED
- Matters: medium
- Why: the sync line is drawn only when `!isAmbientMode` (`ui/components/ClockHeader.kt:177`); `compact` drops the text and leaves only the dot (`:196`); the dot's colour follows `isOnline` alone (`:194`). `lastSyncSuccess` is never read (see ACCOUNT-2). `compact` is `screenWidthDp < 720` (`TaskWallScreen.kt:1443`). The comment at `TaskWallViewModel.kt:573` says failure stays visible so staleness is apparent, but nothing in the UI does that. Which way up the tablet hangs I could not check.

## ACCOUNT-8: After a cold start more than about an hour after sign-in, the wall can stop on the sign-in screen
- Verdict: NOT PROVEN
- Matters: high if real
- Why: the control flow holds. `isSignedIn()` returns false when `account.isExpired` (`auth/GoogleAuthManager.kt:68`), and `checkAuthState` then shows `NotAuthenticated` and gives silent sign-in 3 s (`viewmodel/TaskWallViewModel.kt:408-414`); on timeout or failure it stays on the sign-in screen and nothing retries (`:417-419`, and `:302` needs Authenticated). What I cannot settle from the code is whether `isExpired` turns true about an hour after sign-in for this app's account. That is a property of the Google Sign-In library's cached account.
- What would settle it: on the tablet, a few hours after signing in, log `GoogleSignIn.getLastSignedInAccount(context)?.isExpired` from a debug build, or read the `GoogleSignInAccount.isExpired` source in play-services-auth 21.6.0. If it is true, a power cut with wifi slow to return leaves the wall on the sign-in screen until someone signs in.

## ACCOUNT-9: Granting calendar access on the phone wipes the voice draft or the day plan that asked for it
- Verdict: CONFIRMED
- Matters: medium
- Why: the grant ends in `wallViewModel.onSignedIn` (`MainActivity.kt:229`), which sets `isLoading = true` and `hasCalendarScope = true` in one update (`TaskWallViewModel.kt:437-442`). The effect at `MainActivity.kt:268-270` then calls `setSessionReady(false)`, and that replaces the whole phone state with a fresh one (`PhoneCaptureViewModel.kt:223-227`), clearing `showDayPlanSheet`, `dayPlanNeedsCalendar`, the voice sheet and `parsedCapture`. `onCalendarAccessChanged(true)` resumes only if `showDayPlanSheet && dayPlanNeedsCalendar` (`:558`). The finding says the result depends on which effect runs first. It does not matter: if the calendar effect ran first, `setSessionReady(false)` would still clear the sheet straight after. So O6 breaks either way. Not run.

## ACCOUNT-10: On the phone, a ticked task does not change until Google has answered and every list has reloaded
- Verdict: CONFIRMED
- Matters: medium
- Why: `PhoneCaptureViewModel.kt:293-297` calls the repository first; the list changes only in `refreshTaskListsWithIndicator` after success (`:311`, `:258-281`). `PhoneTaskItem.kt:139` draws `task.isCompleted` straight from state with no local pressed state. A second tap before the refresh sends the same call again. CLAUDE.md says completion updates first and reverts on failure; only the wall does that.

## ACCOUNT-11: After a completion, encoder focus rides down into Completed with the card
- Verdict: CONFIRMED
- Matters: medium
- Why: the focus key is `task-<folder>-<id>` whether open or completed (`ui/screens/TaskWallFocusModel.kt:64`). The just-completed task has the newest `completedAt`, so it heads `shownCompletedTasks` (`:170`) and gets a `COMPLETED_TASK` stop with the same key (`:206-211`). `selectedFocusKey` is still in `focusIndexByKey`, so the fallback at `TaskWallScreen.kt:541-551` never runs. A click on a completed task toggles it back (`:771-776`). I found nothing in `docs/claude/design-decisions.md` that says what focus should do after a completion, so this is a design call. Combined with ACCOUNT-1, a click within 5 s undoes it and a click after 5 s un-completes it.

## ACCOUNT-12: Completing a parent leaves its open subtasks as loose top-level tasks
- Verdict: CONFIRMED, NARROWER
- Matters: medium
- Why: `completeTask` changes only the one task (`viewmodel/TaskWallViewModel.kt:733-737`). `buildPendingTaskGroups` is fed pending tasks only (`ui/screens/TaskWallFocusModel.kt:164-175`), so the children of a completed parent fall into the orphan branch and become groups of their own (`:185-187`). The breadcrumb finds no parent (`TaskWallScreen.kt:481-483`). That breaks D3 for as long as the data stays like that.
- Corrected failure case: the local picture is certain. Whether it lasts depends on whether the Google Tasks API completes the children when a parent is completed, which I cannot tell from the code. If it does, the wall is wrong only until the next sync, and Undo then re-opens the parent only. What would settle it: complete a parent with open subtasks on the tablet and look at it in Google Tasks.

## ACCOUNT-13: Completing from the calendar page offers no Undo
- Verdict: CONFIRMED, NARROWER
- Matters: low
- Why: `MainActivity.kt:733` wires `onCompletePromotedTask = viewModel::completeTaskById`, which runs `completeTask` and sets `undoState`. `UndoToast` is composed only in `TaskWallScreen.kt:1798-1819`; a search of `ui/screens/Calendar*.kt` for `undo` finds nothing. So he gets no toast on the calendar page.
- Corrected failure case: the "hidden armed Undo" is not hidden once he reaches the tasks page. The toast is drawn there while the 5 s lasts, so a click that undoes is at least visible. The window left would be short.

## ACCOUNT-14: The wall cannot be set up or signed in again with the encoder alone
- Verdict: CONFIRMED, NARROWER
- Matters: low
- Why: `ui/components/SettingsPanel.kt:308-310` says the Claude key and the weather rows are "typed by touch". Settings has no "sync now" row (`SettingsPanel.kt` only has the interval), and the clock's tap-to-sync is a plain click handler (`ClockHeader.kt:~190`). Those parts are true.
- Corrected failure case: this is first-setup only, on a touchscreen the owner has in front of him, so it does not break day-to-day use. The Google picker and consent screens and the microphone permission dialog are NOT PROVEN either way (arrow keys and Enter usually work in Android system dialogs; see ACCOUNT-4). E1 is about running features, and none of the running features needs typing.

## ACCOUNT-15: Small things on the launch path
- Verdict: CONFIRMED for (a) and (c); NOT PROVEN for (b)
- Matters: low
- Why: (a) `auth/GoogleAuthManager.kt:97-99` formats every `ApiException` as "Sign-in failed: code - message", and backing out of the picker is 12501. (c) `signInError` is drawn only by `SignInScreen` (`MainActivity.kt:283, 295`), which is not on screen after a calendar grant. (b) `selectedMode` starts at `null` (`:191`) and `null` also means "never chosen", which draws `ModeSelectorScreen` inside `Authenticated` (`:299-306`). The race is real in the code; how often DataStore loses it on the 2 GB tablet I could not time. A cached sign-in reaches `Authenticated` straight away, so I would expect it sometimes. What would settle it: a screen recording of a cold start.

## ACCOUNT-16: Undo clicked while the completion is still in flight can be overwritten by it
- Verdict: CONFIRMED, NARROWER
- Matters: low
- Why: `GoogleTasksRepository.kt:107-134` makes each call a get then an update with no ordering between the two, and both run on `Dispatchers.IO`. `inFlightTaskIds` is a set (`TaskWallViewModel.kt:254`), so the first call to finish removes the id. It needs an Undo click within about a second of the completion and the slower write to land last.

## RISK-FAILURE-3: Phone photo commit: one slow create leaves "Adding tasks" spinning, with some tasks already saved
- Verdict: CONFIRMED
- Matters: low
- Why: `capture/repository/CaptureCommitOrchestrator.kt:25, 42-44, 88-95` wraps each create in `withTimeout(15_000)`. `TimeoutCancellationException` is a `CancellationException`, `suspendRunCatching` rethrows it (`util/ResultExt.kt:18-19`), so neither `onSuccess` nor `onFailure` at `PhoneCaptureViewModel.kt:928-940` runs, and `launch` ends quietly. `isCommittingCapture` is set at `:920` and reset only at `:934` and `:962`.
- Corrected failure case: he is not trapped. The review screen keeps a Cancel button (`ParsedCapturePreviewScreen.kt:171-173`). But Cancel (`dismissParsedCapture`, `:857-860`) does not reset the flag, so the next scan's review opens with "Syncing with Google Tasks..." and Add disabled until the session resets. Tasks created before the slow one are in Google, so trying again duplicates them. The trigger needs one create to take over 15 s, which the 20 s client timeouts allow.

## RISK-FAILURE-4: Phone: a failed delete and a failed Undo say nothing, and other errors only show on the Today tab
- Verdict: CONFIRMED
- Matters: medium
- Why: `PhoneCaptureViewModel.kt:337-339` has only `.onSuccess` on delete. `undoCompletion` (`:322-331`) drops the `Result`. `toggleTaskCompletion` does set `error` (`:313-317`), but `uiState.error` is drawn only in `PhoneTodayScreen.kt:200-216` and Settings (`MainActivity.kt:1043`); `PhoneListsScreen.kt` has no match for `error`, and `PhoneRoot.kt` shows only the undo and info snackbars. The card's "Save for later" (`PhoneTodayScreen.kt:211`) means something only for a failed scan.

## RISK-FAILURE-5: Wall messages are drawn on one page only
- Verdict: CONFIRMED
- Matters: medium
- Why: `transientMessage` is rendered only at `TaskWallScreen.kt:1770-1774` and passed only there (`MainActivity.kt:632`). No `Calendar*.kt` file has a matching parameter. Plan Day scrolls to the calendar page first (`MainActivity.kt:617-624`) and only then posts its offline refusal (`TaskWallViewModel.kt:1210`), and `startUnifiedVoiceCapture` does the same (`:895-898`), so those refusals show on neither page. `confirmPromotion` failure sets `calendarError` (`:1662-1667`), drawn only at `CalendarScreen.kt:861-870`, and `loadCalendarRangeInternal` clears it (`:1457`). `completeTaskById` reports through `uiState.error`, which only the tasks page draws. Messages last 2 s (`setTransientMessage`, `:1151-1158`).

## RISK-FAILURE-7: The day planner plans as if the calendar were empty when the calendar fetch fails
- Verdict: CONFIRMED
- Matters: medium
- Why: `TaskWallViewModel.kt:326-330` and `PhoneCaptureViewModel.kt:540` turn a failed read into an empty list, and `DayOrganizerCoordinator.kt:401` passes it to Claude with no flag. The plan then shows no existing-event blocks. The wall reads the selected calendar only (`:329`). Rare, because the Claude call needs the network too.

## RISK-FAILURE-8: Undo of a day plan reports failure as "Removed 0 events" and cannot be retried
- Verdict: CONFIRMED
- Matters: low
- Why: `TaskWallViewModel.kt:1257-1271` clears the undo first, counts only successful deletes, and shows the count as a plain 2 s message. `PhoneCaptureViewModel.kt:640-655` is the same. The wall's `retryFailedDayPlanBlocks` (`:1353-1367`) never touches `_planUndoState`, which is set only in `acceptDayPlan` (`:1234`), so events made by a retry are not covered by any Undo. S3 is broken only when a delete fails.

## RISK-FAILURE-9: Wall: Undo of a voice delete can fail silently
- Verdict: CONFIRMED
- Matters: low
- Why: `TaskWallViewModel.kt:789` clears the undo, then the DELETE branch calls `createTask(...).onSuccess { refresh() }` (`:794-806`) with no `onFailure`. The task stays gone with no message.

## RISK-FAILURE-10: Day planner errors show raw text, and the wall's only way out of an error throws the plan away
- Verdict: CONFIRMED
- Matters: medium
- Why: planner failures use `e.message` directly (`capture/DayOrganizerCoordinator.kt:455-458`), while the voice path maps errors through `errorToMessage` (`capture/VoiceParsingCoordinator.kt:291-302`); the overloaded text is built at `capture/repository/ClaudeHttpClient.kt:31`. An accept with no successes becomes `Error(canRetry = true)` (`DayOrganizerCoordinator.kt:238-244`). On the wall, an Error with `canRetry` handles only a click, which calls `retryDayOrganizer` = `cancelDayOrganizer()` (clears `currentPlan`, `:311-323`) then `startDayOrganizer()` (`TaskWallScreen.kt:1076-1082`, `TaskWallViewModel.kt:1322-1325`); rotation does nothing there. The card has no Dismiss (`DayOrganizerOverlay.kt:720-742` shows only "Click to try again"). So leaving costs more clicks than E5 allows. I did not read the phone sheet's Start over / Close in full.

## RISK-FAILURE-12: The phone tells him to "check the wall is online"
- Verdict: CONFIRMED
- Matters: low
- Why: `capture/VoiceParsingCoordinator.kt:296-297` has no knowledge of the mode, and both ViewModels build the same coordinator. V3 gives this exact text, so the doc and the code agree and both are wrong for a phone.

## RISK-FAILURE-13: Offline writes are not refused, nothing is queued, and the message is raw text in a small pill
- Verdict: CONFIRMED, NARROWER
- Matters: medium
- Why: `completeTask` has no `isOnline` check (`TaskWallViewModel.kt:726-758`); the error text is `error.message` as is (`:756`, also `:854`, `:873`), drawn in `labelSmall` for 10 s (`TaskWallChrome.kt:101-125`). The 403 text at `:1829` is addressed to a developer. "Offline: waiting for connection to sync" (`:645`) appears only for a manual sync, and it can read as a promise of a later send.
- Corrected failure case: the "up to about 40 s" is the worst case (two 20 s timeouts) for a network that accepts connections but goes nowhere. A plain no-network failure ends fast with an "Unable to resolve host" message. In both cases a failed completion clears the undo (`:753-754`), so the toast does not outlive the revert.

## RISK-FAILURE-14: The day planner's 60 s limit cannot interrupt a stalled request
- Verdict: CONFIRMED
- Matters: low
- Why: `DayOrganizerCoordinator.kt:427-431` puts `withTimeout(60 s)` around a blocking call with a 90 s read timeout (`ClaudeCaptureRepository.kt:61-65`). `ClaudeHttpClient.kt` says in its own comment that cancelling stops the retry waits "but not a request that is already in flight". The timeout is only noticed when the call returns or at the next `delay`. The wall has no key action during Processing (`TaskWallScreen.kt:1083`, `else -> {}`). Medium confidence on the timing, since I did not run it; it needs a stalled connection, so it is rare.

## RISK-FAILURE-16: A reply that is not valid JSON is reported as "Couldn't reach Claude"
- Verdict: CONFIRMED
- Matters: low
- Why: `parseVoiceResponseJson` (`capture/repository/ClaudeCaptureRepository.kt:626`) parses with Gson and throws a Gson or `IllegalStateException`, not a `ClaudeError`, so `errorToMessage` falls to `else` (`VoiceParsingCoordinator.kt:300`). V3 lists malformed JSON under BadResponse. A JSON schema makes it unlikely.

## RISK-FAILURE-17: Phone photo capture drops the tasks that failed to save
- Verdict: CONFIRMED
- Matters: medium
- Why: `PhoneCaptureViewModel.kt:942-967` builds "Added N tasks, 0 lists, M failed", sets `parsedCapture = null`, removes the saved photo and never reads `summary.failures`. The voice path keeps failed tasks on the draft (V10); this one does not.

## Found while checking
- On the wall, Undo for an accepted day plan cannot be reached with the encoder. The click intercept at `ui/screens/TaskWallScreen.kt:978-984` tests only the task undo state (`undoVisible`) and calls `onUndo()`, which is `undoCompletion`. `onUndoPlanAcceptance` is used only as the plan toast's own touch button (`:1799-1803`), and `isModalOverlayOpen` is false once the plan is accepted. So the 8 s plan undo (S3) is touch-only on the wall. Not run on the device.
