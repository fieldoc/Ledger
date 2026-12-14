# Asked versus built (reviewer: asked-vs-built)

Source: the owner's own typed messages in the Claude Code session transcripts for this project, checked against the code on this branch at `5d4da3b`.

Two limits on the source, so the lead knows what this covers:

- **Only two days of transcripts exist.** The project's transcript folders hold 24 sessions, all from 11 to 13 December 2026 (local time). The older folder from before the repo moved (`C--Users-glm-6-AndroidStudioProjects-ToDoWallApp`) has no session files left. So "the last two to three months" could not be checked, and nothing older than the December rework is covered here.
- **Many requests were a short "yes" to a proposal.** For those I read the proposal the owner was answering and treated the approved proposal as the request. Where a quote below is the proposal's wording and not the owner's own, it says so.

Most of the 153 owner messages in those sessions are about other things (the 3D-printed stand, the printer, API keys, tablet clean-up). The 34 requests in the table at the end are the ones about how the app should behave.

Nothing was run. No gradle, no adb, no live Claude call. Anything that depends on how Claude answers a prompt is marked as such.

---

## AVB-1: On the wall, Undo for an accepted day plan cannot be reached with the encoder, and is not shown at all on the calendar page
- Owner's words: "Fix the three bugs" (11 Dec, late evening). The first of the three was "undoing an accepted day plan probably leaves its events on your calendar". On 13 Dec he also approved the phone plan having "an 8-second undo snackbar to match the wall".
- Failure case: If the owner accepts a day plan on the wall's calendar page, he sees no Undo at all instead of an 8-second Undo, and the events stay on his calendar. If he accepts it on the tasks page (after saying "plan my day" there), he sees the "Added N events to calendar" toast, but a click of the encoder does not run its Undo.
- Where: `MainActivity.kt:651-653` (plan undo is passed only to the tasks page), `MainActivity.kt:706-803` (the calendar page gets no plan undo), `ui/screens/TaskWallScreen.kt:978-984` and `1798-1803`, `MainActivity.kt:617-624`.
- Promise broken: S3 (undo lasts 8 s for an accepted day plan and deletes every event), E5 in spirit (everything on the wall usable with rotate and click).
- Trace:
  - `TaskWallViewModel.acceptDayPlan` (1220-1255) sets `_planUndoState` for 8 s, and `undoPlanAcceptance` (1257-1271) deletes the events correctly. The fix from 11 Dec is there in the view model.
  - The only place that draws the plan's Undo is the `UndoToast` at `TaskWallScreen.kt:1798-1803`. `CalendarScreen` is never given `planUndoState` or `onUndoPlanAcceptance` (`MainActivity.kt:706-803`), and no calendar file contains an undo toast.
  - "Plan Day" from the tasks page scrolls to the calendar page before it starts the planner (`MainActivity.kt:617-624`), and "Plan Day" on the calendar page starts it there (`767`). So the usual route ends with Accept on the calendar page. The pager is created with defaults (`MainActivity.kt:430`, `533-536`), so the tasks page is not on screen then.
  - On the tasks page the encoder's undo intercept is `if (undoVisible && ...) onUndo()` (`TaskWallScreen.kt:978-984`). `undoVisible` is the task-completion undo only (`MainActivity.kt:584`). Nothing in the key handler calls `onUndoPlanAcceptance`; it is wired only to the toast's own touch target.
- How sure: high that the calendar page shows no plan Undo. Medium that the encoder cannot trigger it on the tasks page: I read the key handler's undo branch and found no other caller, but I did not trace whether rotation can ever land focus on the toast's "Undo" label. Not run on the tablet.
- Fix idea: Draw the plan Undo above the pager (or on both pages) and make a click undo the plan while it is showing, the same way the task undo intercept works.

## AVB-2: A spoken list of things for today can again be treated as "plan my day" instead of becoming tasks, and on the phone it now skips the draft
- Owner's words: "I just listed about 10 different things that I want to do today, which should be parsed as separate tasks" (13 Dec, morning). Later the same morning, on whether items should be scheduled: leave them as tasks "and then schedule my day only if I ask explicitly".
- Failure case: If the owner says something like "today I need to exercise, have a meeting at 2, and do groceries" into the phone's voice sheet and Claude labels it `day_plan`, he sees the voice sheet close and the day planner open with a schedule, instead of a draft of separate tasks. If he cancels the planner, nothing he said is saved.
- Where: `capture/repository/ClaudePrompts.kt:303-304` and `318`, `viewmodel/PhoneCaptureViewModel.kt:182-195` and `490-496`.
- Promise broken: V14. The two docs disagree and the code follows `day-organizer.md`. `docs/claude/voice-pipeline.md:84` still describes `VoiceParsingCoordinator.dayPlanAvailable`, which no longer exists anywhere in the code, so that doc line is out of date.
- Trace:
  - Commit `3f5890d` (13 Dec, 09:14) fixed the ten-task complaint in two parts: it joined the recognizer's segments, and it stopped offering `day_plan` on the phone, telling Claude that a run of things to do is "add" with one task per item.
  - Commit `ff96c0f` (13 Dec, 12:15), which added the phone planner, removed that second part. `buildVoiceClaudePrompt` now always includes the `day_plan` intent, whose own example is "I need to exercise, have a meeting at 2, and do groceries" (`ClaudePrompts.kt:303-304`).
  - The same prompt's "long spoken lists" section (329-346) says to return every item as a task. The two instructions pull in opposite directions for a list like the owner's, and nothing in code settles it.
  - On the phone a `day_plan` reply is handed straight to the planner with no draft and no confirm (`PhoneCaptureViewModel.kt:184-194`). The wall at least shows a "Plan your day" card with Cancel first (`TaskWallVoiceOverlay.kt:156`, `299`).
- How sure: medium. The removal of the guard is certain (git history). Whether Claude picks `day_plan` for a given sentence can only be shown with a live call, which I did not make. His exact test script from 13 Dec ("today I want to do the laundry ...") leans towards "add"; a sentence shaped like the prompt's own example leans the other way.
- Fix idea: Keep `day_plan` for requests that ask for planning ("plan my day", "organize my afternoon") and change the example that is just a list of things to do. On the phone, show the same one-tap confirm the wall shows before opening the planner.

## AVB-3: On the phone, "move X to Friday" ends in "Rescheduling not yet supported", and other voice commands behave differently from the wall
- Owner's words: "If you could make the logic similar between the wall mode and the phone mode, that would be more intuitive, both in this location and in other voice parsing locations." (13 Dec, late morning)
- Failure case: If the owner says "move the passport task to Friday" on the phone, he sees a draft with a button labelled "Reschedule", taps it, and sees the error "Rescheduling not yet supported" instead of the task moving. The same words on the wall move the task.
- Where: `viewmodel/PhoneCaptureViewModel.kt:473-479`, `ui/components/PhoneVoiceBottomSheet.kt:301-302`, against `viewmodel/TaskWallViewModel.kt:1036-1083`.
- Promise broken: A3 in spirit (both modes get the same voice prompt, so the phone is offered intents it cannot carry out). None listed for reschedule itself.
- Trace:
  - Both modes send the same prompt, which offers "reschedule" and "query" (`ClaudePrompts.kt:315-317`).
  - Wall: `rescheduleFromVoice` updates the due date and shows "Moved to ..." (`TaskWallViewModel.kt:1036-1060`).
  - Phone: `VoiceIntent.RESCHEDULE -> voiceCaptureManager.setError("Rescheduling not yet supported")` (`PhoneCaptureViewModel.kt:473-475`), after the sheet has offered a "Reschedule" button (`PhoneVoiceBottomSheet.kt:301`).
  - "What's on my list today?": the wall shows a one-line count (`TaskWallViewModel.kt:1063-1083`); the phone shows a button labelled "Close" and closes with no answer (`PhoneCaptureViewModel.kt:477-479`).
  - "Mark X done" and "delete X" by voice: the wall offers Undo afterwards (`TaskWallViewModel.kt:1008`, `1025`); the phone does not (`PhoneCaptureViewModel.kt:449-471`).
- How sure: high. These are plain code paths.
- Fix idea: Give the phone the wall's reschedule (it is one `updateTaskDueDate` call) and a snackbar answer for a query, and show the existing Undo snackbar after a voice completion.

## AVB-4: On the wall, events written by "retry" after a partly failed plan are not covered by Undo
- Owner's words: "Fix the three bugs" (11 Dec, late evening), the first being day-plan undo leaving events behind.
- Failure case: If one block fails to save when a plan is accepted on the wall and the owner clicks to retry it, the events the retry writes are never added to the undo, so Undo (where he can reach it, see AVB-1) removes only the first batch and leaves the retried events on the calendar.
- Where: `viewmodel/TaskWallViewModel.kt:1353-1367`, against `viewmodel/PhoneCaptureViewModel.kt:616-637`.
- Promise broken: S3 (undo deletes every event the plan created).
- Trace:
  - `acceptDayPlan` copies the created ids into `_planUndoState` once, on the first pass (`TaskWallViewModel.kt:1224-1238`).
  - `retryFailedDayPlanBlocks` creates more events and only shows "N additional events created" (1353-1362). It never touches `_planUndoState`.
  - The coordinator does append the retried ids to its own list (`DayOrganizerCoordinator.kt:272-275`), and the phone uses that: its retry calls `offerPlanUndo()`, which reads the full list again (`PhoneCaptureViewModel.kt:619`, `626-637`).
- How sure: high from the code. Needs a failed event write to see it, so I could not have reproduced it without the device going offline mid-accept.
- Fix idea: After a retry on the wall, rebuild `_planUndoState` from `getLastCreatedEventIds()` and restart the 8 seconds, as the phone does.

## AVB-5: Voice can add a subtask, but cannot complete, delete or move one
- Owner's words: "how from voice mode a task gets added under like a subtask gets added to a main task. I think those are kind of holes in our logic" (13 Dec, late morning).
- Failure case: If the owner says "go to the hardware store and get wood screws", then later says "mark buy wood screws as done", he sees "Couldn't tell which task you meant" (or Claude ticks off the parent, "Go to hardware store", as the nearest thing it was shown) instead of the subtask being completed.
- Where: `capture/VoiceParentLookup.kt:25-34`, `capture/repository/ClaudeCaptureRepository.kt:655-656`, `capture/VoiceCommandExecutor.kt:82-89`.
- Promise broken: none listed. V12 covers adding subtasks only.
- Trace:
  - The tasks Claude is shown come from `openVoiceTaskRefs`, which keeps only tasks with `parentId == null` (`VoiceParentLookup.kt:25-34`). Subtasks are never in the prompt.
  - For complete, delete and reschedule Claude must return the target's id in `parentTaskId` (`ClaudePrompts.kt:320`). An id that was not in the list shown is dropped when the reply is read (`ClaudeCaptureRepository.kt:655-656`).
  - `resolveTarget` then returns null (`VoiceCommandExecutor.kt:86`) and both modes show "Couldn't tell which task you meant".
- How sure: high that a subtask can never be the target. Which of the two outcomes he sees depends on Claude.
- Fix idea: Send subtasks to Claude as well for matching (marked as children so they are not offered as parents), and keep the top-level-only list for parent lookup.

## AVB-6: The phone's planner uses wake and sleep hours the owner cannot set on the phone
- Owner's words: "That sounds good" (13 Dec, late morning), in reply to the proposal that the phone planner "would need to read today's real calendar and your wake and sleep hours".
- Failure case: If the owner's wall is set to sleep at 22:00 and wake at 06:00, and he plans his day on the phone, he sees blocks scheduled between 07:00 and 23:00 instead of inside his own hours, and the phone has no setting to change that.
- Where: `viewmodel/PhoneCaptureViewModel.kt:133-135`, `174-181`, `540-543`; `ui/screens/PhoneSettingsScreen.kt:127-342` (sections are Appearance, Sync, Voice and scanning, Weather, This device).
- Promise broken: none listed. A3 says both modes use the same planner, which holds; the inputs differ.
- Trace:
  - The phone reads `sleepEndHour` and `sleepStartHour` from `WallSettingsRepository` on the phone itself (`PhoneCaptureViewModel.kt:174-181`). That store is the device's own DataStore, not shared with the tablet.
  - Those two values are only ever written by the wall's settings panel (`TaskWallViewModel.kt:1701-1705`). The phone's settings screen has no row for them.
  - So on a phone that has only run phone mode, the defaults 7 and 23 are used for every plan (`PhoneCaptureViewModel.kt:134-135`).
  - Also different from the wall: the phone passes `weatherProvider = null` (541) and no energy profile, so "prefer indoor tasks if it rains" never applies on the phone. The real calendar is read (540), but if that read fails the planner is told there are no events (`getOrElse { emptyList() }`) and can plan over an appointment.
- How sure: high for the hours. The failed-calendar-read case is from the code only.
- Fix idea: Add the two hour rows to the phone's settings (they already save through the same repository), and stop the plan with a message when today's events cannot be read.

## AVB-7: On the wall, the draft says a timed item is going to "calendar" even when it will be saved as a task, and the event may go to a calendar the wall is not showing
- Owner's words: "I'm leaning towards calendar events" (13 Dec, morning), for anything said with a clock time.
- Failure case 1: If calendar access has not been granted on the wall and the owner says "dentist Thursday at 2", he sees "2:00 pm · calendar" on the draft, confirms, and gets a task called "Dentist appointment 2 pm" instead of a calendar event. The phone tells the truth in the same case.
- Failure case 2: If the wall's calendar page is set to a calendar other than the primary one, the event is saved to the primary calendar, so he does not see it on the wall's calendar after confirming.
- Where: `ui/screens/TaskWallVoiceOverlay.kt:203-208`, `capture/VoiceCommandExecutor.kt:138-152`, `viewmodel/TaskWallViewModel.kt:957-973` and `1458`.
- Promise broken: V11 holds in behaviour; the wall's label does not match it.
- Trace:
  - The wall's draft adds "· calendar" whenever `startTime` is set (`TaskWallVoiceOverlay.kt:207`). The overlay is not told whether calendar access exists.
  - The executor only writes an event when `options.calendarAvailable` is true; otherwise it falls through to a task with the time on the title (`VoiceCommandExecutor.kt:139`, `264`).
  - The phone's sheet has both wordings and an "Allow calendar access" button (`PhoneVoiceBottomSheet.kt:200-216`).
  - `calendar.createEvent(title, start, end)` passes no calendar id, so it uses the primary calendar (`VoiceCommandExecutor.kt:141-145`, `CalendarRepository.kt:39`). The wall's calendar page loads `selectedCalendarId` (`TaskWallViewModel.kt:1458`), and the day planner writes to `selectedCalendarId` too (`DayOrganizerCoordinator.kt:216`).
- How sure: high from the code. Low impact if the wall always has calendar access and stays on the primary calendar, which I could not check.
- Fix idea: Pass calendar availability into the wall's draft card and word it as the phone does. On the wall, create the event in the selected calendar, the same one the day planner uses.

## AVB-8: After "Plan Day", the wall's calendar stays in 3-day view until the app restarts
- Owner's words: none in the transcripts that survive. The rule is CLAUDE.md's: the chosen view "only the user's own click may change". Reported here because it is the same kind of drift the lead asked about.
- Failure case: If the owner's chosen view is Month and he runs Plan Day, then accepts or cancels, he sees the calendar still in 3-day view the next time he looks, and it stays that way until the app is restarted, instead of going back to Month.
- Where: `MainActivity.kt:617-624`, `viewmodel/TaskWallViewModel.kt:1438-1449`, `1317-1320`, `1220-1255`.
- Promise broken: K2 in spirit. K3 holds (the saved value is not overwritten).
- Trace:
  - Plan Day calls `setCalendarViewMode(THREE_DAY, persist = false)` (`MainActivity.kt:622`), which changes the view on screen but not the saved one.
  - Nothing sets it back: `acceptDayPlan` and `cancelDayOrganizer` do not touch the view, and the only other writer is the load at start-up (`TaskWallViewModel.kt:386`).
  - The wall is an always-on kiosk, so "until the app restarts" can be weeks.
- How sure: high from the code. Whether he wants 3-day to stay after a plan is his call.
- Fix idea: Remember the view that was showing before Plan Day and restore it when the planner returns to Idle.

---

## Requests dropped without an answer

I found none that were simply ignored. Two came close:

- "a few like clipping errors in landscape, at least on the tablet" (12 Dec, evening). Commit `e0cc10c` says it fixed "wall contrast, clipping", but which screens clipped was never written down in the session, so there is nothing to check the fix against. Only the tablet can show whether it held.
- The 30-day Claude key. On 12 Dec the owner asked whether key rotation could be automatic and chose calendar reminders. The option "have the apps warn you" when Claude starts rejecting the key was offered and not picked up or built. The tablet's key expires about 11 Jan 2027. Until he uses voice, nothing on the wall will say the key has stopped working.

---

## Every request checked

Dates are local. "Proposal" means the owner said yes to wording written by the assistant.

| # | Date | What was asked | Holds today? | Evidence or finding |
|---|------|----------------|--------------|---------------------|
| 1 | 11 Dec | Light sensor should use the current sleep hours (proposal) | yes | `TaskWallAmbient.kt:237-258` |
| 2 | 11 Dec | Undoing a day plan must remove its events | partly | View model fixed (`TaskWallViewModel.kt:1257-1271`); not reachable on the wall, AVB-1; retry not covered, AVB-4 |
| 3 | 11 Dec | Wall must not dim behind an open overlay | yes | `TaskWallAmbient.kt:63`, `239`, `257` |
| 4 | 11 Dec | A sync must not un-tick a task just completed | yes | `TaskWallViewModel.kt:486-490`, `736-750` |
| 5 | 11 Dec | Phone: an empty list shows no task under its title ("Yes, hide it") | yes | Shows "All done", not a finished task: `PhoneListsScreen.kt:151-152` |
| 6 | 12 Dec | Move from Gemini to Claude Haiku, voice with thinking off, plans with thinking on ("Yes, port it") | yes | `ClaudePrompts.kt:22-44`, `ClaudeRequests.kt:33-50` |
| 7 | 12 Dec | Day-plan prompt must carry real task ids (proposal) | yes | `ClaudePrompts.kt:110`, `156` |
| 8 | 12 Dec | Keep the app installable on the Android 6 tablet ("Yes, hold Compose") | yes | `app/build.gradle.kts:24`, `gradle/libs.versions.toml:11`, `22` |
| 9 | 12 Dec | Voice must not cut him off after the last word | yes | `VoiceCaptureManager.kt:84`, `177-178`, `335-366`, `395-405` |
| 10 | 12 Dec | Wall "Save" must not be white text on white | yes, from code | `SettingsPanelRows.kt:320-324`; not seen on the tablet |
| 11 | 12 Dec | Fix clipping in landscape on the tablet | not checkable | See "Requests dropped" |
| 12 | 12 Dec | Coral replaces teal; overdue is amber (proposal) | not re-checked | Left to the colour reviewer |
| 13 | 12 Dec | Phone gets three tabs; Back returns to Today; tabs keep their place (proposal) | yes | `PhoneRoot.kt:113`, BackHandler and saveable state holder |
| 14 | 13 Dec | Voice often fails to record: Stop must always finish, "Listening" shows at once, give up after failed starts | yes | `VoiceCaptureManager.kt:266-270`, `448-467`, `359-379` |
| 15 | 13 Dec | Voice must not report a save that did not happen | yes | `VoiceCommandExecutor.kt:227-231`, `PhoneCaptureViewModel.kt:425-446`, `TaskWallViewModel.kt:964-996` |
| 16 | 13 Dec | Failed tasks go back on the draft for one more try | yes | `VoiceCommandExecutor.kt:215-225` |
| 17 | 13 Dec | Second click on Confirm must not save twice | yes | `TaskWallViewModel.kt:931`, `PhoneCaptureViewModel.kt:419` |
| 18 | 13 Dec | "Mark X done" must match tasks beyond the first 30 | partly | Cap is 150 (`VoiceParsingCoordinator.kt:24`), but subtasks are never sent, AVB-5 |
| 19 | 13 Dec | Phone draft lists every task and names the real action | yes | `PhoneVoiceBottomSheet.kt:238-304`; but "Reschedule" leads to an error, AVB-3 |
| 20 | 13 Dec | Ten things said in one go become ten tasks | partly | Segments are joined (`TranscriptAccumulator`), but the phone guard against `day_plan` was removed three hours later, AVB-2 |
| 21 | 13 Dec | A spoken clock time becomes a calendar event | partly | Works in both modes (`VoiceCommandExecutor.kt:138-152`); wall label and target calendar, AVB-7 |
| 22 | 13 Dec | Items with no clock time stay tasks; schedule only when asked | partly | Executor never invents a time; the prompt can still send a list to the planner, AVB-2 |
| 23 | 13 Dec | "Book the ferry for Friday" is due today with Friday kept in the title | yes, prompt only | `ClaudePrompts.kt:417-423`; needs a live call to prove |
| 24 | 13 Dec | "Buy milk and eggs" stays one task | yes, prompt only | `ClaudePrompts.kt:341-342` |
| 25 | 13 Dec | Chores and bookings stay out of project lists | yes, prompt only | `ClaudePrompts.kt:439-444` |
| 26 | 13 Dec | Phone gets voice subtasks, same rules as the wall | yes | `VoiceParentLookup.kt:42-96`, used by both view models |
| 27 | 13 Dec | "The renovation" should find "Living room renovation" (proposal) | partly | Only if Claude drops "the": `VoiceParentLookup.kt:86-95`. See Hunches |
| 28 | 13 Dec | A subtask must be saved in its parent's list (proposal) | yes | `VoiceCommandExecutor.kt:200-201` |
| 29 | 13 Dec | Make voice logic the same on wall and phone, "in other voice parsing locations" too | partly | Add and subtasks are shared; reschedule, query and undo differ, AVB-3 |
| 30 | 13 Dec | Offer a new list when three or more items share a theme, never silently | yes | `SuggestedListOffer.kt:18`, `38-109`; row on the wall, chip on the phone |
| 31 | 13 Dec | Keep token use low: no thinking for simple calls, no extra call for the list offer | yes | `ClaudePrompts.kt:22-33`; the offer is decided in code; only plan turns cache (`39-44`) |
| 32 | 13 Dec | Planner may ask one clarifying question, not a back and forth | yes | `DayOrganizerCoordinator.kt:108`, `441-447`, `584-596` |
| 33 | 13 Dec | Phone day planning: real calendar, wake and sleep hours, timeline, tap to remove, adjust by voice, 8 s undo, today's schedule | partly | All present (`PhoneCaptureViewModel.kt:504-711`) except the hours cannot be set on the phone, AVB-6 |
| 34 | 13 Dec | Release build on the tablet must start (R8 keep rules) | yes, from code | `app/build.gradle.kts:47-48`; not run here |

Totals: 20 yes, 9 partly, 0 no, 5 that code alone cannot settle (three prompt-only, one visual, one left to another reviewer).

---

## Checked and fine
- S6 sync keeps in-flight tasks: `viewmodel/TaskWallViewModel.kt:486-490`.
- V2 no `temperature`, `top_p` or `top_k` in any request: `capture/repository/ClaudeRequests.kt:38-90`.
- V5 a parse is given up after 60 s with Retry: `capture/VoiceParsingCoordinator.kt:221-230`, `285`.
- V6 a stop cannot leave the overlay on Listening: `voice/VoiceCaptureManager.kt:448-467`, `100`.
- V9 Confirm leaves Preview before saving, both modes: `viewmodel/TaskWallViewModel.kt:931`, `viewmodel/PhoneCaptureViewModel.kt:419`.
- V10 a save that saved nothing is not reported as done: `capture/VoiceCommandExecutor.kt:227-231`.
- V11 clock time becomes a one-hour event, or a task with the time on the title: `capture/VoiceCommandExecutor.kt:138-152`, `264`, `288`.
- V12 subtasks built the same way in both modes: `capture/VoiceParentLookup.kt:42-56`, called at `TaskWallViewModel.kt:957` and `PhoneCaptureViewModel.kt:411`.
- V13 new-list offer needs three untimed tasks and is decided in code: `capture/SuggestedListOffer.kt:79-81`.
- V16 up to 150 open tasks go to Claude: `capture/VoiceParsingCoordinator.kt:24`, `capture/VoiceParentLookup.kt:33-34`.
- O2 at most one clarifying question, held in code: `capture/DayOrganizerCoordinator.kt:441-447`, `584-596`.
- O3 planner gives up at 60 s: `capture/DayOrganizerCoordinator.kt:132`, `428`, `460-467`.
- O6 phone asks for calendar access first and carries on once granted: `viewmodel/PhoneCaptureViewModel.kt:512-515`, `551-563`.
- S3 on the phone only: undo deletes every event, including retried ones: `viewmodel/PhoneCaptureViewModel.kt:616-655`.
- K3 Plan Day does not overwrite the saved view: `viewmodel/TaskWallViewModel.kt:1442-1447`, `MainActivity.kt:622`.
- M1 and M2 minSdk 23, Compose BOM 2026.09.00, DataStore 1.2.1: `app/build.gradle.kts:24`, `gradle/libs.versions.toml:11`, `22`.

## Hunches
- "The renovation" still will not match "Living room renovation" if Claude returns the parent name with "the" in it, because the fallback compares "the renovation" as a whole (`VoiceParentLookup.kt:86-95`). The prompt's example steers Claude to "Renovation", which would match, so this may never show.
- If two open tasks both contain the parent's name, the fallback matches neither and a third parent task is made without saying so (`VoiceParentLookup.kt:95`, `VoiceCommandExecutor.kt:176-185`).
- The 120-second listening limit is restarted every time the recognizer restarts (`VoiceCaptureManager.kt:222`, `238`), so it limits one unbroken segment, not the whole capture. That suits "don't cut me off", but the doc calls it a cap.
- On the phone, a voice error for no network reads "check the wall is online" (`VoiceParsingCoordinator.kt:296-297`).
- Swiping the phone's voice sheet down while listening throws away everything said so far (`PhoneCaptureViewModel.kt:367-372`).
- The page dots' "hide during sleep hours" check reads the hour once and never again (`MainActivity.kt:818`), so on a wall that stays up for days it reflects the hour the screen was first drawn.
- The phone waits for Google before showing a task as completed (`PhoneCaptureViewModel.kt:283-320`); CLAUDE.md says completion updates the screen first. The owner did not ask about this in the transcripts I had.
