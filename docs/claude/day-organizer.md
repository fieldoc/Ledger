# Day Organizer

Load when touching `DayOrganizerCoordinator`, `DayOrganizerOverlay`, `DayPlan`, `PlanBlock`, ghost-block rendering in `Calendar3DayView`, or plan-undo/sparkle-badge logic.

## Architecture

- **`DayOrganizerCoordinator`** runs a 6-state planning state machine: `Idle → Processing → PlanReady → Confirming → PartialSuccess / Error`.
- **Constructor**: `DayOrganizerCoordinator(claudeCaptureRepository, claudeKeyStore, calendarRepository, tasksRepository)` — **no `VoiceCaptureManager`**. The coordinator receives text; it does NOT own voice capture.
- **Entry points**: `generatePlan(transcription, scope, ...)` and `adjustPlan(adjustmentText)`.
- **Model**: `DayPlan` = list of `PlanBlock`s with 12 categories, per-block confidence + flexibility, `EnergyProfile` setting.
- **Claude calls**: the plan and every adjustment use thinking `adaptive` at effort low, `max_tokens` 8000 (settings in `ClaudePrompts.kt`). The coordinator keeps the first plan's system prompt and call settings, and the `user`/`assistant` turns, for adjustments. Details of the call shape are in `voice-pipeline.md`.
- **Task links**: each existing Google Task in the prompt carries `[id=<taskId>, listId=<listId>]`, and the model copies those into a block's `sourceTaskId` and `sourceTaskListId`. `parseDayPlanResponse` takes the real task list (`planKnownTasks`) and drops a `sourceTaskId` that isn't one of them, so a block never links to a task that isn't there. The list id comes from the real task, not from the reply.

## UI

- **`DayOrganizerOverlay`** renders the conversation UI and per-block, encoder-navigable plan preview.
- **Ghost blocks** render in `Calendar3DayView` during preview, before acceptance.
- Accepted plans write events to Google Calendar via `GoogleCalendarRepository`.
- Plan acceptance: **8-second undo** (`PlanUndoState`) and sets `isDayOrganized` sparkle badge on `ClockHeader`.
- `recentlyCreatedEventIds` StateFlow drives a 3-second highlight on freshly-written events.
