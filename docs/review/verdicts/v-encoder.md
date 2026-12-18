# v-encoder verdicts

Second review of `findings/risk-encoder.md` (11 findings) and `findings/risk-colour.md` (13 findings). Read-only; nothing was built or run, and nothing was tried on the tablet. Paths are under `app/src/main/java/com/example/todowallapp/` unless they start with another folder.

Where key events enter: there is no `onKeyDown` or `dispatchKeyEvent` in `MainActivity`. Keys reach whichever composable holds Compose focus. The firmware sends `KEY_RIGHT_ARROW` for clockwise, `KEY_LEFT_ARROW` for counter-clockwise and `KEY_RETURN` for a click (`Arduino/Encoder/Encoder.ino:86`, `:91`, `:97`). That matches what the first reviewer wrote.

---

# Encoder findings

## risk-encoder-1: The schedule sheet has no way out except Confirm, and its start time only moves later
- Verdict: CONFIRMED
- Matters: medium
- Why: `ui/components/PromotionSheet.kt:101-139` handles only turns and Enter. Enter on row 3 calls `onConfirm`, and on rows 0 to 2 it toggles adjust mode (`:129-136`). `onDismiss` is wired only to the scrim click (`:88`) and the "Close" text's `clickable` (`:164`). No `BackHandler` covers the sheet (the only ones are in `TaskWallScreen.kt:926-929`, `CalendarScreen.kt:1067` and `PhoneRoot.kt`). Counter-clockwise in adjust mode calls the same callbacks as clockwise (`:116-123`), and `MainActivity.kt:908-910` hard-codes `forward = true` and `+15`. `TaskWallViewModel.kt:1586` does a plain `plusMinutes`, so Start time cannot go back. Duration and Calendar do cycle, so turning the same way eventually returns to where he was, but Start time takes 96 steps.
- Note: the sheet holds the wall awake (`MainActivity.kt:452`), so no timeout rescues him either.

## risk-encoder-2: The same turn moves focus down on some surfaces and up on others
- Verdict: CONFIRMED
- Matters: medium
- Why: I read each handler. On the tasks page, RIGHT (clockwise) calls `navigateUp()` and LEFT calls `navigateDown()` (`ui/screens/TaskWallScreen.kt:1335-1340`; `navigateUp` at `:656` starts with "if view switcher focused, return"). The context menu does the same (`:1152-1160`), and so does the calendar task picker (`ui/screens/CalendarScreen.kt:518`, `:537`). Settings (`ui/components/SettingsPanel.kt:347-356`), the schedule sheet (`PromotionSheet.kt:104-116`), the mode selector (`ui/screens/ModeSelectorScreen.kt:99-106`), the day planner (`TaskWallScreen.kt:1010-1017`, `:1036-1045`) and the calendar grid (`CalendarScreen.kt:648-649`) treat RIGHT as forward or down. The two groups really disagree.
- Not settled: which group is the odd one out. The doc (`docs/claude/design-philosophy.md:70` and `docs/FEATURES.md:406-407`) says clockwise is down, and on the main tasks page the code does the opposite. I cannot tell from the code whether the knob is wired so that this feels right at the wall. Turning the knob on the tasks page and then in Settings would settle it in about ten seconds.
- Side effect worth knowing: E7 says counter-clockwise at the view switcher stays put. On the tasks page the code stays put on RIGHT (clockwise), not LEFT. The promise holds only on the calendar page.

## risk-encoder-3: For 5 seconds after completing a task, the next click undoes it instead of doing what he clicked
- Verdict: CONFIRMED
- Matters: medium
- Why: `ui/screens/TaskWallScreen.kt:975-984`: while `undoVisible` is true and no overlay is open, any click key-down calls `onUndo()` and returns before the focused row is looked at. `undoVisible` is `undoState != null` (`MainActivity.kt:584`), set by `completeTask` straight away (`viewmodel/TaskWallViewModel.kt:731`, `:813-820`, 5 s). A turn does not clear it (`TaskWallScreen.kt:1335-1340`), so moving to the next task and clicking inside 5 s un-completes the first. That also means two tasks cannot be completed in a row inside 5 seconds. The comment at `:975-977` shows the intercept is deliberate (it was moved to key-down on purpose), so this is a design choice with a cost, not a slip.
- Only claim I could not check: that the toast never says "next click undoes". I did not open `UndoToast.kt`.

## risk-encoder-4: The day plan's undo cannot be used from the encoder, and on the calendar page it is never shown
- Verdict: CONFIRMED
- Matters: medium
- Why: `planUndoState` is passed only to `TaskWallScreen` (`MainActivity.kt:651-653`) and drawn only there (`ui/screens/TaskWallScreen.kt:1797-1803`). `CalendarScreen` has no plan-undo parameter at all (I searched its signature and the whole tree for `planUndo` and `undoPlanAcceptance`; the only other hits are the phone's own). Plan my day from Settings always scrolls to the calendar page first (`MainActivity.kt:617-624`), so that route never shows the toast. The undo window is set at `TaskWallViewModel.kt:1234-1243`. On the tasks page the click intercept tests `undoVisible` only (`TaskWallScreen.kt:978`), so a click while the plan toast shows goes to the focused row.
- The calendar events a plan creates can still be removed by touch or from the event menu later, so nothing is lost for good. Undo of the whole plan within 8 s is what is out of reach.

## risk-encoder-5: A scheduled block on the calendar cannot be opened with the encoder
- Verdict: CONFIRMED
- Matters: medium
- Why: In the 3-day grid an encoder click does something only when `slot.events.isEmpty()` (`ui/screens/CalendarScreen.kt:743-748`, no else branch). The event menu opens only from `onEventActivated` (`:938-946`), which is called only from the card's `clickable` (`ui/components/Calendar3DayView.kt:798`). Month and Week have no event click at all.
- Corrected failure case: the "he cannot open an ordinary event either" part is slightly off. By touch, an ordinary event only gets highlighted (`:944`, `selectedEventId`), so there is no menu for it on any input. The real gap is the menu for scheduled tasks (Complete, Reschedule, Remove from calendar).

## risk-encoder-6: The calendar page opens with focus deep in the grid, so getting back to Tasks takes many turns
- Verdict: CONFIRMED
- Matters: medium
- Why: `headerFocus` starts as null (`ui/screens/CalendarScreen.kt:201`). The pager composes only the page in front (`HorizontalPager` with default settings, `MainActivity.kt:533-538`), so it is rebuilt as null on every visit, and the date is reset to today on each visit (`:808-815`). Counter-clockwise leaves the grid only from the first drawn day (`CalendarScreen.kt:703-708`, `ui/screens/CalendarScreenModel.kt:182-185`), so on the 31st in Month view it is 30 turns, then five more header stops back to the switcher (`CalendarScreenModel.kt:76`). A click in the grid on a day drills Month into Week and saves it (`CalendarScreen.kt:713-721`; `MainActivity.kt:740` uses the default `persist = true`). The tasks page starts on the switcher (`TaskWallScreen.kt:646-654`), so the pages differ. The stray-click part depends on what he does next, which is why I only call that part likely, not certain.

## risk-encoder-7: The day planner's error and partial-success cards have no rows to choose from
- Verdict: CONFIRMED, NARROWER
- Matters: medium
- Why: All the handler claims hold. Error with `canRetry`: click calls `onRetryDayOrganizer` and turning does nothing (`ui/screens/TaskWallScreen.kt:1076-1082`, `ui/screens/CalendarScreen.kt:472-474`); only Escape or Back cancels, which the encoder cannot send. `retryDayOrganizer()` is cancel then start (`viewmodel/TaskWallViewModel.kt:1322-1325`), so a failed Accept ("Failed to create any events", `capture/DayOrganizerCoordinator.kt:238-242`) throws the plan away and opens the microphone. `canRetry = true` also covers "couldn't hear anything", timeouts and Claude errors (`:379`, `:457`, `:465`). PartialSuccess: any turn on the tasks page dismisses (`TaskWallScreen.kt:1066-1074`); on the calendar page only clockwise dismisses and counter-clockwise does nothing (`CalendarScreen.kt:485-498`). The two buttons draw no focus state (`ui/components/DayOrganizerOverlay.kt:483-519`), though a click does retry and a turn does dismiss.
- Corrected failure case: he is not trapped. After the forced retry, the planner is back at Idle (`cancel()` runs first) and the microphone is the ordinary voice overlay, which has Cancel and Dismiss rows he can reach with turn and click. So the cost is a few extra clicks, plus losing the plan after a failed Accept, not an unescapable card. I did not run the empty-capture path, so the exact number of clicks is unchecked.

## risk-encoder-8: Clicks handled outside the click detector have no guard against a double press
- Verdict: CONFIRMED
- Matters: medium for the sheet, low for sign out
- Why: `PromotionSheet.kt:129-131` calls `onConfirm()` on every Enter key-down on row 3 with no detector. `confirmPromotion` (`viewmodel/TaskWallViewModel.kt:1612-1631`) reads the draft, sets `isCalendarLoading`, and starts a network call; the draft is cleared only on completion (`:1646`, `:1663`). Nothing stops a second call, so a quick second press before the first returns calls `createEvent` again. Sign out and Switch mode in Settings arm on the first click and act on any second click within 3 s (`ui/components/SettingsPanel.kt:185-200`, `:255-275`), so two quick clicks run it at once. The sign-out confirm is a deliberate "click twice" design; the finding's point is that a fast double press defeats the pause, which is true.
- Not settled: whether a second press lands before the first create returns. That depends on network speed.

## risk-encoder-9: On the tasks page only the first detent of a waking turn is swallowed
- Verdict: CONFIRMED
- Matters: low
- Why: `ui/screens/TaskWallScreen.kt:949-957`: a dimmed-wall turn calls `clickDetector.cancelArmed()` (no guard), sets `swallowNextKeyUp`, and wakes. `AmbientTierState.reset` sets the tier immediately (`ui/screens/TaskWallAmbient.kt:162-165`), so the next detents read ACTIVE and move focus. The calendar wrapper by contrast swallows every key-down for the guard window (`MainActivity.kt:674-684`, `WallIdleRules.keyDown` at `TaskWallAmbient.kt:126-129`). The difference is real; the effect is only a few rows of focus movement.

## risk-encoder-10: A long voice draft cannot be scrolled with the encoder
- Verdict: CONFIRMED
- Matters: low
- Why: The task list is a `weight(1f, fill = false)` column with `verticalScroll(rememberScrollState())` created inside the overlay (`ui/screens/TaskWallVoiceOverlay.kt:175-179`, `ui/screens/CalendarScreenOverlays.kt:344-348`); the comment at `CalendarScreenOverlays.kt:343` says it scrolls so Confirm and Cancel stay on screen. Nothing outside holds that state, and a turn only changes `voicePreviewFocus` (`TaskWallScreen.kt:1089-1103`). Touch scroll works; the encoder cannot. How many tasks overflow on the 600 dp screen I did not measure. It is low because he dictated the tasks himself, so what he cannot read is what the speech recogniser may have mis-heard.

## risk-encoder-11: Things only touch can do on the wall
- Verdict: CONFIRMED
- Matters: low
- Why: `onRefresh` is used only at `ui/screens/TaskWallScreen.kt:1447` (the clock tile's tap, `ui/components/ClockHeader.kt:182-186`) and `:1555`, `:1557` (loading and empty-state buttons); no focus stop calls it. A timed sync runs every 5 minutes anyway, so the loss is a wait, not lost data. I did not check the other touch-only items one by one. One of them is probably not a gap: an encoder click on a folder header only expands it (`TaskWallScreen.kt:765-770`), but focus moving to another folder already closes this one (`:554-562`), so "collapse" is covered by design.

---

# Colour findings

Contrast numbers below are mine, worked from the hex values in `ui/theme/Color.kt` with the WCAG formula.

## RISK-COLOUR-1: Coral is on screen in three or four unrelated places on both wall pages at all times
- Verdict: CONFIRMED
- Matters: medium
- Why: `ui/components/ViewSwitcherPill.kt:67-73` fills the selected option with `accentPrimary` at 16 or 20% and never looks at focus. `ui/components/PageIndicator.kt:71` draws the selected dot in solid `accentPrimary`. `ui/screens/TaskWallChrome.kt:79-94` makes the syncing pill coral for fill, border, dot and bold text. `ui/components/TaskItem.kt:425` and `:434` give high and medium priority a coral pip, and `:652-657` gives every scheduled task a coral badge (not in ambient mode). Doc check: nothing allows "selected" or structural use of `accentPrimary`. `CLAUDE.md` says coral is used only for the focus glow and the one main action. `design-philosophy.md:37` says "If a screen has coral in two unrelated places, one of them is wrong", and `:86` says coral marks only the focused element and the main action. The only structural coral the docs allow is `accentWarm` (decision 8), which is a different token. The code itself says so elsewhere: `TaskWallFolderSection.kt:175-176` has "Weight, not coral, marks the open folder. Coral is for focus only", and a coral folder chip was removed for repeating the chevron.
- Code or doc out of date: the code. The rule is stated three times and the owner has already removed coral from folders once; these were missed. The "Add task" pill is the main action and is fine. I did not check the claims about the empty-state check icon or the event menu border.

## RISK-COLOUR-2: The Week view focus glow is drawn with a call that does nothing on the Android 6 tablet
- Verdict: NOT PROVEN
- Matters: medium
- Why: The call is there: `ui/components/CalendarWeekView.kt:156-176` uses `Paint.setShadowLayer` on a native paint and `drawRoundRect`, and `ui/components/SharedTaskPrimitives.kt:59-62` says that route needs API 28 and was replaced by stacked rings for the tablet. Week never moved over. What I cannot settle from the code is what a hardware-accelerated canvas on API 23 does with it (my belief is that it draws the fill without the blur, but that is from memory and I did not check it this session). One correction: the card behind the glow is not "mostly opaque"; it is `surfaceExpanded` at 50% or `surfaceCard` at 70% (`:147-151`), so the paint's 25% coral fill shows through as a faint tint.
- What would settle it: look at a focused day in Week view on the Yoga Tab, in dark theme. If it shows only a thin edge and a tint, the finding stands.

## RISK-COLOUR-3: In light theme the listening waveform is nearly invisible on the voice scrim
- Verdict: CONFIRMED
- Matters: medium
- Why: The scrim is black at 75% in both themes (`ui/theme/Color.kt:82`), so over the light page `#F4EEEB` it works out to about `#3D3C3B`. The waveform draws everything in `colors.accentPrimary` (`ui/components/WaveformVisualizer.kt:42`, `:117`, `:128-129`, `:140`, `:149`), which in light theme is `#B83E25`. I recomputed contrast of that coral over that grey at each alpha the code uses: 1.02 at 4%, 1.05 at 10%, 1.21 at 35%, 1.56 at 70%, 1.98 at full. So the rings are about 1.05 to 1.15 and the loudest dot is about 1.5, as the finding says. The spinners are solid `accentPrimary` (`ui/screens/TaskWallVoiceOverlay.kt:135`, same pattern in `CalendarScreenOverlays.kt:306` and `DayOrganizerOverlay.kt:166`) at about 1.98:1. The word "Listening" is in `onScrim` at 9.3:1, so he still knows the state; only the live response is lost.
- Doc check: C4 asks for scrim-safe tokens for text only; the doc is silent on shapes, so the code is not breaking a written rule, but it is breaking the reason behind it ("the scrim is the same in both themes").

## RISK-COLOUR-4: Wall overlays use Material's red and pink "error" colours, which sit beside coral, instead of the wall's danger colour
- Verdict: CONFIRMED
- Matters: medium
- Why: `ui/components/TaskContextMenu.kt:158` and `ui/screens/TaskWallVoiceOverlay.kt:323` and `ui/components/DayOrganizerOverlay.kt:726` use `MaterialTheme.colorScheme.error`. In the scheme, light error is `#B3261E` (hue about 3 degrees) and dark is `#FFB4A9` (about 8 degrees), against coral `#B83E25` (about 10) and `#FF8A6F` (about 11) (`ui/theme/Theme.kt:43`, `:82`). `Danger` exists for this and the comment at `ui/theme/Color.kt:90-97` records the same near-coral problem seen on the tablet. I confirmed the `danger` use in Settings only by the first reviewer's lines, not by opening them.
- Code or doc out of date: the code. The danger colour's own comment states the purpose, and C5 says the wall reads `WallColors`.

## RISK-COLOUR-5: A completed task jumps to the Completed section in one frame, with no drift and no settle
- Verdict: CONFIRMED, NARROWER
- Matters: medium
- Why: There is no `animateItem`, placement animation or `key(...)` anywhere in the app (I searched; the only `animateContentSize` is in the day planner). `ui/screens/TaskWallFolderSection.kt:228-273` is a plain column of `forEach` rows, and `completeTask` updates the list immediately (`viewmodel/TaskWallViewModel.kt:737`), re-sorted by `TaskListOps.kt:82`. So the ~300 ms drift in decision 1 is not built.
- Corrected failure case: the ripple and tick fade are not always missing. The newest completed task is sorted first (`ui/screens/TaskWallFocusModel.kt:169`, `sortedByDescending { completedAt }`, shown up to five). Rows are matched by position, so the existing first completed slot just changes its text and plays nothing, but when a folder has fewer than five completed tasks a brand-new row appears at the end and its `LaunchedEffect(task.isCompleted)` (`ui/components/TaskItem.kt:313-319`) does fire, on the wrong card. So what he sees is a snap plus an odd ripple in some cases, not a clean absence.
- Code or doc out of date: the code. Decision 1 is marked binding.

## RISK-COLOUR-6: A dark room never puts the wall into true-black sleep outside the schedule
- Verdict: CONFIRMED
- Matters: medium
- Why: `ui/screens/TaskWallAmbient.kt:41-43` returns SLEEP only when `inSleepSchedule`, otherwise QUIET; both the sensor path (`:240-267`) and the idle timer use that. The sensor listener returns early when the tier is not ACTIVE (`:251`), and needs 30 s of no input, which is what the idle timer already needs. So darkness changes nothing the idle timer does not. A unit test pins this: `TaskWallAmbientTest.kt:28-37` ("dark and idle for 30 seconds outside the schedule goes quiet"). Decision 9 and D9 say sleep triggers on "schedule or ambient light", and it calls the bedroom case essential.
- Code or doc out of date: unclear, and the owner should decide. The test shows someone chose QUIET for darkness on purpose, which suggests the sensor was kept but never given the job the doc describes. The doc's "via the device camera" is stale on its own (the code reads `Sensor.TYPE_LIGHT`); that part is DOC ONLY. Whether the Yoga Tab 3 has a working light sensor at all I did not check.

## RISK-COLOUR-7: On the phone, proposed day-plan blocks are coral blush, not sage
- Verdict: CONFIRMED
- Matters: low
- Why: `ui/components/PhoneDayPlanSheet.kt:333-336` uses `cs.primaryContainer` and `cs.onPrimaryContainer` for proposed blocks. The scheme values are `#FFE2D9` (light) and `#4A2118` (dark), both coral-family fills (`ui/theme/Theme.kt:22-23`, `:61-62`). The Accept button is the scheme's coral primary (`PhoneDayPlanSheet.kt:199-204`). C6 says sage marks day-plan blocks; C5's two phone exceptions (urgency and list dots) do not include plan blocks, and the Material scheme has no sage role. The two rules cannot both be met without adding a third `WallColors` read.
- Code or doc out of date: the doc is the incomplete one, because the phone sheet was added after the exception list was written, but I would still follow C6 and add sage as an allowed read, since the reason ("coral for a proposal reads as an alert next to the main action") applies on the phone too.

## RISK-COLOUR-8: The focus edge is not the "2 dp coral edge" everywhere the doc says it is
- Verdict: CONFIRMED
- Matters: low
- Why: `ui/components/TaskItem.kt:293` and `:372-376` use `borderFocused` (coral at 20%, `ui/theme/WallColors.kt:64`) at 1 dp in dark theme and `accentPrimary` at 2 dp only in light theme, with a comment that dark keeps 1 dp on purpose. Folder headers use the 20% edge at 1 dp in both themes (`ui/screens/TaskWallFolderSection.kt:116`, `:167`). Month cells use a full coral edge at 1.5 dp (`ui/components/CalendarMonthView.kt:250`, `:267`). Header pills do get the full 2 dp edge (`ui/components/SharedTaskPrimitives.kt:109-120`). `design-philosophy.md:86` says the same 2 dp edge on cards, buttons and switchers.
- Code or doc out of date: split. For dark task cards the doc is out of date (decision 2 itself says the glow is the point and "NOT a border highlight"). For folder headers and Month cells it reads like leftovers in the code.

## RISK-COLOUR-9: Month view draws every scheduled task's title in the light coral
- Verdict: CONFIRMED
- Matters: low
- Why: `ui/components/CalendarMonthView.kt:352` sets the title to `colors.accentWarm` for `isPromotedTask`. The comment at `:484-485` in the same file says coral and the light coral `accentWarm` are kept for encoder focus. In light theme `accentWarm` is `#8A2C19`, close to the deep coral. C3 allows `accentWarm` for completed states and structure; a scheduled-task title is neither. The code is out of step with its own comment.

## RISK-COLOUR-10: A collapsed folder shows no faded first task
- Verdict: CONFIRMED
- Matters: medium
- Why: `ui/screens/TaskWallFolderSection.kt:153-227` draws the header (title, count, chevron), a 2 dp progress bar and then only `AnimatedVisibility(visible = isExpanded)`. Nothing renders a preview. Decision 4, `docs/FEATURES.md:20` and promise D4 all say collapsed shows the first task faded. The March feature review (`docs/feature-review-2026-03-14.md:171`, `:356`) already listed it as missing, and it still is.
- Code or doc out of date: the code.

## RISK-COLOUR-11: The clock header is about 82 dp tall, not under 48 dp
- Verdict: CONFIRMED
- Matters: low
- Why: `ui/components/ClockHeader.kt:144-147` puts 12 dp above and below the row, and the tile (`:247`) adds another 12 dp top and bottom. The tile content is the larger of the clock line (`headlineMedium` 24 sp, line height 32 sp in `WallTypography`) and the date column (`labelMedium` 18 plus `labelSmall` 16, about 34). That is 34 + 24 + 24 = about 82 dp on a wall wider than 720 dp. I checked line heights in `ui/theme/Type.kt`; I did not measure on screen. Decision 7 asks for `bodyMedium` or `labelLarge` and under about 48 dp.
- Code or doc out of date: probably the doc for the type size (the wall is meant to use larger type and the tile was deliberately designed with tabular figures and a rim), but the 24 dp of outer padding has no stated reason.

## RISK-COLOUR-12: The first-use "plan your day" hint is too faint to read
- Verdict: CONFIRMED, NARROWER
- Matters: low
- Why: `ui/screens/CalendarScreenHeader.kt:280-297` draws `textMuted` at 50% in 11 to 12 sp type. I recomputed: light `#8F837E` at 50% over `#F4EEEB` is 1.69:1, and dark `#9A8C86` at 50% over `#15110F` is 2.34:1, both as the finding says. Narrower: the hint is dismissed on the first encoder input, not only after 8 s (`ui/screens/CalendarScreen.kt:377-378` calls `onDismissPlanDayHint` on any key), and the same dismissal runs when he starts the planner (`:190`). So it is often on screen for less than 8 s.

## RISK-COLOUR-13: The docs ask for two things that cannot both be true on completion timing
- Verdict: DOC ONLY
- Matters: low
- Why: `design-philosophy.md:71` says a single click on a task acts only after the double-click window, and `:95` says haptic, visual and click land simultaneously with "any delay" breaking it. Both are in the same file. In the code, a task click is armed and `selectCurrent()` runs after `delay(DOUBLE_CLICK_WINDOW_MS)` (`ui/screens/TaskWallScreen.kt:1351-1364`), and `selectCurrent()` fires the haptic and the toggle together (`:766-777`). So haptic and visual do land together, 350 ms after the click.
- Code or doc out of date: the doc line at `:95`. The code is right to follow the double-click rule.

---

## Found while checking

- The plan-undo toast gap on the tasks page reads `planUndoState != null && undoVisible` (`ui/screens/TaskWallScreen.kt:1806`), so the spacer only shows when both toasts are up. This looks intended and is not a bug; I mention it only because it confirms that the plan toast and the task toast are two separate things, and the encoder undo intercept (`:978`) knows only about one of them.
