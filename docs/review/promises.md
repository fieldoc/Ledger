# Promise list (review yardstick, 13 Dec 2026)

Each line is one checkable claim. Source in brackets: C = CLAUDE.md, P = design-philosophy, D = design-decisions, V = voice-pipeline, O = day-organizer, T = wall-tablet, G = commit message.

## Encoder and overlays
- E1. Only rotate CW, rotate CCW and click exist. No feature needs a hold, long-press, letter key or Escape. [C, P]
- E2. Double-click on a focused task opens its context menu; window is `DOUBLE_CLICK_WINDOW_MS` = 350 ms. [P]
- E3. A single click on a task acts only after the double-click window passes, so a double-click never also completes the task. [P]
- E4. All task clicks go through `EncoderClickDetector`. The tail of a click already used for something else (wake, overlay row, undo, opening the menu) is swallowed. [C, P]
- E5. Every wall overlay can be used and closed with rotate and click: context menu, task detail, search, pickers, recurrence picker, day planner (incl. the clarifying question), event menu, voice preview (incl. the "New list" row), voice error, settings. Each has a visible Close/Cancel/Back row reachable by rotation and its lists scroll to follow focus. [C, P]
- E6. Rotation moves focus and never changes a value, except in modes entered by a click: recurrence field rows, the two hour rows in settings, reorder mode. [P]
- E7. Focus order, tasks page: switcher, Voice, Search, Settings, then folders and tasks. Calendar page: switcher, Voice, Settings, Previous, Next, view-mode control, grid. CCW at the switcher stays on it. [P]
- E8. There is always a visible focus state; one detent = one item. [P]
- E9. First input while the wall is dimmed only wakes it; the rest of that gesture is swallowed. Input is swallowed only while dimming is visibly shown, on both pages. Open overlays hold the wall awake. [P]
- E10. Idle time is counted for the whole wall; calendar input and page changes count as activity. [P]

## Calendar
- K1. Three views: MONTH (default), WEEK, THREE_DAY. [C]
- K2. The view changes only on the user's click (view-mode control, or a day to drill in). Sync, rotation and page changes never change it. [C, P]
- K3. The chosen view is saved in `WallSettingsRepository` and restored on next launch. Plan Day passes `persist = false`. [C]
- K4. The calendar page dims and sleeps like the tasks page. [P, G]

## Tasks, sync, undo
- S1. Completing a task updates the screen first and reverts if the API call fails. [C]
- S2. Undo lasts 5 s for a completion. On the phone, undo is a snackbar. [C, P]
- S3. Undo lasts 8 s for an accepted day plan, and undo deletes every event the plan created. [C, O, G]
- S4. Sync runs every 5 min. [C]
- S5. `getTasks` pages through every result; no 100-task cap. [C]
- S6. Sync keeps in-flight tasks (a sync landing during a pending change does not overwrite it). [G fe18e19]
- S7. Repositories return `Result<T>` and run on `Dispatchers.IO`. [C]
- S8. `TaskWallUiState` is the single source of truth. [C]

## Architecture
- A1. Repositories and `GoogleAuthManager` are built only in `AppContainer`. [C]
- A2. Voice commands (add, complete, delete, amend) all run through `VoiceCommandExecutor` in both modes. [C]
- A3. Both modes use the same voice prompt and the same `DayOrganizerCoordinator`. [C, O]
- A4. `CalendarScreen` is called from `MainActivity.kt`. [C]
- A5. Kiosk mode re-applies immersive mode and keep-screen-on in `onResume` and `onWindowFocusChanged`. [C]

## Android 6
- M1. minSdk stays 23; nothing called on the wall path needs a newer API without a guard. [C]
- M2. Compose BOM 2026.09.00, DataStore 1.2.1, play-services-auth 21.6.0. [C]
- M3. `java.time` use relies on core library desugaring. [C]
- M4. Nothing is fetched at run time for fonts (Inter bundled). [P]
- M5. Times parsed in `ZoneId.systemDefault()`; due dates `LocalDate`; completed/updated `LocalDateTime`. [C]

## Colour and theme
- C1. Coral (`accentPrimary`) only for the focus glow and the one main action on a screen. Never two unrelated coral things on one screen. [C, P]
- C2. Urgency is amber only (`urgencyOverdue`, `urgencyDueToday`, `urgencyDueSoon`, `urgencyOverdueSubtle`), never coral or red. No `urgencyWarm`. [C, D8]
- C3. `accentWarm` is for completed states and structure, not urgency. [C, D8]
- C4. Text on voice/planning scrims uses `scrim`, `onScrim`, `onScrimMuted`; text on an accent fill uses `onAccent`. [C, P]
- C5. Wall reads colours from `WallColors`. Phone screens use `MaterialTheme.colorScheme`, `MaterialTheme.typography`, `Spacing`; no raw hex, no literal sp. Exceptions: urgency colours and list dot light/dark choice. [C, P]
- C6. Sage green for day-plan blocks and the online dot; never a coral online dot. [P]
- C7. Phone Auto theme follows the phone's dark mode, not the wall's light hours. [C]
- C8. Weather tints are barely visible shifts of the page colour, one pair per theme. [C]
- C9. Phone: one filled button per card; sentence-case labels; 16 dp gutter. [P]
- C10. Motion 200–350 ms, ease-in-out or decelerate, no springy physics. [P]

## Design decisions
- D1. Completed tasks drift to the bottom into a Completed section, ~300 ms. [D1]
- D2. Focus is a soft coral glow plus a 2 dp coral edge. [D2, P]
- D3. Subtasks are indented with a connecting line, always visible, never collapsed. [D3]
- D4. Lists are accordion folders: collapsed shows title + faded first task; expands when focus lands; ordered by urgency of children, then most recently updated, then API order. [D4]
- D5. Voice listening: full-screen dim + thin waveform, no live transcription text. [D5]
- D6. Voice draft card waits for an explicit action: no auto-commit, no timeout. [D6]
- D7. Clock header is small, under ~48 dp. [D7]
- D9. Quiet mode after 30 s idle shows only the next 2–3 tasks; sleep mode is true black on schedule or low light; encoder wakes from either. [D9]
- D10. Completion: haptic and visual land together; no green checkmarks or celebration. [P]

## Voice
- V1. Voice parse: Haiku primary; on `Overloaded` after retries, one try on Sonnet; if that fails the primary error is shown. Other errors skip the fallback. [V]
- V2. Never sends `temperature`, `top_p`, `top_k`; API version `2026-10-21`. [C, V]
- V3. Error messages match the table (Overloaded, BadApiKey, NoNetwork, BadResponse, Unknown), and every parse failure gives a retryable Error with Retry + Dismiss. [V]
- V4. Retry replays `lastTranscript` without re-recording. [V]
- V5. A parse is given up after 60 s with a retryable error. [V]
- V6. Listening ends only by explicit stop, 60 s idle, or 120 s cap; a stop can never leave the overlay on Listening (3 s fallback). [V]
- V7. Every session ending with a result goes through `finishSession()`; nothing delivers twice. [V]
- V8. Streams are unmuted on every exit path (stop, cancel, finishSession, destroy). [V]
- V9. Confirm leaves Preview before saving so a second click cannot run it twice; every branch of `confirmVoiceTasks` ends in Idle, Error or a new Preview. [V]
- V10. A save that saved nothing is never reported as done; failed tasks go back on the draft card. [V]
- V11. A spoken clock time becomes a one-hour calendar event, or a task with the time in the title when calendar access is missing. [V]
- V12. Subtasks work the same on wall and phone (`buildVoiceAddOptions`, `findVoiceParent`). [V]
- V13. New-list offer needs 3+ untimed tasks, decided by `decideNewListOffer`; on by default; encoder reachable. [V]
- V14. The phone never gets `day_plan` from the voice parser (`dayPlanAvailable` false). NOTE: day-organizer.md says saying "plan my day" into the phone voice sheet goes straight to the planner. These two docs contradict each other; check which the code does. [V vs O]
- V15. Empty transcription falls back to a preview the user can cancel. [V]
- V16. Up to 150 open tasks go to Claude. [V]

## Day planner
- O1. States: Idle, Processing, AwaitingAnswer, PlanReady, Confirming, PartialSuccess, Error. [O]
- O2. At most one clarifying question, enforced in code. [O]
- O3. Coordinator gives up at 60 s. [V]
- O4. A block's `sourceTaskId` is dropped unless it is a real task. [O]
- O5. Accept writes events; partial failure keeps the sheet/overlay open with a retry. [O]
- O6. Phone: plan needs calendar access and asks for it first; the plan carries on once granted. [O]
- O7. Phone Today tab lists today's remaining events, max five, all-day first, only with calendar access. [C, O]
- O8. Recognizer is handed back to the voice parser after each answer/adjust and on Cancel. [O]
- O9. `isDayOrganized` sparkle badge set on accept; 3 s highlight on new events. [O]

## Tablet
- T1. Release build is minified; R8 keep rules keep ML Kit internals. [T, G]
- T2. `animator_duration_scale` stays 1; app does not depend on window animation scale. [T]
