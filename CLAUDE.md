# CLAUDE.md

## Project

ToDoWallApp (GitHub repo name: Ledger) is an Android app in Kotlin and Jetpack Compose for an always-on wall display. It shows Google Tasks and Google Calendar, takes voice capture, and plans the day with Claude. The goal is to **take mental load off the user**, so their mind doesn't have to keep rehearsing tasks and schedules.

The test for any new feature: *does it remove a specific kind of mental overhead without adding visual noise?* If it demands attention or creates anxiety, it doesn't belong on the wall.

Two modes are chosen at first launch (`ModeSelectorScreen`, saved by `ModePreferenceRepository`):
- **WALL**: immersive kiosk driven by a rotary encoder (`TaskWallScreen`).
- **PHONE**: touch-first UI with three tabs, Today, Lists and Settings (`PhoneRoot`), in a bottom bar or a side rail in landscape. It has no calendar view, but the Today tab lists today's remaining events (only with calendar access) and has a Plan my day button that runs the shared day planner in a sheet (`PhoneDayPlanSheet`). Its Auto theme follows the phone's dark mode, not the wall's light hours.

## Hard constraint: the encoder has three inputs

Rotate clockwise, rotate counter-clockwise, click. It is an ESP32 sending BLE keyboard codes, but there are no letter keys, no Escape and no hold or long-press. Double-click on a focused task opens its context menu. Never design a feature or suggest a shortcut that needs any other input. Full mapping in `docs/claude/design-philosophy.md`.

## Build and test

```
gradlew assembleDebug
gradlew test
gradlew lint
gradlew connectedAndroidTest   # needs a device or emulator
```

`JAVA_HOME` is not set on this machine. From a shell, set it to Android Studio's bundled Java first (`C:/Program Files/Android/Android Studio/jbr`), which `gradle.properties` also points Gradle at. A full build, unit test and lint run takes about 5 minutes.

JDK 11 target, compileSdk 37.1, minSdk 23. The wall tablet (Lenovo Yoga Tab 3, YT3-850F) runs Android 6.0.1, so minSdk must stay at 23.

## Architecture

Single Activity, MVVM, one ViewModel per mode (`TaskWallViewModel`, `PhoneCaptureViewModel`). Repositories return `Result<T>` and run on `Dispatchers.IO`. Data comes from Google Tasks and Calendar, Claude (Anthropic), OpenWeatherMap and DataStore.

- `TodoWallApplication` owns one `AppContainer` (`di/AppContainer.kt`), a hand-written container (no Hilt) holding the single `GoogleAuthManager` and every repository. Each ViewModel builds through its `companion object Factory`. Never construct a repository or auth manager anywhere else: the wall and phone share the same instances.
- Voice commands (add, complete, delete, amend) run through `VoiceCommandExecutor`, shared by both ViewModels. Pure list logic is in `viewmodel/TaskListOps.kt`, wall settings in `WallSettingsRepository`.

- `TaskWallUiState` is the single source of truth, with separate flows for voice input, the day organizer, undo, settings and online status.
- Task completion updates the screen first and reverts if the API call fails. Undo lasts 5 s for a completion (on the phone also a delete or a spoken move) and 8 s for an accepted day plan. On the phone, undo is a snackbar.
- Both modes get the same voice prompt and the same day planner (`DayOrganizerCoordinator`); the phone builds its own through `AppContainer` repositories.
- Phone mode's screens are `PhoneTodayScreen`, `PhoneListsScreen` and `PhoneSettingsScreen` under `PhoneRoot`. They are built from the shared components in `ui/components/Shared.kt` (`AppCard`, `GroupedRow`, `SectionHeader` and so on).
- Sync runs every 5 min. `getTasks` pages through every result, so there is no 100-task cap.
- Calendar has three views: `MONTH` (default), `WEEK` and `THREE_DAY`. `CalendarScreen` is called from `MainActivity.kt`, not from `TaskWallScreen.kt`.
- The chosen calendar view is saved in `WallSettingsRepository` and only the user's own click may change it (`setCalendarViewMode`; Plan Day passes `persist = false`). Sync, rotation and page changes must never touch it.
- Kiosk mode in `MainActivity` re-applies immersive mode and keep-screen-on in `onResume` and `onWindowFocusChanged`.

## Gotchas

- The accent is coral (`WallColors.accentPrimary`), used only for the focus glow and the one main action. Urgency is three strengths of amber, never coral: `urgencyOverdue`, `urgencyDueToday`, `urgencyDueSoon` and `urgencyOverdueSubtle`. `accentWarm` is a light coral for completed states and structure. There is no `urgencyWarm`. Text on the voice and planning scrims uses `scrim`, `onScrim` and `onScrimMuted`; text on an accent fill uses `onAccent`.
- The wall reads colours from `WallColors`. Phone screens take colours from `MaterialTheme.colorScheme`, text styles from `MaterialTheme.typography` and sizes from `Spacing`, with no raw hex or literal sp. Urgency colours on the phone still come from `WallColors`.
- The font is Inter, bundled in `res/font`. `LedgerTheme(phone = ...)` picks `PhoneTypography` (compact) or `WallTypography` (larger, for reading across a room).
- Every wall overlay must be closable and fully usable with rotate and click. Check this for any new overlay.
- Single and double clicks on a task go through `EncoderClickDetector` in `ui/screens/TaskWallFocusModel.kt`, which has unit tests (`EncoderClickDetectorTest`). Route any new click handling through it, or a double-click can complete a task.
- Weather tints (`data/model/WeatherCondition.kt`) are small warm shifts of the page colour, one pair per theme, not separate colours. Keep them barely visible.
- Times are parsed in `ZoneId.systemDefault()`. Due dates are `LocalDate`; completed and updated times are `LocalDateTime`. Core library desugaring is on for `java.time` below API 26.
- Google sign-in needs the SHA-1 of both debug and release keystores registered in Google Cloud Console.
- `play-services-auth` is pinned at 21.6.0 because 22.0.0 removed `GoogleSignIn`.
- Compose BOM is held at 2026.09.00 (Material 3 1.4.0) and DataStore at 1.2.1, because Material 3 1.5.0 and DataStore 1.3.0 need Android 7 and would drop the wall tablet. Before raising any dependency, check that it still allows minSdk 23: setting minSdk to 23 makes the manifest merge fail on any library that does not.
- Claude model ids (`claude-haiku-5-5`, and `claude-sonnet-5-5` for the overload fallback) are constants in `capture/repository/ClaudeModels.kt`. Check them first if voice parsing starts failing with a 404 or 400. The API version is pinned to `2026-10-21`, which rejects `temperature`, `top_p` and `top_k`, so never add them.
- Daytime photos (the Photos row in wall settings) use Google's Photos Picker API: it must be turned on for the project in Google Cloud Console, and the scope is `photospicker.mediaitems.readonly`. The wall asks for the scope the first time, and Google's consent screen needs a finger on the touchscreen. Picked photos are copied into `filesDir/wall_photos` (`WallPhotoStore`), so the wall never depends on Google's expiring links; never hold a `File` from it for long, because a new pick deletes the old files. The slideshow is in `ui/screens/WallPhotoCycle.kt` and `WallPhotoLayer.kt`, drawn over the pager in `MainActivity`.
- The Claude API key is saved by `ClaudeKeyStore` (pref file `claude_api_prefs`). A Gemini key from before the move is in a different file and is never read.
- `ThemeMode` lives in `data/model/ThemeMode.kt`.
- A tick on a purchase (an item in the Purchases list) goes through `PurchaseTickQueue` (`setPurchasesBought` in `PhoneCaptureViewModel`), never the plain completion toggle with its Undo snackbar: the queue is what makes it work with no signal, and `buildPhoneLists` applies waiting ticks so a refresh cannot undo them. Anything that changes a purchase's completed state on the phone must use it.
- The Google Tasks list titled "Ledger log" belongs to the nightly sorting job. `getTaskLists` leaves it out and the app must never show it, file into it or create it; only the phone's Nightly sorting page reads it (`getLedgerLogTasks`).
- Put Claude hooks in `.claude/settings.local.json` (not tracked), never in `.claude/settings.json`.

## Git

- Remote: `github.com/fieldoc/Ledger` (private). Conventional Commits with a scope, e.g. `fix(calendar): ...`.
- **`main` is the one timeline.** Graham works alone and uses Git only as a history he can roll back. He does not follow branches or worktrees, so never make him think about them: say what changed and that it is on `main`.
- **A worktree is only a private desk for one session**, so parallel sessions don't overwrite each other's files. It never holds a version of the app that Graham is expected to know about.
- **Land on `main` as soon as a change builds and passes `gradlew lint` and `gradlew test`**, in small steps, not at the end of the session and not after device testing. To land: commit, merge the current `main` into the worktree branch, settle any conflicts there, re-run the checks, then fast-forward `main` and push to GitHub. Half-finished work that doesn't build stays off `main`.
- **Start from the current `main`.** Merge `main` in before starting work and again before building anything for a device, so every session sees what the others have landed.
- **Devices only ever get a build of `main`.** Never install an APK built from a worktree branch that isn't yet on `main`: land first, then build from that exact commit and install. After each install, tag the commit (`wall-YYYY-MM-DD-HHmm` or `phone-...`) and tell Graham the commit and date, so "what is on the wall" always has one answer.
- **Roll back with a revert commit** on `main`, never by rewriting history. To put a device back, build and install the last tagged commit that worked.
- When the session's work is all on `main`, delete its branch and remove its worktree. Never end a session with work that exists only off `main` without saying so plainly.
- Never stage `*.hprof`, `nul`, `bash.exe.stackdump`, `local.properties` or other machine-specific files.
- A fresh worktree needs `local.properties` copied from the main checkout. Deep worktree paths can hit the Windows path-length limit in KSP or AAPT; if a build fails that way, build in the main checkout.

## Reference docs

Read the matching file before working in that area:
- `docs/claude/design-philosophy.md`: anything visual, motion, encoder behaviour, completion feel.
- `docs/claude/design-decisions.md`: the nine settled design specs (drift-to-bottom, glow focus, accordion folders, ambient tiers and so on). Departing from them is a bug.
- `docs/claude/voice-pipeline.md`: `voice/`, `capture/`, the Claude calls and the voice overlay.
- `docs/claude/day-organizer.md`: the day planner and plan undo.
- `docs/claude/purchase-list.md`: the purchase list and its nightly sorting job (script in `tools/nightly/`).
- `docs/claude/wall-tablet-flash-plan.md`: the plan for flashing the wall tablet to Android 7.1 or 10 so minSdk can rise to 24. Not started; read it before raising minSdk or unlocking the tablet.
