# Coral grouped redesign

Plan to bring ToDoWallApp onto the look and structure of Social Manager
(`Documents/SocialManager/android`, `ui/Theme.kt` and `ui/Components.kt`).
Written 2026-12-12. The Status section below says what is built.

## Status (2026-12-12)

Phase 1 (palette, bundled Inter, spacing and shapes) is committed. Phase 2 (shared
components in `ui/components/Shared.kt`) and phase 3 (the three-tab phone mode, with undo
as a snackbar) are committed together with the bug fixes from the audit listed in the
appendix. The sign-in screen and the mode selector were not touched by those commits, so
item 6 of phase 3 is not finished for them.

In progress: the wall re-skin (phase 4) and the review on the real tablet, which is the
only place the glow at 6 ft, the encoder order and the ambient brightness can be judged.
Phase 5 is not done apart from the documentation updates: some literal colours and many
literal font sizes and radii are still in the code, and the `WallColors` tokens that duplicate a
Material role are still there.

Where the build differs from the plan below: the phone's Today tab has no calendar events
and no "Plan my day" card, because phone mode has no calendar data and no day planning.

## What Social Manager's design system is

**The look ("Coral grouped").** Warm grey screens with white inset groups and cards.
Deep coral for the one main button and links, blush for tonal fills, amber for "soon"
labels and warnings. No shadows: cards are told apart by a ladder of surface tones,
which also works in dark mode (near-black warm background `#15110F`, cards `#2A2220`).
Inter is bundled in the app in four weights. Corners are 4, 8, 12, 16 and 28 dp.
Spacing is six named steps (4, 8, 12, 16, 24, 32 dp) with a 16 dp screen gutter and
8 dp between cards. Screens never use a raw hex value or a literal dp.

**The shared parts.** One card (`AppCard`, with Plain, Notice and Accent kinds), a
28 sp `ScreenTitle` with a subtitle line, `SectionHeader` with a count, inset grouped
rows with dividers, `EmptyState`, `CollapsibleSection`, `Pill`, chips for pick-one
choices, an end-aligned row of quiet text buttons, two dialog wrappers, and one
snackbar that offers Undo for every action.

**The structure.** Three bottom tabs: Today, People, Settings. Today opens with the
date, then an ask box, then cards in sections ordered by what needs him first
("Get back to", "Catch up with"), each card with at most one filled button. People is
a grouped list that opens a detail page. Settings is a page of grouped rows with the
rarely used parts folded shut.

## Where ToDoWallApp is today

- Soft graphite dark theme with a mint teal accent, rose as the warm accent and
  terracotta for overdue. Plus Jakarta Sans, fetched from Google Fonts at run time.
- Its own `WallColors` token set (26 tokens) beside a Material scheme that screens
  mostly ignore. No spacing tokens. About 130 literal colours, font sizes and corner
  radii sit in screen and component files.
- Phone mode is one screen: accordion of lists, a capture bar at the bottom, and
  bottom sheets for settings and voice. It has no calendar.
- Wall mode is a two-page pager (tasks, calendar) driven by the encoder, with overlays
  for the context menu, task detail, pickers, the day organizer and a 1,028-line
  settings panel.

## Three decisions to settle first

**1. Coral replaces teal as the accent, and urgency moves to amber.**
Coral and the current terracotta overdue colour are too close to share a screen: an
overdue task would look focused. So the focus glow becomes coral (which matches the
"soft, warm edge glow" wording of design decision 2 better than teal does), and
overdue, due today and due soon become three strengths of Social Manager's amber.
This rewrites design decision 8. Recommended.
The alternative is to keep teal for focus and take only the warm surfaces and Inter,
which leaves the two apps looking related but not the same.

**2. The wall takes the look but keeps its layout.**
The encoder has three inputs, and the nine design decisions (accordion folders, glow
focus, drift to bottom, ambient tiers) are built around that. Bottom tabs and tap
menus would be a step back there. The wall gets the colours, font, shapes, spacing and
grouped settings rows, and nothing moves. Recommended.

**3. The phone takes the structure as well: three tabs.**
- **Today**: the date with a sync line ("Updated 5 min ago", or "Offline"), then an "Add
  something" card at the top with Speak (the one filled button) and Scan beside it, where
  Social Manager has its ask box. Any error and any scans waiting to retry come next.
  Then "Overdue", "Due today" and "Coming up" (due within two days), each listing open
  tasks with their own due date from every list. Phone mode has no calendar data and no
  day planning, so there are no calendar events and no "Plan my day" card. When nothing is
  due, the empty state says "Nothing due today" and a "Next up" row names the one next
  task.
- **Lists**: every Google Tasks list as a grouped row with its open count, opening a
  list page with the full subtask hierarchy.
- **Settings**: a page of grouped rows replacing the bottom sheet.
The Today tab is new behaviour, not a re-skin, and is the largest single piece of
work. Recommended, because it is the part of Social Manager that does the most to
take load off: it answers "what needs me now" without opening a list.
The alternative is to keep the single accordion screen and only restyle it.

## Phases

Each phase builds, passes lint and tests, and lands on `main` on its own.

### Phase 1: foundation (no screen should look broken afterward)

1. Copy the four Inter files into `res/font` and build the font family from them.
   Remove the Google Fonts provider, its dependency and `font_certs.xml`. This also
   stops the wall tablet depending on Play Services for its typeface.
2. Replace both Material colour schemes with the coral light and dark schemes,
   value for value.
3. Keep `WallColors`, but point each token at the new palette so nothing fails to
   compile: surfaces to the surface ladder, `accentPrimary` to coral, urgency tokens
   to amber, `planAccent` to a sage that sits with coral, `surfaceBlack` stays true
   black for sleep mode. Tokens that end up equal to a Material role are marked for
   removal in phase 5.
4. Add the `Spacing` object and the 4/8/12/16/28 `Shapes`.
5. Two type scales on one family. The phone uses Social Manager's sizes exactly. The
   wall keeps its larger sizes for reading from 6 ft (2 m), only switching to Inter.

### Phase 2: shared components

Port into `ui/components/Shared.kt`: `AppCard`, `ScreenTitle`, `SectionHeader`,
`Grouped`, `GroupedRow`, `GroupDivider`, `EmptyState`, `CollapsibleSection`, `Pill`,
`Segmented`, `QuietActions`, `IconLine`, `TextEntryDialog`, `ConfirmDialog`.
The six avatar colours become six list colours: each Google Tasks list gets a small
stable colour dot, the same in both modes.
Not carried over: avatars, contact tiles, reply ideas, the ask chips.

### Phase 3: phone

1. Bottom navigation with the blush indicator, and the three tabs from decision 3.
2. Today tab, built from `AppCard` and `SectionHeader`. One filled button per card at
   most.
3. Lists tab and list page, replacing `PhoneAccordionSection`.
4. Settings page from grouped rows, replacing `PhoneSettingsSheet`. Claude key,
   weather and sleep schedule go in closed `CollapsibleSection`s.
5. One snackbar with Undo replaces `UndoToast` on the phone. Timings stay 5 s for a
   completion and 8 s for an accepted plan.
6. Voice sheet, capture preview, promotion sheet, sign-in and mode selector restyled.

### Phase 4: wall

1. Task cards, folder headers and chrome on the surface ladder, with the coral glow.
   Check the glow from 6 ft on the tablet itself in both themes.
2. Completion: the settle animation and haptic are unchanged, only colours move.
3. Settings panel rebuilt as grouped rows. Each row is one encoder stop.
4. Overlays (context menu, task detail, pickers, recurrence, day organizer, voice)
   on the dialog surface tone with 28 dp corners.
5. Calendar month, week and three-day views recoloured. The weather tint and the
   sage plan blocks need a look against the warm background.
6. Ambient quiet mode re-tuned for the warmer text colour. Sleep stays true black.

### Phase 5: clean up and write it down

1. Replace the remaining literal colours, sizes and radii with tokens, and delete the
   `WallColors` tokens that duplicate a Material role.
2. Update `docs/claude/design-philosophy.md` (palette), `design-decisions.md`
   (decisions 2 and 8) and the colour gotcha in `CLAUDE.md`.

## What could go wrong

- **Coral on an always-on wall.** The philosophy doc says no saturated colours
  competing for attention. In dark mode the coral is the softened `#FF8A6F` and is
  used only for the glow and the one main action, but it is still warmer and louder
  than mint teal. This is the thing to judge on the real tablet before phase 4 goes
  further than task cards.
- **Android 6 on the wall tablet.** Nothing in the plan raises a dependency. Bundled
  fonts load through Compose on API 23.
- **Light theme on the wall.** The coral light scheme has white cards on warm grey,
  which is brighter than today's linen. Worth a look in a dark room.
- **Checks only the hardware can do.** Glow legibility at distance, encoder order
  through the rebuilt settings panel, and ambient brightness.

## Appendix: bugs found in the audit

Fixed in the commit that added the phone tabs (`e0cc10c`).

- White text on mint on the focused voice-preview button.
- Disabled Save and "Saved!" in wall settings washed out.
- Text on dark overlays vanishing in light theme.
- No encoder focus shown in the calendar voice preview.
- The task list, settings, task picker, day plan and context menu did not scroll to follow the encoder.
- Week view assumed a portrait-height screen.
- Month view sliced event lines in half.
- The voice preview could not scroll.
- Bottom toasts overlapped each other.
- Long titles squeezed the buttons beside them.
- The recurrence picker, search and task detail overlays could not be operated or closed with the encoder.
