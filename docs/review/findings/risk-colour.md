# risk-colour findings

Scope: colour, theme, type and motion rules (promises C1 to C10, D1 to D10, M4). Read-only review of the code as it stands on 13 Dec 2026. Nothing was built or run, so every finding is from reading the code. Paths are relative to `app/src/main/java/com/example/todowallapp/`.

## RISK-COLOUR-1: Coral is on screen in three or four unrelated places on both wall pages at all times
- Failure case: If the owner looks at the tasks page with focus on a task card, he sees coral on the focused card, on the "Tasks" half of the page switcher, and on the page dot at the bottom, instead of on the focused card alone. In dark theme the page dot is solid coral at full strength while the focused card's edge is coral at 20%, so the brightest coral thing on the wall is not the focused thing. On the calendar page it is worse: the page switcher, the Month/Week/3-Day switcher and the page dot are all coral before focus is counted.
- Where: `ui/components/ViewSwitcherPill.kt:70-71` (selected option filled coral at 16 to 20%; the coral badge count at `:140` is not used by any caller today); `ui/components/PageIndicator.kt:71` (selected dot is solid `accentPrimary`); used at `ui/screens/TaskWallScreen.kt:1414`, `ui/screens/CalendarScreen.kt:776` and `:836`, `MainActivity.kt:826`.
- Also coral, away from focus, on the tasks page: the "Syncing" pill with a solid coral dot and bold coral text every sync (`ui/screens/TaskWallChrome.kt:79-94`, shown at `TaskWallScreen.kt:1450`); the scheduled-time badge on every scheduled task (`ui/components/TaskItem.kt:652`, `:657`); the priority pip on every high or medium priority task (`TaskItem.kt:425`, `:434`); the check icon on the empty state beside the coral "Add task" pill (`TaskWallChrome.kt:319`, `:352`); the tick beside the current priority in the context menu (`ui/components/TaskContextMenu.kt:171`); the border of the event menu card (`ui/components/EventActionMenu.kt:44`).
- Promise broken: C1.
- Trace: `ViewSwitcherPill` picks `accentPrimary.copy(alpha = 0.2f)` for `isSelected` with no reference to focus (lines 67-73). Focus is added separately by `wallPillFocus` (`SharedTaskPrimitives.kt:110`). So "selected" and "focused" both speak coral. `PageIndicator` colours the current page dot `accentPrimary` unless `dimmed`. `SyncIndicator` uses `accentPrimary` for fill, border, dot and text. `ScheduledCalendarBadge` and the priority pips use `accentPrimary` whenever not in ambient mode, with no `isSelected` check.
- How sure: high that the code draws these. I could not see the result on the tablet, so how loud each one reads from across the room is not checked.
- Fix idea: Mark "selected" with weight and a neutral fill (`textPrimary` at about 8%, as `SettingsValueChip` already does), make the page dot `textPrimary`, and move the syncing pill, scheduled badge and priority pip to neutral or sage tones.

## RISK-COLOUR-2: The Week view focus glow is drawn with a call that does nothing on the Android 6 tablet
- Failure case: If the encoder is on a day in Week view on the wall tablet, the focused day shows only a 1.5 dp coral edge and a faint tint, instead of the coral halo the Month/Week switcher and the task cards get. From across the room the focused day is much harder to find than the same focus on the tasks page.
- Where: `ui/components/CalendarWeekView.kt:156-176` (`setShadowLayer` on a native `Paint`, then `drawRoundRect`), edge at `:184-197`.
- Promise broken: D2 (and M1 in spirit: a newer-API drawing path with no fallback).
- Trace: `WeekDayCard` draws its glow with `Paint.setShadowLayer(16.dp, 0, 0, coral)` on a hardware canvas. The app's own note in `ui/components/SharedTaskPrimitives.kt:59-62` says shadow layers on shapes, shadow colours and `BlurMaskFilter` "all need API 28 or software rendering" and "none of them would show coral" on the API 23 tablet, which is why `wallFocusGlow` was written with stacked rings. The Week view was never moved to `wallFocusGlow`. What is left is the paint's own 25% coral fill behind a mostly opaque card, and the 1.5 dp edge.
- How sure: medium. The platform behaviour is as the repo's own comment describes, but I did not see it on the device.
- Fix idea: Replace the `drawBehind` block with `Modifier.wallFocusGlow(focused = isSelected && showFocus, cornerRadius = 12.dp)` and make the edge 2 dp.

## RISK-COLOUR-3: In light theme the listening waveform is nearly invisible on the voice scrim
- Failure case: If the owner starts voice capture during light hours, he sees the word "Listening" but the pulsing waveform is close to invisible (about 1.05:1 to 1.5:1 against the dimmed page), instead of a waveform that visibly responds to his voice. He cannot tell whether the wall is hearing him. The "Processing" and "Planning your day" spinners are only about 1.9:1.
- Where: `ui/components/WaveformVisualizer.kt:117`, `:128-129`, `:140`, `:149`; spinners at `ui/screens/TaskWallVoiceOverlay.kt:135`, `ui/screens/CalendarScreenOverlays.kt:306`, `ui/components/DayOrganizerOverlay.kt:166`.
- Promise broken: C4 (the scrim is the same in both themes, so things drawn on it must not follow the theme) and D5.
- Trace: The scrim is black at 75% in both themes (`ui/theme/Color.kt:82`), so over the light page it is a dark grey near `#3D3C3B`. The waveform draws in `colors.accentPrimary`, which in light theme is the deep coral `#B83E25` (`Color.kt:59`), at alphas from 0.04 to 0.7. Deep coral at 35% over that grey is about 1.2:1; the rings at 10% are about 1.05:1; the centre dot at its loudest is about 1.5:1. The text beside it was fixed with `onScrim`, but the waveform and spinners still use the theme accent. In dark theme the accent is the light coral `#FF8A6F`, which reads fine.
- How sure: medium-high. The contrast numbers are my arithmetic from the hex values, not a measurement on the screen.
- Fix idea: Give the scrim its own accent token (the dark-theme coral `#FF8A6F` in both themes) and use it for the waveform and the three spinners.

## RISK-COLOUR-4: Wall overlays use Material's red and pink "error" colours, which sit beside coral, instead of the wall's danger colour
- Failure case: If the owner opens a task's context menu in dark theme with focus on "View details", the "Delete task" label is drawn in `#FFB4A9`, almost the same colour as the coral focus edge, so he sees two coral-looking rows instead of one. In light theme the label is `#B3261E` (hue about 3 degrees) beside the deep coral `#B83E25` (hue about 10). The same colour is used for "Voice error", "Planning error" and the day-plan block marked for removal.
- Where: `ui/components/TaskContextMenu.kt:158`; `ui/screens/TaskWallVoiceOverlay.kt:323`; `ui/components/DayOrganizerOverlay.kt:560`, `:566`, `:570-571`, `:687`, `:726`. Colours defined at `ui/theme/Theme.kt:43-46` and `:82-85`.
- Promise broken: C1 and C5 (the wall reads colours from `WallColors`).
- Trace: `WallColors.danger` exists for exactly this. The comment at `ui/theme/Color.kt:90-97` explains that the old `#FF8A80` was replaced because it "sat at hue 5 degrees, next to coral", and that the light value was changed again because it "still read close to the deep coral" on the tablet. Settings uses `danger` (`SettingsPanel.kt:618`, `SettingsPanelRows.kt:345`). The context menu, voice error card and day planner skipped it and read `MaterialTheme.colorScheme.error`, which is the same near-coral red the token was made to avoid.
- How sure: high on the code; the look on the panel is not checked.
- Fix idea: Use `colors.danger` on the wall for these labels and for the pending-remove edge, with a neutral fill for the pending-remove card.

## RISK-COLOUR-5: A completed task jumps to the Completed section in one frame, with no drift and no settle
- Failure case: If the owner clicks a task to complete it, the card disappears from its place and appears under "Completed" in the next frame while the tasks below snap up, instead of drifting down over about 300 ms while the gap closes smoothly. The checkmark fade and the coral ripple usually do not play either.
- Where: `ui/screens/TaskWallFolderSection.kt:228-273` (plain `Column` with `forEach`, no keys, no placement animation); `ui/components/SharedTaskPrimitives.kt:124-143`; `ui/components/TaskItem.kt:313-319`; `viewmodel/TaskWallViewModel.kt:733-737`.
- Promise broken: D1, and the "confident state change" half of D10.
- Trace: `completeTask` applies the optimistic update at once (`TaskWallViewModel.kt:737`), and the list is re-sorted (`viewmodel/TaskListOps.kt:82`). `buildFolderSectionModels` then moves the task from `pendingGroups` to `shownCompletedTasks` (`ui/screens/TaskWallFocusModel.kt:165-170`). Each folder is one lazy item; inside it the rows are a `Column` with no `key(...)` and no move animation, and there is no `animateItem` anywhere in the app. Because rows are matched by position, the slot that held the task now holds the next pending task, and the first Completed slot (which already held a completed task) just changes its text, so `animateFloatAsState` in `AnimatedTaskCompletion` and the ripple's `LaunchedEffect(task.isCompleted)` see no change and do not run.
- How sure: medium-high. Read from the code, not watched on a device.
- Fix idea: Wrap each row in `key(task.id)` and give the pending and completed rows a shared animated placement (for example a custom layout or `LookaheadScope` with `animateBounds`, checked against Compose BOM 2026.09.00), 300 ms ease-in-out.

## RISK-COLOUR-6: A dark room never puts the wall into true-black sleep outside the schedule
- Failure case: If the bedroom lights go off at 9:30 pm and the sleep schedule starts at 11 pm, the wall stays in quiet mode (lit, at 15% backlight) until 11 pm, instead of going fully black because the room is dark.
- Where: `ui/screens/TaskWallAmbient.kt:41-42`, `:55-73`, `:240-267`.
- Promise broken: D9 (sleep "on schedule or low light").
- Trace: The light sensor path calls `nextAmbientTier`, which returns `restingTier(inSleepSchedule)`. `restingTier` returns SLEEP only inside the schedule, otherwise QUIET. The sensor path also needs 30 s without input, which is the same condition the idle timer already uses to reach QUIET. So the light sensor changes nothing: with or without it the wall is QUIET after 30 s idle and SLEEP only by the clock. The listener also returns early when the tier is not ACTIVE (`:251`), so a wall already in QUIET is never moved to SLEEP by darkness.
- How sure: high on the logic. The doc also says the light reading comes "via the device camera"; the code uses `Sensor.TYPE_LIGHT`, which I think is a stale doc line, not a bug.
- Fix idea: Decide which is right. If darkness should sleep the wall, let a dark spell of 30 s move QUIET to SLEEP; if not, take the light sensor out and correct design-decisions.md section 9.

## RISK-COLOUR-7: On the phone, proposed day-plan blocks are coral blush, not sage
- Failure case: If the owner runs Plan my day on the phone, every proposed block is a coral-tinted card sitting above the coral Accept button, instead of the sage blocks the wall shows for the same plan. Coral then means "proposed block" and "main action" on one sheet.
- Where: `ui/components/PhoneDayPlanSheet.kt:333-336` (`primaryContainer` / `onPrimaryContainer`); scheme values at `ui/theme/Theme.kt:23-24`, `:62-63`.
- Promise broken: C6 and C1.
- Trace: The wall draws planned blocks with `colors.planAccent` (`DayOrganizerOverlay.kt:563`, `:598`). The phone sheet takes its colours from the Material scheme only, and the scheme has no sage role, so the sheet falls back to the blush `primaryContainer`.
- How sure: high on the code. Whether this was a deliberate phone choice I cannot tell; the docs do not list it as an exception.
- Fix idea: Add plan-block sage as a third allowed `WallColors` read on the phone, or map a Material role to sage in both schemes.

## RISK-COLOUR-8: The focus edge is not the "2 dp coral edge" everywhere the doc says it is
- Failure case: If the wall is in dark theme and focus moves from the Settings button to a task card, the edge drops from 2 dp solid coral to 1 dp coral at 20%, instead of looking the same on both. Folder headers get the 1 dp 20% edge in both themes. On the calendar, a focused Month cell gets a 1.5 dp edge and no glow at all.
- Where: `ui/components/TaskItem.kt:293` and `:372-376`; `ui/screens/TaskWallFolderSection.kt:116`, `:167`; `ui/components/CalendarMonthView.kt:250`, `:267`; compare `ui/screens/TaskWallChrome.kt:196-200` and `ui/components/SharedTaskPrimitives.kt:116`.
- Promise broken: D2.
- Trace: `TaskItem` picks `borderFocused` (coral at 20%, `ui/theme/WallColors.kt:64`) at 1 dp for dark theme and `accentPrimary` at 2 dp only when `!colors.isDark`. The code comment says "dark keeps its 1 dp edge", so this was chosen on purpose.
- How sure: high on the code. I think the task-card part is an out-of-date doc line (design-philosophy.md says "the same on task cards, header buttons and the page and view switchers"); the folder header and Month cell look like genuine leftovers.
- Fix idea: Either bring dark task cards, folder headers and calendar cells up to the 2 dp edge, or reword the doc to say dark theme relies on the glow.

## RISK-COLOUR-9: Month view draws every scheduled task's title in the light coral
- Failure case: If three tasks are scheduled this month and the encoder is on a day, the owner sees coral-family text in three cells plus the coral edge on the focused day, instead of one coral thing. In light theme the text is `#8A2C19`, close to the deep coral focus edge.
- Where: `ui/components/CalendarMonthView.kt:352`.
- Promise broken: C1 (and C3 in spirit).
- Trace: `MonthEventLine` sets the title colour to `colors.accentWarm` when `event.isPromotedTask`. The comment 130 lines further down in the same file (`:484-485`), and the matching comments in the Week and 3-Day views, say "Coral, and the light coral accentWarm, is kept for encoder focus", and those views use a neutral colour. The Month line was missed.
- How sure: high.
- Fix idea: Use `calendarTextSecondary` with medium weight, as the Week view does.

## RISK-COLOUR-10: A collapsed folder shows no faded first task
- Failure case: If a list is collapsed, the owner sees its name, a count and a thin bar, instead of the name plus the first task as faded, cut-off text. He has to turn the encoder onto the folder to learn what is in it.
- Where: `ui/screens/TaskWallFolderSection.kt:153-227`.
- Promise broken: D4 ("Collapsed: title + first task as faded, truncated text").
- Trace: The collapsed section is the header row (title, pending count, chevron) and the 2 dp progress bar. The only other content is inside `AnimatedVisibility(visible = isExpanded)`. Nothing renders a preview of the first task.
- How sure: high.
- Fix idea: Under the header, when collapsed, add one line with the first pending task's title in `textMuted`, one line, ellipsis.

## RISK-COLOUR-11: The clock header is about 82 dp tall, not under 48 dp
- Failure case: If the owner looks at the wall in landscape (600 dp tall), the clock tile takes about 82 dp of height with a 24 sp bold clock, instead of a small corner clock under about 48 dp. That is most of one task row lost.
- Where: `ui/components/ClockHeader.kt:144-147`, `:157-159`, `:247`.
- Promise broken: D7.
- Trace: The tile has 12 dp padding top and bottom around content about 34 dp tall (`labelMedium` date line over the `labelSmall` sync line), so about 58 dp; the outer row adds another 12 dp top and bottom. The clock is `headlineMedium` (24 sp) bold with the date beside it, where the decision says `bodyMedium` or `labelLarge` with the date beneath.
- How sure: medium. Heights are worked out from the type scale and padding, not measured. The header row also holds 48 dp buttons, so I think the doc is partly out of date; the 12 dp outer padding is still extra.
- Fix idea: Drop the outer vertical padding and reduce the tile padding, or update decision 7 to the size that is wanted.

## RISK-COLOUR-12: The first-use "plan your day" hint is too faint to read
- Failure case: If the owner opens the calendar page for the first time in light theme, the hint "Navigate here & click to plan your day" is drawn at about 1.7:1 against the page in 12 sp type, instead of readable text. It fades after 8 s and is then marked as seen for good, so he likely never learns the feature from it. In dark theme it is about 2.3:1.
- Where: `ui/screens/CalendarScreenHeader.kt:280-297`.
- Promise broken: none listed (light-theme legibility).
- Trace: The text colour is `textMuted.copy(alpha = hintAlpha)` with `hintAlpha` topping out at 0.5. Light `textMuted` is `#8F837E`, which is already under 3:1 on `#F4EEEB` (the calendar file says so at `CalendarMonthView.kt:63`); at half strength it is about 1.7:1.
- How sure: medium. Contrast is my arithmetic.
- Fix idea: Use `calendarTextSecondary` at full strength and keep the fade for the exit only.

## RISK-COLOUR-13: The docs ask for two things that cannot both be true on completion timing
- Failure case: If the owner clicks a task once, the haptic and the visual change land together but 350 ms after the click, instead of "simultaneously" with it as the completion section of design-philosophy.md asks ("Any delay breaks the illusion").
- Where: `ui/screens/TaskWallScreen.kt:1351-1364`, haptic at `:738-773`.
- Promise broken: D10 against E3. The code follows E3.
- Trace: A task click is armed and `selectCurrent()` (which fires the haptic and the completion) runs after `delay(DOUBLE_CLICK_WINDOW_MS)`.
- How sure: high. I think the code is right and the doc line is out of date.
- Fix idea: Reword the completion section to say the haptic and the visual land together once the double-click window has passed.

## Checked and fine
- Section 8 urgency hex values and section 2 coral values match the code exactly: `ui/theme/Color.kt:23`, `:29-32`, `:59`, `:65-68`; `accentWarm` `:25`, `:61`.
- C2: overdue and due states are amber everywhere I looked; no red or coral for due dates. `ui/theme/WallColors.kt:109-115`, `ui/components/SharedTaskPrimitives.kt:258-275`, `ui/components/TaskItem.kt:262-266`, `ui/components/Calendar3DayView.kt:754-761`, `ui/components/CalendarMonthView.kt:486`, `ui/components/PhoneTaskItem.kt:235-236`. There is no `urgencyWarm`.
- C3: `accentWarm` is not used for urgency (uses: completion ripple `TaskItem.kt:578`, new-event pulse `Calendar3DayView.kt:861`, picker `TaskPickerOverlay.kt:345`, and the Month title in finding 9).
- C4, text: all text drawn straight on a scrim uses `onScrim` or `onScrimMuted` (`TaskWallVoiceOverlay.kt:117`, `:125`, `:143`; `CalendarScreenOverlays.kt:279`, `:296`, `:313`; `DayOrganizerOverlay.kt:173`). Every other scrim overlay puts its text on a card. Text on coral fills uses `onAccent` (`TaskWallVoiceOverlay.kt:435`, `DayOrganizerOverlay.kt:427`, `:495`, `PromotionSheet.kt:225`, `SettingsPanelRows.kt:299`, `:323`, `TaskWallChrome.kt:358`).
- C5, phone: no raw hex, no literal sp and no raw gutter dp in `PhoneTodayScreen`, `PhoneListsScreen`, `PhoneSettingsScreen`, `PhoneRoot`, `PhoneDayPlanSheet`, `PhoneVoiceBottomSheet` or `PhoneTaskItem`. The only `WallColors` reads are the two allowed ones: `PhoneTaskItem.kt:232` (urgency) and `Shared.kt:130` (list dot light or dark).
- C6: online dot is sage, offline is amber: `ui/components/ClockHeader.kt:194`, `Color.kt:42`, `:78`. Wall plan blocks are sage: `DayOrganizerOverlay.kt:563`, `:598`, `Calendar3DayView.kt:702`.
- C7: phone Auto follows the system and never reads the light hours: `MainActivity.kt:275-276`. The wall's Auto uses the light-hours window: `MainActivity.kt:249-266`.
- C8: weather tints are one pair per theme, small shifts of the page colour: `data/model/WeatherCondition.kt:24-29`.
- C9: one filled button per card on the phone (`PhoneSettingsScreen.kt:186`, `:275`, `:313`; `PhoneTodayScreen.kt:324-334`; `PhoneDayPlanSheet.kt:199-208`), and no all-caps labels found in phone files.
- C10: no `spring(` anywhere. State changes use `WallAnimations` 200, 300 or 350 ms (`ui/theme/Theme.kt:161-167`) or 220 to 280 ms tweens.
- M4: Inter is bundled and nothing is fetched: `ui/theme/Type.kt:15-20`, `res/font/inter_*.ttf`; no downloadable-font code.
- D3: subtasks are always shown when their folder is open, indented with a connecting line: `TaskWallFolderSection.kt:297`, `:317-337`, `TaskItem.kt:341-353`.
- D4 ordering: nearest due date, then most recently updated, then API order: `viewmodel/TaskListOps.kt:137-151`. A folder opens when focus lands on it: `TaskWallScreen.kt:554-562`. Bloom is 300 ms ease-in-out with fades: `TaskWallFolderSection.kt:221-227`.
- D5: listening shows the dim, the waveform and fixed helper text, no transcript: `TaskWallVoiceOverlay.kt:101-131`, `CalendarScreenOverlays.kt:268-302`.
- D9: quiet after 30 s (`TaskWallAmbient.kt:30`), sleep is true black on both pages (`TaskWallScreen.kt:937`, `MainActivity.kt:846`), and the page dots hide while asleep (`MainActivity.kt:825`).
- D10: no green and no celebration; the completed check is a neutral disc: `SharedTaskPrimitives.kt:164-169`, `:226-235`.
- Light theme on the wall: no hard-coded `Color.White` or `Color.Black` in wall composables apart from the sleep black. Quiet mode fades less in light theme so text stays readable: `TaskWallScreen.kt:894`, `TaskWallChrome.kt:256-277`.

## Hunches
- Amber is used for things that are not due-date urgency: sync staleness and the sync error badge (`ClockHeader.kt:136-138`, `TaskWallChrome.kt:111-121`), low-confidence plan blocks (`DayOrganizerOverlay.kt:236`, `:596`), the "High priority" dot on the voice draft card (`TaskWallVoiceOverlay.kt:237`) and the phone's priority flag (`PhoneTaskItem.kt:282`). Priority is coral on the wall list and amber on the draft card.
- On the phone "Overdue" and "Today" are the same amber pill (`PhoneTaskItem.kt:303-304`), so only the word tells them apart.
- The phone's listening sheet has a coral title, a coral waveform and a coral Stop button at once (`PhoneVoiceBottomSheet.kt:85`, `:105`, `:186`), and the waveform reads `WallColors` on the phone.
- The mode-selector focus halo uses `BlurMaskFilter` (`ModeSelectorScreen.kt:386-399`), which the repo's own note says does not work on the tablet; it likely shows as a hard-edged coral slab on first launch.
- The folder progress bar is `accentSubtle` at 30% over `borderColor` (`TaskWallFolderSection.kt:215`), which is probably invisible in both themes.
- Ambient fades are 1000 ms (`TaskWallScreen.kt:897`, `MainActivity.kt:847`, `PageIndicator.kt:46`) and the new-event pulse is 2000 ms (`Calendar3DayView.kt:853`, where day-organizer.md says 3 s). These look deliberate.
- The wall's theme starts dark for one frame and is re-checked once a minute (`MainActivity.kt:197`, `:249-266`), so a daytime launch flashes dark and the switch can lag the hour by up to a minute.
- `FontWeight.Light` (`TaskWallChrome.kt:257`) and `FontWeight.Black` (`ClockHeader.kt:222`) are not in the bundled Inter set, so they fall back to Regular and Bold.
- Wall folder titles, "COMPLETED" and "OFFLINE" are all-caps (`TaskWallFolderSection.kt:175`, `:249`, `ClockHeader.kt:219`). The sentence-case rule is written for the phone only.
- For risk-encoder: the day planner's "Partially created" card draws no focus state on Retry or Dismiss (`DayOrganizerOverlay.kt:483-519`), and its error card has no separate Dismiss row when retry is offered (`:720`).
