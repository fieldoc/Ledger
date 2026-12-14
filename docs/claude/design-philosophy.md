# Design Philosophy & UX Principles

Load when touching anything under `ui/`, theming, animation, typography/spacing, encoder UX, or task-completion feel. The core promise is "calm productivity" — a wall device that holds complexity without shouting.

## Visual Identity

**The UI communicates:**
- **Calm productivity** — a quiet confidence. Feels like a well-organized desk, not a busy dashboard.
- **Controlled depth** — subtle elevation, soft shadows, layering that implies physicality without shouting.
- **Slight tactility without playfulness** — surfaces feel real and considered. Matte, not glossy bouncing buttons.
- **Enterprise-ready but human** — professional enough for an office wall, warm enough for a kitchen.

**The UI is NOT:**
- Experimental, trendy, or highly animated
- Visually loud or high-contrast for its own sake
- Gamified (no badges, streaks, rewards, dopamine hooks)

## Motion & Transitions

- Fluid and elegant, never flashy. Every animation must guide attention or confirm an action.
- Subtle easing curves (ease-in-out, decelerate) over springy/bouncy physics.
- Duration sweet spot: **200–350ms**. Nothing should feel sluggish or snappy.
- State changes (completion, list switch, sync) should feel like inevitable progressions, not events.

## Typography & Spacing

- Generous whitespace. Let content breathe.
- Typographic hierarchy does the heavy lifting — not color or iconography.
- Favor weight and size contrast over color contrast.
- One typeface, Inter, bundled in `res/font` (nothing is fetched at run time, which matters on the Android 6 wall tablet). There is no Light weight.
- Two type scales on that one family: `WallTypography` is larger, for reading across a room, and `PhoneTypography` is compact. `LedgerTheme(phone = ...)` picks one.
- Spacing comes from the `Spacing` steps (4, 8, 12, 16, 24, 32 dp) and corners from the Material `Shapes` (4, 8, 12, 16, 28 dp).

## Color & Surface

- Warm, muted surfaces: a near-black warm brown in dark theme, a warm grey screen with white cards in light theme. No blue-grey or neutral graphite.
- **Coral is the one accent.** It is used only for the encoder focus glow and the one main action on a screen. In dark theme it is the softened `#FF8A6F`; in light theme it is the deep `#B83E25`. It is louder than the mint teal it replaced, so it never fills large areas and never decorates. If a screen has coral in two unrelated places, one of them is wrong.
- **Amber is reserved for urgency.** Overdue, due today and due soon are three strengths of amber (see decision 8), so an overdue task can never be mistaken for the focused one.
- Sage green marks day-plan blocks and the online dot. A coral online dot would read as an alert.
- Dark and light themes both feel intentional and complete, not one derived from the other.
- Text and shapes drawn straight on a dimming overlay (voice, day planner) use `WallColors.onScrim` and `onScrimMuted`, including the listening waveform and the Processing and Planning spinners, because the scrim is the same in both themes. Text on an accent fill uses `onAccent`. Neither follows the theme's text colours.

## Two modes, one system

Both modes share the palette, the font, the spacing steps and the corner shapes.

- **Wall: look only.** It keeps its layout, its larger type and all nine design decisions. It reads colours from `WallColors`.
- **Phone: look and structure.** Three bottom tabs (Today, Lists, Settings) built from the shared components in `ui/components/Shared.kt`.

## Phone screens

- One filled button per card. Other actions on the card are tonal or quiet text buttons.
- Labels and headings are in sentence case ("Due today", not "DUE TODAY").
- Rows sit in grouped, rounded blocks with thin dividers, not as loose bordered boxes.
- A 16 dp gutter on each side of the screen (`Spacing.gutter`), 8 dp between cards.
- Colours come from `MaterialTheme.colorScheme`, text styles from `MaterialTheme.typography`, sizes from `Spacing`. No raw hex values and no literal sp in a phone screen. The three exceptions still read `WallColors`, because the Material scheme has no role for them: urgency colours, the light-or-dark choice for the six list dot colours, and the sage of proposed day-plan blocks (`planAccent`), so that Accept is the only coral thing on the planner sheet.
- Undo is a snackbar, not a toast.

## Interaction Design

- Display-first device — interactive moments must feel deliberate and premium.
- Generous touch targets (wall mounted = less precision).
- Feedback is immediate but restrained — a gentle state shift, not a celebration.

## Rotary Encoder Input (Physical Hardware)

ESP32 BLE HID emulating a keyboard. **Only 3 inputs exist:** rotate CW, rotate CCW, click. There are no letter keys, no Escape, no Shift. Never propose keyboard shortcuts that require any other key — they are unreachable.

**Mapping:**
- Rotate → scroll/navigate (CW = down/right, CCW = up/left). This holds on every wall screen: the tasks page, calendar page, context menu, pickers, settings and the planner all move down or forward on a clockwise turn.
- Click → select / confirm / toggle completion. On a task the single click acts only after the double-click window has passed, so a double-click can never also complete the task.
- Double-click on focused task → context menu. The window is the constant `DOUBLE_CLICK_WINDOW_MS` (350 ms).
- **Hold/long-press is NOT supported in hardware** — all hold-timing code was removed 2026-04-02.

**Design implications:**
- The UI must always show a clear, visible focus state. The user must always know which item the encoder points at.
- Focus moves smoothly with the physical rotation. One detent = one item. No drift.
- All core actions must be reachable via sequential focus + click. Touch is secondary.
- Focus order, tasks page: Tasks/Calendar switcher, Voice, Search, Settings, then folder headers and tasks. Calendar page: Tasks/Calendar switcher, Voice, Settings, Previous, Next, the view-mode control, then the grid. Both pages start with the switcher and then Voice and keep Settings after them, but Search exists only on the tasks page. Turning counter-clockwise at the switcher stays on it, on both pages, unless an undo toast is showing, when the first turn moves onto the toast and the next releases it back to the switcher. On both pages the header reads left to right in that order, starting with the switcher at the left end.
- **Every overlay can be used and closed with rotate and click alone.** That covers the context menu, task detail, search, the pickers, the recurrence picker, the day planner, the event menu, the voice preview and settings. Each has a visible Close, Cancel or Back row that rotation can reach, and its lists scroll to follow focus. An overlay the encoder cannot leave is a bug.
- **Rotation moves focus and never changes a value.** The exceptions are modes entered by a click on purpose: the recurrence picker's field rows and the two hour rows in settings (rotate changes the value, click moves on or leaves), and reorder mode (rotate moves the task, click confirms).
- **The calendar view changes only on a click**, either on the view-mode control (Month, Week, 3-Day, Month) or on a day, which drills in one level. Rotation, syncing and page changes never change it. The choice is saved and is the view the wall opens in next time.
- **The first input while the wall is dimmed only wakes it.** The click or turn is swallowed, along with the rest of the same gesture, so it cannot act on something the owner could not see. Input is only ever swallowed while the screen in front of the owner visibly shows the dimming, so the calendar page draws the same quiet fade and sleep black as the tasks page. Open overlays hold the wall awake.
- **Idle time is counted for the whole wall, not per page.** Input on the calendar page and every page change count as activity, so the tasks page is never dimmed behind the calendar.
- **Task clicks go through `EncoderClickDetector`** (`ui/screens/TaskWallFocusModel.kt`, with unit tests). It reads a click as single or double, and swallows the tail of any click already used for something else (waking the wall, an overlay row, undo, opening the menu), so half of a double-click never completes a task.
- **A click acts on what has focus, and Undo is a focus stop of its own.** While the undo toast shows (5 s for a completion) it sits one counter-clockwise detent before whatever had focus when it appeared. Turning counter-clockwise once puts the coral glow on the toast and a click there undoes; turning clockwise goes back to where focus was; turning counter-clockwise again releases the toast and moves one item up from there, so the knob is never stuck on it; when the toast times out focus is back there too. A click anywhere else is never Undo, so click, click completes two tasks in a row (focus moves to the next open task after a completion), and click, one detent back, click undoes. The day plan's 8 s Undo works the same way on both pages, one detent before the focus, and with both toasts showing, counter-clockwise goes task toast, then plan toast, then releases. Touch still works on the toast (`UndoFocus` in `TaskWallFocusModel.kt`, with unit tests).
- **Coral marks only the focused element and the one main action.** Focus is the coral glow plus a 2 dp coral edge, the same on header buttons, folder headers, Month calendar cells and the page and view switchers on both pages, and on task cards in light theme. A task card in dark theme keeps the glow with a thin edge (coral at 20%, 1 dp), because the glow is strong enough there. The selected tab, the current page dot, the Syncing pill, scheduled badges, priority pips and scheduled-task titles on the calendar are not coral: they read by weight and a neutral fill. Delete and error text use `WallColors.danger`, not Material's red, which sits next to coral.

## Task Completion Feel

Marking a task done is a **mini reward** — small, satisfying, premium. Think Apple haptic.

- **Haptic**: short, crisp pulse — a *thunk*, not a buzz. `HapticFeedbackConstants` or a tuned `VibrationEffect`.
- **Visual**: confident state change — task gently contracts, text softens, surface settles into "done". Like something clicking into place, not disappearing.
- **Avoid**: green checkmarks, confetti, particle effects, celebratory sounds, anything resembling a mobile-game reward.
- **Timing**: the haptic and the visual change land together. On a task, the single click acts only after the 350 ms double-click window has passed (so a double-click can open the menu without completing the task), so both arrive 350 ms after the click, not at the instant of it. The haptic and the visual never come apart.
