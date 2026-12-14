READY TO MERGE

# Second review of the fix branch (opus-review-2)

Scope: the six commits that answered `docs/review/opus-review-1.md` (26c3400, f5d75e7, f017f07, 64d051a, f9388d3, da548e2), the code around them, the docs in `docs/claude/`, and one more skim of `git diff main...HEAD`. Read-only: no code changed, nothing run on a device. Paths are under `app/src/main/java/com/example/todowallapp/` unless they start with `docs/`.

All five first-review findings are fixed in every path I could trace. The new Undo rule works as described, with one side effect worth fixing soon (S1). Nothing I found is a crash, data loss on the common path, or a wrong action from a click aimed at a task, so I found no must-fix item.

## S1. While an undo toast shows, the knob cannot turn back past where focus was (should fix)

- **Failure case.** He completes a task in the middle of a list. Focus moves to the next open task. He wants the task just above, so he turns counter-clockwise two or three detents. The first detent moves the glow off the list and onto the toast at the bottom of the screen. Every further counter-clockwise detent does nothing for the rest of the 5 s (8 s for a plan toast). If he then clicks, thinking he has reached the task above, the completion is undone instead. On the calendar page, after Accept, turning back a day does the same, and a click there deletes the whole accepted plan, which can only be got back by running the planner again.
- **Where.** `ui/screens/TaskWallFocusModel.kt:241` returns `STAYS_ON_TOAST` for counter-clockwise on the top toast. `ui/screens/TaskWallScreen.kt:1061-1065` and `ui/screens/CalendarScreen.kt:451` swallow that turn. The test `theToastIsOnlyReachableFromTheAnchor` and `counterClockwiseOnTheToastStaysOnIt` in `UndoFocusTest.kt` lock it in.
- **Why it matters.** `docs/claude/design-philosophy.md:78` says "One detent = one item. No drift." Here detents are swallowed, and the glow jumps from the list to the bottom edge, away from where he is looking.
- **Smallest fix.** In `undoFocusTurn`, counter-clockwise on the top toast should release it (`focused = null`) and return `NOT_HANDLED`, so the normal turn then moves one item up from the anchor. At the switcher that gives "toast, then switcher stays", which also keeps line 79 true. Change the one test to match.

## S2. The focus-order doc still says counter-clockwise at the switcher always stays (minor)

- **Failure case.** Someone working from the doc expects counter-clockwise at the Tasks/Calendar switcher to do nothing. While a toast shows, it moves the glow onto the toast.
- **Where.** `docs/claude/design-philosophy.md:79`, against line 86 and `TaskWallScreen.kt:1057` (the switcher can be the anchor).
- **Smallest fix.** Add "unless an undo toast is showing, when it moves onto the toast" to line 79, or make S1's fix and say the same.

## S3. Two calendar errors still show raw exception text (minor)

- **Failure case.** If deleting an event fails, the calendar page shows "Failed to delete event: " followed by the raw Java message. A failed calendar list load does the same ("Failed to load calendars: ...").
- **Where.** `viewmodel/TaskWallViewModel.kt:1832-1834` and `:2261`. Both are on `main` already and were not in the first review's list; da548e2 fixed the five it named and missed these two.
- **Smallest fix.** Replace both with a plain sentence, as da548e2 did for the others.

## Confirmed fixed

- **R1 (26c3400).** I traced each case through `UndoFocus`, `undoFocusTurn` and both key handlers. Click, click completes two tasks: a click is only Undo when a toast holds focus (`TaskWallScreen.kt:1067-1076`), and the second click goes to `EncoderClickDetector` on the next task (`:1384`). One detent back then click undoes. Clockwise from the toast returns `BACK_TO_ANCHOR` without moving `selectedFocusKey`, so the glow is back where it was. A toast that times out drops out of `undoToastIds`, so the glow returns with no extra step. With both toasts the order is plan, task, then focus, matching the stack on screen. The calendar page does the same for the plan toast, with the switcher as a possible anchor. The dimmed-wall wake swallow runs first on both pages (`TaskWallScreen.kt:1012-1038`, and the calendar wrapper in `MainActivity.kt:689-707`). An overlay that opens clears the toast focus (`TaskWallScreen.kt:871-873`), and the toast logic is skipped while any overlay owns the encoder. The undo click calls `onClickConsumed`, so a fast second press is swallowed. No reference to `UndoClickCapture` is left in code or docs, and `design-philosophy.md:86` and `day-organizer.md:25` describe the new rule. Nothing in `docs/claude/` still describes the old one.
- **R2 (f5d75e7).** The phone tick and the phone Undo now `begin`/`end` an `InFlightChanges` entry, each load takes a mark and passes `protectedSince` into `buildPhoneLists`, which runs `keepInFlightTasks`. A `LatestRequestGate` drops any older answer, a failure included. A refresh that read the list before the tick no longer draws it open, whether or not a newer load follows. All three refresh entry points go through `loadTaskLists` on the main thread.
- **R3 (f017f07).** `completeTaskChecked` uses the same single read and write as before, so it adds no request and the on-screen tick, drawn before the save, is not delayed. When Google already has the task done it skips the write, which saves a request. A failed read fails the completion exactly as it did before, with the same revert, so nothing new blocks completing. Every path (wall tap, wall voice, phone tick, phone voice) goes through `completeWithNextCopy`, and `GoogleTasksRepository` is the only implementation.
- **R4 (64d051a).** `NextCopyLedger` keeps a copy id only while that completion's Undo is offered or an Undo is waiting. Every completion, a skip included, replaces or clears the task's record, and timeout, dismissal, replacement and a failed completion all clear it. An Undo pressed while the save is still running still finds the copy, because `undoWaiting` is set before the lock.
- **R5 (f9388d3).** Marks carry their calendar id, from the schedule sheet's `draft.calendarId` and from each load's calendar. A load of one calendar no longer drops a mark made in another.
- **Plain error sentences (da548e2).** The priority, repeat, reorder, pin, delete and schedule failures now show plain sentences through `reportActionFailure`, so a good sync no longer wipes them.
- **Whole-branch skim.** I found nothing new at must-fix level. No added `temperature`, `top_p` or `top_k`, no new API above 23 (lint's NewApi check is clean), and no repository built outside `AppContainer`.

## Tests and lint

I ran `./gradlew testDebugUnitTest lintDebug`, which Gradle served from up-to-date results, then forced it with `--rerun`. Both runs passed: 634 unit tests, 0 failures, 0 errors, 6 skipped. Lint gave 0 errors, 17 warnings and 1 hint, the same as after the first review.

## Only the tablet can show

- Whether a clockwise turn sends RIGHT. This is still open from the first review: on the tasks page, turn clockwise one detent from Voice, and focus should land on Search.
- Whether the coral glow on a toast at the bottom edge is easy to see from across the room in both themes, and whether he notices the glow has left the list.
- Click, click on two tasks at the real encoder's pace, with the 350 ms double-click window.
- One detent back and click to undo, on both pages, including with the plan toast and the task toast showing together.
- The phone refresh on return to the app followed by a quick tick, on a real phone.
- A repeating task ticked off on the phone and then clicked on a wall that has not synced, to confirm only one next copy appears.
