# Review of the fix branch (opus-review-1)

Scope: `git diff main...HEAD` on `claude/code-review-process-65c10d` (about 60 commits), read against `docs/review/SORTED.md`, the findings and verdicts, `fix-brief.md`, `CLAUDE.md` and `docs/claude/*.md`. Read-only: no code was changed, nothing ran on a device. Paths are under `app/src/main/java/com/example/todowallapp/` unless they start with `docs/` or `Arduino/`.

Five findings. None is a crash or data loss on the common path. The first is the one the owner will feel every day.

## R1. Ticking off two tasks in a row by clicking twice still undoes the first one

- **Failure case.** He clicks task A on the tasks page. A is marked done and focus moves by itself to task B, the one that took A's place, with the coral glow on B. He clicks again to tick off B. Instead of B being completed, A is undone. B is untouched. This is the same failure the review asked to fix (ACCOUNT-1, RISK-TIMING-2, risk-encoder-3), narrowed only to "unless he turns the knob first".
- **Where.** `ui/screens/TaskWallScreen.kt:569` moves focus onto the next open task after a completion (commit b2f3bbc, `focusKeyAfterCompletion`). `ui/screens/TaskWallScreen.kt:1047` takes any click as Undo while `UndoClickCapture.capturesClick` holds, and only a rotation key ends it (`TaskWallFocusModel.kt`, `UndoClickCapture.onRotation`). `viewmodel/TaskWallViewModel.kt:944` shows the undo before the save.
- **Why.** The two fixes were made separately and each is right on its own. Together, the screen says "a click acts on B" (the glow sits on B) while the code says "a click undoes A", because the focus move is not a turn. Nothing on the toast changes to show which one a click will do. `docs/claude/design-philosophy.md` now says "turning to the next task and clicking completes it", which is true, but he no longer has to turn to reach the next task, so the natural move is a plain second click. The same pattern exists for the plan undo: after Accept, a click with no turn on whatever is focused undoes the whole plan for 8 s (`TaskWallScreen.kt:1058`, `CalendarScreen.kt:435`), but there a turn is far more likely first.
- **How sure.** Certain from the code. The click order is deterministic: the focus move happens in the same frame as the optimistic completion, before the next click can arrive.
- **Smallest fix.** This needs the owner's call, because the two rules cannot both hold. Either keep focus on the completed card's slot without the glow (or put the glow on the toast) until the capture ends, so the screen shows that a click means Undo; or end the capture when focus has moved by itself (call `undoClickCapture.onRotation(undoSerial)` where `focusKeyAfterCompletion` moves focus), which makes click-to-undo work only by touch. Grade: **should fix** (owner decision needed).

## R2. On the phone, a ticked task can flick back to open, or stay open, when an older refresh lands after the tick

- **Failure case.** He opens the phone app and taps a task straight away. The resume refresh started a moment earlier and read that list before the tick was saved. The tick shows at once (new in 0b096bd), then the resume refresh lands and draws the task open again. If that older refresh lands after the one the tick itself starts, the task stays open on screen until the next refresh, up to the sync interval. If he taps the "open" task again, it is completed a second time; for a repeating task that makes a second next copy (`completeWithNextCopy` sees it as open).
- **Where.** `viewmodel/PhoneCaptureViewModel.kt:406` (optimistic tick), `:342` (`refreshTaskListsWithIndicator` does not check for a load already running), `:357` (`refreshInBackground`, new in e77acb8), `:1325` (`buildPhoneLists` uses whatever the fetch returned for every list that loaded). `MainActivity.kt:1038` and `:1042` start the background refresh on every return to the app and at the sync interval.
- **Why.** The wall got `InFlightChanges` and `keepInFlightTasks` so a sync cannot draw over a change still saving. The phone got optimistic ticks and automatic refreshes but neither the protection nor a "newest load wins" gate, so two overlapping loads finish in any order and the last to finish wins.
- **How sure.** Certain that the code allows it. How often depends on timing: the resume refresh plus a tap in the first one to three seconds is the likely trigger, and it is a common way to use the phone.
- **Smallest fix.** Give the phone the wall's pieces: `begin`/`end` an `InFlightChanges` entry around the tick and undo saves, and pass the result through `keepInFlightTasks` in `loadTaskLists`. Add a `LatestRequestGate` so only the newest load writes. Grade: **should fix**.

## R3. A repeating task ticked off on the phone, then clicked on a wall that has not synced yet, gets two next copies

- **Failure case.** He ticks off "Water plants" (repeats weekly) on the phone, which now makes next week's copy. Within the wall's sync window (5 minutes, up to 10 after failures) the wall still shows it open, and he clicks it there. Google already has it done, the completion succeeds again, and the wall makes a second copy. Next week there are two "Water plants". The same happens the other way round (wall first, stale phone second). Before the fixes the phone made no copy at all, so this exact path produced one copy; it is new.
- **Where.** `capture/TaskCompletion.kt:51` decides `wasOpen` from the caller's local copy of the task, not from Google. `data/repository/GoogleTasksRepository.kt:107-117` reads the task from Google (the GET) before it writes, so the real prior status is known there and thrown away.
- **Why.** `completeWithNextCopy` is now the single completion path for wall tap, wall voice, phone tick and phone voice (commit b274a97), so every stale screen can make a copy.
- **How sure.** Certain from the code; needs both devices in use within one sync interval, so it is occasional.
- **Smallest fix.** Have `completeTask` report whether the task was already completed when it read it (or compare the returned `completedAt` with now), and skip the copy in `completeWithNextCopy` when it was. Grade: **should fix**.

## R4. Undoing a later completion or skip can delete a repeating task's real next copy from an earlier completion

- **Failure case.** He completes repeating task X on the wall; the copy X2 is made. After the 5 s undo he reopens X from Completed (a plain un-complete). X and X2 are both open. He then uses "Skip occurrence" on X, or completes X again and the copy fails, and clicks Undo. Undo deletes X2, the occurrence he meant to keep, without a word.
- **Where.** `viewmodel/TaskWallViewModel.kt:960` and `:1287` only write `nextCopies[task.id]` when a copy was made, and never clear it otherwise; `:1044` removes and deletes whatever is stored there. `uncompleteTask` does not touch the map.
- **Why.** The map is keyed by the completed task's id and outlives the undo window.
- **How sure.** Certain from the code; rare in use.
- **Smallest fix.** In `completeAndRepeat` (and the voice path) set `nextCopies[task.id] = completion.nextCopy?.id` or remove the key when it is null, and remove the key when the undo window closes. Grade: **minor**.

## R5. A task scheduled into a calendar other than the one the wall shows loses its "scheduled" mark

- **Failure case.** He schedules task A into "Personal". Later he schedules task B and turns the calendar row on the schedule sheet to "Work". The sheet's calendar change also switches the wall to "Work" (`cyclePromotionCalendar` sets `selectedCalendarId`). The next calendar load covers A's day, finds no event for A in "Work", and drops A's mark, so A shows the Schedule action again and invites a second event.
- **Where.** `viewmodel/TaskWallViewModel.kt:2020` (the sheet changes the wall's calendar) and `:1921` (`reconcileScheduledMarks`, new in this branch, drops marks for events not found in the loaded calendar). `viewmodel/TaskListOps.kt` `reconcileScheduledMarks`.
- **Why.** The reconcile treats "not in the calendar I loaded" as "deleted", but the load reads one calendar only.
- **How sure.** Certain from the code; needs two writable calendars and a switch, so rare.
- **Smallest fix.** Only drop a mark whose event was created in the calendar being loaded: store the calendar id with each mark, or skip the drop when the load's calendar differs from the one the mark was made in. Grade: **minor**.

## Raw exception text still reaches the wall's error badge

Not introduced by the branch, but the fixers re-wrapped these exact blocks and left them: "Failed to update priority: ...", "Failed to save position: ...", "Failed to set recurrence: ...", "Failed to delete task: ...", "Failed to create calendar event: ..." (`viewmodel/TaskWallViewModel.kt:1141`, `:2103`, `:2376`, `:2459`, `:2496`). The brief's rule is no raw exception text on screen. These also bypass `reportActionFailure`, so the next good sync wipes them. Smallest fix: route them through `reportActionFailure` with a plain sentence. Grade: **minor**.

## The clockwise flip (commit 5c94951)

**From the code alone I am sure of the first half and cannot be sure of the second.** Before the commit, on the main task list `Key.DirectionUp, Key.DirectionRight` called `navigateUp()` (`git show 5c94951^:.../TaskWallScreen.kt`, and the same mapping since the initial commit bc21475). `navigateUp()` moves to the earlier item, up the screen (`TaskWallScreen.kt:687`). So a RIGHT key moved up on the task list, the context menu, reorder, the recurrence picker, task detail, search, the calendar task picker and the event menu, while Settings, the schedule sheet, the mode selector, the planner and the calendar grid all treated RIGHT as down or forward. That disagreement was real. After the commit every handler I found treats RIGHT and Down as down or forward and LEFT and Up as up or back (I grepped every `DirectionRight`/`DirectionLeft` under `ui/`), and "counter-clockwise at the switcher stays on it" now holds on both pages.

Whether RIGHT is a clockwise turn depends on how A and B are wired to pins 18 and 19. `Arduino/Encoder/Encoder.ino:86` sends `KEY_RIGHT_ARROW` with the comment `// CW`, and `docs/FEATURES.md:406` agrees, but a comment cannot show the wiring. One thing cuts the other way: the main task list, the screen he uses most, has had RIGHT = up since the first commit, and nothing in the history shows him asking for it to change. If the knob really sends LEFT on clockwise, the old task list felt right and this commit has made the most-used screen feel backwards (and the other screens were the wrong ones all along). I would put it at about two in three that the commit is right. **He must check it at the wall:** on the tasks page, turn clockwise one detent from the Voice button. Focus should go to Search (down the order). If it goes to the Tasks/Calendar switcher, the firmware comment is wrong and the fix is to swap LEFT and RIGHT in the firmware, not in the app.

## Looks right

- Sync merge: a failed list keeps its last tasks, a list with nothing to keep is left out, and "Synced" is stamped only when every list loaded (`mergeFetchedLists`, `loadTaskLists`). A list deleted in Google drops out, because the merge maps over the fetched lists only.
- In-flight protection (`InFlightChanges`): it never puts a task back that Google no longer has (`keepInFlightTasks` replaces only tasks present in the fetch), and protection ends with the first sync that starts after the save returns, so a change made elsewhere is masked for one sync at most. Every `begin` has an `end`, in a `finally` for priority, recurrence and reorder; the repositories return `Result` and only throw on cancellation, so a stuck entry needs the ViewModel to be cleared.
- `dropRemovedTasks` only hides protected ids the wall itself removed; a failed delete restores the snapshot before `end`.
- `KeyedMutex` plus `undoWaiting`: an Undo clicked during the completion save waits for it, reads the copy id only after it, and the completion's success does not redraw the task done. Kotlin's `Mutex` is fair, and the completion takes the lock before its first suspension.
- Recurring copies: one shared path (`completeWithNextCopy`) for tap, voice, phone tick and phone voice; Undo deletes the copy on both wall and phone, and a failed copy says so.
- `SyncRerun`: one extra pass at most, only when online, and the re-sign-in retry inside the lock does not queue itself.
- `LatestRequestGate` on calendar loads: the stale answer writes nothing and is not counted as a failure.
- `taskForDeferredClick`: a click whose task a sync removed in the 350 ms does nothing; task clicks still go through `EncoderClickDetector`.
- `OneShotClickGuard` on the schedule sheet's Confirm and Cancel and Settings' sign out and switch mode; `promotionConfirmInFlight` and `AlreadyWriting` stop double writes.
- Undo toast closes on page change, so no hidden task undo waits on the calendar page.
- Sign-in: an auth error on the first load no longer crashes (`suspendRunCatching` around `signInAndLoad`), a network failure keeps the saved account, and a refusal shows "Session expired. Sign in again."
- Planner: Cancel while thinking closes the HTTP connection (`runBlockingCancellable`), Retry repeats only the failed step, removed blocks stay removed, the error and partial cards have rows for rotate and click, and messages are plain sentences.
- Phone calendar grant: `setSessionReady(false)` no longer wipes the sheet; only a real sign-out calls `clearSession`.
- Day rollover: the 30 s tick moves `today`, the calendar page in front rolls to the new day, and entering the calendar page selects today.
- Sleep ends at the end of the sleep hours (`tierAfterScheduleCheck`), as the updated design decision 9 now says.
- Colour: the coral removed from tabs, dots, pills, badges and pips, and the coral added is focus only (folder header edge, schedule sheet Cancel row when focused). Waveform and spinners use `onScrim`.
- Manifest `configChanges` now includes `keyboard|navigation`.
- No Claude call gained `temperature`, `top_p` or `top_k`; no new API above 23; no repository is built outside `AppContainer`.
- Docs: the changed lines in `design-decisions.md`, `design-philosophy.md`, `day-organizer.md` and `voice-pipeline.md` match the code I read, apart from the R1 gap (the undo rule is described correctly, but not its interaction with the focus move).
- Tests: the four changed test files lost lines only where behaviour changed on purpose (the backoff cap, `complete` returning a `Result`, the reworded prompt). I found no test rewritten to pass.

## Test and lint

Ran `./gradlew testDebugUnitTest lintDebug` from the checkout root with `JAVA_HOME` set to Android Studio's Java: build successful. 614 unit tests, 0 failures, 6 skipped (420 before the review). Lint: 0 errors, 17 warnings, 1 hint (16 warnings before).
