# ToDoWallApp — Feature Map

> **Functional reference** of every implemented user-facing capability.
> Organized by interaction domain, not by file or class.
> Collapsible sections use `<details>` — click to expand in any Markdown viewer.
> Checked against the code on 15 December 2026. Where a section says "wall" or "phone", the feature is in that mode only.

---

<details open>
<summary><h2>Task Management</h2></summary>

<details>
<summary><h3>Viewing Tasks</h3></summary>

| Feature | Trigger | Details |
|---------|---------|---------|
| Accordion folder view | Automatic | All task lists shown as collapsible sections in a single scrollable view |
| Folder expand/collapse | Encoder focus lands on header | Blooms open (~300ms ease-in-out); tasks fade in. Collapses when focus leaves |
| Folder sort order | Automatic | Lists sorted by nearest child due date; fallback to most-recently-updated |
| Collapsed peek | Automatic | Collapsed folder shows first task as faded, truncated text |
| Subtask hierarchy | Always visible | Children indented with vertical connecting line on left — never collapsed |
| Subtask progress badge | Automatic | Shows "X/Y" (completed/total) on parent tasks |
| Task title | Displayed | Up to 2 lines, ellipsis overflow |
| Task notes | Displayed | Single line below title, secondary color, hidden when completed |
| Due date badge | Displayed | Relative labels ("Today", "Tomorrow", "Mon 3/15"), color-coded by urgency |
| Urgency color bar | Left edge (8dp) | Gradient bar changes color: normal / due-soon / due-today / overdue, three strengths of amber, brightest for overdue |
| Completed tasks section | Automatic | A completed task glides down into the "Completed" section in 300 ms (ease-in-out) while the rows below it close the gap |
| Completed visual state | Automatic | Strikethrough text, 35% opacity fade |

</details>

<details>
<summary><h3>Completing Tasks</h3></summary>

| Feature | Trigger | Details |
|---------|---------|---------|
| Toggle completion | Encoder click (on focused task) | Marks task done or undone, once the 350 ms double-click window has passed without a second click |
| Ripple animation | On completion | Visual ripple emanates from checkbox |
| Haptic feedback | On encoder actions | A short pulse through the system haptic feedback, with a different feel for moving focus, confirming and an error |
| Undo toast | After completion, delete or a spoken reschedule | 5-second window to restore; auto-dismisses. A spoken move puts the old due date back |
| Optimistic update | Immediate | UI updates instantly; reverts on API failure |

</details>

<details>
<summary><h3>Context Menu (Task Actions)</h3></summary>

| Feature | Trigger | Details |
|---------|---------|---------|
| Open context menu | Double-click on focused task | Shows action options. The window is the constant `DOUBLE_CLICK_WINDOW_MS` (350 ms) |
| View details | Context menu option | Opens the task's detail card |
| Priority | Context menu option | Sub-menu: High, Medium or Normal |
| Reorder, Pin to top | Context menu option | Moves the task within its list |
| Make recurring / Edit recurrence | Context menu option | Opens the repeat picker |
| Schedule task | Context menu option | Opens promotion draft (see Calendar > Task Promotion) |
| Delete task | Context menu option | Removes the task from Google Tasks. Undo lasts 5 seconds |
| Restore task | Context menu on completed task | Marks task incomplete again |
| Navigate options | Encoder rotate (while menu open) | Cycles through available actions |
| Confirm action | Encoder click (while menu open) | Executes selected action |
| Dismiss menu | Click the Close row (the last row; Back in the Priority sub-menu) | Closes menu without action |

</details>

<details>
<summary><h3>Task Selection & Focus</h3></summary>

| Feature | Trigger | Details |
|---------|---------|---------|
| Focus navigation | Encoder rotate CW/CCW | Moves highlight down/up through tasks and folder headers |
| Focus glow | Automatic on selected item | Soft warm edge halo (outer shadow in accent color, visible from 6+ feet) |
| Elevation shift | Automatic on selected item | 24dp shadow, filled background (`surfaceCard`) |
| Auto-scroll | On focus change | Keeps focused task visible in viewport |
| Urgency-tinted glow | Automatic | Focus glow color shifts to match task urgency level |
| Filters | Search button in the header | Narrows the list by filter (typed search was removed). Clear all puts everything back |

</details>

</details>

---

<details open>
<summary><h2>Voice Assistant (Claude AI)</h2></summary>

<details>
<summary><h3>Activating Voice Input</h3></summary>

| Feature | Trigger | Details |
|---------|---------|---------|
| Start voice input | Click header voice button | Screen dims, waveform visualizer appears, mic activates |
| Waveform visualizer | While listening | Thin-line audio waveform in accent color, responds to mic amplitude |
| Full-screen dim | While listening | Entire task list dims (like ambient mode) |
| Session limit | 120 seconds | Listening ends and what was heard is processed (`LISTENING_TIMEOUT_MS`) |
| Idle limit | 60 seconds with no speech | Ends the session quietly, back to Idle (`IDLE_TIMEOUT_MS`) |
| Pauses | Automatic | A pause does not end listening. The recognizer is restarted between pieces and the words are joined, so a long spoken list reaches Claude whole |
| Stop listening | Click encoder during listening, or tap the dim | Stops listening and processes captured speech. On the phone a Stop pill in the voice sheet does it |

</details>

<details>
<summary><h3>Voice Intents (What You Can Say)</h3></summary>

| Intent | Example Utterance | Behavior |
|--------|-------------------|----------|
| **Add task** | "Buy groceries tomorrow" | Creates new task with parsed title and due date |
| **Add with subtasks** | "Plan birthday party — book venue, send invites, order cake" | Creates parent task with child tasks |
| **Add to specific list** | "Add drill to the hardware list" | Routes task to named list |
| **Create new list** | "Create a shopping list and add milk" | Creates list then adds task to it |
| **Multi-task utterance** | "Buy groceries tomorrow and call the dentist by Friday" | Extracts multiple tasks from one sentence |
| **Complete task** | "Mark buy groceries as done" | Matches spoken text to existing task, completes it |
| **Delete task** | "Delete the dentist appointment" | Matches and removes existing task |
| **Reschedule task** | "Move groceries to Friday" | Changes the task's due date. A sure match runs at once on the wall (the phone shows a draft first); both offer Undo for 5 seconds. An unsure match shows a card with a Try again row on the wall |
| **Query tasks** | "What's on my list?" | Answers in one line: a message on the wall, the snackbar on the phone |
| **Amend last input** | "Actually, change that to Thursday" | Changes the single task the previous capture saved, within two minutes: title, due date, repeat, priority, preferred time, or a move to another existing list. With nothing to amend, it saves a new task |
| **Timed item** | "Drinks with Sam Friday at 6" | An item with a clock time becomes a one-hour calendar event, in the calendar chosen in Settings (a task with the time in the title when there is no calendar access). With a repeat ("every Tuesday at 2") it is a recurring event |
| **Plan my day** | "Plan my day" | Starts the day planner (see Day Planner) |

</details>

<details>
<summary><h3>AI Processing Features</h3></summary>

| Feature | Automatic | Details |
|---------|-----------|---------|
| Conversational noise stripping | Yes | Removes fillers ("um", "uh", "like"), hedging, self-corrections |
| Title shortening | Yes | Verbose speech → concise action phrase (e.g., "figure out the water heater" → "Check water heater") |
| Temporal reasoning | Yes | Parses "tomorrow", "Friday", "end of week", "in 3 days" into dates |
| Time-of-day preference | Yes | Extracts "morning", "afternoon", "evening" hints |
| List inference | Yes | Routes task to most appropriate list based on content |
| Duplicate detection | Yes | Notes "Similar task already exists" when a spoken task matches an existing title |
| Confidence scoring | Yes | Claude is told to ask for clarification when its overall confidence is below 0.5 |
| Repeat and priority | Yes | A spoken repeat ("every Monday") makes a repeating task, and a spoken priority is kept with the task |
| Weather | Yes | Claude is given today's weather name as context, on the wall and the phone |

</details>

<details>
<summary><h3>Voice Preview & Confirmation</h3></summary>

| Feature | Trigger | Details |
|---------|---------|---------|
| Draft card | After processing | Appears at top of current list, visually distinct from real tasks |
| Parsed task display | Automatic | Shows extracted title, due date, repeat, priority, similar-task note and target list. The phone's sheet lets you change the list; the wall's draft has no list chooser yet |
| Confirm | Encoder click | Commits task to Google Tasks, card settles into list |
| Cancel | Encoder navigate to cancel option + click | Discards draft, returns to normal view |
| No auto-commit | By design | Draft waits indefinitely for explicit user action |
| Multi-task preview | When multiple tasks parsed | Shows all extracted tasks in preview |

</details>

<details>
<summary><h3>Voice Error States</h3></summary>

| Error | Cause | User Sees |
|-------|-------|-----------|
| Nothing heard | A stop or the end of the session with no words | "Didn't catch that" (no retry, since there is nothing to replay) |
| Network error | No internet / API timeout | "No connection — check the wall is online" (the phone says "check your connection") |
| Recognition unavailable | Device doesn't support speech | "Speech recognition not available" |
| Claude busy or wrong key | Overloaded, or a bad API key | "Claude's busy — try again in a minute" or "Claude API key looks wrong — check Settings" |
| Claude parse failure | API error or unparseable input | A retryable error. Retry sends the same words again without recording them again |
| Parse takes too long | 60 seconds | "That took too long — try again" |
| No Claude key saved | No key in Settings | A one-task draft holding the raw words, with a note to add a key |
| Session limit | 120 seconds elapsed | Listening stops and what was captured is processed |
| Google sign-in expired | A task write is refused | The phone says so and renews the sign-in; if Google refuses, the wall goes to the sign-in screen |

</details>

</details>

---

<details open>
<summary><h2>Calendar</h2></summary>

<details>
<summary><h3>View Modes</h3></summary>

| Mode | Layout | Details |
|------|--------|---------|
| **Month** (default) | 7-column grid, up to 6 rows | Sun–Sat headers, square cells (aspectRatio 1:1), up to 3 event titles per day, "+N more" overflow |
| **Week** | 7-day vertical list | Today gets 1.4x height weight, tomorrow 1.2x, near-future 1.1x; up to 4 events for near days, 3 for distant |
| **3-Day** | Three day columns side by side | Shared time column, half-hour rows from 07:00, with a cursor the encoder moves one row per detent |
| View switching | View-mode control in the header (Month \| Week \| 3-Day) | A click moves Month, Week, 3-Day, then Month. Turning the dial never changes the view. The chosen view is saved and is the one the wall opens in |
| Drill-down | Click a day in Month or Week view | Month → Week → 3-Day, one level per click |

</details>

<details>
<summary><h3>Event Display</h3></summary>

| Feature | Details |
|---------|---------|
| Event chips | Time + title inline (compact) or time above title (full) depending on day proximity |
| Color bar | Left-side indicator: warm accent for promoted tasks, standard for regular events |
| All-day events | Labeled "All day" instead of time |
| Promoted task indicator | Warm orange accent distinguishes tasks promoted from the task wall |
| Overflow counter | "+2 more" when more events than display space allows |
| Time format | Lowercase "h:mm a" (e.g., "2:30 pm") |

</details>

<details>
<summary><h3>Task-to-Calendar Promotion</h3></summary>

| Feature | Trigger | Details |
|---------|---------|---------|
| Initiate promotion | Context menu → "Schedule task" on any pending task | Opens promotion draft UI |
| Duration cycling | Encoder rotate in promotion draft | Cycles through 15min, 30min, 1hr, 2hr options |
| Time adjustment | Encoder rotate on time field | Shifts start time forward/backward |
| Calendar selection | Encoder navigate to calendar picker | Choose target Google Calendar |
| Confirm promotion | Encoder click on confirm | Creates Google Calendar event, shows success toast |
| Cancel promotion | Navigate to cancel + click | Returns to normal view without creating event |
| Scheduled badge | After promotion | Task shows "Today 2:30 pm" or "Tomorrow 9:00 am" badge |

</details>

<details>
<summary><h3>Calendar Navigation</h3></summary>

| Feature | Trigger | Details |
|---------|---------|---------|
| Select day | Click/focus on day cell | Highlights day with primary accent border |
| Today highlight | Automatic | Today always has accent border + subtle background tint |
| Move by day | Encoder rotate in Month or Week view | One detent moves the selection one day. Turning back from the first day drawn goes to the header |
| Move by half hour | Encoder rotate in 3-Day view | One detent moves the cursor one half-hour row, rolling into the next or previous day column; past the last row the view moves on one day |
| Previous / next | Header buttons (encoder stops) | Step by a month, a week or a day, as the view draws |
| Title label | Calendar header bar | Month name and year in Month view, the date range in Week and 3-Day |
| Weather icons | On calendar day cells | Shows forecast condition icon per day |
| Weather tints | Automatic | Background color tint on cells based on weather condition |

</details>

<details>
<summary><h3>Calendar Sync</h3></summary>

| Feature | Details |
|---------|---------|
| Google Calendar read/write | Full two-way sync via Google Calendar API |
| Multiple calendar support | The Calendar row in wall Settings (shown with two or more writable calendars) picks where new events and day plans go; the choice is saved and the phone uses it too. The day planner and the phone's Today tab read that same calendar, and a choice made on the phone reaches a running wall without a restart |
| Event deletion | Can remove events from Google Calendar |
| Separate permission scope | Calendar access requested independently from Tasks; 403 handling with re-consent prompt |
| Event creation | Creates events with title, start/end time, calendar ID |

</details>

</details>

---

<details open>
<summary><h2>Day Planner (Claude AI)</h2></summary>

How it works is in `docs/claude/day-organizer.md`. It plans today only.

| Feature | Trigger | Details |
|---------|---------|---------|
| Plan my day | Settings or calendar page button (wall), Today tab button (phone), or saying "plan my day" | Listens once, then Claude fits today's tasks around today's calendar events, using the weather name, wake and sleep hours and the energy setting |
| One question | When an item could take hours more or less | Answer by voice, or Just plan it. Claude asks at most once |
| Save and plan my day | On a voice draft with two or more items due today and no clock time | Saves the tasks, then opens the planner for them |
| Plan preview | After planning | Blocks shown as ghost blocks on the 3-Day view (wall) or a timeline (phone). Click a block twice to remove it |
| Adjust | Adjust row or mic button | Change the plan by voice, up to ten changes |
| Accept | Accept row | Writes one calendar event per block to the calendar chosen in Settings, with 8 seconds of Undo |
| Failures | Calendar unreadable, request failed, write failed | A plain sentence with Try again (repeats only the failed step, so the plan is kept) and, for an unreadable calendar, Plan anyway |

</details>

---

<details open>
<summary><h2>Display Modes</h2></summary>

<details>
<summary><h3>Active Mode (Default)</h3></summary>

| Feature | Details |
|---------|---------|
| Full brightness | All elements at 100% opacity |
| Full interactivity | Encoder navigation, voice input, context menus all active |
| Real-time clock | Updates every second |
| Sync indicators | Green/red dot, relative time label, offline badge all visible |
| Settings button | Gear icon visible in header |

</details>

<details>
<summary><h3>Quiet Mode (Tier 1 Ambient)</h3></summary>

| Feature | Trigger | Details |
|---------|---------|---------|
| Activation | ~30 seconds of no interaction | Automatic transition |
| Simplified display | Automatic | Only the next 2–3 urgent tasks shown as faint text, plus one muted "Last updated" line when the last sync failed or the data is stale |
| Reduced opacity | Unselected items at 42%, selected at 90% | Low visual noise |
| Transparent cards | Automatic | Card backgrounds go transparent, no shadows |
| Hidden UI chrome | Automatic | Sync indicators, settings button, offline badge hidden |
| Gentle pulse | Automatic | The faint task text slowly brightens and dims (about 4 seconds each way) |
| Daytime photos | Settings → Photos | Quiet Mode alternates the dim task list with photos picked from Google Photos: tasks for 3 minutes, then one photo for 60 seconds. Photos show only outside the sleep schedule and in a room that is not dark. Sleep stays true black |
| Wake | First encoder input or touch | Returns to Active mode. That first input only wakes: it does nothing else |

</details>

<details>
<summary><h3>Sleep Mode (Tier 2 Ambient)</h3></summary>

| Feature | Trigger | Details |
|---------|---------|---------|
| True black screen | Schedule or light sensor | OLED-friendly, zero light emission |
| Sleep schedule | Configurable in Settings | e.g., 11pm–7am automatic sleep |
| Light sensor trigger | Light sensor (below 10 lux for 30 s, no input) | Dims the wall to Quiet Mode, or to Sleep inside the sleep schedule. A dark room outside the schedule does not go to true black |
| Wake | Any encoder interaction | Return to Quiet Mode when the sleep schedule ends by itself; any input wakes it at once. The first input only wakes |
| Bedroom-safe | By design | Eliminates light pollution for nightstand/bedroom installations |

</details>

<details>
<summary><h3>Theme System</h3></summary>

| Feature | Trigger | Details |
|---------|---------|---------|
| Dark theme | Default | Warm near-black surfaces with a coral accent and amber urgency ("Coral grouped") |
| Light theme | Settings toggle | Warm grey screen with white cards and a deep coral accent |
| Auto theme | Settings → Auto mode | On the wall, switches based on configurable light hours (e.g., 8am–6pm); on the phone, follows the phone's own light or dark setting |
| Light hours config | Settings panel | Set start/end hour for daily light theme window |

</details>

</details>

---

<details open>
<summary><h2>Clock & Status Bar</h2></summary>

<details>
<summary><h3>Time Display</h3></summary>

| Feature | Details |
|---------|---------|
| Real-time clock | HH:mm format, updates every second |
| Date display | "Day, Month #" format |
| Corner placement | Small footprint (~48dp height), tucked into corner — tasks are the star |

</details>

<details>
<summary><h3>Sync Status</h3></summary>

| Feature | Trigger | Details |
|---------|---------|---------|
| Sync indicator dot | Automatic | Green = online, Red = offline |
| Relative sync time | Automatic | "Synced just now" / "Synced 5m ago" / "Stale: last sync 45m ago" (from 30 minutes) / "Stale: last sync 2h ago" / "Sync failed. Last good 5m ago" |
| Tap-to-sync | Click sync status pill | Triggers immediate manual refresh |
| Sync spinner | During sync | Pulsing animation while syncing |
| Sync confirmation | After sync | "Synced" message for 2 seconds |
| Offline badge | No network | Red "OFFLINE" indicator |
| Auto-sync | Background | Every N minutes (1, 2, 5, 10, 15 or 30; default 5) |

</details>

</details>

---

<details open>
<summary><h2>Settings</h2></summary>

<details>
<summary><h3>Accessing Settings</h3></summary>

| Feature | Trigger | Details |
|---------|---------|---------|
| Open panel | Gear icon (top-right) | Overlay panel appears |
| Close panel | Click the Close row, tap the background, or Back | Dismisses overlay |
| Navigate options | Encoder rotate | Moves focus one row; rotation never changes a value |
| Change value | Encoder click on focused setting | Cycles through options, toggles a switch or runs an action. On the light-hours and sleep-hours rows a click enters an adjust mode where rotate changes the hour and click moves on or leaves. Switch mode and Sign out need a second click. The key and weather rows are typed by touch |

</details>

<details>
<summary><h3>Available Settings</h3></summary>

| Setting | Options | Persisted |
|---------|---------|-----------|
| Theme mode | Light / Dark / Auto | Yes (DataStore) |
| Light hours start | 0–23 (hour picker) | Yes |
| Light hours end | 0–23 (hour picker) | Yes |
| Sleep schedule start | Hour picker | Yes |
| Sleep schedule end | Hour picker | Yes |
| Sync interval | 1, 2, 5, 10, 15 or 30 minutes | Yes |
| Calendar | Writable calendars (shown with two or more; click moves to the next) | Yes (`selected_calendar_id`) |
| Energy profile | Morning person / Balanced / Night owl (used by the day planner; the phone's Settings has the same choice as "Most energy") | Yes |
| Photos | Pick daytime photos from Google Photos, on or off | Yes |
| Plan my day | Button at the top of the panel | Starts the day planner |
| Claude API key | Text input (save/clear) | Yes (secure) |
| Weather API key | Text input (save/clear) | Yes |
| Weather location | City name input | Yes |
| Display mode | Wall / Phone | Yes |
| Sign out | Button with confirmation | Clears local auth data |

</details>

</details>

---

<details open>
<summary><h2>Authentication</h2></summary>

| Feature | Trigger | Details |
|---------|---------|---------|
| Google Sign-In | App launch / sign-in button | OAuth2 flow with Tasks API scope |
| Silent sign-in | App start | Attempts auto-sign-in with 3-second timeout |
| Expired sign-in | A Google call is refused | The wall renews the sign-in silently once; if Google refuses, it goes to the sign-in screen with "Session expired. Sign in again.". Phone mode hands the same case to the wall |
| Calendar consent | First calendar access | Separate permission prompt (not bundled with Tasks) |
| Sign out | Settings → Sign Out | Clears credentials, returns to sign-in screen |
| Auth error display | On failure | Specific messages: network error, cancelled, scope denied |
| 403 re-consent | Calendar scope revoked | Prompts user to re-authorize calendar access |

</details>

---

<details open>
<summary><h2>Kiosk & Hardware</h2></summary>

<details>
<summary><h3>Immersive Display</h3></summary>

| Feature | Details |
|---------|---------|
| Full-screen mode | Hides status bar, navigation bar, system UI |
| Screen always on | `FLAG_KEEP_SCREEN_ON` prevents display timeout |
| Immersive sticky | System UI re-hidden on resume and window focus change |
| Not a launcher | The manifest has only the normal LAUNCHER entry; the app does not replace the home screen |

</details>

<details>
<summary><h3>Rotary Encoder (ESP32 BLE HID)</h3></summary>

| Input | Keycode Sent | App Action |
|-------|-------------|------------|
| Rotate CW | RIGHT_ARROW | Navigate down (next task/folder) |
| Rotate CCW | LEFT_ARROW | Navigate up (previous task/folder) |
| Click | RETURN | Select / confirm. On a task it completes it, after the 350 ms double-click window |
| Double-click | RETURN twice within 350 ms | Open the task's context menu |

There is no hold or long-press. The first input while the wall is dimmed only wakes it.

</details>

<details>
<summary><h3>Phone Mode</h3></summary>

| Feature | Details |
|---------|---------|
| Three tabs | Today, Lists and Settings, in a bottom bar (a side rail in landscape). Each tab keeps its open list and scroll position; tapping Lists again returns to the overview, and Back closes an open list, then goes to Today, then leaves the app |
| Today tab | Date and sync line, an "Add something" card (Speak, Scan), then Overdue, Due today and Coming up across all lists. When nothing is due, a "Next up" row names one task. Today's remaining events are listed with calendar access, and a Plan my day button opens the day planner. There is no calendar page |
| Lists tab | Every Google Tasks list as a grouped row with its open count; opening one shows its full subtask hierarchy |
| Settings tab | Page of grouped rows; the Claude key, weather and the day planner hours are in sections that start closed. The day planner section has Day starts at, Day ends at and Most energy |
| Task actions | Tap the checkbox to complete or restore; tap the rest of the row to show the whole title; the ⋮ button or a long press opens Rename, Move to list (top-level tasks) and Delete (with confirmation) |
| Undo | Snackbar with Undo for 5 seconds after completing a task, deleting one (by menu or voice) or a spoken reschedule. Undoing a delete makes the task again with a new id and without its subtasks |
| Spoken question | "What's on my list?" is answered in a snackbar |
| Day planner | The Plan my day button, or saying it, opens a sheet: Claude's question if any, the plan as a timeline (with Fixed time, source task and low-confidence notes under each block), Accept and Cancel, and Try again after a failure. Accept writes to the calendar chosen in Settings, with 8 seconds of Undo |
| One-tap voice | The filled Speak button on the Today tab starts voice capture |

</details>

</details>

---

<details>
<summary><h2>Not Yet Implemented</h2></summary>

| Feature | Description | Blocker |
|---------|-------------|---------|
| **Multi-day planning** | Planning more than today in one go | The planner only plans today |
| **List chooser on the wall's voice draft** | Change the target list before confirming, by encoder | Only the phone's draft sheet has it |
| **"Scheduled" mark on phone tasks** | Show that a task has been put on the calendar | The wall shows it, the phone does not |
| **Community Events** | Local event discovery with preference learning | Not started |
| **Habit Tracking** | Gentle streak dots for recurring task patterns | Not started |
| **Energy-aware task ordering** | Sorting the task list by energy | Not built. The energy setting only changes where the day planner puts harder tasks |

</details>
