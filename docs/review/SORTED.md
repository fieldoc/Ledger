# Review, sorted (14 Dec 2026)

Baseline before the review: 420 unit tests, 0 failures, 6 skipped. Lint 0 errors, 16 warnings. Nothing was failing beforehand.

About 150 raw findings from twelve reviewers came down to the groups below once duplicates were merged. Every one went past a second reviewer. None was disproved outright; many were narrowed. Ids point into `findings/` and `verdicts/`. Nothing here was run on the tablet.

## A. The wall says something untrue (fix first)

1. **A list that fails to load shows as empty, stamped "Synced just now".** One failed per-list fetch becomes an empty folder, and the sync time is stamped anyway. If every list or the first load fails, the wall says "Nothing pending" and "All clear". The phone does the same with "Updated just now". (MORNING-1, TRUST-1, TRUST-3, TRUST-6, ACCOUNT-2, RISK-FAILURE-1) `TaskWallViewModel.kt` `loadTasksForAllLists`.
2. **Recurring tasks stop recurring when completed on the phone or by voice.** Only a tap or encoder click on the wall makes the next copy. Undo on the wall leaves a duplicate. (TRUST-11, ACCOUNT-5, RISK-TIMING-6, opp-1)
3. **A Google auth error during the first load crashes the app, again on every start.** `onSignedIn` runs in a bare `launch` and `loadTaskLists` re-throws auth errors. There is no handler anywhere. Rare trigger. (ACCOUNT-3, RISK-FAILURE-2, risk-android6-1, MORNING-5)
4. **A failed silent sign-in drops the wall to the sign-in screen with no message and no retry,** even after Wi-Fi returns. How often this happens after a cold start depends on the Google library and is not proven. (ACCOUNT-4, ACCOUNT-8, RISK-FAILURE-15, risk-android6-3, MORNING-4)
5. **The dimmed wall never shows its data is old.** The offline tile, stale text and error badge are all hidden in quiet mode, which is the wall's normal state. The header ignores `lastSyncSuccess`. After failures the sync backs off, up to 40 minutes. (MORNING-2, MORNING-6, TRUST-2, TRUST-4, ACCOUNT-7) Fixing this means changing design decision 9.
6. **Undo that fails or half works gives no sign.** Completion undo failing leaves the task shown open while Google has it done. Plan undo reports "Removed 0 events". Events made by "Retry failed" are never covered by plan undo. (ACCOUNT-6, RISK-FAILURE-8, RISK-FAILURE-11, TRUST-9, TRUST-17, PLAN-2, PLAN-3)
7. **A task keeps its "scheduled" mark after the calendar event is gone,** which also hides the Schedule action. (TRUST-8, PLAN-10, risk-android6-5)
8. **A failed calendar read looks like empty days, and the planner then plans over them.** (TRUST-10, TRUST-14, RISK-FAILURE-7)
9. **The "Overdue" filter chip does not filter the list.** (TRUST-15)
10. **A reorder shows, then the next sync puts the tasks back.** (TRUST-16, RISK-TIMING-4)

## B. The encoder can't do it, or does the wrong thing

11. **Plan undo cannot be reached with the encoder, and the calendar page never shows it.** (PLAN-1, AVB-1, risk-encoder-4)
12. **For 5 s after a completion, any click on the tasks page is Undo,** including a click on the next task, Voice or Settings. So ticking off two tasks in a row undoes the first. A code comment says this is intended. (ACCOUNT-1, RISK-TIMING-2, risk-encoder-3)
13. **The planner's error card has no way out except a retry that throws the plan away,** even after a failed calendar write. The wall also cannot leave "Planning your day..." for up to about 90 s. (PLAN-8, PLAN-9, PLAN-14, risk-encoder-7, RISK-FAILURE-10)
14. **The schedule sheet has no exit except Confirm, and its start time only moves later.** (risk-encoder-1)
15. **The same turn moves focus down on some screens and up on others.** Which group is wrong depends on how the knob is wired. (risk-encoder-2)
16. **The encoder connecting or dropping restarts the whole screen,** because the manifest's `configChanges` lacks `keyboard|navigation`. One-line fix; confirm on the tablet. (risk-android6-2)
17. Smaller: a long voice draft can't be scrolled; the calendar opens with focus deep in the grid; removing the last plan block leaves focus on Accept; a scheduled block on the calendar can't be opened; after a completion, focus rides down into Completed. (MOMENT-VOICE-5, risk-encoder-5, -6, -10, PLAN-11, ACCOUNT-11)

## C. Input lost or state wiped

18. **On the phone, granting calendar access wipes the draft or plan that asked for it.** (MOMENT-VOICE-2, PLAN-16, ACCOUNT-9)
19. **On the phone, Cancel during a save does not stop it,** and a failed item goes back on a draft nobody can see. Photo capture drops the tasks that failed. (MOMENT-VOICE-3, RISK-FAILURE-17)
20. **Retry on the voice error card shows nothing, and Dismiss during it lets a draft pop up later with Confirm focused.** (MOMENT-VOICE-1, RISK-TIMING-5)
21. **A block removed by hand comes back after a voice adjustment.** (PLAN-7)
22. **A sync landing just after a completion is saved can put the task back as not done.** Small window. (RISK-TIMING-3)
23. **On the phone, a silent 60 s listen then Accept leaves the recognizer pointed at the planner,** so the next voice capture is dropped. (PLAN-5)
24. **Listening has no overall limit:** the 120 s cap restarts with each recognizer segment. (MOMENT-VOICE-4, RISK-TIMING-12)
25. Voice can add a subtask but not complete, delete or move one; phone "move X to Friday" replies "not yet supported". (AVB-3, AVB-5)

## D. The day rolling over

26. **A calendar page left in front overnight stays on yesterday.** Page dots, quiet-mode "due today" text and some urgency colours also keep the old day. (MORNING-7, MORNING-9, TRUST-12, TRUST-13, risk-android6-4, -7, RISK-TIMING-13, -16)
27. **Sleep never ends by itself at the end of the sleep hours.** Possibly intended; decision 9 doesn't say. (MORNING-3, RISK-TIMING-9)

## E. Colour and design decisions

28. Coral is in three or four unrelated places on both wall pages (selected tab, page dot, view pill, badges). (RISK-COLOUR-1, -9)
29. In light theme the listening waveform is about 1.05 to 1.56:1 on the scrim, and spinners 1.98:1. (RISK-COLOUR-3)
30. Delete, "Voice error" and "Planning error" use Material red, not the wall's danger colour. (RISK-COLOUR-4)
31. No drift animation on completion; the task jumps. (RISK-COLOUR-5)
32. A collapsed folder shows no faded first task. (RISK-COLOUR-10)
33. A dark room never triggers true-black sleep; a unit test pins this. (RISK-COLOUR-6)
34. Phone plan blocks are coral, not sage. Clock header is about 82 dp, not under 48. Focus edge widths vary. (RISK-COLOUR-7, -8, -11)

## F. Needs the tablet or a live call to settle

- Google and Claude certificates on Android 6 may stop working on 28 Jan 2028. (risk-android6-6)
- Whether the on-screen keyboard appears with the encoder paired. (risk-android6-8)
- Whether Week view's focus glow draws on Android 6. (RISK-COLOUR-2)
- Whether a spoken list of tasks is read as "plan my day" (the prompt contradicts itself). (AVB-2, MOMENT-VOICE-10)
- Whether listing calendars works with the events-only permission. (opp-4)
- Whether Google completes subtasks when the parent is completed. (ACCOUNT-12)

## G. Out-of-date docs (decide: fix the doc)

- voice-pipeline.md: phone "never gets day_plan" (it does), empty transcript gives a preview (it gives an error), "120 s hard cap".
- day-organizer.md: the sparkle badge does not exist; "gives up at 60 s" is really up to about 90 s.
- design-decisions.md: light sensing "via the camera" (it is the light sensor).
- design-philosophy.md line 95: haptic and click "simultaneously" against the 350 ms double-click wait.
- CLAUDE.md: "completion updates the screen first" is not true on the phone (ACCOUNT-10: either a bug or a doc line).
- The wall's "web lookup" switch does nothing; the phone asks for a weather key and shows no weather.

## Ideas (nothing built)

See `findings/opportunities.md`. Best first, with cost:
1. Show an event's location and notes (fetched, shown nowhere). Small.
2. "Move to" row in the task menu, both modes. Small each.
3. The dimmed wall's two or three tasks follow the accepted plan and priority. Small.
4. Tomorrow's first event shown the evening before. Small.
5. A spoken question gets a real answer. Small.
6. Spoken detail goes into the task's notes. Small.
7. Give the planner what the app already knows (locations, rain by hour, due dates). Small each.
8. Next event as one muted line on the tasks page. Medium.
9. Due tasks shown on their day in week and 3-day views. Medium.
10. "Actually make that Friday" changes the task just added. Medium.
11. Read all calendars, not just primary. Medium, pending the permission check.
