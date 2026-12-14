# moment-plan findings

Reviewer: `moment-plan`. I followed one "plan my day" moment end to end on the wall and on the phone, by reading the code only. Nothing was built or run. Paths are under `app/src/main/java/com/example/todowallapp/`.

Short names used below: VM = `viewmodel/TaskWallViewModel.kt`, PVM = `viewmodel/PhoneCaptureViewModel.kt`, COORD = `capture/DayOrganizerCoordinator.kt`, TWS = `ui/screens/TaskWallScreen.kt`, CAL = `ui/screens/CalendarScreen.kt`, MAIN = `MainActivity.kt`.

## PLAN-1: On the wall, plan undo cannot be reached with the encoder, and on the calendar page it is not shown at all
- Failure case: If he accepts a plan on the wall and changes his mind inside 8 seconds, there is nothing he can turn to or click that undoes it. On the tasks page the toast "Added 3 events to calendar / Undo" shows, but a click goes to whatever has focus (normally the Voice button he started from, so a new voice capture starts) instead of undoing. On the calendar page, where the ghost blocks are, no undo toast is drawn. The events stay on his calendar.
- Where: TWS:978-984 (the click intercept only covers the task undo, `undoVisible` and `onUndo`), TWS:1798-1803 (plan undo toast is touch-only), MAIN:651-653 (`planUndoState` is passed to `TaskWallScreen` only), MAIN:706-803 (`CalendarScreen` gets no `planUndoState` and no undo callback).
- Promise broken: S3, E1, E5
- Trace:
  - VM:1234-1243 sets `_planUndoState` for 8 s after a successful accept.
  - MAIN:584 passes `undoVisible = undoState != null`, which is the task-completion undo only.
  - TWS:978 intercepts a click only when `undoVisible` is true, and calls `onUndo` (task undo). There is no branch for `planUndoState`.
  - `onUndoPlanAcceptance` is used in exactly one place, the toast's touch target at TWS:1801.
  - `CalendarScreen` has no `UndoToast` and no plan-undo parameter (grep of `Calendar*.kt` finds none).
- How sure: high for the encoder path. I did not run it, so I cannot rule out Compose moving key focus onto the toast's Undo text by itself, but the root key handler consumes the keys first.
- Fix idea: Give plan undo the same click intercept the task undo has (click undoes while the toast is up), and draw the same toast on the calendar page.

## PLAN-2: On the wall, "Retry failed" events are never covered by undo
- Failure case: If 2 of 3 events are written and he clicks "Retry failed" and the third is then written, undo (by touch) removes only the first two, or is already gone because its 8 seconds started when the first two were written. The third event stays on the calendar and the wall says "Removed 2 events from calendar".
- Where: VM:1220-1246 (accept), VM:1353-1367 (retry), COORD:246-251 (partial returns success).
- Promise broken: S3
- Trace:
  - COORD:245-251 a partial accept returns `Result.success(succeeded.size)` and the state `PartialSuccess`.
  - VM:1223-1243 treats that as success: it copies the ids written so far into `PlanUndoState` and starts the 8 s timer while the "Partially created" card is still up.
  - VM:1353-1359 the retry only shows "1 additional event created". It never touches `_planUndoState`, although COORD:274 has added the new id to `lastCreatedEventIds`.
  - The phone does this correctly: PVM:619 calls `offerPlanUndo()` again after the retry, with every id and a fresh 8 s.
- How sure: high.
- Fix idea: After a successful retry, rebuild `PlanUndoState` from `getLastCreatedEventIds()` and restart the timer, as the phone does. Do not start the timer while the partial card is still open.

## PLAN-3: Undo reports failed deletes as a plain count and gives no second chance (both modes)
- Failure case: If undo's delete calls fail (Wi-Fi drops, token expired), the wall says "Removed 0 events from calendar" and the phone says "Removed 0 events from your calendar", in the same wording as a success. With one failure out of three it says "Removed 2 events". Nothing says an event is still there, and the undo is already cleared so it cannot be tried again.
- Where: VM:1257-1271, PVM:640-655.
- Promise broken: S3
- Trace:
  - VM:1259-1260 clears the timer and `_planUndoState` before any delete runs.
  - VM:1264-1267 counts successes and ignores each failure.
  - VM:1268 builds the message from the success count only. PVM:646-652 is the same.
  - On the calendar page the wall message is not shown at all (see PLAN-4).
- How sure: high.
- Fix idea: When any delete fails, say so ("Couldn't remove 1 event, it is still on your calendar") and keep the failed ids on offer for another try.

## PLAN-4: The calendar page shows none of the planner's result messages
- Failure case: If he plans from the calendar page, he never sees "Failed to create events", "1 additional event created", "Retry failed", "Removed N events from calendar" or "No internet connection — day planner requires network access". With the wall offline, clicking Plan my day from the calendar page's settings does nothing visible.
- Where: VM:1151-1158 (`setTransientMessage`), MAIN:632 (passed to the tasks page only), VM:1209-1212, 1248, 1268, 1357, 1361.
- Promise broken: none listed (touches O5 and S3)
- Trace:
  - Every planner outcome on the wall is reported through `setTransientMessage`.
  - `transientMessage` is drawn only in TWS:1769-1795.
  - `CalendarScreen` takes no `transientMessage` parameter (grep of `Calendar*.kt` finds none).
- How sure: high.
- Fix idea: Draw the transient message on the calendar page too, or hoist the toast column above the pager.

## PLAN-5: On the phone, a listen that hears nothing can leave the recognizer pointed at the planner after Accept
- Failure case: If he taps "Change something" (or Answer), says nothing for 60 seconds (or is interrupted), then taps Accept, the next ordinary voice capture is thrown away. He opens the voice sheet, says "add milk", taps Stop, and the sheet goes back to idle with no draft. The capture after that works.
- Where: PVM:681-697 (borrow), PVM:607-623 (accept and retry never give it back), `voice/VoiceCaptureManager.kt`:107 and 134-160.
- Promise broken: O8
- Trace:
  - PVM:691 replaces `rawResultCallback` with the planner's closure. It is put back only inside that closure (PVM:692) or by `cancelDayPlan` (PVM:668).
  - VoiceCaptureManager:107 the 60 s idle check calls `finishSession(emptyMessage = null)`. With nothing heard, lines 155-159 set Idle and never call the callback, so the closure is still installed.
  - The sheet falls back to the plan. Accept runs PVM:607-613, which closes the sheet without calling `configureVoiceParsing()`.
  - PVM:353-365 `showVoiceSheet` starts listening without resetting the callback.
  - The stale closure then runs: `configureVoiceParsing(); resetToIdle(); adjustPlan(text)`, and COORD:179 ignores the text because the planner is Idle.
- How sure: high on the code path. Not run on a device.
- Fix idea: Call `configureVoiceParsing()` in `closeDayPlanSheet()` and at the top of `showVoiceSheet()`. The wall is safe because `startUnifiedVoiceCapture` (VM:901) always restores it.

## PLAN-6: On the phone, tapping the mic and not speaking traps him between listening again and losing the plan
- Failure case: If he taps "Change something" on a finished plan and then taps Stop without speaking (or the recognizer hears nothing), the sheet shows "Something went wrong / Didn't catch that" with only "Try again" (listens again) and "Cancel" (discards the whole plan). There is no way back to the plan and its Accept button short of speaking a change or waiting out the 60 s idle timeout. The Listening screen has the same two exits.
- Where: `ui/components/PhoneDayPlanSheet.kt`:114-139 (voice state takes precedence over the plan), PVM:566-574, PVM:665-670.
- Promise broken: none listed (O5 and O8 in spirit)
- Trace:
  - VoiceCaptureManager:461 or 100: a stop with nothing heard gives `Error("Didn't catch that")`.
  - PhoneDayPlanSheet:134-139 shows the voice error ahead of `PlanReady`, with Try again and Cancel only.
  - Try again is `listenAgainForDayPlan` (PVM:566), which goes straight back to listening.
  - Cancel is `cancelDayPlan` (PVM:665), which calls `dayOrganizerCoordinator.cancel()` and drops the plan.
- How sure: high.
- Fix idea: While a plan or a question is waiting, make Stop-with-nothing and the listening screen's Cancel return to the plan (reset the voice state and restore the parser), not cancel the planner.

## PLAN-7: A block removed by hand comes back after a voice adjustment (both modes)
- Failure case: If he removes the groceries block and then says "move the brakes to the afternoon", the adjusted plan comes back with groceries in it again. If he does not notice, Accept writes it.
- Where: COORD:354-368 (`confirmRemoveBlock`), COORD:471-526 (adjustment).
- Promise broken: none listed
- Trace:
  - COORD:358-360 removal changes `currentPlan` and the state only.
  - `conversationTurns` still holds Claude's last reply with the block in it.
  - COORD:491-513 the adjustment sends those turns plus "Adjust the plan: ...". Claude is never told a block was removed.
  - COORD:524-526 the reply replaces the plan wholesale.
- How sure: high on the code. What Claude sends back is a model behaviour I could not test, but it has no way to know about the removal.
- Fix idea: Record removals and add them to the adjustment turn ("The user removed: Groceries. Keep it out."), or filter removed titles out of the reply.

## PLAN-8: The wall's planner error card has no way out except "try again", and try again throws everything away
- Failure case: If Accept fails to write any event (Wi-Fi blip), the wall shows "Failed to create any events ... Click to try again". Clicking does not try the writes again: it discards the plan and opens the microphone, so he has to say the whole day again, confirm the draft and answer the question again. Turning the encoder does nothing on this card. The same happens after a Claude timeout or a failed answer turn. To leave without re-planning he has to click (mic opens), click to stop, then dismiss the "Didn't catch that" error.
- Where: TWS:1076-1082, CAL:472-474 and 477-499 (no rotate branch for Error), VM:1322-1325 (`retryDayOrganizer` = cancel + start voice), COORD:238-244, `ui/components/DayOrganizerOverlay.kt`:705-748 (one line, no Cancel row).
- Promise broken: E5 (no Close/Cancel row reachable by rotation), O5 in spirit
- Trace:
  - COORD:238-243 all writes failed gives `Error(canRetry = true)`; `currentPlan` is still held.
  - TWS:1077-1078 a click calls `onRetryDayOrganizer`. Escape and Back cancel, but the encoder has neither.
  - VM:1322-1325 cancels the coordinator (COORD:311-335 clears the plan, the conversation and the transcript) and calls `startUnifiedVoiceCapture`.
  - The phone's "Start over" (PVM:658-662) does the same, but the phone also has Close.
- How sure: high.
- Fix idea: Give the error card two rows, Retry and Cancel, like the voice error. Make Retry repeat the step that failed: `acceptPlan()` again after a write failure, the same transcript or answer again after a Claude failure.

## PLAN-9: The wall cannot leave "Planning your day..." and the wait can run well past 60 seconds
- Failure case: If Claude's connection stalls after he clicks Start planning, Just plan it, or finishes an adjustment, the wall shows the spinner with no row to click and ignores every turn and click. The coordinator's 60 s limit cannot stop a request that is already in flight, so the wait lasts until the HTTP read gives up, up to 90 s per attempt after a connect of up to 30 s. The phone has a Cancel button here.
- Where: TWS:1001-1003, CAL:443, COORD:427-431 and 132, `capture/repository/ClaudeCaptureRepository.kt`:61-64 (30 s connect, 90 s read), `capture/repository/ClaudeHttpClient.kt`:115-116 ("Cancelling stops the retry waits, but not a request that is already in flight").
- Promise broken: E5, O3
- Trace:
  - COORD:428 wraps the call in `withTimeout(60_000)`.
  - The call is a blocking `HttpURLConnection` read on `Dispatchers.IO` (ClaudeHttpClient:135-161), with no `runInterruptible`.
  - Coroutine cancellation is cooperative, so the timeout is only seen when the blocking read returns.
  - TWS:1001 and CAL:443 take no key in `Processing`.
- How sure: medium. The no-exit part is certain. The longer-than-60 s part follows from how blocking calls and `withTimeout` work, but I did not time it.
- Fix idea: Add a Cancel row to the Processing card on the wall (`cancel()` already handles a late reply). Set the day-plan read timeout to match the 60 s limit or run the request with `runInterruptible`.

## PLAN-10: After undo, tasks the plan was linked to still show as scheduled on the tasks page
- Failure case: If the plan had a block built from an existing task ("Finish the quote") and he accepts and then undoes, the event is deleted but the task keeps its scheduled time on the tasks page, and opening it jumps to an empty slot on the calendar. It stays that way until the app restarts.
- Where: VM:1498-1508 (merge only adds), VM:1257-1271 (undo does not clear), compare VM:1388-1400 (single-event delete does clear).
- Promise broken: S3 in spirit, S8
- Trace:
  - COORD:622-624 a linked block's description carries `[todowallapp:task:<id>]`, so the event reads back as a promoted task (`GoogleCalendarRepository.kt`:260-283).
  - VM:1245 reloads the calendar after accept; VM:1499-1504 `putAll`s the task id into `scheduledTaskEventIds` and `scheduledTaskTimes`.
  - VM:1262-1269 undo deletes the events and reloads, but the reload only adds to those maps.
  - `deleteCalendarEvent` (VM:1388-1400) removes the entry by hand, which shows the reload alone does not.
- How sure: medium-high. I did not read how the tasks page draws the scheduled marker beyond MAIN:548-549.
- Fix idea: In `undoPlanAcceptance`, remove every entry whose event id was deleted, or rebuild the two maps from the loaded range.

## PLAN-11: Removing the last block on the wall leaves focus on Accept
- Failure case: If he removes the last block in the list with two clicks, focus jumps to the Accept button, not to the block above. One more click (for example because he thinks the removal needs confirming) writes the plan to the calendar, and on the wall that cannot be undone (PLAN-1). If he removes every block, Accept is still offered and the wall then says "Added 0 events to calendar" with an Undo.
- Where: COORD:361-362, TWS:1056, VM:1223-1238.
- Promise broken: none listed
- Trace:
  - COORD:362 sets the new focus to `newBlocks.size` when the removed block was last. The comment says "clamp focus to last block", but index `blockCount` is the Accept button (TWS:1056).
  - COORD:203-236 an accept with no new blocks returns `success(0)`.
  - VM:1234 shows the undo toast for 0 events. The phone disables Accept at zero (`PhoneDayPlanSheet.kt`:201) and skips the undo (PVM:628).
- How sure: high.
- Fix idea: Clamp to `newBlocks.size - 1`, and when no new blocks are left, do not offer Accept.

## PLAN-12: Planning from Settings leaves the calendar in 3-day view afterwards
- Failure case: If his chosen view is Month and he clicks Plan my day in the tasks page's settings, the calendar is switched to 3-day and stays there after he accepts or cancels. On an always-on wall that lasts until he changes it back or the app restarts. Planning by the Voice button, or from the calendar page's settings, does not switch the view at all, so the ghost blocks only show if he was already in 3-day.
- Where: MAIN:617-624, VM:1438-1448, CAL:1040 and MAIN:767-771 (no view switch on those paths).
- Promise broken: K2 in spirit. K3 holds (the switch is not saved).
- Trace:
  - MAIN:622 `setCalendarViewMode(THREE_DAY, persist = false)` changes `uiState.calendarViewMode`.
  - Nothing remembers the earlier view, and nothing sets it back in `acceptDayPlan`, `cancelDayOrganizer` or undo.
  - VM:1439 also sets `calendarViewModeChosen`, so a late settings load will not correct it either.
- How sure: high.
- Fix idea: Remember the view before the switch and put it back when the planner returns to Idle.

## PLAN-13: A silent answer or adjustment on the wall's tasks page gives no feedback, then a stale error appears later
- Failure case: If he clicks Answer (or Adjust) on the tasks page and clicks again without anything being heard, the card just goes back to its buttons with no message. Later, when the plan is accepted or cancelled, a "Didn't catch that" voice error pops up and has to be dismissed.
- Where: VoiceCaptureManager:155-156, TWS:992-1087 (planner keys take priority), TWS:1730-1756 (voice overlay sits under the planner overlay), VM:1317-1320 (cancel does not clear the voice state).
- Promise broken: none listed
- Trace:
  - A stop with nothing heard sets `VoiceInputState.Error("Didn't catch that")` and never calls the planner's callback.
  - On the tasks page the planner overlay is drawn over the voice overlay and takes every key, so the error is hidden.
  - When the planner goes Idle, the voice state is still Error and its overlay shows.
  - The calendar page handles this correctly (CAL:382-436 puts the voice error first).
- How sure: medium-high. Draw order read from the code, not seen on screen.
- Fix idea: In `listenForDayPlannerReply`, treat an empty result as "Couldn't hear that" inside the planner (reset the voice state and emit to `adjustmentErrors`).

## PLAN-14: The tenth adjustment ends in an error that can only discard the plan
- Failure case: If he makes ten adjustments in one plan (failed and timed-out ones count), he gets "Too many adjustments. Please accept or cancel the plan." but the plan is no longer on screen. The wall offers only "Click to dismiss" and the phone only "Start over" or "Close". All of them throw the plan away, so he cannot accept it as the message says.
- Where: COORD:479-486, TWS:1076-1078, `PhoneDayPlanSheet.kt`:230-235.
- Promise broken: none listed
- Trace:
  - COORD:479 counts every attempt before the call.
  - COORD:481 replaces `PlanReady` with `Error(canRetry = false)`.
  - Every exit from Error calls `cancel()`.
- How sure: high. Rare in practice.
- Fix idea: Keep the state `PlanReady` and send the message through `adjustmentErrors`.

## PLAN-15: On the phone, ticking off a task inside the 8 seconds takes the plan's Undo away
- Failure case: If he accepts a plan and completes a task within 8 seconds, the "Added 3 blocks to your calendar / Undo" snackbar is replaced by "Task completed / Undo" and the plan undo is gone early.
- Where: `ui/screens/PhoneRoot.kt`:130-156.
- Promise broken: S3
- Trace:
  - Both effects share one `SnackbarHostState`.
  - PhoneRoot:132 the task-undo effect calls `snackbar.currentSnackbarData?.dismiss()`, which dismisses the plan snackbar with `Dismissed`.
  - PVM still holds `planUndo` until the timer ends, but nothing on screen can call it.
- How sure: medium-high. Not run.
- Fix idea: Give plan undo its own host, or re-show it when it was dismissed by another snackbar while `planUndoCount` is still set.

## PLAN-16: On the phone, granting calendar access closes the planner sheet and the plan does not carry on
- Failure case: If he taps Plan my day (or says "plan my day ..." into the voice sheet) without calendar access, taps "Allow calendar access" and grants it, he comes back to the Today tab with no sheet. The planner does not start listening and the words he already said are not planned. He has to tap Plan my day and start again. Ranked here by when it was found, not by weight: it belongs near PLAN-5. (Raised by `moment-voice`, who wrote up the voice-sheet side as MOMENT-VOICE-2; I confirmed the planner side.)
- Where: MAIN:224-230, VM:428-442, MAIN:268-271, PVM:217-229, PVM:551-563, MAIN:985.
- Promise broken: O6
- Trace:
  - The grant comes back through `handleSignInResult` (MAIN:246, 229), which calls `wallViewModel.onSignedIn`.
  - VM:437-442 sets `isLoading = true` and `hasCalendarScope = true` in the same state update.
  - MAIN:268-270 sees `isLoading` and calls `phoneViewModel.setSessionReady(false)`.
  - PVM:223-227 replaces the whole phone state with a fresh one, so `showDayPlanSheet` and `dayPlanNeedsCalendar` are both false.
  - MAIN:985 then calls `onCalendarAccessChanged(true)`, but PVM:558 only resumes when both of those flags are still true, so `pendingPlanTranscript` is never used.
  - If the two effects ran in the other order, the plan would start and the sheet showing it would then be hidden by the same reset.
- How sure: medium-high. The order of the two effects is read from the code (MAIN:268 is composed before MAIN:985), not seen on a device. Either order loses the sheet.
- Fix idea: Have `setSessionReady(false)` keep the planner fields (or not reset on a reload of an account that is already signed in), or resume the waiting plan from `setSessionReady(true)`.

## Docs and code that disagree
- `docs/claude/voice-pipeline.md` says "The phone never gets `day_plan`: `VoiceParsingCoordinator.dayPlanAvailable` is false there" (promise V14). There is no `dayPlanAvailable` anywhere in the code, and PVM:184-195 sends a `DAY_PLAN` parse straight to the planner. The doc is out of date. `day-organizer.md` is right.
- `docs/claude/day-organizer.md` says accepting a plan "sets `isDayOrganized` sparkle badge on `ClockHeader`" (promise O9). `isDayOrganized` is set on events read from the calendar (`GoogleCalendarRepository.kt`:270, 285) and is read nowhere. There is no badge. Either the doc is out of date or the badge was lost. The 3-second highlight does exist (`Calendar3DayView.kt`:850), in 3-day view only.
- `docs/claude/voice-pipeline.md` says the planner call's read timeout is 90 s and "the coordinator gives up at 60 s". See PLAN-9: the 60 s cannot interrupt a request in flight.

## Where the two modes differ in ways he would notice
- The wall shows a "Plan your day / Start planning" draft card to confirm first (VM:941). The phone goes straight to planning (PVM:184-195).
- The phone can cancel while Claude is thinking. The wall cannot (PLAN-9).
- Undo works on the phone. On the wall it cannot be reached with the encoder (PLAN-1), and a retried event is never covered (PLAN-2).
- The wall writes to the calendar selected on the wall (VM:1120). The phone always writes to the primary calendar.
- The wall lets him "remove" an existing calendar event from the plan list (TWS:1048-1054). That only hides it from the plan; the real event stays. The phone does not allow the tap (PVM:598).
- The wall's plan uses weather, the focused list and the energy setting. The phone's uses none of them (PVM:533-544).

## Checked and fine
- O1: the seven states exist as documented. COORD:38-68.
- O2: one question at most, held in code. COORD:441 (`allowQuestion = !questionAsked`), COORD:585-589 (answer turn read as a plan), COORD:524 (adjustment read as a plan), `ClaudeCaptureRepository.kt`:490-502.
- O4: a `sourceTaskId` that is not a real task is dropped. `ClaudeCaptureRepository.kt`:457-470.
- O5: a partial write keeps the overlay or sheet open with a retry. COORD:245-251, VM:1251-1253, PVM:611, `DayOrganizerOverlay.kt`:135-142, `PhoneDayPlanSheet.kt`:220-228.
- O6, first half only: the phone asks for calendar access before planning, on both the button and the voice-sheet path. PVM:512-515, 526-530. The "carries on once granted" half is broken, see PLAN-16.
- O8 on the wall: every ordinary capture restores the parser first. VM:894-903, and VM:1251-1253, 1317-1320, 1363-1365.
- O8 on the phone for the normal paths (answer heard, change heard, Cancel, swipe away): PVM:691-695, PVM:665-670. The exception is PLAN-5.
- A3: both modes drive the same `DayOrganizerCoordinator` class. VM:261-267, PVM:119-123.
- K2: the 5-minute sync and page changes do not change the view. VM:676-690 reads the view and never writes it; MAIN:808-815 only resets the date.
- K3: Plan Day passes `persist = false`. MAIN:622, VM:1442.
- S3 on the phone, plain case: Accept, then Undo within 8 s, deletes every id, including ids added by "Try those again". PVM:626-637, 619, COORD:274.
- Undo deletes from the calendar the events were written to. VM:1237, PVM:629, COORD:309.
- E5, question card: Answer, Just plan it and Cancel are reachable by rotation on both wall pages, and a click while listening only stops listening. TWS:995-998, 1004-1029, CAL:384-388, 444-450, 486, 491.
- E5, plan card: blocks, Accept, Adjust and Cancel are reachable by rotation, and the list scrolls to follow focus. TWS:1030-1065, CAL:451-467, 479-496, `DayOrganizerOverlay.kt`:246-259.
- E5, partial card: click retries, rotation dismisses (either direction on the tasks page, clockwise only on the calendar page). TWS:1066-1075, CAL:468-471, 485.
- A second Accept click cannot write twice on the tasks page: the state leaves `PlanReady` before the first write (COORD:204) and the click guard swallows a bounce (TWS:969-974, 987-990).
- The phone sheet cannot be swiped away while events are being written. `PhoneDayPlanSheet.kt`:84-92.
- A cancel during a Claude call does not let a late reply reopen the plan. COORD:433, 454, 519, 532, 581, 601.
- A sync landing during a plan does not change the plan: the task list is captured once (COORD:402, 424) and the sync does not touch the coordinator.
- The wall is held awake for the whole planner flow. MAIN:449-452.

## Hunches
- A write that times out after Google has already saved the event is counted as failed; "Retry failed" would then make a duplicate that undo does not know about (COORD:220-225).
- A block that runs to or past midnight ("23:00" to "00:30") would fail `createEvent`'s end-after-start check every time, so "Retry failed" could never clear it (`GoogleCalendarRepository.kt`:189-193). I did not read how `PlanBlock` builds its end time.
- Calendar reloads are not ordered: a sync's fetch that started before undo's deletes and finishes after undo's own reload could put the deleted events back on screen until the next sync (VM:685, 1269, 1498-1511).
- On the calendar page there is no click guard, so two click events inside one frame while Accept is focused could call `acceptPlan()` twice; it has no state check and clears `lastCreatedEventIds` at COORD:206.
- On the phone, closing a "Partly added" sheet after reading it will usually find the 8 s undo for the events already written has run out, since the timer started behind the sheet (PVM:609, 626-637).
- With the planner overlay up on the calendar page, the 75%-wide plan panel and scrim cover most of the 3-day grid, so the ghost blocks behind it are hard to see.
- If the wall's selected calendar is read-only, every write fails and the only offer is "Click to try again", which re-records (see PLAN-8).
