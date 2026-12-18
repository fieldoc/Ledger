# Verdicts: moment-plan and asked-vs-built (second reviewer: verify-plan)

Read-only check of the code at branch tip. Nothing was run. Paths are under `app/src/main/java/com/example/todowallapp/`. Short names as in the findings: VM = `viewmodel/TaskWallViewModel.kt`, PVM = `viewmodel/PhoneCaptureViewModel.kt`, COORD = `capture/DayOrganizerCoordinator.kt`, TWS = `ui/screens/TaskWallScreen.kt`, CAL = `ui/screens/CalendarScreen.kt`, MAIN = `MainActivity.kt`.

Overlapping findings are judged once: PLAN-1 with AVB-1, PLAN-2 with AVB-4, PLAN-12 with AVB-8.

## PLAN-1 / AVB-1: On the wall, plan undo cannot be reached with the encoder, and is not drawn on the calendar page
- Verdict: CONFIRMED
- Matters: high
- Why: I read the key handler for every state after Accept. Once the plan is accepted the planner state is Idle (COORD:204-215 sets Confirming, then Idle at the end of a clean write), so the planner branch at TWS:992 is skipped. The only undo intercept is `if (undoVisible && !isModalOverlayOpen && isClickDown) ... onUndo()` at TWS:978-984, and `undoVisible` is `undoState != null` (MAIN:584), the task-completion undo. `planUndoState` is used at TWS:1798-1803 for the toast, whose `onUndo = onUndoPlanAcceptance` is a touch target only. `onUndoPlanAcceptance` has no other caller. MAIN has no key handler of its own on page 0 (the only `onPreviewKeyEvent` is the calendar wrapper at MAIN:670, which never acts on a click). So a click on the tasks page goes to whatever has focus. On the calendar page `UndoToast(` is called only from TWS:1798 and 1814, `CalendarScreen` has no plan-undo parameter (MAIN:706-803 passes none), and after Accept the calendar key handler is back to its normal branches. Nothing there can undo.
- Wall route that matters most: Plan my day from the tasks page's settings scrolls to the calendar page first (MAIN:617-624), so that route never shows an undo at all. The Voice button route stays on the tasks page and shows the toast, but the encoder cannot run it.
- Workaround he has: delete each written event by hand from the calendar's event menu, so this is not a trap, but the promised 8-second undo (S3) does not exist for the encoder on the wall.
- The one thing I could not rule out is Compose moving key focus onto the toast by itself. The root `onKeyEvent` runs on the focused node and the toast has no focus target, so I judge it cannot.

## PLAN-2 / AVB-4: On the wall, events written by "Retry failed" are not covered by undo
- Verdict: CONFIRMED
- Matters: medium
- Why: COORD:245-251 returns `success` for a partial write, so VM:1223-1243 builds `PlanUndoState` from the ids written so far and starts the 8 s timer while the "Partially created" card is still showing. `retryFailedDayPlanBlocks` (VM:1353-1367) only sets a transient message and reloads the calendar. It never touches `_planUndoState`, although COORD:274 appends the new id to `lastCreatedEventIds`. The phone calls `offerPlanUndo()` again after a retry (PVM:619), which is the difference. Needs a failed write to trigger, so it is rare, and on the wall the undo is touch-only anyway (see PLAN-1).

## PLAN-3: Undo reports failed deletes as a plain count and gives no second chance (both modes)
- Verdict: CONFIRMED
- Matters: low
- Why: VM:1259-1260 clears the timer and `_planUndoState` before any delete. VM:1264-1267 counts only successes and ignores failures. VM:1268 words the message from the success count alone ("Removed 0 events from calendar"). PVM:640-655 is the same ("from your calendar"). Needs real delete failures, so rare.

## PLAN-4: The calendar page shows none of the planner's result messages
- Verdict: CONFIRMED
- Matters: medium
- Why: `setTransientMessage` (VM:1151-1158) writes `uiState.transientMessage`. MAIN passes it only to `TaskWallScreen` (MAIN:632). `CalendarScreen` has no `transientMessage` parameter. The messages named (offline at VM:1209-1212, "Failed to create events", "Retry failed", "Removed N events", "N additional events created") therefore never show on the calendar page. Offline, Plan my day from the calendar page's settings runs `startDayOrganizer()` (MAIN:767), which returns after setting a message nobody draws.
- Corrected failure case: the adjustment errors are not lost. They show as an Android Toast from any page (MAIN:497-499), so this covers only the messages sent through `setTransientMessage`.

## PLAN-5: On the phone, a listen that hears nothing can leave the recognizer pointed at the planner after Accept
- Verdict: CONFIRMED, NARROWER
- Matters: medium
- Why: PVM:691 installs the planner's closure on `rawResultCallback` and puts the parser back only inside the closure (PVM:692) or in `cancelDayPlan` (PVM:668). The 60 s idle check ends a silent session with `finishSession(emptyMessage = null)` (VoiceCaptureManager:105-108), which with nothing heard goes to Idle and never calls the callback (lines 155-159). The sheet then shows the plan again (voice Idle), Accept runs PVM:607-613 and `closeDayPlanSheet()` (PVM:677-680), neither of which calls `configureVoiceParsing()`, and `showVoiceSheet()` (PVM:353-365) does not either. The next real capture then runs the closure: it restores the parser, resets to Idle and calls `adjustPlan(text)`, which returns at COORD:176 because the state is Idle. That capture is lost. The one after works.
- Corrected failure case: the trigger is 60 seconds of silence on a Change something or Answer listen (a stop with nothing heard goes to the voice Error state instead, whose only exit is Try again or Cancel, and Cancel restores the parser). So it needs a silent minute and then Accept, and it costs one capture.

## PLAN-6: On the phone, tapping the mic and not speaking leaves only "Try again" or "Cancel" (which discards the plan)
- Verdict: CONFIRMED, NARROWER
- Matters: low
- Why: Stop with nothing heard ends in `Error("Didn't catch that")` (VoiceCaptureManager:461). PhoneDayPlanSheet.kt:134-139 shows the voice error ahead of the plan, with Try again (`listenAgainForDayPlan`, back to listening) and Cancel (`cancelDayPlan`, PVM:665, which calls `dayOrganizerCoordinator.cancel()`). The Listening screen likewise offers Stop and Cancel only. All of that is as written.
- Corrected failure case: he is not trapped. Try again then speaking a change returns him to the plan, and the 60 s idle ends listening quietly back to the plan (see PLAN-5). The real cost is that a tap on the mic by mistake has no "go back to the plan" exit, only Cancel, which throws the plan away.

## PLAN-7: A block removed by hand comes back after a voice adjustment (both modes)
- Verdict: CONFIRMED
- Matters: medium
- Why: `confirmRemoveBlock` (COORD:354-368) changes `currentPlan` and the state only. `handleAdjustmentTranscription` (COORD:471-526) sends `conversationTurns` plus the new turn "Adjust the plan: ..." and never the removal, and `previousPlan` is used only for the date and the blank-text fallback. The reply replaces the plan wholesale (COORD:524-526). Claude's last reply still holds the block, so it has no way to know. What Claude then returns is model behaviour, but with the information it has, bringing the block back is the expected result, not a stretch.

## PLAN-8: The wall's planner error card has no way out except "try again", and try again throws everything away
- Verdict: CONFIRMED
- Matters: medium
- Why: COORD:238-244 gives `Error(canRetry = true)` when every write fails, and `currentPlan` is still held but nothing can reach it. On the tasks page the Error branch (TWS:1076-1082) acts only on `CONFIRM_KEYS` (retry) or Escape and Back (cancel), and the encoder sends neither of those two. On the calendar page the rotation branches have no Error case (CAL:477-499) and a click calls `onRetryDayOrganizer`. `retryDayOrganizer` (VM:1322-1325) is `cancelDayOrganizer()` (COORD:311-335 clears the plan, conversation and transcript) plus `startDayOrganizer()`, which opens the microphone. `DayOrganizerOverlay.kt:705-748` shows one line, "Click to try again", and no Cancel row. For a `canRetry = false` error a click does dismiss, so only retryable errors trap. To leave without re-planning he clicks (mic opens), clicks again (stop), then dismisses the voice error: three clicks.

## PLAN-9: The wall cannot leave "Planning your day..." and the wait can run well past 60 seconds
- Verdict: CONFIRMED, NARROWER
- Matters: medium
- Why: The no-exit part holds. TWS:1001-1003 and CAL:443 do nothing in `Processing`, and the planner branch of the tasks page's key handler (TWS:992-1087) ends in `return@onKeyEvent true`, so every key is consumed while the planner is not Idle. The over-60-seconds part holds too. The call is `withContext(Dispatchers.IO) { withTimeout(60_000) { callClaudeForDayPlan } }` (COORD:427-431), which ends in a blocking `HttpURLConnection` read (`ClaudeHttpClient.kt:135-161`, whose own comment at line 115 says cancelling does not stop a request in flight), so the timeout is only noticed when the read returns or at the next `delay`. Config is connect 30 s and read 90 s (`ClaudeCaptureRepository.kt:61-64`).
- Corrected failure case: the wait is bounded, not endless. A stalled request ends at the read timeout (up to 90 s after a connect of up to 30 s), after which the retry's `delay` throws the pending timeout and he gets "Request timed out" with Click to try again. So it is a freeze of up to about two minutes on a wall with no Cancel row, only when Claude's connection stalls. The same limitation is already written down for voice parsing in `voice-pipeline.md:95` ("The wall cannot cancel Processing").

## PLAN-10: After undo, tasks the plan was linked to still show as scheduled on the tasks page
- Verdict: CONFIRMED
- Matters: medium
- Why: A block with a source task writes `[todowallapp:task:<id>]` into the event (COORD:620-624), which reads back as a promoted task (GoogleCalendarRepository.kt:260-283). `loadCalendarRangeInternal` only merges into `scheduledTaskEventIds` and `scheduledTaskTimes` with `putAll` (VM:1499-1504). `undoPlanAcceptance` (VM:1257-1271) deletes events and reloads but never removes entries. The only code that removes entries is `deleteCalendarEvent` (VM:1388-1400), so the stale entries stay in `uiState` until the process restarts. The tasks page reads those maps for the scheduled marker (MAIN:548-549, TaskWallFolderSection.kt:306). I did not read how the marker looks, but it is driven by `scheduledTaskTimes[task.id]`. Needs a plan with a block linked to a task, then an undo by touch (the wall's undo is touch-only, PLAN-1). The phone has no such marker, so this is a wall-only effect.

## PLAN-11: Removing the last block on the wall leaves focus on Accept
- Verdict: CONFIRMED
- Matters: medium
- Why: COORD:361-362: `if (s.focusedIndex >= newBlocks.size) newBlocks.size`. With n blocks and focus on the last one (n-1), the new size is n-1, so focus becomes n-1 = `blockCount`, the Accept row (TWS:1056, CAL:451-467). One more click writes the plan, and the wall cannot undo that by encoder (PLAN-1). With no new blocks left, COORD:203-236 still runs and returns `success(0)`, VM:1234 shows "Added 0 events to calendar". The phone disables Accept at zero (PhoneDayPlanSheet.kt:201). The "Added 0 events" part is rare. The shifted focus is the real exposure.

## PLAN-12 / AVB-8: Planning from Settings leaves the calendar in 3-day view afterwards
- Verdict: CONFIRMED
- Matters: low
- Why: MAIN:617-624 calls `setCalendarViewMode(THREE_DAY, persist = false)`, which sets `uiState.calendarViewMode` and `calendarViewModeChosen = true` (VM:1438-1448). Nothing records the earlier view and nothing sets it back: `acceptDayPlan`, `cancelDayOrganizer` and `undoPlanAcceptance` do not touch it, and the settings load at VM:385 is skipped once `calendarViewModeChosen` is true. The saved value is not overwritten (K3 holds), so a restart returns to the saved view. The other two routes (Voice button, calendar page's settings: MAIN:767) do not switch the view at all, so ghost blocks show only if he was already in 3-day. Low because it follows his own click on Plan my day and one click on the view control puts it back, but it does go against the project rule that only his own click changes the view.

## PLAN-13: A silent answer or adjustment on the wall's tasks page gives no feedback, then a stale error appears later
- Verdict: CONFIRMED
- Matters: low
- Why: `listenForDayPlannerReply` (VM:1300-1314) installs a callback that runs only when `finishSession` has text (VoiceCaptureManager:147-153). A stop with nothing heard sets `Error("Didn't catch that")` (lines 155-157) and the callback never runs. On the tasks page the planner overlay is drawn over the voice overlay (TWS:1741-1756) and takes every key (TWS:992 returns true), so the error is hidden and the question or plan card just returns to its buttons. `cancelDayOrganizer` and `acceptDayPlan` end with `restoreVoicePipelineCallback()` only (VM:1317-1320, 1251-1253), which does not reset the voice state, so when the planner goes Idle the voice error overlay appears. Draw order is read from code, not seen.

## PLAN-14: The tenth adjustment ends in an error that can only discard the plan
- Verdict: CONFIRMED
- Matters: low
- Why: COORD:479 increments before the call and nothing decrements on failure or timeout. At the tenth, COORD:481-485 replaces `PlanReady` with `Error("Too many adjustments. Please accept or cancel the plan.", canRetry = false)`. Every exit from Error calls `cancel()` (wall: TWS:1076-1078 and CAL:472-474; phone: Start over or Close). The message offers Accept, which is no longer reachable. Blank, unheard adjustments return before the count (COORD:471-477), so they do not use up the allowance.

## PLAN-15: On the phone, ticking off a task inside the 8 seconds takes the plan's Undo away
- Verdict: CONFIRMED
- Matters: low
- Why: PhoneRoot.kt:130-143 and 145-156 are two `LaunchedEffect`s on one `SnackbarHostState`. When `undoTask` changes, the first effect calls `snackbar.currentSnackbarData?.dismiss()` (line 133), which dismisses the plan snackbar with `Dismissed` and takes away the only control that calls `currentUndoPlan`. PVM still keeps `planUndo` until its timer ends (PVM:626-637), so nothing on screen can use it. The reverse order does the same to a task undo. Not run.

## PLAN-16: On the phone, granting calendar access closes the planner sheet and the plan does not carry on
- Verdict: CONFIRMED
- Matters: medium
- Why: The grant returns through `calendarScopeLauncher` into `handleSignInResult` and `onSignedIn` (MAIN:243-246, 229). VM:437-442 sets `isLoading = true` and `hasCalendarScope = true` in one update. MAIN:266-270 (`LaunchedEffect(authState, isLoading, selectedMode)`) calls `setSessionReady(false)`, and PVM:217-229 replaces the whole phone state with a fresh `PhoneCaptureUiState`, so `showDayPlanSheet` and `dayPlanNeedsCalendar` are both false. The effect at MAIN:985 then calls `onCalendarAccessChanged(true)`, and PVM:558 resumes only when both flags are still true, so `pendingPlanTranscript` is never used. In the other effect order the plan would start and the same reset would hide its sheet. Either way he lands on the Today tab with no sheet and must start again. This is the first-use path for O6 ("carries on once granted"), so every first-time user without calendar access meets it once. Effect order is read from code, not seen.

## AVB-2: A spoken list of things for today can again be treated as "plan my day" instead of becoming tasks, and on the phone it skips the draft
- Verdict: NOT PROVEN
- Matters: medium
- Why: The code side holds. Commit ff96c0f removed the `dayPlanAvailable` switch, so `buildVoiceClaudePrompt` always offers `day_plan` (ClaudePrompts.kt:303-304), and that intent's own example is "I need to exercise, have a meeting at 2, and do groceries", which is very close to the owner's complaint sentence. The "long spoken lists" section (about lines 329-346) says to return every item as a task. On the phone a `day_plan` reply goes straight to the planner with no draft (PVM:182-195, 490-496), and Cancel (`cancelDayPlan`) drops the transcript. The wall at least shows a confirm card first. What cannot be settled from code is which intent Claude picks for a given sentence.
- What would settle it: five or six live calls of the current prompt with the owner's 13 Dec test sentence and a sentence shaped like the prompt's example, and counting `day_plan` against `add`. Whichever way it comes out, the prompt now contains two instructions that point opposite ways for the example sentence, which is worth fixing without a test.

## AVB-3: On the phone, "move X to Friday" ends in "Rescheduling not yet supported", and other voice commands behave differently from the wall
- Verdict: CONFIRMED
- Matters: medium
- Why: Same prompt in both modes (ClaudePrompts.kt:315-317 lists reschedule and query). The phone's confirm sheet labels the button "Reschedule" (PhoneVoiceBottomSheet.kt:301-302) and the handler is `VoiceIntent.RESCHEDULE -> voiceCaptureManager.setError("Rescheduling not yet supported")` (PVM:473-475). Query closes the sheet with no answer (PVM:477-479, button "Close"), where the wall shows a count (VM:1063-1083). Voice complete and delete on the phone go to `finishVoiceCommand()` with no undo (PVM:449-471), where the wall calls `showUndo` (VM:1008, 1025). The wall's reschedule is a single `updateTaskDueDate` (VM:1036-1060).

## AVB-5: Voice can add a subtask, but cannot complete, delete or move one
- Verdict: CONFIRMED
- Matters: medium
- Why: The tasks sent to Claude come from `openVoiceTaskRefs` and `openTopLevelTasks`, which keep only `parentId == null` (VoiceParentLookup.kt:25-34). Both modes use it (VM:351, PVM taskProvider). The reply parse drops any `parentTaskId` that is not in that list (ClaudeCaptureRepository.kt:655-656), and `resolveTarget` then returns null (VoiceCommandExecutor.kt:82-89), giving "Couldn't tell which task you meant". So a subtask can never be the target.
- Corrected failure case: the two outcomes are not equally likely to be harmless. "Couldn't tell" is a mild failure. If Claude instead picks the parent as the nearest match, the parent task is completed or deleted (the id is valid), which is worse, and the wall then offers a 5-second undo but the phone does not (see AVB-3). Which one he gets depends on Claude.

## AVB-6: The phone's planner uses wake and sleep hours the owner cannot set on the phone
- Verdict: CONFIRMED
- Matters: low
- Why: The phone loads the hours from its own device's `WallSettingsRepository` (PVM:174-181, defaults 7 and 23 in the view model at lines 133-135 and in `WallSettingsRepository` 26-27), and `PhoneSettingsScreen.kt` has no sleep or wake row (a search for "sleep" and "wake" finds nothing). The values on the wall are saved by the wall's settings panel on the tablet, a different device. The phone planner also passes `weatherProvider = null` (PVM:541), and if today's calendar read fails, `fetchTodayEvents().getOrElse { emptyList() }` (PVM:540) tells Claude there are no events, so it can plan over appointments. Low because the defaults match the wall's defaults and only matter if the wall's hours were changed; the failed-read part is the more serious piece, a plan built on a silent empty day.

## AVB-7: On the wall, the draft says a timed item goes to "calendar" even when it will be saved as a task, and the event may go to a different calendar than the one the wall shows
- Verdict: CONFIRMED
- Matters: low
- Why: Case 1: `TaskWallVoiceOverlay.kt:207` adds "· calendar" whenever `startTime` is set, and the overlay is given no calendar-access flag. The executor writes an event only when `options.calendarAvailable` (VoiceCommandExecutor.kt:139), which the wall fills from `hasCalendarScope` (VM:957-962), otherwise it falls through to a task with the time in the title. Case 2: `calendar.createEvent(title, start, end)` passes no calendar id (VoiceCommandExecutor.kt:141-145), so the default `PRIMARY_CALENDAR_ID` is used (CalendarRepository.kt:46), while the wall's calendar page reads `selectedCalendarId` (VM:1458) and the planner writes to it (VM:1120). Both only matter on a wall without calendar access or with a non-primary calendar selected, which I could not check.

## Docs and promise disagreements

## V14: Phone never gets `day_plan` (voice-pipeline.md) against saying "plan my day" on the phone (day-organizer.md)
- Verdict: DOC ONLY
- Matters: low
- Why: The code follows `day-organizer.md`. `dayPlanAvailable` was removed in commit ff96c0f; a search of `app/src` finds no such name. PVM:182-195 sends a `DAY_PLAN` parse straight to the planner and PVM:490-496 handles a confirm that arrives first. The stale text is `docs/claude/voice-pipeline.md:84`. It also misleads: it says the prompt tells Claude to return a spoken list as one task each on the phone, which is no longer true (see AVB-2).

## O9: "`isDayOrganized` sparkle badge on `ClockHeader`" (day-organizer.md:22)
- Verdict: DOC ONLY
- Matters: low
- Why: `isDayOrganized` is set on events read back from the calendar (GoogleCalendarRepository.kt:270, 285) and is read nowhere else; no "sparkle" exists in the source. The git history shows it was drawn by the old day view (the `if (isDayOrganized)` lines in `CalendarDayView.kt`), which commit 97105b5 deleted on 26 Apr 2026 when the day view was replaced by the 3-day view. So it was not on `ClockHeader` even then, and the badge went away with the day view, not by a later accident. The 3-second highlight does still exist (Calendar3DayView.kt:850, in 3-day view only). The doc line and the promise should be rewritten, or the owner can decide whether he wants a badge back.

## The 60 s give-up against the 90 s read timeout (voice-pipeline.md:33, ClaudeCaptureRepository.kt:55-65)
- Verdict: CONFIRMED, NARROWER (judged with PLAN-9)
- Matters: low
- Why: The doc line "90 s (the coordinator gives up at 60 s)" is true only when the request returns or reaches a retry wait. COORD:428 sets the 60 s limit around a blocking read that cancellation cannot interrupt, so the practical limit on a stalled connection is the end of the first attempt, up to about 90 s after a connect of up to 30 s. The comment at `ClaudeCaptureRepository.kt:55-58` ("gives up on its own after 60 s") has the same gap. Running the call with `runInterruptible`, or setting the day-plan read timeout to about 55 s, would make the doc true.

## Found while checking
- None serious beyond the above. One note: PLAN-1's missing key route and PLAN-11's focus shift compound each other, because a stray extra click on the Accept row cannot be taken back by encoder.
