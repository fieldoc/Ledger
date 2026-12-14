# risk-encoder findings

Lens: anything on the wall that cannot be fully used with rotate clockwise, rotate counter-clockwise and click.

Key codes, read from the firmware and the handlers. The encoder sends `KEY_RIGHT_ARROW` for clockwise, `KEY_LEFT_ARROW` for counter-clockwise and `KEY_RETURN` for a click (`Arduino/Encoder/Encoder.ino:86`, `:91`, `:97`). Each is a press and release with no repeat. There is no `dispatchKeyEvent` or `onKeyDown` in `MainActivity`. Keys reach whichever composable holds Compose focus: `TaskWallScreen.kt:940` (tasks page and all its overlays except settings), `CalendarScreen.kt:374` (calendar page and its overlays except settings), `SettingsPanel.kt:344`, `PromotionSheet.kt:101`, `ModeSelectorScreen.kt:96`, plus the wake wrapper around the calendar at `MainActivity.kt:670`.

All paths below are under `app/src/main/java/com/example/todowallapp/` unless they start with another folder.

## risk-encoder-1: The schedule sheet has no way out except Confirm, and its start time only moves later
- Failure case: If he picks "Schedule task" in a task's context menu (it sits one row above "Delete task"), or picks a task in the calendar's task picker, the schedule sheet opens and the encoder can only reach Duration, Start time, Calendar and Confirm. He sees no Cancel row, so the only way to leave is to create a real Google Calendar event. If he turns the start time one step too far, turning back moves it another 15 minutes later instead of earlier.
- Where: `ui/components/PromotionSheet.kt:101-139` (key handler), `:158-165` (the "Close" text is touch only), `MainActivity.kt:904-919`, `viewmodel/TaskWallViewModel.kt:1582-1589`
- Promise broken: E5, E1
- Trace:
  - `PromotionSheet.kt:104-128`: rotation moves `focusedRow` between 0 and 3 only (`MainActivity.kt:905` clamps to `0..3`).
  - `PromotionSheet.kt:129-136`: click on row 3 calls `onConfirm`; click on rows 0 to 2 toggles adjust mode. Nothing calls `onDismiss` from a key.
  - `PromotionSheet.kt:164`: `onDismiss` is only on the "Close" text's `clickable` and the scrim (`:88`). There is no `BackHandler` for the sheet either.
  - `PromotionSheet.kt:116-123`: counter-clockwise in adjust mode calls the same callbacks as clockwise. `MainActivity.kt:908-910` wires them to `cyclePromotionDuration(forward = true)`, `shiftPromotionStartByMinutes(15)` and `cyclePromotionCalendar(forward = true)`.
  - `TaskWallViewModel.kt:1586`: `startDateTime.plusMinutes(minutes)` never wraps, so 96 steps later it is the same time tomorrow.
  - The event he is then forced to create cannot be removed from the wall with the encoder (see risk-encoder-5).
- How sure: high. I read the whole key handler and every caller of `dismissPromotionDraft`. Not checked on the tablet.
- Fix idea: Add a Cancel row as a fifth stop that calls `onDismiss`, and pass the turn direction through so counter-clockwise steps the start time back 15 minutes and the duration and calendar backwards.

## risk-encoder-2: The same turn moves focus down on some surfaces and up on others
- Failure case: If he turns the knob the way that moves down the task list and then opens Settings, the same turn moves the highlight up the settings rows instead of down. On the calendar page, the turn that moves forward through days moves up the task picker that opens over them. He has to relearn the direction on each surface.
- Where: `ui/screens/TaskWallScreen.kt:1335-1340` against `ui/components/SettingsPanel.kt:347-356` and `ui/screens/CalendarScreen.kt:648-649`; firmware `Arduino/Encoder/Encoder.ino:86,91`
- Promise broken: E7 (and the mapping line "CW = down/right, CCW = up/left" in design-philosophy.md:70)
- Trace:
  - The firmware sends RIGHT for clockwise and LEFT for counter-clockwise. `docs/FEATURES.md:406-407` says RIGHT means "navigate down".
  - RIGHT moves back or up in: the task list (`TaskWallScreen.kt:1335-1340`, RIGHT calls `navigateUp()`), context menu (`:1152-1160`), reorder (`:1183-1190`), recurrence picker (`:1211-1218`), task detail scroll (`:1247-1258`), search (`:1283-1295`), calendar task picker (`CalendarScreen.kt:518,537`) and event menu (`CalendarScreen.kt:619,623`).
  - RIGHT moves forward or down in: the calendar header and grid (`CalendarScreen.kt:648-649`), the voice draft card (`TaskWallScreen.kt:1092-1093`, `CalendarScreen.kt:392-397`), the day planner (`TaskWallScreen.kt:1010-1017`, `:1036-1045`, `CalendarScreen.kt:477-499`), settings (`SettingsPanel.kt:347-356`), the schedule sheet (`PromotionSheet.kt:104-128`) and the mode selector (`ModeSelectorScreen.kt:99-106`).
  - With the firmware as written, on the tasks page it is clockwise at the view switcher that stays put (`navigateUp`, `:658`) and counter-clockwise that moves on to Voice, the opposite of E7. On the calendar page counter-clockwise stays put (`CalendarScreenModel.kt:93`), as E7 says.
- How sure: high that the two groups disagree, because that is plain in the code. I could not check which way the physical knob is wired, so I cannot say which group feels wrong at the wall. Either way one group is backwards.
- Fix idea: Decide one mapping (RIGHT is forward and down, as the docs say) and put it in one shared helper that every handler uses, then fix the first group to match.

## risk-encoder-3: For 5 seconds after completing a task, the next click undoes it instead of doing what he clicked
- Failure case: If he completes one task, turns to the next task and clicks it within 5 seconds, he sees the first task come back as not done and the second task stay as it was, instead of two completed tasks. The same happens if his next click was on Voice, Search, Settings or the page switcher: the task is quietly un-completed and the button does nothing.
- Where: `ui/screens/TaskWallScreen.kt:975-984`, `viewmodel/TaskWallViewModel.kt:731`, `:813-820`
- Promise broken: none listed (S2 only says undo lasts 5 s). It works against E1's spirit, since a click no longer does what the focused row says.
- Trace:
  - `TaskWallViewModel.kt:731`: `completeTask` calls `showUndo` at once, so `undoState` is set for `UNDO_TIMEOUT_MS` = 5000 (`:221`).
  - `MainActivity.kt:584`: `undoVisible = undoState != null`.
  - `TaskWallScreen.kt:978-983`: any click while `undoVisible` and no overlay is open calls `onUndo()` and returns before the focused row is looked at.
  - `:1335-1340`: rotation moves focus but never dismisses the undo, so moving to another row does not release the click.
  - The toast (`ui/components/UndoToast.kt:79-94`) shows "Undo" and "Dismiss" as touch buttons and does not say that the next click will undo.
- How sure: high on the code path. I did not time it on the tablet.
- Fix idea: Let a turn dismiss the task undo (a turn is a new gesture, as the click detector already treats it), or make Undo a real focus stop so a click only undoes when the toast holds focus.

## risk-encoder-4: The day plan's undo cannot be used from the encoder, and on the calendar page it is never shown
- Failure case: If he accepts a day plan while on the calendar page (where "Plan my day" from Settings always takes him), he sees no undo toast at all for the 8 seconds it exists. If he accepted it on the tasks page, he sees "Added 5 events to calendar · Undo" but a click does not undo: it acts on whatever row has focus, which can complete a task 350 ms later.
- Where: `ui/screens/TaskWallScreen.kt:1797-1803` (the only place the plan toast is drawn), `:975-984` (the click intercept checks `undoVisible` only), `MainActivity.kt:651-653`, `:706-803` (nothing about plan undo is passed to `CalendarScreen`)
- Promise broken: S3, E1
- Trace:
  - `TaskWallViewModel.kt:1234-1243`: accepting a plan sets `planUndoState` for 8 s.
  - `MainActivity.kt:651`: `planUndoState` goes only to `TaskWallScreen`. The pager composes only the page in front (`MainActivity.kt:438-441`), so on the calendar page the toast is not drawn.
  - `MainActivity.kt:617-624`: Plan Day from the tasks page's Settings scrolls to the calendar page first, so that route always ends on the page with no toast.
  - `TaskWallScreen.kt:1798-1803`: `onUndoPlanAcceptance` is wired only to the toast's touch button.
  - `TaskWallScreen.kt:978`: the encoder's undo intercept tests `undoVisible` (task undo) and never `planUndoState`, so the click falls through to `:1341-1379` and acts on the focused row.
- How sure: high. I searched for every use of `planUndoState` and `undoPlanAcceptance`.
- Fix idea: Draw the plan undo toast in `MainActivity` above the pager so both pages show it, and have both pages' key handlers treat a click while it is showing as "undo the plan".

## risk-encoder-5: A scheduled block on the calendar cannot be opened with the encoder
- Failure case: If he moves the 3-day cursor onto a row that holds a scheduled task and clicks, nothing happens. He cannot reach "Complete task", "Reschedule" or "Remove from calendar" without touching the screen, and he cannot open an ordinary event either.
- Where: `ui/screens/CalendarScreen.kt:743-748`, `:938-946`, `ui/components/Calendar3DayView.kt:798`
- Promise broken: E5 (it names the event menu as usable with rotate and click)
- Trace:
  - `CalendarScreen.kt:743-748`: an encoder click in the 3-day grid opens the task picker only when `slot.events.isEmpty()`. There is no else branch.
  - `CalendarScreen.kt:938-946`: `showEventAction = true` is set only in `onEventActivated`.
  - `Calendar3DayView.kt:798`: `onEventActivated` is called only from the event card's `clickable`, which is touch.
  - Once open by touch the menu does work from the encoder and has a Cancel row (`EventActionMenu.kt:82-95`, `CalendarScreen.kt:617-646`).
- How sure: high.
- Fix idea: In the 3-day click branch, when the row has a scheduled task, open the event menu for it (and if several events share the row, for the first one).

## risk-encoder-6: The calendar page opens with focus deep in the grid, so getting back to Tasks takes many turns
- Failure case: If he clicks the page switcher on the tasks page to glance at the calendar, focus lands on today in the grid and not on the switcher. To get back he has to turn counter-clockwise past every earlier day of the month (30 turns on the 31st), then five more through the header, then click. In the 3-day view in the evening it is about 24 rows plus five. A second click, which on the tasks page would have switched pages, instead drills Month into Week and saves Week as the view the wall opens in.
- Where: `ui/screens/CalendarScreen.kt:201` (`headerFocus` starts as null, meaning the grid), `:703-712`, `:713-721`, `ui/screens/CalendarScreenModel.kt:117-121`, `:182-185`
- Promise broken: none listed. E7 gives the order but not where focus starts. The tasks page does start on the switcher (`TaskWallScreen.kt:646-654`), so the two pages differ.
- Trace:
  - `MainActivity.kt:438-441`: the pager drops the calendar page when it is not in front, so `headerFocus` is rebuilt as null on every visit.
  - `MainActivity.kt:808-815`: the date is set to today on every visit.
  - `CalendarScreen.kt:703-708`: counter-clockwise only reaches the header from the first day drawn (the 1st, or Sunday). `CalendarScreenModel.kt:182-185`: in 3-day, only from row 0 of the first column, and the cursor starts on the current time (`:148-150`).
  - `CalendarScreenModel.kt:76`: from View mode it is five more stops back to the page switcher.
  - `CalendarScreen.kt:713-721` with `MainActivity.kt:740`: a click on a day calls `setCalendarViewMode(mode)` with the default `persist = true`.
- How sure: high on the focus start and the counts. Medium on how often the stray second click happens.
- Fix idea: Start `headerFocus` on `PAGE_SWITCHER` each time the calendar page comes to the front, as the tasks page does.

## risk-encoder-7: The day planner's error and partial-success cards have no rows to choose from
- Failure case: If creating the plan's events fails for every block, he sees "Planning error … Click to try again" with no Cancel. The click throws the plan away and opens the microphone to start over, and turning does nothing. If only some blocks fail, he sees "Retry failed" and "Dismiss" buttons with no focus mark, and any single turn of the knob dismisses the card and discards the failed blocks.
- Where: `ui/screens/TaskWallScreen.kt:1066-1082`, `ui/screens/CalendarScreen.kt:468-474`, `:485`, `ui/components/DayOrganizerOverlay.kt:439-521`, `:704-749`, `viewmodel/TaskWallViewModel.kt:1322-1325`
- Promise broken: E5, E8, E6
- Trace:
  - `TaskWallScreen.kt:1076-1082` and `CalendarScreen.kt:472-474`: in `Error`, a click calls `onRetryDayOrganizer()` when `canRetry`; only Escape or Back cancels. Rotation is ignored.
  - `TaskWallViewModel.kt:1322-1325`: `retryDayOrganizer()` is `cancelDayOrganizer()` (which clears the plan, `DayOrganizerCoordinator.kt:311-335`) followed by `startDayOrganizer()`, which starts listening (`:1217`).
  - `DayOrganizerCoordinator.kt:238-242`: "Failed to create any events" is raised with `canRetry = true`, so this is the path after a failed Accept.
  - `TaskWallScreen.kt:1066-1074` and `CalendarScreen.kt:485`: in `PartialSuccess`, any rotation calls `onCancelDayOrganizer()`. On the calendar page only clockwise does it; counter-clockwise does nothing (`CalendarScreen.kt:489-498`).
  - `DayOrganizerOverlay.kt:483-519`: the two buttons are drawn the same whatever the encoder does.
- How sure: high on the handlers. I did not trace what an empty voice capture does after the forced retry, so the exact number of clicks to get out is not checked.
- Fix idea: Give both cards two real focus rows (Retry and Dismiss), as the voice error card already has, and make the retry after a failed Accept re-send the same blocks.

## risk-encoder-8: Clicks handled outside the click detector have no guard against a double press
- Failure case: If he double-presses Confirm on the schedule sheet, two identical calendar events are created instead of one. If he double-presses "Sign out" in Settings, the wall signs out at once, although that row is meant to ask for a deliberate second click.
- Where: `ui/components/PromotionSheet.kt:129-136`, `viewmodel/TaskWallViewModel.kt:1612-1631`, `ui/components/SettingsPanel.kt:264-272`, `:357-365`
- Promise broken: E4 (the tail of a click already used is swallowed)
- Trace:
  - `PromotionSheet.kt:129-131`: every Enter key-down on row 3 calls `onConfirm()`. There is no call to `EncoderClickDetector` here.
  - `TaskWallViewModel.kt:1613`: `confirmPromotion` reads the draft and starts a network call; the draft is cleared only in `onSuccess` (`:1646`). Nothing blocks a second call while the first is in flight, so the second press runs `createEvent` again.
  - `SettingsPanel.kt:264-272`: the first click sets `signOutConfirmPending`, and any click in the next 3 s signs out (`:192-197`). The two halves of a double-click, 350 ms apart at most, satisfy that.
  - On this wall a double-click is an everyday gesture (it opens the context menu), so a double press is not rare.
- How sure: high on the code. Medium on the duplicate event, because it depends on the second press landing before the first network call returns.
- Fix idea: Ignore Confirm while a create is in flight, and make the Settings and sheet handlers ignore a click that arrives within `DOUBLE_CLICK_WINDOW_MS` of the one before.

## risk-encoder-9: On the tasks page only the first detent of a waking turn is swallowed
- Failure case: If the wall is dimmed and he turns the knob three clicks to wake it while on the tasks page, focus moves two rows. On the calendar page the same turn moves nothing.
- Where: `ui/screens/TaskWallScreen.kt:949-957`, `MainActivity.kt:674-684`
- Promise broken: E9 ("the rest of that gesture is swallowed")
- Trace:
  - `TaskWallScreen.kt:952`: a waking turn calls `clickDetector.cancelArmed()`, which sets no guard. A waking click calls `onClickConsumed`, which does.
  - `:969`: the guard test is `isClickDown && isGuarded`, so it never covers a turn.
  - `MainActivity.kt:679-684`: the calendar wrapper sets a 400 ms guard that swallows every key-down, turns included.
- How sure: high. The effect is small because a turn only moves focus.
- Fix idea: Use the calendar's rule on both pages: after a wake, swallow every key-down for the guard window.

## risk-encoder-10: A long voice draft cannot be scrolled with the encoder
- Failure case: If he dictates more tasks than fit on the draft card (a grocery list on the 600 dp tall landscape screen), the lower ones are below the fold. Turning only moves between New list, Confirm and Cancel, so he confirms tasks he cannot read.
- Where: `ui/screens/TaskWallVoiceOverlay.kt:175-179`, `ui/screens/CalendarScreenOverlays.kt:344-348`, `ui/screens/TaskWallScreen.kt:1089-1115`
- Promise broken: E5 ("its lists scroll to follow focus")
- Trace:
  - The draft tasks sit in a `verticalScroll(rememberScrollState())` column whose state is created inside the overlay.
  - `TaskWallScreen.kt:1092-1103` and `CalendarScreen.kt:391-397`: rotation only changes `voicePreviewFocus`. Nothing scrolls that column.
- How sure: medium. I did not measure how many tasks fit before it overflows.
- Fix idea: Hoist the scroll state as the task detail overlay does, and scroll it when a turn would otherwise stop at the first or last row.

## risk-encoder-11: Things only touch can do on the wall
- Failure case: If a sync has failed and he wants to try again now, the encoder has no way to do it: "Sync now" is the clock header's tap target and a pill on the empty state. He waits for the next timed sync instead.
- Where: `ui/components/ClockHeader.kt:182-186`, `ui/screens/TaskWallChrome.kt:339`
- Promise broken: E1 (design-philosophy: "all core actions must be reachable via sequential focus + click")
- Trace, with the other touch-only items I found:
  - Manual sync: `ClockHeader.kt:182-186`, `TaskWallChrome.kt:339`. No encoder stop calls `onRefresh`.
  - Jump from a scheduled task to its slot on the calendar: `TaskWallFolderSection.kt:312-314`, `:332-334` (`onOpenScheduledSlot` is a tap target only).
  - Collapse an open folder: `TaskWallScreen.kt:1594-1604` (tap only; the encoder can only open one).
  - Dismiss the calendar error line: `CalendarScreen.kt:868`.
  - Pick a time range by long-press and drag: `Calendar3DayView.kt:371`. The encoder's route is the schedule sheet's Duration row.
  - Choose which calendar is shown: `CalendarScreenHeader.kt:117-118` says so in a comment; `onSelectCalendar` is never called from the wall.
  - Type the Claude key, weather key and city: `SettingsPanel.kt:308`, `:310`. The panel says this on screen (`:650`), so I count it as known.
- How sure: high for each line. Which of these matter is his call; manual sync is the one I would add.
- Fix idea: Add "Sync now" as a row in Settings.

## Checked and fine
- E2: the window is 350 ms and a second click inside it opens the menu (`ui/screens/TaskWallFocusModel.kt:71`, `:114-118`; `TaskWallScreen.kt:1345-1349`).
- E3: a single click on a task waits for the window and fires only if still armed, the wall is awake and no overlay opened (`TaskWallScreen.kt:1351-1365`); a turn drops it (`:1336`, `:1339`).
- E4 on the tasks page: every task click goes through `onTaskClick` (`TaskWallScreen.kt:1341-1370`); wake, undo, overlay and non-task clicks call `onClickConsumed` (`:952`, `:980`, `:989`, `:1377`); guarded clicks are dropped (`:969-974`). No encoder path completes a task without the detector. Touch paths call `onTaskToggle` directly (`:1605-1619`), which is right for touch. The gap is risk-encoder-8.
- E5, context menu: Close row and Back row (`TaskWallScreen.kt:360-366`), handler (`:1148-1177`), scrolls to focus (`ui/components/TaskContextMenu.kt:79-84`). Opens on "View details", not on a destructive row (`:1348`).
- E5, task detail: click closes, rotation scrolls notes, Close is always marked (`TaskWallScreen.kt:1244-1272`, `ui/components/TaskDetailOverlay.kt:196-213`).
- E5, search: Voice, five filters, Clear all, Done; a stale index lands on Done (`TaskWallScreen.kt:1276-1320`, `ui/components/SearchFilterOverlay.kt:59-77`, `:103-106`).
- E5, recurrence picker: Cancel on the quick screen, Back on the custom screen (`ui/components/RecurrencePickerOverlay.kt:161-197`).
- E5, day planner question and plan: three rows with Cancel; plan rows then Accept, Adjust, Cancel; the list scrolls to the focused block (`TaskWallScreen.kt:1004-1065`, `CalendarScreen.kt:444-499`, `ui/components/DayOrganizerOverlay.kt:247-259`). A click while the answer is being heard only stops listening (`TaskWallScreen.kt:995-998`, `CalendarScreen.kt:384-388`).
- E5, voice draft and error: New list, Confirm, Cancel reachable on both pages; Retry and Dismiss on the error card (`TaskWallScreen.kt:1089-1136`, `CalendarScreen.kt:389-432`, `ui/screens/TaskWallVoiceOverlay.kt:474-483`).
- E5, settings: every row reachable, Close row last, panel scrolls to the focused row, and a turn takes focus back from a text field and hides the keyboard (`ui/components/SettingsPanel.kt:175-183`, `:328-334`, `:344-368`, `:637-647`).
- E5, calendar task picker: Close row always last and the list follows focus (`CalendarScreen.kt:515-613`, `ui/components/TaskPickerOverlay.kt:80`, `:86-90`).
- E5, mode selector: three stops, click acts (`ui/screens/ModeSelectorScreen.kt:96-117`).
- E6: rotation changes a value only in the settings hour rows' adjust mode (`SettingsPanel.kt:318-326`), the recurrence field rows (`RecurrencePickerOverlay.kt:166-171`) and reorder (`TaskWallScreen.kt:1179-1204`). The schedule sheet's adjust mode is a fourth such mode, entered by a click, that the doc does not list (`PromotionSheet.kt:104-123`): the doc is out of date there. The real break is PartialSuccess (risk-encoder-7).
- E7, order only: tasks page is switcher, Voice, Search, Settings, folders and tasks (`TaskWallFocusModel.kt:191-215`, `TaskWallScreen.kt:656-736`); calendar is switcher, Voice, Settings, Previous, Next, View mode, grid (`ui/screens/CalendarScreenModel.kt:76-94`). Direction is risk-encoder-2.
- E9, click on both pages: tasks page swallows the waking key-down, its key-up and a second click in the window (`TaskWallScreen.kt:949-961`, `:969-974`); calendar does the same for any key (`MainActivity.kt:670-693`) and only while the veil is the target state (`:850`, `ui/screens/TaskWallAmbient.kt:123-130`).
- E9, overlays hold the wall awake: tasks page (`TaskWallScreen.kt:586-587`, `:638-640`), calendar page (`CalendarScreen.kt:347-348`), voice, planner and schedule sheet (`MainActivity.kt:449-452`); the light sensor honours it too (`TaskWallAmbient.kt:257`).
- E10: one idle state above the pager; calendar keys, calendar touches and page changes restart it (`MainActivity.kt:442`, `:481-483`, `:683`, `:700`).
- K2: the view mode is changed only by `changeViewMode`, called from click paths (`CalendarScreen.kt:253-265`, `:676-678`, `:713-721`, `:894-912`). Rotation paths (`:700-712`, `:733-742`) and page entry (`MainActivity.kt:808-815`) change only the date. Plan Day passes `persist = false` (`MainActivity.kt:622`).
- Input ignored with a timeout: day planner Processing ends at 60 s (`capture/DayOrganizerCoordinator.kt:132`, `:428`). Voice Processing ignores input on both pages (`TaskWallScreen.kt:1137-1139`); I relied on promise V5 for its 60 s limit and did not re-check it.
- No Material `AlertDialog`, `DropdownMenu`, `ModalBottomSheet` or `TextEntryDialog` is used on the wall. They appear only in `Shared.kt` and the `Phone*` files.
- No wall feature needs a hold or long-press. `onLongClick` on a task (`ui/components/TaskItem.kt:363-368`) is a touch shortcut for the menu the encoder opens by double-click. Every `Key.Escape, Key.Back` branch sits beside an encoder row that does the same thing, except the day planner Error card (risk-encoder-7) and reorder (see Hunches).

## Hunches
- Sign-in, the Google account chooser, the calendar consent screen and Android's microphone permission dialog are system screens. With only LEFT, RIGHT and ENTER I doubt a vertical account list can be walked, and `SignInScreen.kt` has no key handler or focus request of its own. If the wall is ever signed out, it likely needs a finger.
- If Settings is open on the tasks page and the panel loses Compose focus (a system dialog comes and goes), keys would fall to `TaskWallScreen.kt:1323-1329`, which swallows everything but Escape. The calendar page has a click-to-close fallback (`CalendarScreen.kt:504-509`); the tasks page does not.
- Reorder mode has no way to cancel from the encoder (`TaskWallScreen.kt:1195-1197` is Escape only). He can turn the task back to where it was and click.
- The tier flips to QUIET at once but the fade takes 1 s (`TaskWallScreen.kt:889-899`), so a click in that second is swallowed while the screen still looks lit.
- While the calendar shows its first-load spinner, focus is in a grid that is not drawn, and a click still drills the view and saves it (`CalendarScreen.kt:854-858`, `:713-721`).
- The planner's Confirming state ignores input and has no timeout of its own (`DayOrganizerCoordinator.kt:211-231`); it relies on each calendar call's network timeout.
- Listening can be stopped but not cancelled; cancelling means stop, wait for the parse, then Cancel on the draft.
- Outside my lens, for the lead: the search filters appear to do nothing to the list. `filteredTasks` is passed in (`MainActivity.kt:637`) and never read (`TaskWallScreen.kt:223` is its only mention); the list is built from the unfiltered `taskLists` (`:402`). Only the chip row changes.
- Outside my lens, for the lead: "Schedule task" without calendar access sets `calendarError` (`TaskWallViewModel.kt:1535-1540`), which only the calendar page shows, so on the tasks page the click appears to do nothing. The message text also says "press Enter".
