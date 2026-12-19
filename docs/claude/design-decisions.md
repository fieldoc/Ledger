# Design Decisions (Binding Specs)

Load when implementing or modifying any of the nine pillars below. These are **finalized** — implementation must follow them exactly. Treat any divergence as a bug.

### 1. Task Completion Behavior
Completed tasks **drift to the bottom** of the list. The completed card animates downward into a "Completed" section; pending tasks close the gap smoothly. Ease-in-out, ~300ms reorder.

*Status (December 2026): the drift is built.* In `ui/screens/TaskWallFolderSection.kt` an open folder's rows are one loop keyed by task id, and a placement modifier (`driftPlacement`) glides a completed row down to the Completed group in 300 ms, ease-in-out, while the rows below it close the gap. It is not the lazy-list `animateItem`, because each folder is one card holding all its rows, so the folder does its own placement. The ripple still plays on the right card because of the same keys. The card inside the row starts fresh when the task completes or is restored (`key(task.isCompleted)` in `FolderTaskRow`), so it shows its completed or open look at once instead of fading into it: on the Android 6 wall tablet a restored card that faded back from its completed look was seen drawn with no border until the next full redraw.

*Status (December 2026): completed tasks fold behind one Completed row.* In the wall task view the completed tasks are no longer a stop each: they sit folded behind a single "Completed" row, which is one encoder stop with the usual coral glow. A click on that row (or a tap) unfolds the completed tasks, which become stops that can be clicked to restore, and a second click folds them again; every folder reopens folded. While it is folded, a task you complete still drifts down to the Completed row and fades out over about 800 ms before the rows close up, and focus stays in the open list.

### 2. Encoder Focus State: Gentle Glow
The focused card has a **soft, warm edge glow** — light coming from behind. Visible and unambiguous from 6+ feet. NOT a border highlight — a luminous halo. Implement as stacked, fading rings in the coral accent (`WallColors.accentPrimary`: `#FF8A6F` in dark theme, `#B83E25` in light) with `Modifier.wallFocusGlow`, not as a blurred shadow: shadow colours and blur masks need Android 9 and drew grey or hard edges on the Android 6 wall tablet. The same glow is used on task cards, folder headers, Month calendar cells, header buttons and the page and view switchers. A header button, folder header, Month cell or switcher also gets a 2 dp solid coral edge. A task card gets a 2 dp coral edge in light theme and only a thin edge (coral at 20%, 1 dp) in dark theme, where the glow itself is strong enough. Coral appears nowhere else except the one main action on a screen (selected tabs, the page dots and the Syncing pill read by weight and a neutral fill). The glow is the one place the wall uses coral on purpose; urgency never uses it, so a glowing card can never be confused with an overdue one.

### 3. Task Hierarchy: Indented Children with Connecting Line
Subtasks are **indented under their parent with a subtle vertical connecting line on the left**. The full hierarchy is **always visible** — never collapsed or hidden. If subtasks hide behind a tap, they stay in the user's head.

### 4. Multiple Lists: Accordion Folders
All lists in one scrollable view as collapsible folder sections.
- **Collapsed**: title + first task as faded, truncated text (ellipsis trailing). It is one line of `textMuted` under the progress bar, and is not shown while the wall is dimmed.
- **Expanded**: when encoder focus lands on the folder, it blooms open at full opacity. Focus leaves → settles back.
- **Ordering**: by urgency of children (nearest due date floats up). No due dates → most-recently-updated, then Google Tasks API order.
- **Transition**: ~300ms ease-in-out. Tasks fade in/out, not pop.

### 5. Voice Input: Full-Screen Dim + Waveform Visualizer
- Entire task list **dims** (similar to ambient).
- **Waveform visualizer** centered, responding to mic in real time.
- Style: thin lines, muted colour, smooth motion. NOT a flashy equalizer. The dim is the same in both themes, so the waveform and the Processing and Planning spinners are drawn in `WallColors.onScrim` and `onScrimMuted`, not in the theme's coral (deep coral was about 1.05 to 2:1 on the dim in light theme).
- **No live transcription text** during listening — the wall just listens quietly.
- On end: waveform fades, screen returns, then the draft card appears (#6).

### 6. Voice Confirmation: Preview Draft Card
- A **draft task card** appears at the top of the current list, visually distinct from committed tasks (subtle "draft" indicator).
- Transcribed text shown.
- **Click** = commit (syncs to Google Tasks, settles into place).
- **Twist** = navigate to edit/cancel options.
- Waits for explicit user action — no auto-commit, no timeout.

### 7. Clock Header: Minimal Corner Utility
Small, tucked into a corner. Tasks are the star. `bodyMedium` or `labelLarge` text with date beneath; total height under ~48dp.

### 8. Urgency: Amber Temperature Shift
Overdue, due today and due soon are **three strengths of one amber**, getting quieter as the date gets further away. Not coral, because coral is the focus glow and an overdue task would look focused. Not red, because red is an alarm and the wall should not alarm. Normal tasks use plain secondary text.

| Token | Dark theme | Light theme |
|---|---|---|
| `urgencyOverdue` | `#F2C06B` bright amber | `#9A5B00` |
| `urgencyDueToday` | `#D9B376` muted amber | `#B47A1E` |
| `urgencyDueSoon` | `#B8A88A` barely warm | `#9A8B6B` |
| `urgencyOverdueSubtle` | `#4A3818` badge background | `#F6E3C8` |

Use `WallColors.urgencyColor(urgency)` where you can. `WallColors.accentWarm` (a light coral, `#FFB4A2`, in dark theme and a dark coral, `#8A2C19`, in light) is a structural warm colour for completed states, icons and lines, not an urgency colour. There is **no** `urgencyWarm`.

### 9. Ambient Mode: Two-Tier System
**Tier 1 — Quiet Mode** (after 30s idle):
- Show only the next 2–3 upcoming/urgent tasks as faint text, plus one muted line in the header ("Last updated 06:40", in the same 24-hour format as the clock; with the day before the time, such as "Dec 13, 21:15", if it was not today) when the last sync failed or the data is more than 15 minutes old (twice the sync interval, if that is longer).
- Everything else fades, and the muted line is the only exception. Low brightness but readable on approach.
- **Daytime photos.** Quiet Mode slowly alternates between the dim task list and photos the owner picked from Google Photos (settings, Photos). The wall shows the tasks for 3 minutes, cross-fades over 5 s to one photo, holds it for 60 s, and cross-fades back; the photos go in shuffled order, all of them before any repeats, never the same one twice in a row. A photo shows only while the wall is Quiet, outside the sleep schedule, in a room that is not dark (the light sensor), with photos switched on and at least one saved. Sleep stays true black with no photos, and a dark room never gets a lit photo. When any of that stops being true the photo fades out over about 1 s, or about 0.4 s when the owner wakes the wall. A photo is drawn whole, fitted inside the screen, never cropped. The bands above and below it (or beside it) are filled with a heavily blurred copy of the same photo, zoomed to fill, at half strength, as most commercial photo frames do. Photo and bands are muted to keep them no louder than the dim task list: a little over half the colour, a slight warm shift, 85% brightness in the dark theme, and drawn at 85% (dark theme) or 80% (light theme) strength over the page colour. There is no text, clock or caption, and brightness stays at the Quiet level. The photo layer sits over both pages, draws only, and takes no key or touch, so the first input still only wakes the wall, as in every Quiet state. The timings and strengths are constants at the top of `ui/screens/WallPhotoCycle.kt`, and the rules are pinned by `WallPhotoCycleTest`.

**Tier 2 — Sleep Mode** (schedule or low ambient light):
- Screen fully dark (true black, OLED-friendly).
- Triggered by the configurable sleep schedule (e.g. 11pm–7am). Darkness is read by the device's **light sensor** (`Sensor.TYPE_LIGHT`, below 10 lux for 30 s with no input), not the camera.
- **A dark room outside the sleep schedule goes to Quiet Mode, not Sleep.** The light sensor only moves the wall out of Active, to Quiet outside the schedule and to Sleep inside it, which is what the 30 s idle timer already does. This is the current behaviour and a unit test pins it (`TaskWallAmbientTest`); whether darkness alone should give true black is an open owner decision.
- Sleep ends by itself when the sleep schedule ends: the wall returns to Quiet Mode.
- Encoder instantly wakes from either tier.
- Essential for bedroom installations.
