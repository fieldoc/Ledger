# Missed opportunities

This is a read of the code for things the app could take off its owner's mind and does not yet. Nothing here was built or run. I read `CLAUDE.md`, every file in `docs/claude/`, the models, the three repositories, both ViewModels, the capture and planner code, and the screens that show tasks, events and drafts. Paths are under `app/src/main/java/com/example/todowallapp/` unless they start with `docs/`.

Three things I could not check from code alone are named where they matter: whether the calendar list loads with the permission the app asks for, which of the two weather endpoints the owner's key actually reaches, and how any of this looks on the tablet.

## What he still has to hold in his head

### Job 1: remembering what's due

The wall does this well while he is looking at the tasks page: every list is visible, urgency is amber, and the dimmed wall shows the two or three most pressing tasks. The phone's Today tab sorts everything due into Overdue, Due today and Coming up.

What is left with him:

- **A recurring task only comes back if he finishes it one particular way.** The next copy is made only when a task is completed with the encoder or a tap on the wall (`viewmodel/TaskWallViewModel.kt:745`). Ticking it on the phone (`viewmodel/PhoneCaptureViewModel.kt:296`) or saying "I did the laundry" in either mode (`capture/VoiceCommandExecutor.kt:91`) completes it and makes no next copy. He has to remember which way he finished it, or notice weeks later that the chore stopped appearing.
- **A task he has decided to put off stays amber until he speaks.** The only way to change a due date is a spoken "move X to Friday" on the wall (`TaskWallViewModel.kt:1050` is the single caller of `updateTaskDueDate`). The wall's task menu has no date row, and the phone answers the same sentence with "Rescheduling not yet supported" (`PhoneCaptureViewModel.kt:474`). So an overdue task he has already dealt with in his head keeps asking to be re-decided every time he walks past.
- **Tasks and events live on separate pages.** A task due Thursday does not appear on Thursday in any calendar view; no calendar file reads `dueDate`. To know what Thursday holds he reads two pages and joins them himself.

### Job 2: remembering where he needs to be

This is the thinnest of the four jobs.

- **The wall's main page shows no events at all.** The tasks page, and the dimmed wall, never mention the calendar. He has to turn to the page switcher and click to learn he is due somewhere in forty minutes. The phone does better: its Today tab lists today's remaining events (`ui/screens/PhoneTodayScreen.kt:219`).
- **The app knows the address and never says it.** Every event's location and description are fetched and kept (`data/repository/GoogleCalendarRepository.kt:275-276`) and no screen reads either one. Clicking an ordinary event on the wall only highlights it (`ui/screens/CalendarScreen.kt:943-945`). The phone's schedule row is a time and a title (`PhoneTodayScreen.kt:344-368`). "Where is it?" still means opening Google Calendar.
- **Only one calendar is read.** Both modes read the primary calendar. An event on a shared family calendar or a work calendar never appears anywhere. The wall loads the list of calendars and has a function to switch between them, but nothing on screen calls it (`CalendarScreen.kt:107` takes `onSelectCalendar` and never uses it).
- **The phone's schedule ends at midnight.** It asks for today only (`PhoneCaptureViewModel.kt:700-704`). At ten at night the section is empty, and tomorrow's 8:30 appointment is still his to remember.

### Job 3: deciding what to do next

The day planner is the app's answer here, and it is good once he starts it. The gaps are around it.

- **After he accepts a plan, the dimmed wall ignores it.** The quiet screen picks its two or three tasks by due date alone (`ui/components/NextActionSpotlight.kt:52-80`). It does not look at what the plan put at this hour, and it does not look at priority either, although the full list is sorted by priority (`data/model/Task.kt:62-69`). So the plan lives on the calendar page and the glance from across the room says something else.
- **The planner works with less than the app knows.** It gets event titles and times but not locations, so it cannot leave travel time. It gets one word of weather for the whole day ("RAIN"), so it cannot put the outdoor errand before the rain. On the phone it gets no weather, no due dates, no priorities and no energy setting at all (`PhoneCaptureViewModel.kt:533-544`). He ends up correcting the plan by voice with things the app already had.
- **Asking the app a question gets him almost nothing.** "What do I have today?" on the wall shows a fixed count for a few seconds (`TaskWallViewModel.kt:1063-1083`). On the phone the sheet just closes (`PhoneCaptureViewModel.kt:477-479`).

### Job 4: catching a thought before it's lost

Voice capture is the strongest part of the app: many tasks in one breath, subtasks, clock times that become events, a suggested new list, a retry that keeps his words.

What is left with him:

- **A correction makes a second task.** "Actually make that Friday" is saved as a new task beside the first (`capture/VoiceCommandExecutor.kt:239-248`). He has to find and delete the wrong one.
- **Detail has nowhere to go.** A spoken task is saved with a title and no notes (`VoiceCommandExecutor.kt:257-259` passes null for the note text). "Call the dentist, ask about the crown and the invoice" either becomes a long title or loses the second half.
- **The phone does not tell him a task already exists.** The wall's draft card says "Similar task already exists" (`ui/screens/TaskWallVoiceOverlay.kt:217-223`); the phone's draft sheet never reads that field. Neither mode offers to skip the duplicate.

## Ideas, best first

### 1. A recurring task comes back however he finished it

He ticks "Water the plants" on his phone at the nursery, or says "I did the recycling" to the wall, and next week's copy appears exactly as it does when he clicks the encoder.

This removes the need to remember which way of finishing a task is the safe one, and the slow discovery that a chore has gone missing. It adds nothing to any screen.

The work is already written: `spawnNextRecurrence` (`TaskWallViewModel.kt:766-781`) makes the next copy, but only `completeTask` calls it (line 745). The phone's `toggleTaskCompletion` (`PhoneCaptureViewModel.kt:283-320`) and the shared voice `complete` (`VoiceCommandExecutor.kt:91`) go straight to the repository. Moving the respawn next to the shared complete call covers all four paths. One caution for whoever does it: the respawn rebuilds the note text without the saved time-of-day preference (`TaskWallViewModel.kt:769`), so that should be carried across at the same time. This reads as a defect as much as an opportunity. Cost: small.

### 2. Put a task off without speaking

On the wall he double-clicks an overdue task, turns to "Move to", clicks, and picks Tomorrow, Saturday, Next week or No date. The amber goes. On the phone the same choices sit in the task's menu, and "move the dentist call to Friday" works by voice as it does on the wall.

This removes the repeated re-deciding of a task he has already chosen to defer. An amber task he cannot quiet is exactly the kind of low anxiety the wall is meant to avoid. It adds one row to a menu that only opens when asked.

`updateTaskDueDate` exists and clears a date when given null (`data/repository/TasksRepository.kt:29-33`, `GoogleTasksRepository.kt:136-155`). The wall menu already has a row that opens a sub-menu with a Back row, used for priority (`ui/screens/TaskWallScreen.kt:323-338`, `ui/components/TaskContextMenu.kt:45-52`), so the encoder path is a copy of a working pattern. The phone's voice branch is one line that returns an error (`PhoneCaptureViewModel.kt:473-475`) where the wall has a working handler to copy (`TaskWallViewModel.kt:1036-1060`). The phone's row menu today holds Delete only (`ui/components/PhoneTaskItem.kt:179`). Cost: small for each of the three pieces.

### 3. Show where the event is

On the phone's Today tab, "2:30 Dentist" gains a quiet second line: "Oak Bay Dental, 2020 Cadboro Bay Rd". On the wall's 3-day view, clicking an ordinary event opens a small card with its time, place and the first lines of its notes, and a Close row.

This removes the trip to Google Calendar for an address or a door code. It adds no noise: the phone line appears only when the event has a location, and the wall card opens only on a click that today does nothing useful.

`CalendarEvent.location` and `description` are already filled for every event (`GoogleCalendarRepository.kt:275-276`, `data/model/CalendarEvent.kt:19-20`). `ScheduleEntry` (`capture/DayPlanTimeline.kt:40-47`) needs one more field. On the wall, the click already arrives with the event (`CalendarScreen.kt:938-946`), and `EventActionMenu` (`ui/components/EventActionMenu.kt:26`) is a ready model of a card the encoder can leave. The description of an event the app made itself holds its own tags (`[todowallapp:task:...]`, `[Day Organizer]`), so those need stripping before display. Cost: small.

### 4. The next event, on the page he actually looks at

On the wall's tasks page he sees one muted line, for example "Next: Dentist 2:30", and after the day's last event the line is gone.

This removes the turn-and-click to the calendar page just to check whether anything is coming. For an always-on display, that check is most of what job 2 is.

It has to be done carefully to add no noise. It should be one line of secondary text, never coral or amber, and not a stop for the encoder. It must not grow the clock header, which design decision 7 holds under about 48 dp. I am not proposing it for the dimmed quiet screen: decision 9 says that screen shows two or three tasks and nothing else, so putting an event there is the owner's call to change the decision, not a detail of building this.

The phone already has the logic: `todayScheduleEntries` (`DayPlanTimeline.kt:57-70`) returns today's remaining events in order. The wall cannot reuse the events it holds for the calendar page, because those cover whatever range that page is parked on (`TaskWallViewModel.kt:1454-1482`), which may be next month. It already has a separate today-only fetch for Claude (`TaskWallViewModel.kt:326-340`) that shows how. Cost: medium, mostly for the layout in landscape and portrait.

### 5. Read all of his calendars

A hockey practice on the family calendar, or a meeting on a work calendar he subscribes to, shows on the wall and on the phone beside his own events.

This removes the largest hole in "where do I need to be": today the wall can look complete while missing every event that is not on the primary calendar. A wall that shows a free afternoon when there is not one is worse than no wall. It adds no chrome; events simply appear where events already go.

Part of this exists. `getCalendars` is written (`GoogleCalendarRepository.kt:69-86`), the wall calls it at sign-in and keeps the list (`TaskWallViewModel.kt:1760-1789`), and `getEventsForDateRange` takes a calendar id (`GoogleCalendarRepository.kt:88-92`). What is missing is reading more than one: both modes pass a single id, and the wall's `selectCalendar` (`TaskWallViewModel.kt:1427`) has no caller on screen. Reading each calendar in turn and merging the lists is the simple version; a settings row to leave one out can come later.

One thing to check before costing this. The app asks Google for the events-only permission (`auth/GoogleAuthManager.kt:29`), and I believe listing calendars needs a wider one. If so, the list fails today and he would see "Calendar API denied access (403)" (`TaskWallViewModel.kt:1829`), and this idea would also need him to grant a new permission on both devices. I could not check that without the device. Cost: medium if the list already loads, large if the permission has to change.

### 6. The dimmed wall follows the plan, and priority

After he accepts a day plan, the quiet screen shows the task the plan put at this hour first, then the next one. With no plan, a high-priority task outranks a normal one due the same day.

This removes the gap between "I planned my day" and "what is the wall telling me to do now". It stays inside decision 9: still two or three tasks, still faint text, just better chosen.

Everything needed is in state. `scheduledTaskTimes` maps a task to the start of its calendar block (`TaskWallViewModel.kt:101`, filled at 1486-1508) and already drives the "Scheduled" badge on task cards. `computeNextActions` (`NextActionSpotlight.kt:52-80`) is a pure function that takes the tasks and would take that map. Priority is one more `thenBy`, and the ranking to copy is `taskDisplayComparator` (`Task.kt:62-69`). The same function feeds the phone's "Next up" row (`PhoneTodayScreen.kt:154-159`). One limit: the map only knows blocks in the range the calendar page last loaded, so a calendar parked on another month would hide today's plan from it; idea 4's today-only fetch fixes both. Cost: small.

### 7. A spoken question gets an answer

He asks the wall "what's left for today?" and the card reads "Two things: the dentist at 2:30 and the brake pads, which are due today." It stays until he clicks Dismiss. The phone shows the same sentence in its sheet.

This removes scanning the list and the calendar to answer a question he has just asked out loud. It appears only when asked, on a card that already exists.

Claude is already called for every question and already told the intent is a query (`capture/repository/ClaudePrompts.kt:317`). It is sent the open tasks and today's events. Its reply already has a free-text field, `clarification`, that both draft cards show (`TaskWallVoiceOverlay.kt:273-281`, `ui/components/PhoneVoiceBottomSheet.kt:125-140`), and the wall card's button already says "Dismiss" for a query (`TaskWallVoiceOverlay.kt:297`). The work is a paragraph in the prompt telling Claude to put the answer there, and dropping the fixed count that replaces it (`TaskWallViewModel.kt:1063-1083`). To answer "what's due this week" the task lines sent with a voice capture need their due dates, which they do not carry today (`capture/VoiceParentLookup.kt:25-30` builds them from id, title and list only). Cost: small.

### 8. Tomorrow's first event, the evening before

At nine at night the phone's Today tab shows "Tomorrow: 8:30 Dentist" under an otherwise empty schedule. If idea 4 is built, the wall's line does the same once today's events are over.

This removes the bedtime check of tomorrow's calendar, and the alarm-setting worry that goes with it. It is one line, shown only when today has run out, and only the first event.

`getEventsForDateRange` takes a start and an end day (`data/repository/CalendarRepository.kt:28-32`); the phone passes today for both (`PhoneCaptureViewModel.kt:703`). `todayScheduleEntries` already drops events that have ended (`DayPlanTimeline.kt:66`), so the rule "today is empty, show tomorrow's first" sits beside it. Cost: small.

### 9. Give the planner what the app already knows

He says "plan my day" and the plan leaves twenty minutes before the dentist because it knows the dentist is across town, puts the dump run before the afternoon rain, and on the phone respects the same priorities and due dates as on the wall. He adjusts less.

This removes the corrections he now makes by voice with facts the app already holds. It adds nothing to any screen.

Four separate pieces, each small:

- Event locations. The lines sent to Claude are built from time and title only (`DayPlanTimeline.kt:73-81`, `TaskWallViewModel.kt:332-338`). The plan model already has a COMMUTE block type (`data/model/DayPlan.kt:42`).
- Weather with a shape. The free forecast arrives in three-hour steps, and the app folds each day down to its single most common condition (`data/repository/WeatherRepository.kt:292-301`), so a day with a wet afternoon reads as "CLOUDY". Temperature and chance of rain are in the same reply and are dropped when it is read (`WeatherRepository.kt:267-274`). Sending today's steps as one line ("dry until 14:00, rain after, high 6") is enough.
- The phone's missing context. The phone passes no weather although the weather repository is in the shared container (`di/AppContainer.kt:49`, `PhoneCaptureViewModel.kt:541`), no energy setting although it reads wake and sleep hours from the same settings (`PhoneCaptureViewModel.kt:175-177`), and task lines with no due date or priority (`PhoneCaptureViewModel.kt:539` against the wall's `TaskWallViewModel.kt:1110-1115`).
- Which forty tasks. The planner sees at most forty open tasks, cut in list order (`TaskWallViewModel.kt:1117`, `ClaudePrompts.kt:149`). With more than forty, an overdue task in a later list is never offered. Sorting by urgency and priority before the cut fixes it.

Cost: small for each piece, medium for all four.

### 10. "Actually make that Friday" changes the task

He adds "book the ferry for Thursday", realizes it is Friday, says so, and the task he just made moves. There is still one task.

This removes the clean-up after every spoken correction, which today leaves two tasks and the wrong one still on the wall.

The amend path is an add under another name (`VoiceCommandExecutor.kt:239-248`; the wall's comment at `TaskWallViewModel.kt:1085` says so). `createTask` returns the new task with its id (`TasksRepository.kt:39-45`), so the executor can remember the ids from the last add, and an amend can update the date with `updateTaskDueDate` or replace the task. A title change needs a new repository call, since there is none for titles today. Cost: medium.

### 11. Spoken detail goes into the task's notes

He says "call the dentist, ask about the crown and whether they got the invoice". The wall shows "Call the dentist" with the rest as a quiet second line, the way notes already look.

This removes the choice between a title too long to read from across the room and losing half the thought. It adds no new element: task cards already show notes under the title (`ui/components/TaskItem.kt:525-530`), and the details overlay scrolls them with the encoder.

The save path already takes note text; voice passes null for it (`VoiceCommandExecutor.kt:257-259`, `data/model/TaskMetadata.kt:145`). The work is one optional `notes` field in the voice reply (`capture/repository/ClaudeCaptureRepository.kt:137-170`), a line in the prompt, and a line on each draft card so he sees what will be saved. Cost: small.

### 12. Due tasks appear on their day in the calendar

In the week and 3-day views, Thursday's column shows "Renew insurance" as a quiet line in the all-day area, beside Thursday's events.

This removes joining two pages in his head to answer "what does Thursday hold?". To stay quiet it should be secondary text with the task's usual amber only if it is already due, at most two or three per day, and left out of the month view, where cells are already full (`ui/components/CalendarMonthView.kt:294`).

The calendar page already receives task information for the events that came from tasks (`CalendarScreen.kt:927-928` passes list titles and urgency by task id), and the all-day area exists in both views. Nothing in the calendar reads a task's due date yet. Clicking such a line could open the same task details the tasks page uses. Cost: medium.

## What each mode does

Taken from the code, not the docs.

| Feature | Wall | Phone |
|---|---|---|
| See all lists and subtasks | Yes, folders on one page | Yes, Lists tab, one list at a time |
| See what is due across lists | Amber on cards; filters in Search | Today tab: Overdue, Due today, Coming up |
| Complete and undo | Yes, 5 s undo | Yes, 5 s undo snackbar |
| Next copy of a recurring task on completion | Only by encoder or tap; not by voice | No |
| Delete | Yes, with undo | Yes, with a confirm, no undo |
| Change a due date | By voice only | No (voice replies "not yet supported") |
| Set priority | Yes, task menu | No; shows a flag for high |
| Make, edit, skip or remove a recurrence | Yes, task menu | No; shows a repeat mark |
| Reorder, pin to top | Yes | No |
| Task details and notes | Notes on the card; details overlay | Notes on the list page only; no details view |
| Search and filter | Filters by click; no way to type a search with the encoder | No |
| Voice add, complete, delete, amend | Yes | Yes |
| Voice question | Fixed count shown briefly | Sheet closes with no answer |
| Duplicate warning on a draft | Yes | No |
| Scan a handwritten list | No | Yes, with a retry queue |
| Today's events | Calendar page only | Today tab, next five |
| Month, week and 3-day calendar | Yes | No |
| Event location or notes | No | No |
| Put a task into a calendar slot | Yes | No |
| "Scheduled" time shown on a task | Yes | No |
| Remove or move a task's calendar block | Yes | No |
| Day planner | Yes, started by voice | Yes, by button or voice |
| Planner knows weather, energy setting, due dates, priority, focused list | Yes | No; events and wake and sleep hours only |
| Plan preview shows block notes and low confidence | Yes | No; time and title only |
| Remove a block from a plan | Yes | Yes |
| Plan undo | 8 s | 8 s snackbar |
| Weather | Calendar page: tint and icon per day | Nowhere, although Settings asks for the key and city |
| Other calendars | No; one calendar, no way to change it | No; primary only |
| Quiet and sleep dimming | Yes | Not applicable |
| Theme | Light hours or fixed | Follows the phone |
| Sync status | Header text and dot | "Updated 5 min ago" on Today |

## Fetched but unused

"Fetched" means it arrives in the reply the app already asks for. "Kept" means the app's own model holds it.

### Google Tasks

| Field | Fetched | Kept | Shown or used |
|---|---|---|---|
| title, due, status | Yes | Yes | Yes |
| notes | Yes | Yes, raw and with tags stripped | Wall card and details; phone list page; search |
| parent | Yes | Yes | Yes, indented subtasks |
| position | Yes | Yes | Sort order only |
| updated | Yes | Yes | Tie-break in sort only |
| completed (when it was done) | Yes | Yes | Orders the completed section (`ui/screens/TaskWallFocusModel.kt:169`); never shown |
| links (the email or document a task came from) | Yes | No | No |
| webViewLink | Yes | No | No |
| List's updated time | Yes | Yes | Folder ordering |
| Time-of-day preference (saved by the app in notes) | Yes | Yes | Sent to the wall's planner; shown on the wall's draft card; never on a task card, never on the phone |

### Google Calendar

| Field | Fetched | Kept | Shown or used |
|---|---|---|---|
| summary, start, end, all-day | Yes | Yes | Yes |
| location | Yes | Yes (`CalendarEvent.kt:20`) | No, nowhere |
| description | Yes | Yes (`CalendarEvent.kt:19`) | Only searched for the app's own tags |
| htmlLink | Yes | Yes (`CalendarEvent.kt:28`) | No |
| "Made by the day planner" flag | Worked out from description | Yes (`CalendarEvent.kt:29`) | No. `docs/claude/day-organizer.md` describes a badge on the clock header; no code reads the flag |
| attendees, conference link, colour, reminders | Yes, the request has no field filter | No | No |
| List of calendars | Yes, on the wall at sign-in (if the permission allows) | Yes, in wall state | Only to name the calendar in the header and to pick where a scheduled task is written |
| Events from other calendars | No | No | No |
| Events past the first 500 in a range | No (`GoogleCalendarRepository.kt:104`, no paging) | No | No |

### OpenWeatherMap

| Field | Fetched | Kept | Shown or used |
|---|---|---|---|
| Condition id per day | Yes | Yes, as one of six conditions | Wall calendar tint and icon; one word to the wall's planner |
| Days after today | Yes, 5 or 8 days | Yes | Wall calendar only |
| Three-hour steps within a day (free endpoint) | Yes | No, folded to the day's most common condition | No |
| Temperature, feels-like | Yes | No | No |
| Chance of rain, rain and snow amounts | Yes | No | No |
| Wind | Yes | No | No |
| Sunrise and sunset | Yes | No | No. The wall's light theme hours are set by hand |
| Hourly forecast and weather alerts (paid endpoint) | No, left out of the request on purpose (`WeatherRepository.kt:152`) | No | No |

### Claude

| What comes back | Kept | Shown or used |
|---|---|---|
| Per-task confidence on a voice draft | Yes | Only to auto-apply a spoken reschedule above 0.70 (`TaskWallViewModel.kt:1172`); never shown |
| duplicateOf | Yes | Wall draft shows a line; phone does not; neither offers to skip |
| clarification | Yes | Shown on both drafts |
| The answer to a spoken question | There is no field for it | Wall replaces it with a count; phone closes |
| Overall plan confidence | Yes (`DayPlan.kt:13`) | No |
| Block confidence, flexibility, notes | Yes | Wall preview only; notes also go into the event description |
| Plan summary and warning | Yes | Both modes |

## Written and working, with no way to reach it

- **Changing a due date.** `updateTaskDueDate` has one caller, the wall's voice path. See idea 2.
- **The web lookup for planning.** `fetchGroundingContext` (`ClaudeCaptureRepository.kt:554-616`) is never called, and the planner's `groundingContextProvider` (`capture/DayOrganizerCoordinator.kt:158`) is never given a value. The wall's Settings still has the switch, "Lets Claude check the web for weather and local events" (`ui/components/SettingsPanel.kt:567-574`), which is saved and has no effect. He may believe plans know about a holiday when they do not. Either pass the lookup to the planner when the switch is on, or remove the row; removing is the smaller job, and wiring it would add up to a minute's wait to every plan.
- **Switching calendars.** `selectCalendar` (`TaskWallViewModel.kt:1427`) and the `onSelectCalendar` parameter (`CalendarScreen.kt:107`) are wired to each other and to nothing on screen.
- **The "Your next move" card.** `NextActionSpotlight` (`NextActionSpotlight.kt:83`) is a finished composable that no screen shows. Its ranking function is used; the card is not.
- **Web lookup timing.** `lastGroundingLatencyMs` (`TaskWallViewModel.kt:187`) is exposed and read by nothing.
- **The phone's weather settings.** The phone asks for a city and a weather key "to show the weather" (`ui/screens/PhoneSettingsScreen.kt:214-217`) and shows weather nowhere. The key is shared, so it does feed the wall.
- **Typed search on the wall.** `setSearchQuery` exists and is passed to the search overlay, but the encoder cannot type, so on the wall only the five filters are reachable without touching the screen.
