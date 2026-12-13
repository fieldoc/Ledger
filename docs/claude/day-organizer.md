# Day Organizer

Load when touching `DayOrganizerCoordinator`, `DayOrganizerOverlay`, `DayPlan`, `PlanBlock`, ghost-block rendering in `Calendar3DayView`, or plan-undo/sparkle-badge logic.

## Architecture

- **`DayOrganizerCoordinator`** runs a 7-state planning state machine: `Idle → Processing → (AwaitingAnswer → Processing) → PlanReady → Confirming → PartialSuccess / Error`.
- **Constructor**: `DayOrganizerCoordinator(claudeCaptureRepository, claudeKeyStore, calendarRepository, tasksRepository)` — **no `VoiceCaptureManager`**. The coordinator receives text; it does NOT own voice capture.
- **Entry points**: `generatePlan(transcription, scope, ...)`, `answerQuestion(answerText)`, `planWithoutAnswer()` and `adjustPlan(adjustmentText)`. None of them knows which mode called it, so the phone can drive the same states.
- **Model**: `DayPlan` = list of `PlanBlock`s with 12 categories, per-block confidence + flexibility, `EnergyProfile` setting.
- **Claude calls**: the plan and every adjustment use thinking `adaptive` at effort low, `max_tokens` 8000 (settings in `ClaudePrompts.kt`). The coordinator keeps the first plan's system prompt and call settings, and the `user`/`assistant` turns, for adjustments. Details of the call shape are in `voice-pipeline.md`.
- **One clarifying question, at most.** The plan schema has a `question` field. Claude fills it only when an item could take hours more or less depending on what is meant (a full brake job or a wash), or the request is too unclear to plan, and then sends no blocks. Most requests get none and plan straight away. A question puts the coordinator in `AwaitingAnswer`. The answer goes in as the next user turn of the same conversation, with a line telling Claude to plan now and not ask again. "Just plan it" sends "No preference, use your best guess." as the answer. The code holds the limit, not the prompt: after one question every reply is read as a plan, a question on the answer turn or an adjustment is ignored, and an answer turn with no blocks is a retryable error.
- **Prompt caching.** The first plan call, the answer and every adjustment send top-level `cache_control: {type: "ephemeral"}` (the `promptCaching` flag in `DAY_PLAN_SETTINGS`), so the later turns, which come within minutes, read the cached system prompt and earlier turns at a tenth of the price. Voice and photo calls don't cache: they are usually more than five minutes apart, so the write would rarely be read. Keep the system prompt identical across the turns, or the cache misses.
- **Task links**: each existing Google Task in the prompt carries `[id=<taskId>, listId=<listId>]`, and the model copies those into a block's `sourceTaskId` and `sourceTaskListId`. `parseDayPlanResponse` takes the real task list (`planKnownTasks`) and drops a `sourceTaskId` that isn't one of them, so a block never links to a task that isn't there. The list id comes from the real task, not from the reply.

## UI

- **`DayOrganizerOverlay`** renders the conversation UI and per-block, encoder-navigable plan preview.
- **The question on the wall** shows Claude's question with three buttons in a row: Answer (the coral main action), Just plan it and Cancel. Turning moves between them and a click acts. Answer starts a voice capture whose words go to `answerQuestion`, the same hand-off as an adjustment. On the tasks page the planner covers the listening overlay, so the card says it is listening, and a click stops listening and does nothing else; this applies to an adjustment too.
- **Ghost blocks** render in `Calendar3DayView` during preview, before acceptance.
- Accepted plans write events to Google Calendar via `GoogleCalendarRepository`.
- Plan acceptance: **8-second undo** (`PlanUndoState`) and sets `isDayOrganized` sparkle badge on `ClockHeader`.
- `recentlyCreatedEventIds` StateFlow drives a 3-second highlight on freshly-written events.
