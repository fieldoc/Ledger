# Day Organizer

Load when touching `DayOrganizerCoordinator`, `DayOrganizerOverlay`, `DayPlan`, `PlanBlock`, ghost-block rendering in `Calendar3DayView`, or plan-undo/sparkle-badge logic.

## Architecture

- **`DayOrganizerCoordinator`** runs a 7-state planning state machine: `Idle → Processing → (AwaitingAnswer → Processing) → PlanReady → Confirming → PartialSuccess / Error`.
- **Constructor**: `DayOrganizerCoordinator(claudeCaptureRepository, claudeKeyStore, calendarRepository)` — **no `VoiceCaptureManager`**. The coordinator receives text; it does NOT own voice capture.
- **Entry points**: `generatePlan(transcription, scope, ...)`, `answerQuestion(answerText)`, `planWithoutAnswer()` and `adjustPlan(adjustmentText)`. None of them knows which mode called it, so the phone can drive the same states.
- **Model**: `DayPlan` = list of `PlanBlock`s with 12 categories, per-block confidence + flexibility, `EnergyProfile` setting.
- **Claude calls**: the plan and every adjustment use thinking `adaptive` at effort low, `max_tokens` 8000 (settings in `ClaudePrompts.kt`). The coordinator keeps the first plan's system prompt and call settings, and the `user`/`assistant` turns, for adjustments. Details of the call shape are in `voice-pipeline.md`.
- **One clarifying question, at most.** The plan schema has a `question` field. Claude fills it only when an item could take hours more or less depending on what is meant (a full brake job or a wash), or the request is too unclear to plan, and then sends no blocks. Most requests get none and plan straight away. A question puts the coordinator in `AwaitingAnswer`. The answer goes in as the next user turn of the same conversation, with a line telling Claude to plan now and not ask again. "Just plan it" sends "No preference, use your best guess." as the answer. The code holds the limit, not the prompt: after one question every reply is read as a plan, a question on the answer turn or an adjustment is ignored, and an answer turn with no blocks is a retryable error.
- **Prompt caching.** The first plan call, the answer and every adjustment send top-level `cache_control: {type: "ephemeral"}` (the `promptCaching` flag in `DAY_PLAN_SETTINGS`), so the later turns, which come within minutes, read the cached system prompt and earlier turns at a tenth of the price. Voice and photo calls don't cache: they are usually more than five minutes apart, so the write would rarely be read. Keep the system prompt identical across the turns, or the cache misses.
- **Task links**: each existing Google Task in the prompt carries `[id=<taskId>, listId=<listId>]`, and the model copies those into a block's `sourceTaskId` and `sourceTaskListId`. `parseDayPlanResponse` takes the real task list (`planKnownTasks`) and drops a `sourceTaskId` that isn't one of them, so a block never links to a task that isn't there. The list id comes from the real task, not from the reply.

## UI

- **`DayOrganizerOverlay`** renders the conversation UI and per-block, encoder-navigable plan preview.
- **The question on the wall** shows Claude's question with three buttons in a row: Answer (the coral main action), Just plan it and Cancel. Turning moves between them and a click acts. Answer starts a voice capture whose words go to `answerQuestion`, the same hand-off as an adjustment. On the tasks page the planner covers the listening overlay, so the card says it is listening, and a click stops listening and does nothing else; this applies to an adjustment too.
- **Cancel while Claude is thinking.** "Planning your day..." and "Adjusting plan..." show a Cancel row, already focused, so a click stops the wait. `cancelProcessing` cancels the job, which closes the HTTP connection at once (`runBlockingCancellable` in `ClaudeHttpClient.kt`), and puts the screen back: the plan for a change, the question for an answer, or closes the planner for the first plan. The 60 s limit (`CLAUDE_TIMEOUT_MS`) ends the wait the same way, not only when the read returns.
- **Ghost blocks** render in `Calendar3DayView` during preview, before acceptance.
- Accepted plans write events to Google Calendar via `GoogleCalendarRepository`.
- Plan acceptance: **8-second undo** (`PlanUndoState`) and sets `isDayOrganized` sparkle badge on `ClockHeader`.
- `recentlyCreatedEventIds` StateFlow drives a 3-second highlight on freshly-written events.

## On the phone

The phone drives the same coordinator as the wall, built in `PhoneCaptureViewModel` from the `AppContainer` repositories. Both modes get the same voice prompt, so "plan my day" works in either.

- **Two ways in.** Saying "plan my day ..." into the voice sheet goes straight to the planner as soon as Claude reads it as a day plan, with no draft to confirm. The Plan my day button on the Today tab listens and sends the words straight to the planner, with no voice parse in between.
- **Context.** Today's events from the primary calendar, and wake and sleep hours from `WallSettingsRepository`. No weather and no web lookup.
- **The sheet** (`PhoneDayPlanSheet`) shows each step in turn. First it shows Thinking, then Claude's question if there is one, with a mic to answer, Just plan it and Cancel. Then it shows the plan as a timeline, with existing events greyed and planned blocks highlighted. The first tap on a planned block marks it and a second tap removes it. A mic button changes the plan, and Accept and Cancel sit below. Without calendar access the sheet asks for it first, and the plan carries on once access is granted.
- **Listening.** Answers and changes borrow the recognizer the same way the wall does. The words go to `answerQuestion` or `adjustPlan` instead of the voice parser, and the parser gets the recognizer back after each one and on Cancel.
- **Accept** writes the events to the primary calendar and closes the sheet. A snackbar then offers Undo for 8 seconds, and Undo deletes those events. A partial failure keeps the sheet open with "Try those again".
- **Today's schedule.** The Today tab lists today's remaining events, at most five with all-day events first (`todayScheduleEntries` in `capture/DayPlanTimeline.kt`). It shows only with calendar access and when there are events.
