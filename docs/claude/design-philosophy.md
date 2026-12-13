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
- Text drawn straight on a dimming overlay (voice, day planner) uses `WallColors.onScrim` and `onScrimMuted`, because the scrim is the same in both themes. Text on an accent fill uses `onAccent`. Neither follows the theme's text colours.

## Two modes, one system

Both modes share the palette, the font, the spacing steps and the corner shapes.

- **Wall: look only.** It keeps its layout, its larger type and all nine design decisions. It reads colours from `WallColors`.
- **Phone: look and structure.** Three bottom tabs (Today, Lists, Settings) built from the shared components in `ui/components/Shared.kt`.

## Phone screens

- One filled button per card. Other actions on the card are tonal or quiet text buttons.
- Labels and headings are in sentence case ("Due today", not "DUE TODAY").
- Rows sit in grouped, rounded blocks with thin dividers, not as loose bordered boxes.
- A 16 dp gutter on each side of the screen (`Spacing.gutter`), 8 dp between cards.
- Colours come from `MaterialTheme.colorScheme`, text styles from `MaterialTheme.typography`, sizes from `Spacing`. No raw hex values and no literal sp in a phone screen. The two exceptions: urgency colours and the light-or-dark choice for the six list dot colours still read `WallColors`, because the Material scheme has no urgency role.
- Undo is a snackbar, not a toast.

## Interaction Design

- Display-first device — interactive moments must feel deliberate and premium.
- Generous touch targets (wall mounted = less precision).
- Feedback is immediate but restrained — a gentle state shift, not a celebration.

## Rotary Encoder Input (Physical Hardware)

ESP32 BLE HID emulating a keyboard. **Only 3 inputs exist:** rotate CW, rotate CCW, click. There are no letter keys, no Escape, no Shift. Never propose keyboard shortcuts that require any other key — they are unreachable.

**Mapping:**
- Rotate → scroll/navigate (CW = down/right, CCW = up/left)
- Click → select / confirm / toggle completion
- Double-click on focused task → context menu (configurable: `DOUBLE_CLICK_WINDOW_MS`, default 350ms)
- **Hold/long-press is NOT supported in hardware** — all hold-timing code was removed 2026-04-02.

**Design implications:**
- The UI must always show a clear, visible focus state. The user must always know which item the encoder points at.
- Focus moves smoothly with the physical rotation. One detent = one item. No drift.
- All core actions must be reachable via sequential focus + click. Touch is secondary.
- Focus order (wall mode): ViewSwitcher → Voice button → Settings button → folder headers → tasks.
- **Every overlay must be closable, and fully usable, with rotate and click alone.** That covers the context menu, task detail, search, pickers, the recurrence picker, the day planner, the voice preview and settings. Each needs a visible Close or Cancel row that rotation can reach, and its lists must scroll to follow focus. An overlay the encoder cannot leave is a bug.
- Where an overlay has a value to adjust (the recurrence picker), rotate moves focus between rows, and click on a field row enters an adjust mode where rotate changes the value; click again to leave it.

## Task Completion Feel

Marking a task done is a **mini reward** — small, satisfying, premium. Think Apple haptic.

- **Haptic**: short, crisp pulse — a *thunk*, not a buzz. `HapticFeedbackConstants` or a tuned `VibrationEffect`.
- **Visual**: confident state change — task gently contracts, text softens, surface settles into "done". Like something clicking into place, not disappearing.
- **Avoid**: green checkmarks, confetti, particle effects, celebratory sounds, anything resembling a mobile-game reward.
- **Timing**: haptic, visual, and encoder click land **simultaneously**. Any delay breaks the illusion.
