# risk-android6 findings

Scope: things that break on the wall tablet because it runs Android 6.0.1 (API 23) with 2 GB of RAM, and lifecycle problems on a device that stays on for weeks. Read-only review. Nothing was run on the tablet. I did read the existing release build outputs in `app/build/outputs` (R8 mapping, seeds, the APK file list) and I checked the live certificate chains of the three services with `openssl s_client` from this PC.

## risk-android6-1: A Google auth error during sign-in crashes the app instead of showing "sign in again"

- Failure case: If Google answers the first task request after a sign-in with a 401, or Play services says the account needs attention (consent withdrawn, password changed, or Play services itself is mid-update), the owner sees Android's "Unfortunately, Ledger has stopped" dialog on the wall instead of the sign-in screen. The dialog needs a finger on OK, the encoder cannot dismiss it, and the same thing can happen again on the next start.
- Where: `app/src/main/java/com/example/todowallapp/viewmodel/TaskWallViewModel.kt:428-475` (`onSignedIn`), `:510-515` and `:541-544` (the re-throws), `:598-608` (`attemptReauthAndRetry` calling `onSignedIn`).
- Promise broken: none listed (closest is S7, repositories return `Result`; the comment in `util/ResultExt.kt:10-13` says the wall "must show that as a sync error rather than let it escape the ViewModel scope and crash the app").
- Trace:
  1. `loadTaskLists` re-throws any auth failure on purpose (`:512-514`), and `loadTasksForAllLists` does the same (`:541-544`), "so performRefresh can attempt re-auth".
  2. `performRefresh` does catch it (`suspendRunCatching` at `:658`). But `onSignedIn` also calls `loadTaskLists` (`:456`) inside a bare `viewModelScope.launch` with no catch (`:429`).
  3. `viewModelScope` has no exception handler, so the throw goes to the thread's default handler and the process dies.
  4. `onSignedIn` runs at every cold start (`checkAuthState`, `:402` and `:416`) and after every successful silent re-sign-in (`:605`).
  5. So the periodic sync path is: sync gets an auth error, `attemptReauthAndRetry` runs, silent sign-in succeeds from Google's cached account, `onSignedIn` is launched, its `loadTaskLists` hits the same auth error, and this time nothing catches it.
  6. `isAuthError` counts `UserRecoverableAuthIOException` (`GoogleTasksRepository.kt:249`). Its subclass `GooglePlayServicesAvailabilityIOException` is what the Google client throws while Play services is updating itself, which an always-on tablet does unattended.
- How sure: High that the throw is uncaught (read every line of the path). Medium on how often the trigger happens; I could not provoke a 401 or a Play services update on the tablet.
- Fix idea: Wrap the body of `onSignedIn` in `suspendRunCatching` and treat an auth failure there as "not signed in" with a message. Do not let `loadTaskLists` throw to callers that are not `performRefresh`.

## risk-android6-2: The encoder connecting or dropping restarts the whole screen

- Failure case: If the encoder's Bluetooth link drops and comes back (ESP32 reset, tablet Bluetooth hiccup, encoder moved out of range), the Activity is destroyed and rebuilt each time. The owner sees an open settings panel, context menu, task detail, search or recurrence picker vanish, focus jump back to the top, and at night a sleeping wall jump from black at 1 % brightness to the full page at normal brightness for 30 seconds. Encoder turns made during the rebuild are lost.
- Where: `app/src/main/AndroidManifest.xml:36` (`android:configChanges="orientation|screenSize|keyboardHidden"`). State that is lost: `MainActivity.kt:442` (`rememberAmbientTierState`), `:447-448`, `:473-474`; `ui/screens/TaskWallScreen.kt:267-305` (focus key, every `show…` overlay flag); the same pattern in `CalendarScreen.kt`.
- Promise broken: A5 in spirit (kiosk stays put), E9 (a dimmed wall is only woken by input), D9.
- Trace:
  1. The encoder is a BLE keyboard that sends arrow keys and Enter (`ModeSelectorScreen.kt:99-107`, `TaskWallScreen.kt:1010-1018`). To Android that is a hardware keyboard with a d-pad.
  2. The tablet has no keyboard of its own, so when the encoder connects the system configuration changes `keyboard` (none to QWERTY), `keyboardHidden` and `navigation` (none to d-pad). The reverse happens when it drops.
  3. The manifest only claims `keyboardHidden`. Android restarts an Activity unless every changed item is listed, so `keyboard` and `navigation` force a restart.
  4. Both ViewModels survive, so tasks, voice state and the day planner survive. Everything held with plain `remember` in the composition does not: the idle state starts again at ACTIVE (`TaskWallAmbient.kt:142-143`), and `LaunchedEffect(wallIdle.tier)` sets brightness back to system default (`MainActivity.kt:464-468`).
  5. The comment at `TaskWallScreen.kt:613-614` ("the activity handles orientation changes itself, so nothing is recreated") shows restarts were not expected.
- How sure: High on the Android rule and on what is lost. Medium on how often it happens: I could not check whether the ESP32 holds its link for weeks, or how Android 6 classifies this particular encoder. `adb shell dumpsys activity | grep -i config` before and after unplugging the encoder would settle it.
- Fix idea: Add `keyboard|navigation` (and `screenLayout|smallestScreenSize|uiMode` while there) to `configChanges`.

## risk-android6-3: A slow or failed silent sign-in leaves the wall on the sign-in screen for good

- Failure case: If the app's process restarts (after a crash, a memory kill, a reboot) and Google's silent sign-in takes longer than 3 seconds or has no network at that moment, the owner sees "Sign in with Google" instead of his tasks, and it stays that way until someone taps the button. The same happens while running if one silent re-sign-in fails after a 401. Nothing tries again, not even when Wi-Fi comes back.
- Where: `viewmodel/TaskWallViewModel.kt:399-421` (cold start, `SILENT_SIGN_IN_TIMEOUT_MS = 3_000L` at `:220`), `:608-613` (re-auth failure sets `NotAuthenticated`), `:296-309` and `:1750-1753` (connectivity and sync loops both skip when not authenticated), `auth/GoogleAuthManager.kt:66-70`.
- Promise broken: none listed.
- Trace:
  1. `isSignedIn()` is false whenever the stored account is expired (`GoogleAuthManager.kt:68`). Then `checkAuthState` shows the sign-in screen and gives `silentSignIn()` 3 seconds (`:411`).
  2. Silent sign-in is a call into Play services. On this tablet (2 GB, about 90 MB free before the slim-down per wall-tablet.md) Play services may itself be cold after a memory squeeze.
  3. On timeout or failure the state is `NotAuthenticated` (`:418`) and nothing schedules another try.
  4. `observeConnectivity` only refreshes when already authenticated (`:302`). The auto-sync loop is only started inside `onSignedIn` (`:473`), and even when running it `continue`s while not authenticated (`:1752`).
  5. The sign-in screen is a touch button; the encoder has no handler on it (`SignInScreen.kt:130`).
- How sure: High on "no retry". Low to medium on how often the 3 s limit is hit: I could not time Play services on the tablet, and I could not confirm whether `GoogleSignInAccount.isExpired` goes true after an hour when no ID token is requested (this build requests none, `GoogleAuthManager.kt:44-46`). If it never expires, the cold-start half of this goes away and only the re-auth half remains.
- Fix idea: While not authenticated in WALL mode, retry silent sign-in on a timer and whenever connectivity returns, and give the cold-start attempt far longer than 3 s before showing the button.

## risk-android6-4: A calendar page left in front overnight keeps showing the day it was opened

- Failure case: If the wall is left on the calendar page (it dims and sleeps there, promise K4), the 3-day view the next morning still starts on yesterday instead of today. After three nights today is no longer on screen at all. Week view stays on last week after a Saturday night, month view on last month after month end. The owner sees an old schedule and has to switch pages and back to fix it.
- Where: `MainActivity.kt:808-815` (the only place the date is set to today, keyed on page change), `ui/screens/CalendarScreen.kt:917-918` (`startDate = selectedDate`), `ui/components/Calendar3DayView.kt:128-134`, `viewmodel/TaskWallViewModel.kt:676-685` (sync reloads the range around the stale date).
- Promise broken: none listed (K2 says sync and rotation must not change the *view*; nothing covers the date).
- Trace:
  1. `LaunchedEffect(pagerState.currentPage, uiState.hasCalendarScope)` calls `selectCalendarDate(LocalDate.now())` only when the page index or calendar access changes.
  2. The tasks page has a midnight loop (`TaskWallScreen.kt:258-265`). The calendar page has none: no `midnight` or `LocalDate.now()` re-anchor in `CalendarScreen*.kt` apart from view switches (`:262`).
  3. Each 5-minute sync calls `loadCalendarRangeInternal(mode, selectedCalendarDate)` with the stale anchor, so the wrong days stay loaded.
  4. Waking the wall only restarts the idle timer (`MainActivity.kt:476-478`).
- How sure: Medium-high. I read the paths but did not run it past midnight. `selectionMemory` in `CalendarScreenModel.kt:283` mentions midnight, but only for choosing a date when the view is changed.
- Fix idea: Re-select today at midnight, and when the wall wakes from QUIET or SLEEP on the calendar page, unless the owner has moved the cursor since the page was entered.

## risk-android6-5: "Scheduled" badges on tasks are never cleared while the app runs

- Failure case: If the owner deletes a scheduled block from his phone's Google Calendar, or a block's day simply passes out of the loaded range, the task on the wall keeps its scheduled badge and old time for as long as the app stays up (weeks). Clicking it jumps the calendar to a slot with nothing in it. After a restart the badge is gone, so the wall shows different things before and after a restart for the same data.
- Where: `viewmodel/TaskWallViewModel.kt:1498-1511` (merge with `putAll`, never removes), `:1389-1398` (the only removal: a delete made on the wall itself).
- Promise broken: S8 in spirit (the state no longer matches Google).
- Trace:
  1. Every calendar load adds the promoted events it finds to `scheduledTaskEventIds` and `scheduledTaskTimes` on top of what was already there.
  2. An entry is only taken out when the event is deleted through `deleteCalendarEvent` on the wall.
  3. The maps feed the task rows (`MainActivity.kt:548-549`, `TaskWallFolderSection.kt:306`).
- How sure: High on the code. I did not look at what the badge looks like on screen.
- Fix idea: On each successful load, drop entries whose event falls inside the loaded range but was not returned, and drop entries whose time is in the past.

## risk-android6-6: Google and Claude connections on Android 6 depend on a certificate that expires on 28 January 2028

- Failure case: If nothing changes on Google's and Anthropic's side, on 28 January 2028 every sync, calendar load, voice parse and day plan on the wall tablet starts failing with a certificate error, and the wall shows stale tasks with a sync failure, while the same build on a modern phone keeps working.
- Where: `data/repository/GoogleApiTransportFactory.kt:15-26` (trusts only the device's own certificate store), `capture/repository/ClaudeHttpClient.kt:141` and `data/repository/WeatherRepository.kt:92` (plain `HttpURLConnection`, same store). No certificates are bundled anywhere in `app/src/main`.
- Promise broken: none listed.
- Trace:
  1. Checked today with `openssl s_client`: `api.anthropic.com`, `tasks.googleapis.com` and `www.googleapis.com` all present leaf, then Google Trust Services WE1/WE2, then GTS Root R4, cross-signed by "GlobalSign Root CA", with that cross-signature valid until 28 Jan 2028.
  2. Android 6.0.1's store has GlobalSign Root CA but not the GTS roots, and it can no longer be updated. So the tablet only trusts these sites through that cross-signature.
  3. `api.openweathermap.org` chains to USERTrust RSA (valid to 2038), which Android 6 has, so weather is not affected.
  4. TLS itself is fine today: Android 6 has TLS 1.2 on by default and the ECDSA suites these servers offer.
- How sure: High on the chains as served today. Medium on the outcome: Google or Anthropic may arrange a new cross-signature before then, and I could not read the tablet's own certificate store.
- Fix idea: Bundle the GTS roots (R1 to R4) in the app and build the `SSLContext` for both the Google transport and the Claude client from the device store plus those. It is a small change, and there is over a year to do it.

## risk-android6-7: The page dots check the sleep hours once and never again

- Failure case: If the Activity is created between 23:00 and 07:00 (a restart at night, or the encoder reconnecting at night per finding 2), the two page dots at the bottom of the wall stay hidden all the next day, until the Activity is created again outside sleep hours.
- Where: `MainActivity.kt:818-825` (`val currentHour = remember { LocalTime.now().hour }`).
- Promise broken: none listed.
- Trace: `currentHour` is remembered with no key, so it is the hour at which `WallModeContent` was first composed, for the life of the Activity. `inSleepSchedule` is worked out from it on every recomposition and gates `PageIndicator`. The line next to it already hides the dots when the wall is actually asleep (`!wallAsleep`), so the frozen check adds nothing when right and hides the dots when wrong.
- How sure: High.
- Fix idea: Delete the `currentHour` check and rely on `wallAsleep`.

## risk-android6-8: Typing a key or city on the wall may show no on-screen keyboard while the encoder is connected

- Failure case: If the owner taps the Claude key, weather key or weather city field in wall settings while the encoder is paired, Android 6 may show no on-screen keyboard, because it treats the encoder as a hardware keyboard. He sees a cursor and nothing to type with, instead of the keyboard.
- Where: `ui/components/SettingsPanelRows.kt:382-388`, `:439`, `:512`, `:596` (text fields "typed by touch", comment at `:410`).
- Promise broken: none listed.
- Trace: On Android 6 the on-screen keyboard is hidden while a hardware keyboard is attached unless the secure setting `show_ime_with_hard_keyboard` is 1 (the "Show input method" switch under Language & input). The default is off. The encoder reports itself as a keyboard (see finding 2). wall-tablet.md lists the settings changed over adb and this one is not among them.
- How sure: Low to medium. This is stock Android 6 behaviour, but I could not check the tablet's setting, how Lenovo's build behaves, or how the key was entered the first time.
- Fix idea: Check on the tablet. If it reproduces, set `show_ime_with_hard_keyboard` to 1 over adb and add it to wall-tablet.md.

## risk-android6-9: The design doc says light is sensed with the camera; the code uses the light sensor

- Failure case: If someone follows `docs/claude/design-decisions.md:57` ("ambient light sensing via the device camera") they will look for camera code that does not exist. The code registers a `Sensor.TYPE_LIGHT` listener (`ui/screens/TaskWallAmbient.kt:240-267`). No camera API is called anywhere in `app/src/main/java`; the `CAMERA` permission in the manifest (`AndroidManifest.xml:8`) is not used by the wall.
- Where: as above.
- Promise broken: D9 wording.
- Trace: grep for `CameraManager` and `android.hardware.camera` in the source finds nothing; the only light code is the sensor listener.
- How sure: High. I think the doc is out of date and the code is right (a light sensor is far cheaper than holding the camera). I could not check whether the YT3-850F has a light sensor; if it has none, `getDefaultSensor` returns null and the listener is quietly skipped (`:244`).
- Fix idea: Correct the doc line. Drop the `CAMERA` permission if the phone's document scanner does not need it (the Play services scanner normally does not).

## Checked and fine

- M1, API-level guards: every `Build.VERSION` use is in `ui/utils/Haptics.kt:25-62`, each with an older fallback. `VibrationEffect` is behind API 26 (`:48`), `VibratorManager` behind API 31 (`:57`), `HapticFeedbackConstants.CONFIRM/REJECT` behind API 30 (`:25-31`). `CLOCK_TICK` exists on 23.
- M3, `java.time`: desugaring is on (`app/build.gradle.kts:58`, `:83`). No `Duration.toMinutesPart`, `List.of` or stream extras anywhere in `app/src/main/java` (grep).
- M5 and the time zone note: the release APK carries no time zone database of its own (no `tzdb.dat` in `app-release.apk`; `ZoneRulesProvider$TimeZoneRulesProvider` in `mapping.txt`), so `java.time` follows the tablet's own zone rules, and the hand-set `America/Phoenix` applies to the app as well as the system clock. Events are written as an instant plus the zone id (`GoogleCalendarRepository.kt:153-154`, `:228-231`) and read back as instants (`:299-302`), so they land at the right moment in Google Calendar. All-day events are read by date only (`:289-292`), and due dates are written at UTC midnight and read by their first ten characters (`GoogleTasksRepository.kt:144-148`, `:300`), so neither shifts by a day. The only thing that breaks is the one the doc already names: BC changing its clocks.
- M4, fonts: four static Inter TTFs in `res/font`, loaded by resource id (`ui/theme/Type.kt:16-19`). No variable font, no downloadable font.
- Launcher icon on 23: PNG `ic_launcher` and `ic_launcher_round` exist in all five `mipmap-*dpi` folders. The adaptive icon and its gradient background (`drawable/ic_launcher_background.xml:14-23`) are only referenced from `mipmap-anydpi-v26`.
- Other vector drawables: no gradient or `fillType`, and they are drawn through Compose's `painterResource` (`ModeSelectorScreen.kt:219-225`, `:346`), which does not depend on the platform's vector support.
- Splash screen, notification channels, WebView: none used.
- A5, immersive mode: `applyWindowMode` sets the old system UI flags as well as the compat controller (`MainActivity.kt:148-161`) and is re-run in `onResume` (`:125-128`) and on every window focus gain (`:130-135`), which covers returning from a permission prompt, Google sign-in, a Play services dialog and screen off/on. No wall overlay opens its own window (`Dialog`, `Popup` and `ModalBottomSheet` appear only in phone components), so nothing on the wall can bring the bars back or take keys away.
- Keep-screen-on: set for every mode but PHONE, including the signed-out and mode-chooser states (`MainActivity.kt:142-146`).
- Key focus after a system dialog or screen off/on: both pages ask for focus again on resume and on window focus (`TaskWallScreen.kt:837-855`, `CalendarScreen.kt:302-322`).
- `SpeechRecognizer`: only `createSpeechRecognizer`, `isRecognitionAvailable` and API 8 intent extras are used (`voice/VoiceCaptureManager.kt:162-180`, `:234`, `:261`). No on-device or prefer-offline APIs. The API 31 error constants at `:351-352` are compile-time ints. Every restart destroys the old recognizer before making a new one (`:232`, `:248`, `:288`), and `cancel`, `finishSession` and `destroy` all release it and remove their handler callbacks (`:134-143`, `:476-488`, `:548-557`), so recognizers do not pile up.
- `ConnectivityManager`: `registerNetworkCallback`, `activeNetwork` and `NET_CAPABILITY_VALIDATED` are all API 21 to 23 (`util/ConnectivityMonitor.kt:46-62`). The callback is unregistered in `onCleared` (`TaskWallViewModel.kt:2083`).
- Light sensing: one listener, registered once per composition and unregistered on dispose (`TaskWallAmbient.kt:265-266`). No camera is opened or held. `AmbientTierEffects` runs once for the wall (`MainActivity.kt:456-462`); the copy inside `TaskWallScreen` is skipped when the wall passes its own idle state (`TaskWallScreen.kt:588`).
- Sync loop survives errors: `performRefresh` catches everything but cancellation (`TaskWallViewModel.kt:657-671`); the loop is restarted by `onSignedIn` after a re-auth (`:473`, `:1747-1758`). The one hole is finding 1.
- Clock and theme loops: plain `delay` loops inside `LaunchedEffect` with no throwing calls (`ClockHeader.kt:72-93`, `MainActivity.kt:249-266`, `TaskWallScreen.kt:258-265`); they stop with the composition and start again with it.
- No `GlobalScope`, no `runBlocking`, no hand-made `CoroutineScope` in `app/src/main/java` (grep). The two coordinators run in the ViewModel's scope.
- Process death, what is kept: mode (`ModePreferenceRepository.kt:19-32`), calendar view and wall settings (`WallSettingsRepository.kt:105-133`), Claude and weather keys (plain SharedPreferences, `security/ClaudeKeyStore.kt:16-20`), saved phone scans (`PendingCaptureStore.kt:22-23`, `:79-81`). What is lost: a voice draft card, an undo countdown (the completion itself has already gone to Google), an open day plan, the idle tier. None of those are promised to survive.
- T1, R8 rules: in the existing release build the Google API model classes are kept with their `@Key` fields and constructors (`seeds.txt` lists `tasks.model.TaskLists`, `Tasks`, `Task`, `calendar.model.Events`, `Event`, `EventDateTime`, `CalendarList`, `CalendarListEntry`; `usage.txt` shows only unused getters and setters removed). `PendingCaptureRecord` keeps its real field names (`mapping.txt`), which Gson needs. `org.json` is the platform's own. Note that `-keep class com.google.apis.**` (`proguard-rules.pro:25`) matches nothing, because the real package is `com.google.api.services`; the models survive through the `@Key` rule at `:49-51` and the library's own rules, so this is harmless today.
- M2: Compose BOM 2026.09.00, DataStore 1.2.1, play-services-auth 21.6.0 (`gradle/libs.versions.toml`).

## Hunches

- `android:showOnLockScreen` and `android:turnScreenOn` (`AndroidManifest.xml:39-40`) probably do nothing on API 23 (`turnScreenOn` is API 27; `showOnLockScreen` on 23 means "show for all users"). If the tablet has any lock screen, the wall will sit behind it after the power button is pressed. No window flags are set in code.
- Nothing starts the app after a reboot (no boot receiver, not a home app), so after a power loss the tablet comes up on the launcher.
- The voice chime mute uses `adjustStreamVolume(ADJUST_MUTE)` on six streams (`VoiceCaptureManager.kt:201-209`). If the process dies while listening, the tablet's streams may stay muted until the next voice session ends.
- While listening, `onRmsChanged` pushes a new voice state many times a second (`VoiceCaptureManager.kt:314-327`) and each one recomposes all of `WallModeContent` and `TaskWallScreen`. On this CPU the waveform may stutter.
- `tasksRepository.initialize` and `calendarRepository.initialize` build a trust manager and TLS context on the main thread (`TaskWallViewModel.kt:445-448`, `GoogleApiTransportFactory.kt:15-26`). Probably tens of milliseconds on the tablet at sign-in.
- On an Activity restart `selectedMode` starts as null (`MainActivity.kt:191`) while the surviving ViewModel already says "authenticated", so the mode chooser can be on screen for a frame; a click landing in that frame would pick a mode.
- In `ConnectivityMonitor.onLost` (`:29-32`), if Android 6 still reports the lost network as active for a moment, the wall stays "online", the sync backs off to 8 times the interval, and the "back online" refresh never fires when Wi-Fi returns.
- `modePreferenceFlow` has no `catch` (`ModePreferenceRepository.kt:19`); a corrupt DataStore file would crash at start rather than fall back to the mode chooser.
- The light sensor can only move the wall to QUIET outside sleep hours (`TaskWallAmbient.kt:41-42`, `:69`), which the 30 s idle timer does anyway, so "sleep on low light" (D9) does not appear to exist as written.
