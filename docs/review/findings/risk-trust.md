# risk-trust findings

Scope: places where the screen says something different from what the app did or from what is true. Read-only review of the code on branch `claude/code-review-process-65c10d`. Nothing was run, so every finding is from reading the code paths, not from watching the tablet.

Paths are relative to `app/src/main/java/com/example/todowallapp/`.

## TRUST-1: A list that fails to load is shown as an empty list, stamped "Synced just now"
- Failure case: If the list of task lists loads but the tasks of one or more lists fail to load (a timeout on weak Wi-Fi, a 500 or a rate-limit 403 from Google), the user sees those folders with no tasks, and in quiet mode fewer tasks or "All clear.", with the header saying "Synced just now", instead of the tasks he had a minute ago and a sign that the sync broke.
- Where: `viewmodel/TaskWallViewModel.kt:546-560` (failed list becomes `emptyList()`, `lastSyncTime = now`), `:486-507` (the result replaces the lists on screen), `ui/screens/TaskWallChrome.kt:252-258` ("All clear.")
- Promise broken: none listed (closest is S8, single source of truth)
- Trace:
  - `loadTasksForAllLists` fetches every list in parallel (`:532-538`). Only a sign-in error is re-thrown (`:541-544`).
  - Any other failure is turned into `emptyList()` for that list (`:548-551`) and the error text is kept in `errors`.
  - `lastSyncTime` is set to now whether or not anything failed (`:556-560`), so the header reads "Synced just now".
  - `loadTaskLists` writes the result straight over `allTaskLists` (`:500-507`). `keepInFlightTasks` only protects tasks with a completion in flight (`TaskListOps.kt:33-47`).
  - The only sign is the error badge, which removes itself after 10 seconds (`TaskWallChrome.kt:103-106`) and is not drawn at all while the wall is dimmed (`TaskWallScreen.kt:1451`).
  - The failed sync doubles the wait before the next one (`:693-698`, `TaskListOps.kt:221-225`), so the blank folders can stay 10 to 40 minutes.
- How sure: high on the code path. I could not check how often a single list fetch fails on the real tablet.
- Fix idea: When a list's fetch fails, keep that list's previous tasks and do not advance `lastSyncTime`. Treat the whole sync as failed for the header.

## TRUST-2: The dimmed wall, its normal resting state, never shows that its data is old, offline or failed
- Failure case: If the Wi-Fi drops, Google stops answering or every sync fails for hours, the user glancing at the quiet wall sees the usual two or three "next" tasks in the usual faint text, instead of any sign that the list is from 9 hours ago. A task he finished on his phone at 8 a.m. is still offered at 5 p.m.
- Where: `ui/components/ClockHeader.kt:177` (sync line hidden when `isAmbientMode`), `:213` (OFFLINE tile hidden), `ui/screens/TaskWallScreen.kt:1450-1451` (sync pill and error badge hidden), `:1556` (quiet content)
- Promise broken: none listed (D9 says quiet mode shows only the next 2–3 tasks; it does not say staleness may be hidden)
- Trace:
  - The wall leaves ACTIVE after 30 seconds without input (`TaskWallAmbient.kt:30`, `:213-221`), so quiet mode is what he sees on nearly every glance.
  - In quiet mode `ClockHeader` draws only the clock and date. The "Synced Nm ago / Stale" line and its dot are inside `if (!isAmbientMode && syncText != null)` (`ClockHeader.kt:177`), and the OFFLINE tile is inside `if (!isAmbientMode && !isOnline)` (`:213`).
  - The error badge is also gated on `!isAmbientMode` (`TaskWallScreen.kt:1451`).
  - `QuietModeContent` takes only the task list (`TaskWallChrome.kt:241`); it has no idea how old it is.
  - Auto-sync skips silently while offline (`TaskWallViewModel.kt:1753`) and backs off to 40 minutes after failures, so the quiet list can be far older than 5 minutes.
- How sure: high.
- Fix idea: In quiet mode, add one faint line under the tasks when the last good sync is older than about 15 minutes or the wall is offline ("as of 08:10"). Nothing when fresh.

## TRUST-3: After a restart with no connection, the wall says "Nothing pending." and "All clear."
- Failure case: If the app starts (tablet reboot, crash, update) while Google cannot be reached and the first load fails, the user sees "Nothing pending. Enjoy the calm or capture something new." and, 30 seconds later, "All clear.", instead of a message that tasks could not be loaded.
- Where: `viewmodel/TaskWallViewModel.kt:510-524`, `ui/screens/TaskWallScreen.kt:1554-1557`, `ui/screens/TaskWallChrome.kt:252-258`, `:324-335`
- Promise broken: none listed
- Trace:
  - `onSignedIn` sets `isLoading = true` and calls `loadTaskLists` (`:437-456`).
  - On a failure that is not a sign-in error, `loadTaskLists` sets an error string, `isLoading = false`, and leaves `allTaskLists` empty (`:516-521`). Nothing is cached on disk, so there is no older copy to show.
  - The screen then picks by `taskLists.isEmpty()` alone: `EmptyState` when awake (`TaskWallScreen.kt:1557`), `QuietModeContent` with an empty list when dimmed (`:1556`).
  - The error badge lasts 10 seconds and is hidden when dimmed. `lastSyncTime` is still null, so the header has no sync line at all (`ClockHeader.kt:113-130`).
  - It corrects itself only when connectivity returns (`:296-309`) or at the next timed sync.
- How sure: high for a failure of the first `getTaskLists`. Medium on how the tablet's Wi-Fi behaves right after boot.
- Fix idea: Keep a "never loaded" state separate from "loaded and empty", and show "Can't reach Google Tasks" in both the active and quiet layouts until one load succeeds.

## TRUST-4: The green dot means "Wi-Fi has internet", not "Google is answering", and nothing draws a failed sync
- Failure case: If every sync fails while the tablet's connection is fine (Google error, quota, a token Play Services cannot fetch), the user sees a green dot, and in portrait nothing else, instead of a warning. In landscape the only clue is the text ageing to "Stale: last sync 45m ago".
- Where: `util/ConnectivityMonitor.kt:57-62`, `ui/components/ClockHeader.kt:61` (parameter never read), `:194` (dot colour), `:196` (text dropped when `compact`), `ui/screens/TaskWallScreen.kt:1443`
- Promise broken: none listed (C6 only fixes the dot's colour)
- Trace:
  - `isOnline` comes only from `ConnectivityManager` capabilities (`ConnectivityMonitor.kt:24-43`). No request result feeds it.
  - The dot's colour is `if (isOnline) connectivityOnline else urgencyOverdue` (`ClockHeader.kt:194`).
  - The view model keeps `lastSyncSuccess = false` after a failure on purpose (`TaskWallViewModel.kt:573-576`), but `ClockHeader` takes the parameter and never uses it (`ClockHeader.kt:61`; the only other mentions are previews).
  - Below 720 dp wide the sync text is dropped and only the dot remains (`ClockHeader.kt:196`, `TaskWallScreen.kt:1443`, `CalendarScreen.kt:801`). The comment there says the wall in portrait is 600 dp wide.
  - The error badge is gone after 10 seconds (`TaskWallChrome.kt:103-106`).
- How sure: high on the code. I could not check which way up the tablet is mounted; the manifest leaves orientation unspecified.
- Fix idea: Drive the dot from the last sync result as well: sage only when online and the last sync worked, amber when online but the last sync failed or is older than two intervals.

## TRUST-5: A completion that fails to save flips back with nobody watching
- Failure case: If he clicks a task done and the save to Google fails slowly (weak Wi-Fi), the user sees the task drift to Completed, walks away, and up to about 40 seconds later it quietly returns to the pending list, instead of being told at the moment it failed. He finds out when the task is still on the wall that evening.
- Where: `viewmodel/TaskWallViewModel.kt:726-758`, `data/repository/GoogleTasksRepository.kt:107-119`, `ui/screens/TaskWallScreen.kt:1451`, `ui/screens/TaskWallChrome.kt:103-106`, `viewmodel/TaskWallViewModel.kt:558`
- Promise broken: S1 holds to the letter (it does revert), but the revert is not visible
- Trace:
  - `completeTask` marks the task done on screen first (`:737`) and then calls the repository (`:740`).
  - The repository does a `get` and then an `update` (`GoogleTasksRepository.kt:110-116`). `GoogleApiTransportFactory` sets no timeouts, so each call can wait the Google client's default of about 20 seconds.
  - The wall dims after 30 seconds without input.
  - On failure the task is put back, the undo toast is removed and `error` is set (`:750-756`).
  - The error badge is not drawn while dimmed, removes itself after 10 seconds when awake, and the next successful sync overwrites `error` with null (`:558`).
  - The same shape applies to un-complete (`:849-855`), priority (`:1928-1932`), recurrence (`:2026-2029`) and skip (`:2065-2071`).
- How sure: high on the code, medium on the 20-second default (from memory of the Google HTTP client, not checked against its source).
- Fix idea: Make a failed save sticky: keep a small amber "not saved" mark on the task row itself until it is retried or dismissed, and show it in quiet mode too.

## TRUST-6: On the phone, a list that fails to load vanishes with no error and "Updated just now"
- Failure case: If one list's tasks fail to load during a phone refresh, the user sees that list empty, its tasks missing from Today (possibly "Nothing due today"), and "Updated just now", instead of any error.
- Where: `viewmodel/PhoneCaptureViewModel.kt:980-998` (line 986), `:238-245`, `:265-271`, `ui/screens/PhoneTodayScreen.kt:172-176`, `:257-265`
- Promise broken: none listed
- Trace:
  - The phone's `loadTaskLists` uses `tasksRepository.getTasks(list.id).getOrElse { emptyList() }` (`:986`). The failure is dropped, not even logged.
  - The surrounding `suspendRunCatching` therefore succeeds, so the caller stores the lists and sets `lastSyncedAtMillis` to now (`:238-245`, `:265-271`) and never sets `error`.
  - Today builds its sections from those lists (`PhoneTodayScreen.kt:153`) and shows "Nothing due today" when they are empty (`:257-265`).
- How sure: high.
- Fix idea: Use `getOrThrow()` so the whole refresh fails and the old lists stay, or keep the old tasks for the failed list and show the notice card.

## TRUST-7: The phone never refreshes on its own, although it shows a sync interval setting
- Failure case: If he completes a task on the wall and later looks at the phone app he left open, the user sees the task still due, and yesterday's schedule if it was opened yesterday, instead of current data. The subtitle does say "Updated 3 h ago", so it is honest, but nothing brings it up to date until he taps refresh or does something in the app.
- Where: `viewmodel/PhoneCaptureViewModel.kt:217-229`, `:231-256`, `:707-711`; `MainActivity.kt:344` (interval setting wired to the wall's view model)
- Promise broken: S4 ("Sync runs every 5 min") for phone mode
- Trace:
  - `refreshTaskLists` runs once when the session becomes ready (`:220-221`). Every other call follows a user action (`:311`, `:329`, `:339`, `:722`, `:966`) or the refresh button (`MainActivity.kt:1034`).
  - There is no timer in `PhoneCaptureViewModel` and no refresh on resume (the only `onResume` in the app re-applies kiosk mode).
  - The phone's Settings tab shows the sync interval and passes changes to `wallViewModel::updateSyncInterval` (`MainActivity.kt:344`). That timer refreshes `TaskWallUiState`, which the phone screens do not read.
  - `todayEvents` is likewise loaded once (`:707-711`). After midnight the list still holds yesterday's events; timed ones are dropped because they have ended (`DayPlanTimeline.kt:66`), but yesterday's all-day events stay listed as today's (`:62-63`).
- How sure: high.
- Fix idea: Refresh tasks and the schedule when the activity resumes and on the same interval as the wall, or share the wall's synced lists.

## TRUST-8: A task keeps its "scheduled" mark after the calendar event is gone
- Failure case: If he accepts a day plan and then undoes it, or deletes a scheduled block from Google Calendar on another device, the user sees the task on the wall still marked as scheduled at 14:00, instead of unscheduled. Clicking the mark opens the calendar at an empty slot.
- Where: `viewmodel/TaskWallViewModel.kt:1486-1512`, `:1257-1271`
- Promise broken: none listed
- Trace:
  - Each calendar load collects events that carry a task id (`:1489-1497`) and merges them into `scheduledTaskEventIds` and `scheduledTaskTimes` with `putAll` (`:1499-1504`). Entries are only ever added.
  - Day-plan events carry `[todowallapp:task:<id>]` (`DayOrganizerCoordinator.kt:619-626`), so the load after accept (`:1245`) adds them.
  - `undoPlanAcceptance` deletes the events and reloads (`:1265-1269`), but the reload cannot remove map entries.
  - The only code that removes an entry is `deleteCalendarEvent` from the wall's own event menu (`:1388-1400`).
  - The maps feed the task rows (`MainActivity.kt:548-549`). They are cleared only by sign-out or a restart.
- How sure: high.
- Fix idea: Rebuild the two maps from each load for the dates that load covers, instead of merging.

## TRUST-9: On the wall, plan undo does not cover a plan that saved in two goes
- Failure case: If accepting a plan saves 3 of 5 events and he clicks Retry for the other 2, the user sees "Added 3 events to calendar · Undo" start its 8 seconds behind the still-open partial-failure panel, and after the retry no undo at all, instead of one undo for all 5. If he does catch the first undo, only 3 are removed.
- Where: `viewmodel/TaskWallViewModel.kt:1220-1246`, `:1353-1367`; `capture/DayOrganizerCoordinator.kt:245-251`
- Promise broken: S3 (undo deletes every event the plan created)
- Trace:
  - On partial failure `acceptPlan` moves to `PartialSuccess` but still returns `Result.success(count)` (`DayOrganizerCoordinator.kt:245-251`).
  - The wall's `onSuccess` therefore sets `planUndoState` and starts the 8-second timer at once (`:1234-1243`), while the planner overlay is still up.
  - `retryFailedDayPlanBlocks` shows "N additional events created" and never sets `planUndoState` (`:1356-1358`).
  - The phone does this correctly: it calls `offerPlanUndo()` after the retry with every id (`PhoneCaptureViewModel.kt:619-630`).
- How sure: high.
- Fix idea: Offer undo only when the coordinator returns to Idle, with all of `getLastCreatedEventIds()`, as the phone does.

## TRUST-10: The day planner plans around an empty calendar when it could not read the calendar
- Failure case: If the fetch of today's events fails when he asks for a plan, the user sees a tidy plan with no existing appointments in it, instead of an error. Accepting it books blocks on top of real appointments. The same happens for anything on a calendar other than the one selected.
- Where: `viewmodel/TaskWallViewModel.kt:326-330`, `viewmodel/PhoneCaptureViewModel.kt:540`, `:703`
- Promise broken: none listed
- Trace:
  - The wall's `todaysEventSummaries` ends in `.getOrElse { emptyMap() }` (`:328-330`), so a failed fetch and a free day look the same to Claude.
  - The phone does the same with `fetchTodayEvents().getOrElse { emptyList() }` (`PhoneCaptureViewModel.kt:540`).
  - Both read one calendar only: the wall's selected one (`:329`), the phone's primary (`:703`).
- How sure: high on the fallback. I did not read the prompt to see whether Claude is told the list might be incomplete.
- Fix idea: If the events fetch fails, stop with "Couldn't read your calendar. Try again." rather than planning.

## TRUST-11: Recurring tasks: undo leaves a duplicate, and completing by voice or on the phone ends the series
- Failure case (a): If he completes a recurring task on the wall and clicks Undo within 5 seconds, the user sees the task come back and, after the refresh, a second copy with the next due date, instead of just the original.
- Failure case (b): If he completes a recurring task by voice ("mark water plants done") or on the phone, where it carries a "Repeats" icon, the user sees it done as normal, but no next instance is ever made. He finds out when the chore never reappears.
- Where: `viewmodel/TaskWallViewModel.kt:742-747`, `:766-781`, `:786-791`; `:1005` (voice); `viewmodel/PhoneCaptureViewModel.kt:292-297`, `:455`; `ui/components/PhoneTaskItem.kt:270`
- Promise broken: S2 in spirit (undo does not put things back as they were)
- Trace:
  - `completeTask` creates the next instance as soon as the save succeeds (`:745-747`), inside the 5-second undo window.
  - `undoCompletion` only un-completes the original (`:791`); nothing deletes the new instance.
  - Voice completion goes through `voiceCommandExecutor.complete` (`:1005`, `VoiceCommandExecutor.kt:91-92`), which only calls the Tasks API. The phone's toggle does the same (`PhoneCaptureViewModel.kt:296`). Neither calls `spawnNextRecurrence`.
- How sure: high.
- Fix idea: Create the next instance when the undo window closes rather than on success, and do it in one shared place that the wall, voice and phone paths all use.

## TRUST-12: The morning after, task rows keep yesterday's urgency colour
- Failure case: If the wall sleeps through midnight with a folder open (the default 23:00 to 07:00 schedule), the user waking it sees a task that was due yesterday still in the "due today" strength of amber, and a task due today still in the "due soon" strength, instead of overdue and due today. The due text beside it is correct, so the two disagree.
- Where: `ui/components/TaskItem.kt:125-133`, `ui/screens/TaskWallScreen.kt:256-266`, `:895`
- Promise broken: none listed (touches C2, the three amber strengths)
- Trace:
  - `TaskWallScreen` refreshes a `today` state just after midnight "so urgency badges stay correct" (`:256-266`) and passes it down (`:1592`).
  - `TaskItem` receives `today` but computes `urgency` with `remember(task.id, task.dueDate, task.isCompleted) { task.getUrgencyLevel() }` (`:131-133`): `today` is neither a key nor an argument.
  - In the sleep tier the list stays composed at zero alpha (`TaskWallScreen.kt:895`, `:1554-1558`), so the remembered value survives the night.
  - It corrects when the row leaves the screen: after the wall next goes quiet, the folder closes, or the task changes.
  - `PhoneTaskItem.kt:99` has the same `remember` for a phone left on the Lists tab.
- How sure: high on the code, medium on how visible the difference between the amber strengths is.
- Fix idea: `remember(task.id, task.dueDate, task.isCompleted, today) { task.getUrgencyLevel(today) }`.

## TRUST-13: A calendar page left in front does not move on to the new day
- Failure case: If the wall is left on the calendar overnight, the user sees the 3-day view still starting on yesterday (or last week's week, or last month on the 1st), instead of a view anchored on today. After two days in 3-day view today is not on screen at all.
- Where: `MainActivity.kt:808-815`, `viewmodel/TaskWallViewModel.kt:678`, `:685`, `ui/screens/CalendarScreen.kt:918`
- Promise broken: none listed
- Trace:
  - The calendar is set to today only when the calendar page is entered (`MainActivity.kt:808-815`).
  - Every sync reloads around the stored `selectedCalendarDate` (`:678`, `:685`), which nothing advances.
  - The 3-day view starts at `selectedDate` (`CalendarScreen.kt:918`).
  - The today highlight itself is read from the clock when drawn (`CalendarMonthView.kt:147`, `Calendar3DayView.kt:266`), so it moves, but the range does not follow it.
- How sure: high on the code. I do not know whether he leaves the calendar in front; nothing returns the wall to the tasks page on its own.
- Fix idea: At the midnight tick, if the selected date was "today" before midnight, select the new today.

## TRUST-14: A calendar range that fails to load looks like days with no events
- Failure case: If he steps to next week or next month and that load fails, the user sees the new days with no events, sometimes with one grey line of raw error text and sometimes with nothing, instead of a clear "couldn't load". The header can still say "Synced just now".
- Where: `viewmodel/TaskWallViewModel.kt:1515-1525`, `:556-560`, `:693`; `ui/screens/CalendarScreen.kt:861-870`
- Promise broken: none listed
- Trace:
  - On failure only `calendarError = error.message` is set (`:1519-1522`). `eventsForRange` keeps the previous range, which has no entries for the new dates.
  - The views draw from `eventsForRange` (`CalendarScreen.kt:892`, `:904`), so the new days are empty.
  - The error line is drawn only when the message is not blank (`:861`); an exception with a null message shows nothing.
  - The next load clears `calendarError` before it has a result (`:1457`).
  - `lastSyncTime` is set by the task fetch alone (`:556-560`), so a sync where tasks loaded and the calendar failed still reads "Synced just now" on the calendar page.
- How sure: high.
- Fix idea: Track which range `eventsForRange` belongs to; when the shown range has not loaded, draw a "not loaded" state rather than empty days, with a fixed plain message.

## TRUST-15: The filter chip says "Overdue" but the list underneath is not filtered
- Failure case: If he turns on a filter (Overdue, Due today and so on) in the search overlay, the user sees a chip under the header naming the filter and, below it, every task in every folder, instead of only the matching ones.
- Where: `ui/screens/TaskWallScreen.kt:223` (parameter never read), `:402`, `:1515-1552`; `MainActivity.kt:637`
- Promise broken: none listed
- Trace:
  - `MainActivity` passes `filteredTasks = viewModel.getFilteredTasks()` (`:637`).
  - `TaskWallScreen` declares `filteredTasks` (`:223`) and it appears nowhere else in the file or under `ui/`.
  - The list is built from `buildFolderSectionModels(taskLists)` with no filter (`:402`).
  - The chip row is drawn whenever `isSearchActive` (`:1515-1552`), and the filter stays on until cleared.
- How sure: medium-high. I searched `ui/` for `filteredTasks` and `activeFilters`; I did not read the middle of `TaskWallScreen.kt` (lines 566–880, 950–1390) line by line.
- Fix idea: Either draw `filteredTasks` as the list while a filter is on, or remove the chip until it does.

## TRUST-16: A reorder shows on the wall, then the next sync puts the tasks back
- Failure case: If he moves a task above one with a different due date, urgency or priority, the user sees the new order straight away, and within 5 minutes sees the old order return, instead of the order he set. "Pin to top" on such a task shows no change at all. Google does hold the new position; the wall just does not sort by it.
- Where: `viewmodel/TaskWallViewModel.kt:1950-1980`, `:1982-2002`, `:2004-2013`; `data/model/Task.kt:62-69`
- Promise broken: none listed
- Trace:
  - `moveReorder` swaps two rows in the local list and writes them without re-sorting (`:1965-1978`).
  - `confirmReorder` saves the move to Google (`:1996`).
  - Every sync, and every later change to a task in that list, sorts through `sortTasksForDisplay` (`TaskListOps.kt:56`, `:82`).
  - That comparator orders by completed, urgency, priority and due date before `position` (`Task.kt:63-67`), so position only decides ties.
- How sure: high on the sort order.
- Fix idea: Limit reorder to tasks that tie on the other keys and say so, or make position the first key after completed.

## TRUST-17: Undo that fails or only half works gives no sign
- Failure case (a): If he undoes a voice delete and the re-create fails, the user sees the undo toast go away and nothing else, instead of an error. The task stays deleted.
- Failure case (b): If he undoes a day plan and only 2 of 3 deletions work, the user sees "Removed 2 events from calendar" for 2 seconds with no way to retry, instead of being told one is still there. Offline it says "Removed 0 events from calendar".
- Failure case (c): If he taps Undo on the phone after completing a task and the un-complete fails, the user sees the snackbar go and the task stay completed, with no message.
- Where: `viewmodel/TaskWallViewModel.kt:792-808`, `:1257-1271`; `viewmodel/PhoneCaptureViewModel.kt:322-331`, `:640-655`
- Promise broken: S3 for (b)
- Trace:
  - Delete undo calls `createTask(...).onSuccess { refresh() }` with no failure branch (`:800-806`). The undo state was already cleared (`:789`).
  - A re-created task is a new task: new id, no subtasks, back at the default position.
  - Plan undo clears its state first (`:1260`), counts successes and reports only that number (`:1263-1268`).
  - Phone undo ignores the result of `uncompleteTask` (`PhoneCaptureViewModel.kt:328`).
- How sure: high.
- Fix idea: On any undo failure, say so in plain words and keep the undo available for another try.

## Checked and fine
- S1 (wall): completion updates the screen first and reverts on failure. `viewmodel/TaskWallViewModel.kt:737`, `:752`.
- S2: 5-second undo on the wall (`TaskWallViewModel.kt:221`, `:813-820`) and the phone (`PhoneCaptureViewModel.kt:305-309`).
- S3 (timing): 8 seconds on both (`TaskWallViewModel.kt:222`, `PhoneCaptureViewModel.kt:1009`). The phone's undo covers a retried plan (`PhoneCaptureViewModel.kt:619-630`).
- S5: `getTasks` follows every page token. `data/repository/GoogleTasksRepository.kt:83-94`.
- S6: a sync keeps the local copy of a task whose completion is in flight. `TaskWallViewModel.kt:486-490`, `viewmodel/TaskListOps.kt:33-47`.
- V10 (wall and phone): a voice add that saved nothing reports an error, and unsaved tasks go back on the draft. `TaskWallViewModel.kt:975-993`, `PhoneCaptureViewModel.kt:426-444`.
- O9: the sparkle badge comes from the event's own description in Google, not local state (`data/repository/GoogleCalendarRepository.kt:270`), and the 3-second highlight is set only from ids Google returned (`TaskWallViewModel.kt:1224-1231`).
- The clock and date are read from the live clock every second. `ui/components/ClockHeader.kt:72-81`.
- The wall's "Synced Nm ago" text ages on its own and turns to "Stale" at 30 minutes, when it is shown. `ui/components/ClockHeader.kt:113-130`.
- The quiet list is built from the same lists as the folders, including a completion not yet saved. `ui/screens/TaskWallScreen.kt:451-464`.
- Sort order and due text on the tasks page use a `today` that is refreshed at midnight. `ui/screens/TaskWallScreen.kt:256-266`, `TaskWallViewModel.kt:491`.
- Phone Today reads the date every minute and re-sorts its sections by it; ended events drop off the schedule each minute. `ui/screens/PhoneTodayScreen.kt:145-162`, `capture/DayPlanTimeline.kt:66`.
- The calendar's today highlight is read from the clock when drawn. `ui/components/CalendarMonthView.kt:147`, `ui/components/Calendar3DayView.kt:266`.
- Weather is never older than 3 hours and goes blank on failure rather than stale. `data/repository/WeatherRepository.kt:44-57`, `:209`.
- An expired sign-in that cannot be renewed silently replaces the wall with the sign-in screen, which is honest. `TaskWallViewModel.kt:608-613`, `MainActivity.kt:281`.
- Removing a scheduled event from the wall and "Scheduled ..." after promotion both wait for Google's answer. `TaskWallViewModel.kt:1383-1409`, `:1633-1652`.
- The calendar page names which calendar it shows. `ui/screens/CalendarScreenHeader.kt:119-123`.

## Hunches
- `onSignedIn` calls `loadTaskLists`, which re-throws sign-in errors (`TaskWallViewModel.kt:456`, `:514`, `:544`) with no catch at that call site; this may crash at start rather than show the sign-in screen. One for risk-failure.
- A failed delete restores a snapshot of all lists taken before the delete (`TaskWallViewModel.kt:864`, `:871`), so a completion made in between would show as pending again until the next sync.
- Only completions are protected from a sync landing mid-save. A delete, priority or recurrence change can be put back on screen by a sync that fetched just before it saved, for up to 5 minutes.
- `refresh()` after a voice save returns without doing anything if a sync is already running (`TaskWallViewModel.kt:639`), so a just-added task may not appear for up to 5 minutes and could be said twice.
- A completion that hits an expired token is reverted with no message at all (`TaskWallViewModel.kt:755`).
- Calendar events are fetched with one request of at most 500 and no paging (`GoogleCalendarRepository.kt:104`).
- A voice-added timed item is saved to the primary calendar (`capture/VoiceCommandExecutor.kt:141`), while the wall can be showing a different one after the promotion sheet's calendar row is cycled (`TaskWallViewModel.kt:1597`).
- Deleting a parent on the wall removes only its row; its subtasks would show as top-level tasks until the next sync (`TaskListOps.kt:93-108`, `ui/screens/TaskWallFocusModel.kt:185`).
- If the wall stays in quiet mode across midnight (sleep hours not covering it), the quiet list's "due today" text is not redrawn until the tasks change (`TaskWallChrome.kt:243`, `TaskWallScreen.kt:451`).
- The spoken "how many tasks" answer counts subtasks as tasks (`TaskWallViewModel.kt:1065-1067`), so its number can differ from the rows he counts.
- On the phone, a voice add whose new list could not be made closes with no message (`PhoneCaptureViewModel.kt:430-432`); the wall says "Saved, but not grouped the way you asked".
- Doc versus code: CLAUDE.md says completion "updates the screen first". That is true on the wall only; the phone waits for Google and then reloads (`PhoneCaptureViewModel.kt:292-311`). I think the doc is out of date rather than the phone being wrong, since the phone never shows a false "done".
