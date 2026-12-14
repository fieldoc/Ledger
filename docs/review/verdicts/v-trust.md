# Verdicts: moment-morning and risk-trust

Second reviewer, read-only. Paths are relative to `app/src/main/java/com/example/todowallapp/`. `VM` is `viewmodel/TaskWallViewModel.kt`. Where two findings share one root cause, both ids are in the heading and the block is judged once.

Read in full before judging: the sync loop and failure backoff (`VM:296-309`, `VM:636-702`, `VM:1743-1757`, `viewmodel/TaskListOps.kt:218-226`), the per-list merge (`VM:481-564`), the auth paths (`VM:395-476`, `VM:580-618`, `auth/GoogleAuthManager.kt`), the connectivity monitor, `ClockHeader.kt`, the quiet tier, the ambient tier code, `MainActivity.kt` around the "today" reads, and the Google Tasks and Calendar repositories.

## MORNING-1 / TRUST-1: A list that fails to load is shown empty and stamped "Synced just now"
- Verdict: CONFIRMED
- Matters: high
- Why: `loadTasksForAllLists` turns any non-auth failure into `emptyList()` for that list (`VM:547-553`) and then stamps `lastSyncTime = LocalDateTime.now()` whatever happened (`VM:556-560`). `loadTaskLists` writes that result straight over `allTaskLists` (`VM:500-507`). `keepInFlightTasks` only protects tasks with a change in flight (`TaskListOps.kt:33-47`), so a failed list loses its last good tasks.
- The only signal is the error badge, which clears itself after 10 s (`ui/screens/TaskWallChrome.kt:103-106`) and is not drawn while the wall is dimmed (`ui/screens/TaskWallScreen.kt:1451`). `ClockHeader` ignores the failure flag (see MORNING-6 / TRUST-4), so the header keeps saying "Synced just now".
- The sync counts as failed because `lastSyncSuccess` is false (`VM:693-698`), so the next automatic sync waits 10 minutes (`TaskListOps.kt:221-225`: one failure doubles the 5-minute interval). The wall heals itself at that point, so the wrong view lasts about 10 minutes unless the failures repeat.
- If every list fails, `QuietModeContent` gets an empty list and draws "All clear." (`TaskWallChrome.kt:252-258`). In the active tier the folders show as empty rather than the empty state, because the list of lists itself is not empty.
- The calendar-only case in MORNING-1 step 6 also holds: `lastSyncTime` is stamped by the task fetch alone, and a failed calendar fetch keeps the old events (`VM:1515-1523`), so the calendar is old under "Synced just now".
- I could not check how often one list fails while the list of lists succeeds. Parallel fetches that hit a per-user rate limit, or a drop in the few hundred milliseconds after `getTaskLists`, are the realistic triggers.

## MORNING-2 / TRUST-2: The quiet tier hides that its data is old, offline or failed
- Verdict: CONFIRMED
- Matters: high
- Why: `isAmbientMode` is true for both QUIET and SLEEP (`TaskWallScreen.kt:271`). The sync line and dot are drawn only when `!isAmbientMode && syncText != null` (`ui/components/ClockHeader.kt:177`), the OFFLINE tile only when `!isAmbientMode && !isOnline` (`ClockHeader.kt:213`), and the error badge only when `!isAmbientMode` (`TaskWallScreen.kt:1451`). `QuietModeContent` takes only the task list (`TaskWallChrome.kt:241`).
- The idle timer moves ACTIVE to QUIET after 30 s (`ui/screens/TaskWallAmbient.kt:30`, `:213-221`), so a glance is almost always at the quiet tier. While offline the loop skips every pass (`VM:1753`), so the quiet list can be hours old with nothing on screen saying so.
- This is deliberate in the sense that design decision D9 says quiet shows "only the next 2-3 tasks". The code does what D9 says. The consequence (an untrue wall after a long outage) is real, so any fix is a change to D9 that the owner has to choose.

## MORNING-3: Sleep never ends by itself; the wall stays black after the sleep schedule ends
- Verdict: CONFIRMED
- Matters: medium
- Why: the only code that moves a tier is `onIdleCheck` (returns unless ACTIVE, `TaskWallAmbient.kt:183-187`), the 60 s loop (moves QUIET to SLEEP only, `:224-232`), the light sensor (acts only from ACTIVE, `:251`), and `wakeUp`/`reset` (`:155-165`, input only). Nothing moves SLEEP to QUIET. I searched every assignment to `tier` (`grep` over the app): there are four, and none does this.
- In SLEEP the brightness is 0.01 (`MainActivity.kt:466`) and the list is drawn at alpha 0 on black (`TaskWallScreen.kt:895`, `:937`). So at 7:00 the wall stays black until the first encoder input, and that first input only wakes it (E9).
- Whether this is a bug is the owner's call. D9 gives "11pm-7am" as an example schedule and also says "encoder instantly wakes from either tier", so black-until-touched can be read as intended. It does defeat a 7:00 glance at the next two or three tasks.

## MORNING-4 / TRUST-3: A start without a network leaves the wall on the sign-in screen, or on "Nothing pending."
- Verdict: CONFIRMED
- Matters: high
- Why: the second branch (TRUST-3) is certain. `onSignedIn` runs, `getTaskLists` fails, `loadTaskLists` sets an error, `isLoading = false` and leaves `allTaskLists` empty (`VM:516-521`). The screen chooses on `taskLists.isEmpty()` alone: `EmptyState` ("Nothing pending.") when awake, and `QuietModeContent` ("All clear.") when quiet (`TaskWallScreen.kt:1556-1557`). Nothing separates "never loaded" from "loaded and empty", and the header has no sync line because `lastSyncTime` is still null. `startAutoSync` does run (`VM:473`), and `observeConnectivity` fires on the offline-to-online change (`VM:296-309`), so this branch repairs itself when the network returns.
- The first branch (MORNING-4) also follows from the code. If `authManager.isSignedIn()` is false, `checkAuthState` shows `NotAuthenticated` and tries one silent sign-in under a 3 s limit (`VM:406-420`). On failure nothing retries: `observeConnectivity` acts only when already `Authenticated` (`VM:302`), the auto-sync loop is started only from `onSignedIn` (`VM:473`), and `checkAuthState` has no other caller (checked). `MainActivity.kt:281` then shows the sign-in screen, which needs a click.
- Not settled by the code: how often `isSignedIn()` is false at a restart. It is false when `account.isExpired` (`auth/GoogleAuthManager.kt:66-70`), which is Google library behaviour I could not check. Reading a real tablet after a night-long power cut would settle it.

## MORNING-5: One auth hiccup during a sync can drop the wall to the sign-in screen, or crash it
- Verdict: CONFIRMED, NARROWER
- Matters: high
- Why: every step of the paths exists. A failed silent re-sign-in of any kind sets `NotAuthenticated` (`VM:608-614`), with no check that Google actually said sign-in is required. The auto-sync loop and the reconnect handler both skip while signed out (`VM:1752`, `VM:302`), so nothing recovers it. If the re-sign-in succeeds, `onSignedIn` starts its own coroutine with no catch (`VM:429-476`), and `loadTaskLists` re-throws auth errors (`VM:512-515`, `VM:544`). I found no `CoroutineExceptionHandler` or default uncaught-exception handler anywhere under `app/src` (grep), so that throw ends the app.
- The same unguarded throw is reachable from `checkAuthState` at every launch (`VM:399-402`). If a revoked consent made the first Tasks call fail with `UserRecoverableAuthIOException` (treated as an auth failure at `data/repository/GoogleTasksRepository.kt:245-252`), the app would crash on each start until the cached account expires.
- The retry passed at `VM:663` is a no-op: it runs inside `refreshMutex.withLock` (`VM:653`) and `performRefresh` returns at once when the mutex is locked (`VM:639`). The reload comes only from `onSignedIn`'s own coroutine.
- Corrected failure case: the trigger is rare and I cannot show how often it happens. The Google client retries a 401 once itself, and a Play services update or a revoked consent has to coincide with the sync. The consequence if it does happen is as the finding says.

## MORNING-6 / TRUST-4: The online dot means "joined to Wi-Fi", not "Google is answering", and failure backoff can hold stale data for 40 minutes
- Verdict: CONFIRMED, NARROWER
- Matters: medium
- Why, the dot: `ClockHeader` accepts `lastSyncSuccess` (`ui/components/ClockHeader.kt:61`) and never reads it; the dot colour is `if (isOnline) connectivityOnline else urgencyOverdue` (`:194`). The view model deliberately keeps `lastSyncSuccess = false` after a failure "so staleness is apparent" (`VM:573-576`), but nothing draws it. Below 720 dp the sync text is dropped and only the dot remains (`ClockHeader.kt:196`, `TaskWallScreen.kt:1443`), and the error badge is gone after 10 s. So a wall that is online but failing every sync (Google error, quota, token trouble, partial failure as in MORNING-1) shows a green dot and, in portrait, nothing else.
- Why, the backoff: the delay is the interval doubled per consecutive failure, up to 8 times (`TaskListOps.kt:221-225`; 10, 20, 40, 40 minutes at the 5-minute default). The count resets only on a good sync (`VM:695`), a sign-in (`VM:431`), or an offline-to-online change (`VM:300-301`). After three failed syncs (about 35 minutes of failure), a fix that arrives just then waits up to 40 minutes. The doubling is not in any doc, and S4 says every 5 minutes.
- Corrected failure case: the finding's main example (internet down while Wi-Fi stays joined, dot green) is not shown by the code. `ConnectivityMonitor.onAvailable` does set true unconditionally (`util/ConnectivityMonitor.kt:25-27`), but `onCapabilitiesChanged` immediately follows and requires both INTERNET and VALIDATED (`:34-43`), and `checkCurrentConnectivity` does the same. Whether the Android 6 tablet drops VALIDATED when the upstream dies after the network was validated is system behaviour I could not check, and I think it may not. What settles it: unplug the router's uplink on the tablet and watch the dot. The Google-side and partial-failure triggers need no such assumption.

## MORNING-7 / TRUST-13: A calendar page left in front overnight does not move on to the new day
- Verdict: CONFIRMED
- Matters: medium
- Why: the selection snaps to today only inside a `LaunchedEffect` keyed on the page and calendar access (`MainActivity.kt:808-815`), so it does not re-run at midnight. `selectedCalendarDate` is changed only by `selectCalendarDate` (`VM:1419-1425`). Every sync reloads around that stored date (`VM:678`, `VM:685`). The 3-day view starts on `selectedDate` (`ui/screens/CalendarScreen.kt:918`), the week view draws the week holding it, and the month view the month of `selectedDate` (`CalendarScreen.kt:195`). I found nothing that returns the wall to the tasks page by itself (only user-driven `animateScrollToPage` calls).
- The today highlight does move, because it reads the clock (`CalendarMonthView.kt:147`, `Calendar3DayView.kt:266`), but the range does not follow. After one night the 3-day view still shows today in the second column, and after two nights it does not show today at all. How often he leaves the calendar in front is unknown.

## MORNING-8 / TRUST-5: A completion that fails to save flips back with no lasting sign
- Verdict: CONFIRMED, NARROWER
- Matters: medium
- Why: `completeTask` updates the screen and shows undo first, with no online check (`VM:726-740`), then reverts, clears undo and sets `error` on failure (`VM:749-757`). The repository does a `get` then an `update` (`data/repository/GoogleTasksRepository.kt:107-119`) and `GoogleApiTransportFactory` sets no timeouts (`:23-25`), so each call uses the HTTP library's defaults (I recall 20 s connect and 20 s read, not checked against its source). The badge is not drawn while dimmed (`TaskWallScreen.kt:1451`) and clears after 10 s.
- Corrected failure case: with no link at all, name resolution fails at once, so he is still standing at the wall (the click just reset the idle clock) and sees the badge for 10 s. The silent case needs a slow failure, such as weak Wi-Fi where the calls time out after the wall has gone quiet at 30 s. Also, `error` stays in the state while the badge is not drawn, so if he wakes the wall again before the next good sync (`VM:558` sets `error` back to null), the old message shows for 10 s. Same shape for un-complete, priority, recurrence and skip, as TRUST-5 says.

## MORNING-9: Parts of the screen work out "today" once and keep it
- Verdict: CONFIRMED, NARROWER
- Matters: low
- Why, case C (confirmed): `taskUrgencyByTaskId` is `remember(uiState.allTaskLists)` and calls `getUrgencyLevel()` with today's date at that moment (`MainActivity.kt:517-525`). A sync returning equal data does not change the key, because the lists are data classes. The 3-day view's task chips use it (`Calendar3DayView.kt:753-757`), so a task due yesterday keeps the "due today" strength overnight.
- Why, case D (confirmed): `val currentHour = remember { LocalTime.now().hour }` (`MainActivity.kt:818`) is never refreshed, so the page-dots check uses the hour at first composition. A restart at 2 am hides the dots until the next restart. The hour is also frozen for a wall started in the morning, but `wallAsleep` hides the dots in SLEEP anyway.
- Cases A and B (not proven): `QuietModeContent` reads `LocalDate.now()` in its body (`TaskWallChrome.kt:243`), and the month and week views read it in theirs. Whether they redraw across midnight depends on Compose skipping them when their inputs are equal, which I think is likely but could not confirm without a device. A also needs a sleep schedule that does not cover midnight; the default 11 pm start hides it, as the finding says. What would settle it: leave the quiet tier up across midnight on the tablet and read the context line.

## TRUST-6: On the phone, a list that fails to load vanishes with no error and "Updated just now"
- Verdict: CONFIRMED
- Matters: medium
- Why: `viewmodel/PhoneCaptureViewModel.kt:986` uses `tasksRepository.getTasks(list.id).getOrElse { emptyList() }`, so the surrounding `suspendRunCatching` succeeds. The callers then store the lists and set `lastSyncedAtMillis` to now (`:238-245`, `:265-271`) and never set `error`. `PhoneTodayScreen` builds its sections from those lists and says "Nothing due today" when they are empty. This is the phone's copy of the same pattern as MORNING-1, in a separate piece of code, so the wall fix would not repair it.

## TRUST-7: The phone never refreshes on its own, although it shows a sync interval setting
- Verdict: CONFIRMED
- Matters: medium
- Why: `refreshTaskLists` runs once when the session becomes ready (`PhoneCaptureViewModel.kt:217-221`). Every other call follows a user action or the refresh button (grep of the callers: `:311`, `:329`, `:339`, `:436`, `:722`, `:966`, `MainActivity.kt:1034`). There is no timer in `PhoneCaptureViewModel` and no resume hook (the only `onResume` re-applies kiosk mode, `MainActivity.kt:125`). The interval setting goes to `wallViewModel::updateSyncInterval` (`MainActivity.kt:344`), which times the wall's own state, not the phone's.
- The subtitle does say "Updated Nm ago" (`PhoneTodayScreen.kt:171-175`) and the minute tick keeps that honest, so nothing false is shown. `todayEvents` is loaded once and never re-keyed by date. `todayScheduleEntries` drops ended timed events but keeps every all-day event it is given (`capture/DayPlanTimeline.kt:62-66`), so yesterday's all-day events stay listed after midnight on a phone left open.

## TRUST-8: A task keeps its "scheduled" mark after the calendar event is gone
- Verdict: CONFIRMED
- Matters: medium
- Why: each calendar load builds `scheduledTaskEventIds` and `scheduledTaskTimes` by `putAll` onto the existing maps (`VM:1499-1504`); entries are never dropped by a load. Day-plan events carry the task tag in their description (`capture/DayOrganizerCoordinator.kt:619-626`), which the repository reads back as `sourceTaskId` and `isPromotedTask` (`data/repository/GoogleCalendarRepository.kt:262-282`). `undoPlanAcceptance` deletes the events and reloads (`VM:1257-1269`), but the reload cannot remove the entries. The only removal is `deleteCalendarEvent` from the wall's own event menu (`VM:1388-1400`). The maps feed the task rows (`MainActivity.kt:548-549`, `TaskWallFolderSection.kt:306`, `:326`).
- Undoing a plan inside the 8 s window is the designed path, so the stale mark is a normal result, not an edge case. It clears on restart or when the same task is scheduled again.

## TRUST-9: Wall plan undo does not cover a plan that saved in two goes
- Verdict: CONFIRMED
- Matters: low
- Why: on a partial failure `acceptPlan` goes to `PartialSuccess` but returns `Result.success(succeeded.size)` (`capture/DayOrganizerCoordinator.kt:245-251`). The wall's `acceptDayPlan` therefore sets `planUndoState` with the first ids and starts the 8 s timer straight away (`VM:1220-1243`), while the partial-failure panel is still open. `retryFailedDayPlanBlocks` shows "N additional events created" and never touches `planUndoState` (`VM:1353-1367`), even though the coordinator adds the retried ids to `lastCreatedEventIds` (`DayOrganizerCoordinator.kt:274`). So undo, if caught, removes only the first batch (S3 says it deletes every event the plan created), and after the retry there is no undo at all. The phone calls `offerPlanUndo()` after the retry with every id (`PhoneCaptureViewModel.kt:610-630`). Low because it needs some, but not all, event creations to fail.

## TRUST-10: The day planner plans around an empty calendar when it could not read the calendar
- Verdict: CONFIRMED, NARROWER
- Matters: medium
- Why: the fallback is as written: `.getOrElse { emptyMap() }` on the wall (`VM:326-330`) and `fetchTodayEvents().getOrElse { emptyList() }` on the phone (`PhoneCaptureViewModel.kt:540`). The coordinator passes whatever list it gets straight into the prompt (`DayOrganizerCoordinator.kt:401-410`) and I found no conflict check before events are written. Both modes read a single calendar (the wall's selected one, the phone's primary).
- Corrected failure case: the day-plan call goes to Claude over the same network, and the wall refuses when offline (`VM:1209`). So the calendar fetch has to fail while the Claude call works: a Calendar-only error, an expired calendar token, or a calendar API outage. That is rarer than the finding implies. I did not read the prompt text to see what Claude is told when the list is empty.

## TRUST-11: Recurring tasks: undo leaves a duplicate, and voice or phone completion ends the series
- Verdict: CONFIRMED
- Matters: high
- Why, (a): `completeTask` creates the next instance as soon as the save succeeds (`VM:742-747`), inside the 5 s undo window. `undoCompletion` for a completion only calls `uncompleteTask` on the original (`VM:786-791`), so the new instance stays and the original comes back.
- Why, (b): voice completion goes through `voiceCommandExecutor.complete`, which only calls the Tasks API (`capture/VoiceCommandExecutor.kt:91-92`; `VM:997-1010`). The phone toggle does the same (`PhoneCaptureViewModel.kt:292-297`). `spawnNextRecurrence` has exactly one caller (`VM:746`, checked by grep; the skip path at `VM:2063` deliberately does not call it). The phone shows a "Repeats" icon on these tasks (`ui/components/PhoneTaskItem.kt:270`), so it promises a repeat it does not make. A chore that never comes back is a silent loss, which is why this is high.

## TRUST-12: The morning after, task rows keep yesterday's urgency colour
- Verdict: CONFIRMED
- Matters: low
- Why: `TaskItem` takes `today` but works the urgency out with `remember(task.id, task.dueDate, task.isCompleted) { task.getUrgencyLevel() }` (`ui/components/TaskItem.kt:131-133`), and `getUrgencyLevel()` defaults to the clock at that moment (`data/model/Task.kt:31`). The midnight timer updates `today` (`TaskWallScreen.kt:256-266`), but `today` is not a key. When the wall goes QUIET to SLEEP the `when` swaps the quiet content for the list at alpha 0 (`TaskWallScreen.kt:1554-1558`, `:895`), so the rows are composed at 23:00 and keep their value overnight. The first wake at 7:00 returns to the same branch, so the rows are not rebuilt until the wall next goes quiet (30 s of idle) or the folder changes.
- The effect is a window in the morning where a task due yesterday is drawn in the "due today" amber and one due today in the "due soon" amber. The due text beside it comes from a live date (`TaskItem.kt:718`), so the two disagree. The three ambers are close in strength, so I rate it low.

## TRUST-14: A calendar range that fails to load looks like days with no events
- Verdict: CONFIRMED
- Matters: medium
- Why: on failure `loadCalendarRangeInternal` sets only `calendarError = error.message` and keeps the old `eventsForRange` (`VM:1515-1523`), which has no entries for the new dates, so the views draw them empty (`CalendarScreen.kt:892`, `:904`). The error line is drawn only when the message is not blank (`:861`). The next load clears `calendarError` before it has a result (`VM:1457`). `lastSyncTime` comes from the task fetch alone (`VM:556-560`), so the calendar page's header can still say "Synced just now". Most errors carry a message, so he usually sees a small grey line; the "no message, no sign" case is the rarer one. The next successful sync reloads the range and fixes it.

## TRUST-15: The filter chip says "Overdue" but the list underneath is not filtered
- Verdict: CONFIRMED
- Matters: medium
- Why: `MainActivity.kt:637` passes `filteredTasks = viewModel.getFilteredTasks()`, and `TaskWallScreen.kt:223` declares the parameter, but the name appears nowhere else under `ui/` or `MainActivity.kt` (grep). The list comes from `buildFolderSectionModels(taskLists)` (`TaskWallScreen.kt:402`) with `taskLists = uiState.allTaskLists` (`MainActivity.kt:541`), unfiltered. `searchQuery` is read only for the chip text and the Clear All row (`:1279`, `:1517`, `:1697`). The search overlay itself lists no results (`SearchFilterOverlay.kt` has only the voice, filter, Clear All and Done rows). `git log -S filteredTasks` shows the name only in the commit that added search, so the filter has never narrowed the list. He can clear it, so it is a dead feature rather than a trap.

## TRUST-16: A reorder shows on the wall, then the next sync puts the tasks back
- Verdict: CONFIRMED
- Matters: medium
- Why: `moveReorder` swaps two rows locally with no re-sort (`VM:1965-1978`) and `confirmReorder` saves the position to Google (`VM:1996`). Every sync and every change to a task in that list sorts with `taskDisplayComparator`, which orders by completed, urgency, priority and due date, and uses `position` only after those (`data/model/Task.kt:62-69`; callers `TaskListOps.kt:56`, `:82`). So a move across a different urgency, priority or due date is undone within 5 minutes, and "pin to top" (`VM:2004-2013`) shows no change for such a task. Google does hold the new position.

## TRUST-17: Undo that fails or only half works gives no sign
- Verdict: CONFIRMED
- Matters: medium
- Why, (a): the delete undo clears its state first (`VM:789`) and calls `createTask(...).onSuccess { refresh() }` with no failure branch (`VM:800-806`), so a failed re-create leaves the task deleted and says nothing. A re-created task also gets a new id and loses its subtasks.
- Why, (b): plan undo clears its state first (`VM:1260`), counts successes, and reports only that number in a message that lasts 2 s (`VM:1263-1268`, `TRANSIENT_MESSAGE_MS` at `VM:225`). Offline it says "Removed 0 events from calendar", and there is no retry. The phone does the same (`PhoneCaptureViewModel.kt:640-655`).
- Why, (c): the phone's `undoCompletion` ignores the result of `uncompleteTask` (`PhoneCaptureViewModel.kt:322-331`).
- Rated medium because a failed undo of a delete loses a task he had just tried to rescue.

## Found while checking
- Nothing new that is serious. The one item near the edge is already in MORNING-5: no coroutine exception handler exists in the app, so any other uncaught throw inside a `viewModelScope.launch` also ends the process. I did not look for other such throws.
