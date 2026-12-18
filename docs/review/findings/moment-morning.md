# moment-morning findings

Two moments followed end to end: the 7 am glance after a night in sleep mode, and a night where the Wi-Fi dropped. Read-only review; nothing was run on a device.

Short paths used below: `VM` = `app/src/main/java/com/example/todowallapp/viewmodel/TaskWallViewModel.kt`, `Main` = `.../MainActivity.kt`, `Wall` = `.../ui/screens/TaskWallScreen.kt`, `Ambient` = `.../ui/screens/TaskWallAmbient.kt`, `Clock` = `.../ui/components/ClockHeader.kt`.

What the wall shows in Moment 1, as the code stands: at 6:59, 7:00 and 7:01 the screen is true black at 1% brightness, and it stays that way until the encoder is touched (MORNING-3). Once woken, the clock, the date and the urgency badges are today's.

## MORNING-1: A sync that half fails empties folders and says "Synced just now"
- Failure case: If the list of lists loads but the tasks of one or more lists fail to load (Wi-Fi drops mid-sync, a 20 s timeout, a 5xx), the user sees those folders with no tasks in them and "Synced just now" in the header, instead of the last good tasks and a stale mark. If every list fails, the quiet tier reads "All clear." The error badge goes away after 10 s and the next try is 10 minutes later, not 5.
- Where: VM:546-553 (failed list becomes `emptyList()`), VM:555-560 (`lastSyncTime = now` even with errors), VM:500-507 (the emptied lists replace the good ones), VM:693-698 (counts as a failure, so the next delay doubles), `ui/screens/TaskWallChrome.kt:101-106` (badge clears itself after 10 s), `TaskWallChrome.kt:252-258` ("All clear.").
- Promise broken: none listed. It goes against S8 in spirit: the single source of truth is overwritten with data that was never fetched.
- Trace:
  1. `syncTasksAndCalendar` calls `loadTaskLists` (VM:682). `getTaskLists()` succeeds.
  2. `loadTasksForAllLists` fetches each list in parallel (VM:532-538). A non-auth failure is turned into `emptyList()` for that list (VM:548-551).
  3. The same function stamps `lastSyncTime = LocalDateTime.now()` whatever happened (VM:556-560).
  4. `loadTaskLists` writes the result into `allTaskLists` (VM:500-507). `keepInFlightTasks` only protects tasks with a change in flight.
  5. `lastSyncSuccess` is false, so `consecutiveSyncFailures` goes to 1 (VM:693-698) and the next auto sync waits 10 minutes (`TaskListOps.kt:221-225`).
  6. The same stamp problem applies when only the calendar fetch fails: tasks load, `lastSyncTime` moves, and the calendar is stale under "Synced just now" (VM:1515-1523 keeps the old events, which is right, but nothing dates them).
- How sure: high on the code path. I could not check how often one of several parallel requests fails on the tablet's Wi-Fi.
- Fix idea: When a list's fetch fails, keep that list's previous tasks from `_uiState.value.allTaskLists`, and only move `lastSyncTime` when every list (and the calendar) loaded.

## MORNING-2: The quiet tier shows old data with no sign that it is old
- Failure case: If the Wi-Fi drops at 9 am and never comes back, a glance at the wall at 6 pm (idle, so in the quiet tier) shows "next 2–3 tasks" from 9 am with no offline mark, no stale mark and no error, instead of some sign that the data is nine hours old. This is the state the wall is in for nearly every glance, because it goes quiet after 30 s.
- Where: `Clock:177` (sync dot and "Stale: last sync Nh ago" only when `!isAmbientMode`), `Clock:213` (OFFLINE tile only when `!isAmbientMode`), `Wall:1451` (error badge only when `!isAmbientMode`), `Wall:1556` (quiet content), `Wall:1441`.
- Promise broken: none listed (D9 says what the quiet tier shows, and says nothing about staleness).
- Trace:
  1. Offline: the auto-sync loop skips every pass (VM:1753), so `lastSyncTime` and the task lists stay as they were. That part is right.
  2. Active tier: the header shows an amber dot, the OFFLINE tile and "Stale: last sync 9h ago" (`Clock:120-142`, `Clock:194`, `Clock:213-225`). That part is right too.
  3. After 30 s idle the tier is QUIET (`Ambient:213-221`), `isAmbientMode` is true (`Wall:271`), and all three signs are dropped by the conditions above.
  4. `QuietModeContent` draws the task titles and due text only (`TaskWallChrome.kt:241-285`).
- How sure: high.
- Fix idea: In the quiet tier keep one faint line under the tasks when offline or when the last good sync is older than about 30 minutes ("offline since 9:05" or "last synced 9h ago").

## MORNING-3: Sleep never ends by itself; the wall is still black after 7:00
- Failure case: If sleep is scheduled 11 pm to 7 am and nobody touches the encoder, the user sees a black screen at 7:00, 7:01 and for the rest of the day, instead of the quiet tier (next 2–3 tasks) from 7:00. The morning glance needs a turn or click first, and that first input only wakes.
- Where: `Ambient:224-232` (the schedule check only moves QUIET to SLEEP), `Ambient:183-187` (`onIdleCheck` returns unless ACTIVE), `Ambient:251` (light sensor only acts from ACTIVE), `Main:464-470` (brightness 0.01 in SLEEP), `Wall:895` and `Wall:937` (alpha 0 on black).
- Promise broken: D9, as I read it: sleep is "triggered by configurable sleep schedule (e.g. 11pm–7am)", which gives the schedule an end. The code treats the end hour only as "do not enter sleep after this". If black-until-touched is what is wanted, the doc should say so.
- Trace:
  1. 22:xx: wall idle, tier QUIET.
  2. 23:00-23:01: the 60 s loop sees `isInSleepSchedule` and sets SLEEP (`Ambient:228-230`).
  3. 07:00: the same loop only tests `state.tier == QUIET`, so nothing happens. No other code path sets a tier from SLEEP except `wakeUp`/`reset`, which need input (`Ambient:155-165`).
- How sure: high on the code. Not sure whether this is intended.
- Fix idea: In the same 60 s loop, move SLEEP to QUIET when `isInSleepSchedule` turns false (and the room is not dark, if the light sensor is meant to hold it).

## MORNING-4: A start without network leaves the wall on the sign-in screen, or on "Nothing pending."
- Failure case: If the app starts while the network is down or slow (a power cut that restarts tablet and router together, a crash during an outage), the user sees the Google sign-in screen for good, even after the Wi-Fi is back, instead of the wall signing itself in when the network returns. In the other start-up branch the user sees "Nothing pending. Enjoy the calm or capture something new." (and "All clear." in the quiet tier) when the truth is that nothing has loaded.
- Where: VM:406-420 (one silent sign-in try, 3 s limit, no retry), VM:296-309 and VM:1752 (reconnect and auto sync both do nothing unless already signed in), VM:510-524 with `Wall:1557` and `TaskWallChrome.kt:324-334` (failed first load falls through to the empty state).
- Promise broken: none listed.
- Trace:
  1. `checkAuthState`: `authManager.isSignedIn()` is false when the saved account is expired (`auth/GoogleAuthManager.kt:66-70`), so the code shows `NotAuthenticated` and tries `silentSignIn` under `withTimeout(3_000)` (VM:408-414).
  2. Offline, or slower than 3 s on a 2 GB tablet that has just booted, that fails and the state stays `NotAuthenticated` (VM:417-419). `Main:281` shows `SignInScreen`.
  3. `observeConnectivity` only refreshes when `authState is Authenticated` (VM:302), and `startAutoSync` has not been started. Nothing tries again.
  4. Other branch (`isSignedIn()` true): `onSignedIn` runs, `getTaskLists` fails, `isLoading` goes false with `taskLists` empty (VM:516-521), and the screen picks `EmptyState` (`Wall:1557`). Auto sync does start here, so this one repairs itself on reconnect; until then the wall says there is nothing to do.
- How sure: high on the control flow. Medium on how often step 1 takes the "expired" branch: I believe `GoogleSignInAccount.isExpired` turns true about an hour after the last sign-in, but did not check the library. I could not time silent sign-in on the tablet.
- Fix idea: When signed out only because the silent try failed, retry it on reconnect and on a slow timer. Give the empty state a different message when no load has ever succeeded.

## MORNING-5: One auth hiccup during a sync can drop the wall to the sign-in screen, or crash it
- Failure case: If a sync gets an auth-type failure (a 401 that survives the client's own retry, a "needs consent" error, or Play services being unavailable while it updates itself overnight) and the silent re-sign-in then fails for any passing reason, the user sees the sign-in screen at 7 am and it stays until someone signs in by hand, instead of the last good wall with a stale mark and a later retry. If the silent re-sign-in works but the token still fails, the app crashes.
- Where: VM:608-614 (any re-sign-in failure sets `NotAuthenticated`), VM:603-607 with VM:428-476 (`onSignedIn` launches a coroutine with no catch), VM:512-515 and VM:541-544 (auth errors are re-thrown), VM:663 with VM:639 (the "retry" cannot run).
- Promise broken: none listed.
- Trace:
  1. `performRefresh` catches the re-thrown auth error and calls `attemptReauthAndRetry` (VM:660-663).
  2. Re-sign-in fails (network blip, Play services busy): `authState = NotAuthenticated` (VM:610-613). The auto-sync loop and the reconnect handler both skip while signed out (VM:1752, VM:302), so nothing recovers.
  3. Re-sign-in succeeds: `onSignedIn(account)` starts a new `viewModelScope.launch` (VM:429) that calls `loadTaskLists` (VM:456). If that still hits an auth failure, `loadTaskLists` throws (VM:514) inside a coroutine with no try/catch and no `CoroutineExceptionHandler` (none exists in the app), which is an uncaught exception.
  4. The same unguarded throw is reachable at every app start through `checkAuthState` → `onSignedIn` (VM:399-402), which would make it a crash on each launch.
  5. Separately, the retry passed in at VM:663 is `performRefresh`, which returns at once because `refreshMutex` is still held by the caller (VM:639). The reload only happens as a side effect of `onSignedIn`.
- How sure: high that the paths exist. Low to medium on how often an auth-type failure happens in practice; I could not provoke one. From memory, not checked in the library: `GooglePlayServicesAvailabilityIOException` extends `UserRecoverableAuthIOException`, which is what makes a Play services update count as an auth failure (`data/repository/GoogleTasksRepository.kt:245-252`).
- Fix idea: Only sign the wall out when Google says sign-in is required; treat every other re-sign-in failure as a failed sync and try again later. Wrap the body of `onSignedIn` so an auth error there ends in the same handling, not an uncaught throw.

## MORNING-6: Internet out while the Wi-Fi link stays up: green dot, and up to 40 minutes to recover
- Failure case: If the internet goes away for half an hour but the tablet stays joined to the router (modem restart, ISP outage, a Google outage), the user sees a green online dot the whole time and, after the internet is back, data that stays old for up to 40 more minutes, instead of a sync within 5 minutes. In portrait the header's "Stale" text is not shown at all, so the dot is the only mark and it is green.
- Where: `TaskListOps.kt:221-225` (delay doubles per failure, up to 8x), VM:693-698 and VM:665 (failure count), VM:299-304 (backoff is only reset on an offline-to-online change), `util/ConnectivityMonitor.kt:25-27` (`onAvailable` sets online without checking the network is validated), `Clock:196` (no sync text when `compact`), `Wall:1443`.
- Promise broken: S4 (sync runs every 5 min). The doubling is not in any doc.
- Trace:
  1. Each failed sync adds one to `consecutiveSyncFailures`, capped at 3. Delays run 10, 20, 40, 40 minutes at the default 5-minute setting.
  2. The count resets on a successful sync (VM:695) or when `isOnline` goes false then true (VM:300-301).
  3. If `isOnline` never went false, the first good sync is whenever the current delay ends: up to 40 minutes after the internet is back.
  4. `isOnline` can sit at true without internet: `onAvailable` sets it true as soon as a network is joined, and it only goes false on `onLost` or a capabilities change.
  5. During all of this the last good tasks stay up and `lastSyncTime` does not move (VM:510-524), so landscape does show "Stale: last sync 45m ago" in amber. Portrait drops that text.
- How sure: high on the backoff arithmetic. Medium on step 4: I could not check on Android 6 whether a joined network that loses internet reports a capabilities change.
- Fix idea: Cap the backoff at the normal interval (or at most double it), and colour the header dot from sync age as well as from connectivity so it cannot be green over stale data.

## MORNING-7: The calendar page does not roll over to today when left in front overnight
- Failure case: If the calendar page is the one in front overnight, in the morning the user sees the 3-day view starting on yesterday (yesterday's events still in the first column), or on a Sunday morning last week's Week view with today not on screen, or on the 1st last month's grid, instead of a view that starts on or holds today. The sync keeps reloading the old range.
- Where: `Main:808-815` (snap to today only when the page is entered), VM:678-685 (sync anchors on `selectedCalendarDate`), VM:1479-1481, `ui/components/Calendar3DayView.kt:128-134`, `ui/screens/CalendarScreen.kt:195`.
- Promise broken: none listed. K2 protects the view mode, not the date, so moving the date at midnight would not break it.
- Trace:
  1. `selectedCalendarDate` changes only through `selectCalendarDate` (VM:1419-1425): user input, or the page-entry effect at `Main:808-815`, which is keyed on the page and so does not re-run at midnight.
  2. 3-day columns are `[selectedDate, +1, +2]` (`Calendar3DayView.kt:128-134`); the Week view draws the week holding `selectedDate` (`CalendarWeekView.kt:64`); Month draws `selectedDate`'s month (`CalendarScreen.kt:195`).
  3. Each sync fetches the range around that same stale date (VM:685).
- How sure: high.
- Fix idea: At midnight, if the selected date was "today" and the user has not picked a date this visit (`CalendarSelectionMemory` already tracks that), call `selectCalendarDate(LocalDate.now())`.

## MORNING-8: A task completed while offline comes back later, and the reason is gone by the time he looks
- Failure case: If he completes a task with the encoder while the internet is down, the user sees it drift to Completed with an undo toast, then (after anything from a moment to 20 s or more, depending on how the network fails) it returns to pending and a raw message such as "Failed to complete task: Unable to resolve host..." shows for 10 s, instead of a lasting mark that the completion was not saved. If he has walked away, the wall is quiet by then and the badge is not drawn; the next good sync wipes the message. The completion is lost with no trace.
- Where: VM:726-758 (no online check before the optimistic update, revert on failure), `TaskWallChrome.kt:101-106` (badge clears after 10 s), `Wall:1451` (badge hidden when dimmed), VM:556-560 (`error` is overwritten by the next sync), `data/repository/GoogleApiTransportFactory.kt:23-25` (no timeouts set, so the library defaults apply).
- Promise broken: none. S1 holds exactly as written (screen first, revert on failure).
- Trace:
  1. `completeTask` shows undo, marks the task done locally and calls the API (VM:731-740). Voice and the day planner check `isOnline` first (VM:895, VM:1209); completion does not.
  2. The repository does a `get` then an `update` (`GoogleTasksRepository.kt:107-119`). With no network this fails fast; with a joined-but-dead network it waits for DNS or connect timeouts.
  3. On failure the task is put back, undo is cleared and `error` is set (VM:749-757).
- How sure: high on the flow. I did not measure the real wait on the tablet.
- Fix idea: When offline, either refuse the click with a short "offline, not saved" line, or keep the task marked "not saved yet" and retry on reconnect. Do not let a later sync clear a failure the user has not seen.

## MORNING-9: Parts of the screen work out "today" once and keep it
- Failure case A: If the sleep schedule does not cover midnight (say 1 am to 8 am) and the wall is quiet across midnight, at 00:30 the user sees "due today" under a task that was due yesterday, instead of "1d overdue", until some task changes or the wall is woken.
- Failure case B: If the calendar page is in front and the tablet is offline across midnight, the Month and Week views keep the "today" highlight on yesterday, instead of moving it.
- Failure case C: If no task changes overnight, the urgency colour of task chips in the 3-day view stays at yesterday's level (a task due yesterday keeps the "due today" amber), instead of "overdue".
- Failure case D: If the app first drew the wall during sleep hours (a restart at 2 am), the page dots at the bottom never appear the next day, instead of showing once sleep hours end.
- Where: A: `TaskWallChrome.kt:243` with `Wall:451-464` and `Wall:1556`. B: `ui/components/CalendarMonthView.kt:147`, `ui/components/CalendarWeekView.kt:61`. C: `Main:517-525`. D: `Main:818-825`.
- Promise broken: none listed.
- Trace:
  1. A: `QuietModeContent` reads `LocalDate.now()` when it composes. Its only input is `quietTasks`, which is `remember(sectionModels)`, itself `remember(taskLists)`. A sync that returns equal data does not change either, so the composable is skipped and the text is not redrawn. With the default 11 pm start the wall is in SLEEP before midnight and this content is rebuilt on the next wake, so the default schedule hides the problem.
  2. B: Both views read `LocalDate.now()` in the composable body and are only redrawn when a parameter changes. Online, each sync hands them a new events map, so they catch up within one sync. Offline nothing changes.
  3. C: `taskUrgencyByTaskId` is `remember(uiState.allTaskLists)` and calls `getUrgencyLevel()` with the date at that moment. Equal lists after a sync do not recompute it.
  4. D: `val currentHour = remember { LocalTime.now().hour }` is never refreshed, so `inSleepSchedule` at `Main:819-823` is frozen at its first value.
- How sure: high for C and D. Medium for A and B, which rest on Compose skipping a composable whose inputs are the same objects (the default with the Kotlin 2.5.0 compiler in `gradle/libs.versions.toml`); I did not confirm on a device.
- Fix idea: Hold one `today` (and current hour) in a single ticking state near the top of `WallModeContent` and pass it down, the way `TaskWallScreen` already does for the task list at `Wall:256-266`.

## Checked and fine
- Clock header time and date are re-read every second and are today's: `Clock:67-81`, `Clock:164`.
- Urgency badges in the task list are worked out against today and flip at midnight without a sync or a touch: `Wall:256-266` (timer to the next midnight), `Wall:1592`, `ui/screens/TaskWallFolderSection.kt:73`.
- Each sync sorts tasks against the current date, not the start-up date: VM:491, `TaskListOps.kt:50-59`.
- Wall light/dark theme follows the light hours without input, at most 60 s late: `Main:249-266`.
- The 3-day view's "now" and today marker refresh every 30 s: `ui/components/Calendar3DayView.kt:121-126`, `:137`.
- Entering the calendar page puts the selection on today: `Main:808-815`.
- Weather is keyed by date, so an old forecast cannot show yesterday's condition as today's; a failed fetch gives no tint, not a wrong one: VM:342, `data/repository/WeatherRepository.kt:52-57`, `:283-285`.
- The day-organized badge comes from the event's description and does not depend on the date: `data/repository/GoogleCalendarRepository.kt:270`.
- S4: the default interval is 5 minutes when syncs succeed: VM:166, VM:1751, `TaskListOps.kt:221-225`. (See MORNING-6 for the backoff.)
- The sync loop survives exceptions: every pass is wrapped and the `finally` clears the syncing flag: VM:657-671, VM:1749-1757.
- A sync where the list of lists fails keeps the last good tasks on screen and does not move `lastSyncTime`: VM:510-524.
- A failed calendar fetch keeps the last good events: VM:1515-1523.
- When the connectivity monitor sees the network return, the wall syncs at once and the backoff is reset: VM:296-309.
- While offline the loop does not hammer the API or change any state: VM:1753, VM:641-651.
- Active tier does show age and offline: "Synced Nm ago", then "Stale: last sync ..." from 30 minutes, amber getting stronger, plus the OFFLINE tile: `Clock:113-142`, `Clock:213-225`.
- C6: the online dot is sage (`connectivityOnline`) or amber, never coral: `Clock:194`.
- S1: completion updates the screen first and reverts on failure: VM:733-757.
- S2: completion undo lasts 5 s: VM:221, VM:813-820.
- S6: a sync landing during a pending completion keeps the local copy: VM:486-490, `TaskListOps.kt:33-47`.
- S7 for the calls on this path: `Result` and `Dispatchers.IO` in `GoogleTasksRepository.kt:53-105` and `GoogleCalendarRepository.kt:62-137`.
- M5 on this path: event times and range edges use `ZoneId.systemDefault()`, due dates are `LocalDate`: `GoogleCalendarRepository.kt:94-96`, `GoogleTasksRepository.kt:282-305`.
- A5: immersive mode and keep-screen-on are re-applied in `onResume` and `onWindowFocusChanged`: `Main:125-135`, `Main:137-161`.

## Hunches
- The midnight timer at `Wall:258-265` is a single long `delay`; if the tablet's clock is corrected by a large jump, `today` stays wrong until the next computed midnight.
- Task order inside a list can change at midnight (priority sorts between urgency and due date, `data/model/Task.kt:62-69`), and offline it is not re-sorted until the next sync.
- `completeTask` is a `get` then an `update`; if the update lands but its reply is lost, the wall reverts a task the server has completed, until the next sync.
- During a silent re-sign-in `onSignedIn` sets `isLoading = true` (VM:437-442), so the wall may flash "Preparing your wall..." in place of the list.
- `onAvailable` sets the dot green before the network is validated (`ConnectivityMonitor.kt:25-27`), which fires one doomed sync and its error badge on a captive or dead network.
- In portrait the header drops the sync-age text (`Clock:196`), so a wall that is online but failing to sync has only the 10 s error badge to show for it.
