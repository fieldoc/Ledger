package com.example.todowallapp

import com.example.todowallapp.ui.components.PhoneTaskEdits

import com.example.todowallapp.ui.components.PhoneDayPlanSheet
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.todowallapp.auth.AuthManager
import com.example.todowallapp.auth.AuthState
import com.example.todowallapp.auth.SignInCancelledException
import com.example.todowallapp.auth.signInFailureText
import com.example.todowallapp.capture.repository.ExistingListRef
import com.example.todowallapp.capture.repository.ScanCaptureResult
import com.example.todowallapp.capture.repository.ScannerRepository
import com.example.todowallapp.data.model.AppMode
import com.example.todowallapp.data.model.TaskUrgency
import com.example.todowallapp.data.repository.WeatherRepository
import com.example.todowallapp.di.AppContainer
import com.example.todowallapp.security.WeatherKeyStore
import com.example.todowallapp.ui.components.PageIndicator
import com.example.todowallapp.ui.components.PhoneVoiceBottomSheet
import com.example.todowallapp.ui.components.PromotionSheet
import com.example.todowallapp.ui.components.PromotionSheetState
import com.example.todowallapp.ui.components.LocalWallPhotos
import com.example.todowallapp.ui.components.WallPhotosPanelModel
import com.example.todowallapp.data.model.CalendarViewMode
import com.example.todowallapp.ui.screens.CalendarScreen
import com.example.todowallapp.ui.screens.ModeSelectorScreen
import com.example.todowallapp.ui.screens.ParsedCapturePreviewScreen
import com.example.todowallapp.ui.screens.PhoneRoot
import com.example.todowallapp.ui.screens.PhoneSettingsScreen
import com.example.todowallapp.ui.screens.SignInScreen
import com.example.todowallapp.ui.screens.AmbientTier
import com.example.todowallapp.ui.screens.AmbientTierEffects
import com.example.todowallapp.ui.screens.TaskWallScreen
import com.example.todowallapp.ui.screens.isInSleepSchedule
import com.example.todowallapp.ui.screens.shouldRollCalendarToToday
import com.example.todowallapp.ui.screens.taskUndoStopId
import com.example.todowallapp.ui.screens.WALL_IDLE_LOG_TAG
import com.example.todowallapp.ui.screens.WALL_WAKE_GUARD_MS
import com.example.todowallapp.ui.screens.WallPhotoLayer
import com.example.todowallapp.ui.screens.WallPhotoRules
import com.example.todowallapp.ui.screens.WallIdleReset
import com.example.todowallapp.ui.screens.WallIdleRules
import com.example.todowallapp.ui.screens.WallKeyDecision
import com.example.todowallapp.ui.screens.rememberAmbientTierState
import com.example.todowallapp.ui.theme.LocalWallColors
import com.example.todowallapp.ui.theme.LedgerTheme
import androidx.compose.foundation.isSystemInDarkTheme
import com.example.todowallapp.viewmodel.PhoneCaptureUiState
import com.example.todowallapp.viewmodel.NightlyLogViewModel
import com.example.todowallapp.viewmodel.PhoneCaptureViewModel
import com.example.todowallapp.viewmodel.TaskWallViewModel
import com.example.todowallapp.data.model.ThemeMode
import com.example.todowallapp.viewmodel.UndoAction
import com.example.todowallapp.capture.DayOrganizerState
import com.example.todowallapp.capture.defaultVoiceListTitle
import com.example.todowallapp.data.model.EnergyProfile
import com.example.todowallapp.data.model.PlanBlock
import com.example.todowallapp.voice.VoiceInputState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * After a dimmed wall is woken from the calendar page, further key-downs this soon belong to the
 * same gesture (the second half of a double-click) and are swallowed too.
 */
private const val CALENDAR_WAKE_GUARD_MS = WALL_WAKE_GUARD_MS

/** Coming back to the phone app refreshes unless a good refresh finished this recently. */
private const val PHONE_RESUME_REFRESH_GAP_MS = 30_000L

class MainActivity : ComponentActivity() {
    private var appliedMode: AppMode? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        applyWindowMode(null)

        val container = (application as TodoWallApplication).container
        setContent {
            TaskWallApp(
                container = container,
                onModeUiChanged = ::applyWindowMode
            )
        }
    }

    override fun onResume() {
        super.onResume()
        applyWindowMode(appliedMode)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applyWindowMode(appliedMode)
        }
    }

    private fun applyWindowMode(mode: AppMode?) {
        appliedMode = mode
        // Keep the screen on whenever the device is acting as a fixture: WALL mode (kiosk) or
        // pre-mode-selection (the user is staring at ModeSelectorScreen on a wall-mounted tablet
        // and shouldn't need to keep waking it). Only PHONE mode follows the OS screen timeout.
        if (mode != AppMode.PHONE) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        if (mode == AppMode.WALL) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            val controller = WindowInsetsControllerCompat(window, window.decorView)
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                )
        } else {
            WindowCompat.setDecorFitsSystemWindows(window, true)
            WindowInsetsControllerCompat(window, window.decorView)
                .show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

@Composable
fun TaskWallApp(
    container: AppContainer,
    onModeUiChanged: (AppMode?) -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()

    val authManager: AuthManager = container.authManager
    val modeRepository = container.modePreferenceRepository
    val scannerRepository = container.scannerRepository
    val weatherKeyStore = container.weatherKeyStore
    val weatherRepository = container.weatherRepository
    val wallViewModel: TaskWallViewModel = viewModel(factory = TaskWallViewModel.Factory)
    val phoneViewModel: PhoneCaptureViewModel = viewModel(factory = PhoneCaptureViewModel.Factory)

    val wallUiState by wallViewModel.uiState.collectAsStateWithLifecycle()
    val wallVoiceState by wallViewModel.voiceState.collectAsStateWithLifecycle()
    val phoneUiState by phoneViewModel.uiState.collectAsStateWithLifecycle()
    val phoneVoiceState by phoneViewModel.voiceState.collectAsStateWithLifecycle()
    val selectedMode by modeRepository.modePreferenceFlow.collectAsStateWithLifecycle(initialValue = null)
    val themeMode by wallViewModel.themeMode.collectAsStateWithLifecycle()
    val lightStartHour by wallViewModel.lightStartHour.collectAsStateWithLifecycle()
    val lightEndHour by wallViewModel.lightEndHour.collectAsStateWithLifecycle()
    val syncIntervalMinutes by wallViewModel.syncIntervalMinutes.collectAsStateWithLifecycle()
    // The wall keeps its own copy of "is a Claude key saved". A key saved or cleared in phone
    // mode changes the phone's copy first, so the wall re-reads the store when that happens.
    LaunchedEffect(phoneUiState.claudeKeyPresent) { wallViewModel.refreshClaudeKeyPresent() }

    var isDarkTheme by remember { mutableStateOf(true) }
    var signInError by remember { mutableStateOf<String?>(null) }
    var isSigningIn by remember { mutableStateOf(false) }

    val scanLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        when (val parsed = scannerRepository.parseActivityResult(result.resultCode, result.data)) {
            is ScanCaptureResult.Success -> {
                if (activity == null) return@rememberLauncherForActivityResult
                scope.launch {
                    scannerRepository.readAndCompressJpeg(activity, parsed.imageUri).fold(
                        onSuccess = { bytes -> phoneViewModel.parseCapturedImage(bytes) },
                        onFailure = {
                            Toast.makeText(context, "Failed to read scanned image", Toast.LENGTH_SHORT).show()
                        }
                    )
                }
            }
            ScanCaptureResult.Cancelled -> Unit
            is ScanCaptureResult.Error -> Toast.makeText(context, parsed.message, Toast.LENGTH_SHORT).show()
        }
    }

    // Both the first sign-in and the calendar-access grant end here; they differ only in the
    // message shown when the result has no error text of its own. A sign-in error shows on the
    // sign-in screen. After a calendar grant that screen is not showing, so its error is said
    // where he is: a snackbar on the phone, the wall's short message on the wall.
    fun handleSignInResult(resultCode: Int, data: Intent?, calendarGrant: Boolean, fallbackError: String) {
        isSigningIn = false
        // Backing out of Google's screen can come back with no result at all.
        val result = if (resultCode == Activity.RESULT_CANCELED && data == null) {
            Result.failure(SignInCancelledException())
        } else {
            authManager.handleSignInResult(data)
        }
        result.fold(
            onSuccess = { account ->
                signInError = null
                wallViewModel.onSignedIn(account)
            },
            onFailure = { error ->
                val text = signInFailureText(error, calendarGrant, fallbackError)
                when {
                    !calendarGrant -> signInError = text
                    selectedMode == AppMode.PHONE -> phoneViewModel.showInfoMessage(text)
                    else -> wallViewModel.showMessage(text)
                }
            }
        )
    }

    val signInLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        handleSignInResult(result.resultCode, result.data, calendarGrant = false, fallbackError = "Sign-in failed")
    }

    val calendarScopeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        handleSignInResult(result.resultCode, result.data, calendarGrant = true, fallbackError = "Calendar access wasn't granted.")
    }

    // Google's screen that asks for access to the photos the owner picks. When it comes back
    // granted, the picking run that was waiting for it starts again.
    val photosScopeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val backedOut = result.resultCode == Activity.RESULT_CANCELED && result.data == null
        val granted = !backedOut &&
            authManager.handleSignInResult(result.data).isSuccess &&
            authManager.hasPhotosScope()
        if (granted) {
            wallViewModel.startPhotoPicking()
        } else {
            wallViewModel.showMessage("Google Photos access wasn't granted.")
        }
    }

    // What the wall settings' Photos row and page need. Both pages show the same settings panel,
    // so it travels in a composition local rather than through every screen's parameters.
    val wallPhotos by wallViewModel.wallPhotos.collectAsStateWithLifecycle()
    val wallPhotosEnabled by wallViewModel.wallPhotosEnabled.collectAsStateWithLifecycle()
    val photoPickState by wallViewModel.photoPickState.collectAsStateWithLifecycle()
    val photosPanelModel = remember(wallPhotos.size, wallPhotosEnabled, photoPickState) {
        WallPhotosPanelModel(
            photoCount = wallPhotos.size,
            enabled = wallPhotosEnabled,
            pickState = photoPickState,
            onStartPicking = wallViewModel::startPhotoPicking,
            onCancelPicking = wallViewModel::cancelPhotoPicking,
            onSetEnabled = wallViewModel::setWallPhotosEnabled,
            onRemovePhotos = wallViewModel::removeWallPhotos,
            onRequestPermission = {
                photosScopeLauncher.launch(authManager.getPhotosConsentIntent())
            }
        )
    }

    LaunchedEffect(themeMode, lightStartHour, lightEndHour) {
        while (true) {
            isDarkTheme = when (themeMode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.AUTO -> {
                    val hour = LocalTime.now().hour
                    val inLightWindow = if (lightStartHour < lightEndHour) {
                        hour in lightStartHour until lightEndHour
                    } else {
                        hour >= lightStartHour || hour < lightEndHour
                    }
                    !inLightWindow
                }
            }
            delay(60_000L)
        }
    }

    LaunchedEffect(wallUiState.authState, wallUiState.isLoading, selectedMode) {
        val signedIn = wallUiState.authState is AuthState.Authenticated
        // Loading again after a calendar grant only pauses the phone's refreshing. Its open
        // sheet and draft are dropped only when the user is really signed out.
        phoneViewModel.setSessionReady(signedIn && !wallUiState.isLoading)
        if (!signedIn) phoneViewModel.clearSession()
        onModeUiChanged(if (wallUiState.authState is AuthState.Authenticated) selectedMode else null)
    }

    // Phone mode's Auto follows the phone's own dark mode; the wall keeps its light-hours window above.
    val systemDark = isSystemInDarkTheme()
    val useDarkTheme = if (selectedMode == AppMode.PHONE && themeMode == ThemeMode.AUTO) systemDark else isDarkTheme

    LedgerTheme(darkTheme = useDarkTheme, phone = selectedMode == AppMode.PHONE) {
        when (val authState = wallUiState.authState) {
            is AuthState.Loading -> SignInScreen(isLoading = true, error = null, onSignInClick = { })
            is AuthState.NotAuthenticated -> SignInScreen(
                isLoading = isSigningIn,
                // "Session expired. Sign in again." stays up until the next attempt starts.
                error = signInError ?: wallUiState.signInMessage,
                onSignInClick = {
                    isSigningIn = true
                    signInError = null
                    signInLauncher.launch(authManager.getSignInIntent())
                }
            )
            is AuthState.Error -> SignInScreen(
                isLoading = false,
                error = authState.message,
                onSignInClick = {
                    isSigningIn = true
                    signInError = null
                    signInLauncher.launch(authManager.getSignInIntent())
                }
            )
            is AuthState.Authenticated -> {
                when (selectedMode) {
                    null -> ModeSelectorScreen(
                        onSelectMode = { mode ->
                            scope.launch { modeRepository.setModePreference(mode) }
                        },
                        onSignOut = { wallViewModel.signOut() }
                    )

                    AppMode.WALL -> CompositionLocalProvider(LocalWallPhotos provides photosPanelModel) {
                        WallModeContent(
                            viewModel = wallViewModel,
                            voiceState = wallVoiceState,
                            voiceAmplitude = wallViewModel.voiceAmplitude,
                            weatherKeyStore = weatherKeyStore,
                            weatherRepository = weatherRepository,
                            onSwitchMode = { scope.launch { modeRepository.setModePreference(null) } },
                            onRequestCalendarAccess = {
                                isSigningIn = true
                                signInError = null
                                calendarScopeLauncher.launch(authManager.getCalendarReconsentIntent())
                            },
                            onSetBrightness = { brightness ->
                                activity?.let {
                                    val lp = it.window.attributes
                                    lp.screenBrightness = brightness
                                    it.window.attributes = lp
                                }
                            }
                        )
                    }

                    AppMode.PHONE -> PhoneModeContent(
                        phoneUiState = phoneUiState,
                        phoneVoiceState = phoneVoiceState,
                        phoneViewModel = phoneViewModel,
                        scannerRepository = scannerRepository,
                        activity = activity,
                        scope = scope,
                        themeMode = themeMode,
                        accountEmail = authState.account.email,
                        syncIntervalMinutes = syncIntervalMinutes,
                        onLaunchScanner = { request -> scanLauncher.launch(request) },
                        onThemeModeChange = { mode ->
                            wallViewModel.updateThemeSettings(mode, lightStartHour, lightEndHour)
                        },
                        onSyncIntervalChange = wallViewModel::updateSyncInterval,
                        onSwitchMode = { scope.launch { modeRepository.setModePreference(null) } },
                        calendarAvailable = wallUiState.hasCalendarScope,
                        onRequestCalendarAccess = {
                            isSigningIn = true
                            signInError = null
                            calendarScopeLauncher.launch(authManager.getCalendarReconsentIntent())
                        },
                        onSignOut = { wallViewModel.signOut() },
                        // The wall's refresh renews an expired sign-in silently, or goes to sign-in.
                        onSignInExpired = wallViewModel::refresh
                    )
                }
            }
        }
    }
}

@Composable
private fun WallModeContent(
    viewModel: TaskWallViewModel,
    voiceState: VoiceInputState,
    voiceAmplitude: StateFlow<Float>,
    weatherKeyStore: WeatherKeyStore,
    weatherRepository: WeatherRepository,
    onSwitchMode: () -> Unit,
    onRequestCalendarAccess: () -> Unit,
    onSetBrightness: (Float) -> Unit
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val undoState by viewModel.undoState.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val lightStartHour by viewModel.lightStartHour.collectAsStateWithLifecycle()
    val lightEndHour by viewModel.lightEndHour.collectAsStateWithLifecycle()
    val sleepStartHour by viewModel.sleepStartHour.collectAsStateWithLifecycle()
    val sleepEndHour by viewModel.sleepEndHour.collectAsStateWithLifecycle()
    val weatherForecast by viewModel.weatherForecast.collectAsStateWithLifecycle()
    val syncIntervalMinutes by viewModel.syncIntervalMinutes.collectAsStateWithLifecycle()
    val claudeKeyPresent by viewModel.claudeKeyPresent.collectAsStateWithLifecycle()
    val isValidatingClaudeKey by viewModel.isValidatingClaudeKey.collectAsStateWithLifecycle()
    val claudeKeyError by viewModel.claudeKeyError.collectAsStateWithLifecycle()
    val dayOrganizerState by viewModel.dayOrganizerState.collectAsStateWithLifecycle()
    val hasSeenPlanDayHint by viewModel.hasSeenPlanDayHint.collectAsStateWithLifecycle()
    val planUndoState by viewModel.planUndoState.collectAsStateWithLifecycle()
    val plannerNotice by viewModel.dayPlannerNotice.collectAsStateWithLifecycle()
    val recentlyCreatedEventIds by viewModel.recentlyCreatedEventIds.collectAsStateWithLifecycle()
    val energyProfile by viewModel.energyProfile.collectAsStateWithLifecycle()
    val wallPhotos by viewModel.wallPhotos.collectAsStateWithLifecycle()
    val wallPhotosEnabled by viewModel.wallPhotosEnabled.collectAsStateWithLifecycle()
    var weatherApiKeyPresent by remember { mutableStateOf(weatherKeyStore.hasApiKey()) }
    val onSaveWeatherLocation: (String) -> Unit = { location ->
        weatherKeyStore.setLocation(location)
        viewModel.refreshWeather()
    }
    val onSaveWeatherApiKey: (String) -> Unit = { key ->
        weatherKeyStore.setApiKey(key)
        weatherApiKeyPresent = true
        viewModel.refreshWeather()
    }
    val onClearWeatherApiKey: () -> Unit = {
        weatherKeyStore.clearApiKey()
        weatherApiKeyPresent = false
        viewModel.clearWeather()
    }
    val onSearchCities: suspend (String) -> List<String> = { query ->
        weatherRepository.searchCities(query).map { suggestion ->
            listOfNotNull(suggestion.name, suggestion.state, suggestion.country)
                .joinToString(", ")
        }
    }

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
    val scope = rememberCoroutineScope()
    // Read only inside the page content below, so a page flip halfway through the slide does not
    // recompose this whole function.
    val selectedViewKey by remember {
        derivedStateOf { if (pagerState.currentPage == 0) "tasks" else "calendar" }
    }
    val currentPageProvider = remember(pagerState) { { pagerState.currentPage } }
    val settledPageProvider = remember(pagerState) { { pagerState.settledPage } }
    // The wall's clock, checked twice a minute. `today` and `currentHour` are read through
    // derivedStateOf, so the screen redraws only when the date or the hour really changes.
    var wallNow by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            wallNow = LocalDateTime.now()
        }
    }
    val today by remember { derivedStateOf { wallNow.toLocalDate() } }
    val currentHour by remember { derivedStateOf { wallNow.hour } }
    var promotionFocusRow by remember { mutableIntStateOf(0) }
    var promotionIsAdjusting by remember { mutableStateOf(false) }
    var calendarSlotAnchor by remember { mutableStateOf<LocalDateTime?>(null) }
    // Set when a task's scheduled slot opens the calendar, so the snap to today on arrival
    // leaves that day in place.
    val keepCalendarDateOnArrival = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    // The wall's one idle state (quiet and sleep tiers), for both pages. It lives here, outside
    // the pager, because the pager only composes the page in front: it used to live inside the
    // tasks page, so its timer stopped whenever the calendar was in front and the calendar never
    // dimmed. Real input on either page and a page change restart it, and nothing else does.
    val wallIdle = rememberAmbientTierState()
    val wallAmbientDimmed = WallIdleRules.isDimmed(wallIdle.tier)
    val wallAsleep = wallIdle.tier == AmbientTier.SLEEP
    // Overlays on either page that own the encoder pause the timer, as voice, the day planner and
    // the promotion sheet do from here.
    var tasksPageHoldsAwake by remember { mutableStateOf(false) }
    var calendarPageHoldsAwake by remember { mutableStateOf(false) }
    val wallHoldsAwake = tasksPageHoldsAwake || calendarPageHoldsAwake ||
        voiceState !is VoiceInputState.Idle ||
        dayOrganizerState !is DayOrganizerState.Idle ||
        uiState.promotionDraft != null
    LaunchedEffect(wallHoldsAwake) {
        Log.d(WALL_IDLE_LOG_TAG, "hold awake $wallHoldsAwake")
    }
    AmbientTierEffects(
        state = wallIdle,
        isAnyOverlayOpen = wallHoldsAwake,
        sleepStartHour = sleepStartHour,
        sleepEndHour = sleepEndHour,
        lightMonitoringEnabled = true
    )
    // Screen brightness follows the tier on both pages.
    LaunchedEffect(wallIdle.tier) {
        when (wallIdle.tier) {
            AmbientTier.SLEEP -> onSetBrightness(0.01f)
            AmbientTier.QUIET -> onSetBrightness(0.15f)
            AmbientTier.ACTIVE -> onSetBrightness(-1f)
        }
    }
    // While the wall is dimmed, the first calendar input only wakes it (as on the tasks page):
    // its key-up is swallowed, and so is any key-down in the rest of the same gesture.
    var swallowCalendarKeyUp by remember { mutableStateOf(false) }
    var calendarWakeGuardUntilMs by remember { mutableStateOf(0L) }

    fun resetWallIdle(reason: WallIdleReset) {
        wallIdle.reset(reason, System.currentTimeMillis())
    }

    // A page change restarts the idle timer once (the first composition is not a change).
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }.collect { page ->
            wallIdle.onPageShown(page, System.currentTimeMillis())
        }
    }

    // The undo toast is drawn only on the tasks page. A completion made from the calendar page
    // must not leave an undo waiting that the next click on the tasks page would trigger unseen,
    // so changing page closes it. Runs as the slide starts (not at its halfway point), so it
    // neither lands mid-animation nor leaves the undo live while the slide is under way.
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.targetPage }.collect {
            viewModel.dismissUndo()
        }
    }

    LaunchedEffect(uiState.promotionDraft?.task?.id) {
        promotionFocusRow = 0
        promotionIsAdjusting = false
    }

    LaunchedEffect(uiState.promotionSuccessMessage) {
        val message = uiState.promotionSuccessMessage ?: return@LaunchedEffect
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        viewModel.clearPromotionSuccessMessage()
    }

    val pendingTasksByList = remember(uiState.allTaskLists) {
        uiState.allTaskLists.mapNotNull { listWithTasks ->
            val pending = listWithTasks.tasks.filter { !it.isCompleted }
            if (pending.isEmpty()) null else listWithTasks.taskList.title to pending
        }
    }
    val taskListTitleByTaskId = remember(uiState.allTaskLists) {
        buildMap {
            uiState.allTaskLists.forEach { listWithTasks ->
                listWithTasks.tasks.forEach { task ->
                    put(task.id, listWithTasks.taskList.title)
                }
            }
        }
    }
    val taskUrgencyByTaskId = remember(uiState.allTaskLists, today) {
        buildMap<String, TaskUrgency> {
            uiState.allTaskLists.forEach { listWithTasks ->
                listWithTasks.tasks.forEach { task ->
                    put(task.id, task.getUrgencyLevel(today))
                }
            }
        }
    }

    // The page colour below covers the whole window, so the window's own black background is a
    // second full-screen fill under it (2x overdraw on this tablet). It goes once Compose has
    // drawn its first frame, and comes back if the wall content leaves.
    val hostWindow = LocalActivity.current?.window
    LaunchedEffect(hostWindow) {
        if (hostWindow == null) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        hostWindow.setBackgroundDrawable(null)
    }
    DisposableEffect(hostWindow) {
        onDispose {
            hostWindow?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK))
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            // Warm page background; true black is only for the wall's sleep tier.
            .background(LocalWallColors.current.surfaceBackground)
    ) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = false,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            when (page) {
                0 -> {
                    TaskWallScreen(
                        taskLists = uiState.allTaskLists,
                        onTaskToggle = viewModel::toggleTaskCompletion,
                        onTaskDelete = viewModel::deleteTask,
                        onScheduleTask = { task -> viewModel.openPromotionDraft(task) },
                        onRefresh = viewModel::refresh,
                        onSwitchToCalendar = { scope.launch { pagerState.animateScrollToPage(1) } },
                        selectedViewKey = selectedViewKey,
                        scheduledTaskIds = uiState.scheduledTaskEventIds.keys,
                        scheduledTaskTimes = uiState.scheduledTaskTimes,
                        onOpenScheduledTask = { _, scheduledAt ->
                            scope.launch {
                                if (scheduledAt != null) {
                                    calendarSlotAnchor = scheduledAt
                                    keepCalendarDateOnArrival.set(true)
                                    viewModel.selectCalendarDate(scheduledAt.toLocalDate())
                                }
                                pagerState.animateScrollToPage(1)
                            }
                        },
                        onSelectTaskList = viewModel::selectTaskList,
                        voiceState = voiceState,
                        voiceAmplitude = voiceAmplitude,
                        hostPaintsPageColour = true,
                        onStartUnifiedVoice = viewModel::startUnifiedVoiceCapture,
                        onStopVoice = viewModel::stopVoiceInput,
                        onRetryVoice = viewModel::retryVoiceParse,
                        onCancelVoice = viewModel::cancelVoiceInput,
                        onConfirmVoice = { listId -> viewModel.confirmVoiceTasks(listId) },
                        onDismissVoiceError = viewModel::dismissVoiceError,
                        onToggleVoiceNewList = viewModel::toggleVoiceNewListOffer,
                        onToggleVoicePurchase = viewModel::toggleVoicePurchase,
                        voiceDefaultListName = defaultVoiceListTitle(uiState.allTaskLists, uiState.selectedTaskListId),
                        onSaveAndPlanVoice = viewModel::confirmVoiceTasksAndPlan,
                        onRetryRescheduleVoice = viewModel::retryReschedule,
                        dayOrganizerState = dayOrganizerState,
                        onAcceptDayPlan = { viewModel.acceptDayPlan() },
                        onAdjustDayPlan = { viewModel.adjustDayPlan() },
                        onAnswerDayPlanQuestion = { viewModel.answerDayPlanQuestion() },
                        onPlanDayWithoutAnswer = { viewModel.planDayWithoutAnswer() },
                        onCancelDayOrganizer = { viewModel.cancelDayOrganizer() },
                        onRetryDayOrganizer = { viewModel.retryDayOrganizer() },
                        onPlanAnywayDayOrganizer = { viewModel.planDayAnyway() },
                        onRetryFailedDayPlanBlocks = { blocks -> viewModel.retryFailedDayPlanBlocks(blocks) },
                        onDayOrganizerFocusChange = { index -> viewModel.setDayOrganizerFocus(index) },
                        error = uiState.error,
                        onDismissError = viewModel::clearError,
                        isSyncing = uiState.isSyncing,
                        isLoading = uiState.isLoading,
                        loadFailureReason = uiState.taskLoadFailure,
                        isOnline = isOnline,
                        lastSyncTime = uiState.lastSyncTime,
                        lastSyncSuccess = uiState.lastSyncSuccess,
                        undoVisible = undoState != null,
                        taskUndoToastId = undoState?.let { taskUndoStopId(it.serial) },
                        undoMessage = undoState?.let { undo ->
                            when (undo.action) {
                                UndoAction.COMPLETE -> undo.task.title
                                UndoAction.DELETE -> "Deleted: ${undo.task.title}"
                                UndoAction.RESCHEDULE -> "Rescheduled: ${undo.task.title}"
                            }
                        },
                        onUndo = viewModel::undoCompletion,
                        onDismissUndo = viewModel::dismissUndo,
                        themeMode = themeMode,
                        lightStartHour = lightStartHour,
                        lightEndHour = lightEndHour,
                        sleepStartHour = sleepStartHour,
                        sleepEndHour = sleepEndHour,
                        syncIntervalMinutes = syncIntervalMinutes,
                        onThemeSettingsChange = { mode, lightStart, lightEnd ->
                            viewModel.updateThemeSettings(mode, lightStart, lightEnd)
                        },
                        onSleepScheduleChange = viewModel::updateSleepSchedule,
                        onSyncIntervalChange = viewModel::updateSyncInterval,
                        claudeKeyPresent = claudeKeyPresent,
                        isValidatingClaudeKey = isValidatingClaudeKey,
                        claudeKeyError = claudeKeyError,
                        onSaveClaudeKey = viewModel::validateAndSaveClaudeKey,
                        onClearClaudeKey = viewModel::clearClaudeKey,
                        weatherLocation = weatherKeyStore.getLocation() ?: "",
                        weatherApiKeyPresent = weatherApiKeyPresent,
                        onSaveWeatherLocation = onSaveWeatherLocation,
                        onSaveWeatherApiKey = onSaveWeatherApiKey,
                        onClearWeatherApiKey = onClearWeatherApiKey,
                        onSearchCities = onSearchCities,
                        onSwitchMode = onSwitchMode,
                        onSignOut = viewModel::signOut,
                        onPlanDay = {
                            scope.launch {
                                pagerState.animateScrollToPage(1)
                                viewModel.startDayOrganizer()
                            }
                        },
                        hasCalendarScope = uiState.hasCalendarScope,
                        energyProfile = energyProfile,
                        onEnergyProfileChange = { viewModel.setEnergyProfile(it) },
                        onSetBrightness = onSetBrightness,
                        transientMessage = uiState.transientMessage,
                        plannerNotice = plannerNotice,
                        // Search, filter, reorder, priority, recurrence
                        isSearchActive = uiState.isSearchActive,
                        activeFilters = uiState.activeFilters,
                        filteredTasks = remember(
                            today,
                            uiState.allTaskLists,
                            uiState.isSearchActive,
                            uiState.activeFilters
                        ) { viewModel.getFilteredTasks() },
                        reorderModeTaskId = uiState.reorderModeTaskId,
                        onToggleFilter = viewModel::toggleFilter,
                        onClearSearch = viewModel::clearSearch,
                        calendars = uiState.calendars,
                        selectedCalendarId = uiState.selectedCalendarId,
                        onSelectCalendar = viewModel::selectCalendar,
                        onSetPriority = viewModel::setTaskPriority,
                        onSetPurchaseOrdered = viewModel::setPurchaseOrdered,
                        onEnterReorder = viewModel::enterReorderMode,
                        onMoveReorder = viewModel::moveReorder,
                        onConfirmReorder = viewModel::confirmReorder,
                        onCancelReorder = viewModel::cancelReorderMode,
                        onPinToTop = viewModel::pinTaskToTop,
                        onSetRecurrence = viewModel::setTaskRecurrence,
                        onRemoveRecurrence = viewModel::removeTaskRecurrence,
                        onSkipRecurrence = viewModel::skipRecurrence,
                        planUndoState = planUndoState,
                        onUndoPlanAcceptance = { viewModel.undoPlanAcceptance() },
                        onDismissPlanUndo = { viewModel.dismissPlanUndo() },
                        onSetPendingRemoveBlock = { viewModel.setPendingRemoveBlock(it) },
                        onConfirmRemoveBlock = { viewModel.confirmRemoveBlock(it) },
                        taskNameById = viewModel.taskNameById.collectAsStateWithLifecycle().value,
                        externalOverlayOpen = uiState.promotionDraft != null,
                        wallIdle = wallIdle,
                        onHoldAwakeChange = { tasksPageHoldsAwake = it },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // The wrapper sees every key and touch on the calendar page before the calendar
                // does, and restarts the wall's idle timer with it. It never consumes input unless
                // the wall is dimmed (veil drawn), when the first input only wakes it.
                1 -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onPreviewKeyEvent { event ->
                            val eventTimeMs = event.nativeKeyEvent.eventTime
                            when (event.type) {
                                KeyEventType.KeyDown -> {
                                    val decision = WallIdleRules.keyDown(
                                        tier = wallIdle.tier,
                                        eventTimeMs = eventTimeMs,
                                        wakeGuardUntilMs = calendarWakeGuardUntilMs
                                    )
                                    if (decision == WallKeyDecision.WAKE_ONLY) {
                                        calendarWakeGuardUntilMs = eventTimeMs + CALENDAR_WAKE_GUARD_MS
                                    }
                                    swallowCalendarKeyUp = decision != WallKeyDecision.ACT
                                    resetWallIdle(WallIdleReset.CALENDAR_KEY)
                                    decision != WallKeyDecision.ACT
                                }
                                KeyEventType.KeyUp -> {
                                    if (swallowCalendarKeyUp) {
                                        swallowCalendarKeyUp = false
                                        true
                                    } else false
                                }
                                else -> false
                            }
                        }
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    if (event.type == PointerEventType.Press) {
                                        resetWallIdle(WallIdleReset.CALENDAR_TOUCH)
                                    }
                                }
                            }
                        }
                ) {
                    CalendarScreen(
                        selectedDate = uiState.selectedCalendarDate,
                        events = uiState.eventsForRange[uiState.selectedCalendarDate] ?: emptyList(),
                        calendars = uiState.calendars,
                        selectedCalendarId = uiState.selectedCalendarId,
                        hasCalendarScope = uiState.hasCalendarScope,
                        isLoading = uiState.isCalendarLoading,
                        error = uiState.calendarError,
                        isOnline = isOnline,
                        lastSyncTime = uiState.lastSyncTime,
                        lastSyncSuccess = uiState.lastSyncSuccess,
                        currentPage = currentPageProvider,
                        settledPage = settledPageProvider,
                        onSwitchPage = { pageIndex -> scope.launch { pagerState.animateScrollToPage(pageIndex) } },
                        onSelectDate = viewModel::selectCalendarDate,
                        onSelectCalendar = viewModel::selectCalendar,
                        onRequestCalendarAccess = onRequestCalendarAccess,
                        isPromotionDraftOpen = uiState.promotionDraft != null,
                        slotAnchorTime = calendarSlotAnchor,
                        pendingTasksByList = pendingTasksByList,
                        taskListTitleByTaskId = taskListTitleByTaskId,
                        taskUrgencyByTaskId = taskUrgencyByTaskId,
                        onScheduleTaskAtTime = { task, start -> viewModel.openPromotionDraft(task, start) },
                        onScheduleTaskForRange = { task, start, durationMin ->
                            viewModel.openPromotionDraft(task, start, durationMin)
                        },
                        onCompletePromotedTask = viewModel::completeTaskById,
                        onRescheduleEvent = viewModel::reschedulePromotedEvent,
                        onDeleteCalendarEvent = { event ->
                            viewModel.deleteCalendarEvent(event.id, event.calendarId)
                        },
                        calendarViewMode = uiState.calendarViewMode,
                        eventsForRange = uiState.eventsForRange,
                        onViewModeChange = { mode -> viewModel.setCalendarViewMode(mode) },
                        onDaySelectedFromGrid = { date -> viewModel.selectCalendarDate(date) },
                        weatherForecast = weatherForecast,
                        themeMode = themeMode,
                        lightStartHour = lightStartHour,
                        lightEndHour = lightEndHour,
                        sleepStartHour = sleepStartHour,
                        sleepEndHour = sleepEndHour,
                        syncIntervalMinutes = syncIntervalMinutes,
                        onThemeSettingsChange = { mode, lightStart, lightEnd ->
                            viewModel.updateThemeSettings(mode, lightStart, lightEnd)
                        },
                        onSleepScheduleChange = viewModel::updateSleepSchedule,
                        onSyncIntervalChange = viewModel::updateSyncInterval,
                        claudeKeyPresent = claudeKeyPresent,
                        isValidatingClaudeKey = isValidatingClaudeKey,
                        claudeKeyError = claudeKeyError,
                        onSaveClaudeKey = viewModel::validateAndSaveClaudeKey,
                        onClearClaudeKey = viewModel::clearClaudeKey,
                        weatherLocation = weatherKeyStore.getLocation() ?: "",
                        weatherApiKeyPresent = weatherApiKeyPresent,
                        onSaveWeatherLocation = onSaveWeatherLocation,
                        onSaveWeatherApiKey = onSaveWeatherApiKey,
                        onClearWeatherApiKey = onClearWeatherApiKey,
                        onSearchCities = onSearchCities,
                        onSwitchMode = onSwitchMode,
                        onSignOut = viewModel::signOut,
                        onPlanDay = { viewModel.startDayOrganizer() },
                        onRefresh = viewModel::refresh,
                        onDismissCalendarError = viewModel::clearCalendarError,
                        dayOrganizerState = dayOrganizerState,
                        onStartDayOrganizer = { viewModel.startDayOrganizer() },
                        onAcceptDayPlan = { viewModel.acceptDayPlan() },
                        onAdjustDayPlan = { viewModel.adjustDayPlan() },
                        onAnswerDayPlanQuestion = { viewModel.answerDayPlanQuestion() },
                        onPlanDayWithoutAnswer = { viewModel.planDayWithoutAnswer() },
                        onCancelDayOrganizer = { viewModel.cancelDayOrganizer() },
                        onRetryDayOrganizer = { viewModel.retryDayOrganizer() },
                        onPlanAnywayDayOrganizer = { viewModel.planDayAnyway() },
                        onRetryFailedDayPlanBlocks = { blocks -> viewModel.retryFailedDayPlanBlocks(blocks) },
                        onDayOrganizerFocusChange = { index -> viewModel.setDayOrganizerFocus(index) },
                        // Unified voice (task voice from calendar)
                        voiceState = voiceState,
                        voiceAmplitude = voiceAmplitude,
                        hostPaintsPageColour = true,
                        onStartUnifiedVoice = viewModel::startUnifiedVoiceCapture,
                        onStopVoice = viewModel::stopVoiceInput,
                        onRetryVoice = viewModel::retryVoiceParse,
                        onCancelVoice = viewModel::cancelVoiceInput,
                        onConfirmVoice = { listId -> viewModel.confirmVoiceTasks(listId) },
                        onDismissVoiceError = viewModel::dismissVoiceError,
                        onToggleVoiceNewList = viewModel::toggleVoiceNewListOffer,
                        onToggleVoicePurchase = viewModel::toggleVoicePurchase,
                        voiceDefaultListName = defaultVoiceListTitle(uiState.allTaskLists, uiState.selectedTaskListId),
                        onSaveAndPlanVoice = viewModel::confirmVoiceTasksAndPlan,
                        voiceStateIdle = voiceState is VoiceInputState.Idle,
                        hasSeenPlanDayHint = hasSeenPlanDayHint,
                        onDismissPlanDayHint = viewModel::dismissPlanDayHint,
                        // Day Organizer block management
                        onSetPendingRemoveBlock = { viewModel.setPendingRemoveBlock(it) },
                        onConfirmRemoveBlock = { viewModel.confirmRemoveBlock(it) },
                        taskNameById = viewModel.taskNameById.collectAsStateWithLifecycle().value,
                        planBlocks = (dayOrganizerState as? DayOrganizerState.PlanReady)?.plan?.blocks ?: emptyList(),
                        recentlyCreatedEventIds = recentlyCreatedEventIds,
                        // Energy profile for SettingsPanel
                        energyProfile = energyProfile,
                        onEnergyProfileChange = { viewModel.setEnergyProfile(it) },
                        onHoldAwakeChange = { calendarPageHoldsAwake = it },
                        planUndoState = planUndoState,
                        onUndoPlanAcceptance = { viewModel.undoPlanAcceptance() },
                        onDismissPlanUndo = { viewModel.dismissPlanUndo() },
                        transientMessage = uiState.transientMessage,
                        plannerNotice = plannerNotice,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        val calendarScopeGranted = uiState.hasCalendarScope
        LaunchedEffect(pagerState, calendarScopeGranted) {
            if (!calendarScopeGranted) return@LaunchedEffect
            // Snap back to today every time the calendar tab is entered, unless a task's scheduled
            // slot opened it. The date is picked as the slide starts, before the calendar page is
            // first drawn, so it arrives already on today; the events are fetched once the slide
            // has finished, so the loading state doesn't redraw the page mid-animation. The view
            // is not touched here: it only changes when the user changes it. (This used to force
            // Month whenever this composable started over, which undid a chosen Week.)
            launch {
                snapshotFlow { pagerState.targetPage }.collect { page ->
                    if (page == 1) {
                        // A plan on screen keeps the calendar on the plan's day, which may not be today.
                        val planShowing = viewModel.dayOrganizerState.value is DayOrganizerState.PlanReady
                        if (!keepCalendarDateOnArrival.getAndSet(false) && !planShowing) {
                            viewModel.selectCalendarDate(LocalDate.now(), reload = false)
                        }
                    } else {
                        keepCalendarDateOnArrival.set(false)
                    }
                }
            }
            snapshotFlow { pagerState.settledPage }.collect { page ->
                if (page == 1) viewModel.reloadCalendarRange()
            }
        }

        // The calendar page left in front over midnight moves on to the new day, unless the user
        // had gone to another day on purpose.
        var previousToday by remember { mutableStateOf(today) }
        LaunchedEffect(today) {
            val before = previousToday
            previousToday = today
            if (uiState.hasCalendarScope && shouldRollCalendarToToday(
                    selectedDate = viewModel.uiState.value.selectedCalendarDate,
                    previousToday = before,
                    today = today,
                    calendarInFront = pagerState.currentPage == 1
                )
            ) {
                viewModel.selectCalendarDate(today)
            }
        }

        // Hide during sleep schedule to prevent OLED burn-in
        val inSleepSchedule = isInSleepSchedule(sleepStartHour, sleepEndHour, currentHour)
        // The quiet and sleep tiers belong to the whole wall, so the dots follow them on both pages.
        if (!inSleepSchedule && !wallAsleep) {
            WallPageIndicator(
                pagerState = pagerState,
                dimmed = wallAmbientDimmed,
                onPageSelected = { page ->
                    scope.launch { pagerState.animateScrollToPage(page) }
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 8.dp)
            )
        }

        // The calendar page shows the wall's quiet and sleep tiers too. The first input on a dimmed
        // wall only wakes it, and that is only honest if the owner can see the wall is dimmed. The
        // calendar used to stay fully lit while its first turn was swallowed. The veil matches the
        // tasks page exactly: that page fades its content to 0.42 (dark) or 0.8 (light) over the
        // page colour, which is the same as page colour laid over the calendar at 0.58 or 0.2.
        // Sleep is true black, as on the tasks page (design decision 9).
        CalendarVeilLayer(
            pagerState = pagerState,
            tier = wallIdle.tier,
            asleep = wallAsleep,
            onWake = { resetWallIdle(WallIdleReset.CALENDAR_TOUCH) }
        )

        // The owner's photos, over whichever page is in front, only on the quiet daytime screen.
        // The layer draws and nothing else: it takes no key and no touch, and the wake rules above
        // still decide from the tier (QUIET the whole time a photo is up) that the first input
        // only wakes the wall.
        WallPhotoLayer(
            photos = wallPhotos,
            eligible = WallPhotoRules.isEligible(
                tier = wallIdle.tier,
                inSleepSchedule = inSleepSchedule,
                roomIsDark = WallPhotoRules.roomIsDark(wallIdle.lowLightStartMs, wallIdle.lastReadingDark),
                photosEnabled = wallPhotosEnabled,
                photoCount = wallPhotos.size
            ),
            tier = wallIdle.tier
        )

        uiState.promotionDraft?.let { draft ->
            val calendarTitle = uiState.calendars.firstOrNull { it.id == draft.calendarId }?.title ?: "Primary"
            PromotionSheet(
                visible = true,
                state = PromotionSheetState(
                    taskTitle = draft.task.title,
                    durationMinutes = draft.durationMinutes,
                    startTime = draft.startDateTime,
                    endTime = draft.endDateTime,
                    calendarTitle = calendarTitle,
                    focusedRow = promotionFocusRow,
                    isAdjusting = promotionIsAdjusting
                ),
                onFocusRow = { row ->
                    promotionFocusRow = row.coerceIn(0, 4)
                    promotionIsAdjusting = false
                },
                onAdjustDuration = { forward -> viewModel.cyclePromotionDuration(forward = forward) },
                onAdjustStartTime = { forward ->
                    viewModel.shiftPromotionStartByMinutes(if (forward) 15 else -15)
                },
                onAdjustCalendar = { forward -> viewModel.cyclePromotionCalendar(forward = forward) },
                onToggleAdjusting = { promotionIsAdjusting = !promotionIsAdjusting },
                onConfirm = {
                    promotionIsAdjusting = false
                    viewModel.confirmPromotion()
                },
                onDismiss = {
                    promotionIsAdjusting = false
                    viewModel.dismissPromotionDraft()
                },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }
}

@Composable
private fun PhoneModeContent(
    phoneUiState: PhoneCaptureUiState,
    phoneVoiceState: VoiceInputState,
    phoneViewModel: PhoneCaptureViewModel,
    scannerRepository: ScannerRepository,
    activity: Activity?,
    scope: CoroutineScope,
    themeMode: ThemeMode,
    accountEmail: String?,
    syncIntervalMinutes: Int,
    onLaunchScanner: (IntentSenderRequest) -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onSyncIntervalChange: (Int) -> Unit,
    onSwitchMode: () -> Unit,
    calendarAvailable: Boolean,
    onRequestCalendarAccess: () -> Unit,
    onSignOut: () -> Unit,
    onSignInExpired: () -> Unit = {}
) {
    val context = LocalContext.current
    // Only the phone has the nightly sorting log, so only phone mode makes its ViewModel.
    val nightlyLogViewModel: NightlyLogViewModel = viewModel(factory = NightlyLogViewModel.Factory)
    val nightlyLogState by nightlyLogViewModel.uiState.collectAsStateWithLifecycle()
    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            phoneViewModel.showVoiceSheet()
        } else {
            Toast.makeText(context, "Microphone permission required for voice input", Toast.LENGTH_SHORT).show()
        }
    }
    val onVoiceClickWithPermission: () -> Unit = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            phoneViewModel.showVoiceSheet()
        } else {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    val planPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            phoneViewModel.openDayPlanner()
        } else {
            Toast.makeText(context, "Microphone permission required for day planning", Toast.LENGTH_SHORT).show()
        }
    }
    val onPlanDayClickWithPermission: () -> Unit = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            phoneViewModel.openDayPlanner()
        } else {
            planPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    // Loads today's schedule, and picks up a day plan that was waiting for calendar access.
    LaunchedEffect(calendarAvailable) { phoneViewModel.onCalendarAccessChanged(calendarAvailable) }
    val currentSignInExpired by rememberUpdatedState(onSignInExpired)
    LaunchedEffect(phoneViewModel) { phoneViewModel.signInExpired.collect { currentSignInExpired() } }
    // Leaving the app while listening would keep the phone's sound muted until the session
    // timed out, so the session ends as soon as the activity stops.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) phoneViewModel.cancelListeningWhenAppStops()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // The phone refreshes on its own: when it comes back to the front, and then at the sync
    // interval from Settings for as long as it stays there.
    LaunchedEffect(lifecycleOwner, syncIntervalMinutes) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // Ticks made with no signal go out as soon as the app is back in front.
            phoneViewModel.flushPurchaseTicks()
            phoneViewModel.refreshInBackground(minGapMillis = PHONE_RESUME_REFRESH_GAP_MS)
            val intervalMs = syncIntervalMinutes * 60_000L
            while (true) {
                delay(intervalMs)
                phoneViewModel.refreshInBackground(minGapMillis = intervalMs / 2)
            }
        }
    }

    val parsedCapture = phoneUiState.parsedCapture
    if (parsedCapture != null) {
        ParsedCapturePreviewScreen(
            parsedCapture = parsedCapture,
            existingLists = phoneUiState.taskLists.map { ExistingListRef(it.taskList.id, it.taskList.title) },
            isCommitting = phoneUiState.isCommittingCapture,
            onUpdateListName = phoneViewModel::updateParsedListName,
            onAssignListToExisting = phoneViewModel::assignParsedListToExisting,
            onUpdateTaskTitle = phoneViewModel::updateParsedTaskTitle,
            onRemoveTask = phoneViewModel::removeParsedTask,
            onCancel = phoneViewModel::dismissParsedCapture,
            onAddAll = phoneViewModel::commitParsedCapture
        )
    } else {
        val isOnline by phoneViewModel.isOnline.collectAsStateWithLifecycle()
        val onCameraClick: () -> Unit = camera@{
            if (activity == null) return@camera
            val availability = scannerRepository.checkPlayServicesAvailability(activity)
            if (!availability.isAvailable) {
                if (availability.canResolveInUi) {
                    scannerRepository.showPlayServicesResolutionDialog(activity)
                } else {
                    Toast.makeText(activity, availability.message ?: "Scanner unavailable", Toast.LENGTH_SHORT).show()
                }
                return@camera
            }
            scope.launch {
                scannerRepository.createScanIntentSender(activity).fold(
                    onSuccess = onLaunchScanner,
                    onFailure = { error ->
                        Toast.makeText(activity, "Scanner failed: ${error.message ?: "unknown error"}", Toast.LENGTH_SHORT).show()
                    }
                )
            }
        }
        PhoneRoot(
            uiState = phoneUiState,
            isOnline = isOnline,
            onTaskToggle = phoneViewModel::toggleTaskCompletion,
            onDeleteTask = phoneViewModel::deleteTask,
            taskEdits = remember(phoneViewModel, phoneUiState.taskLists) {
                PhoneTaskEdits(
                    otherListsFor = { task ->
                        phoneUiState.taskLists
                            .filter { list -> list.tasks.none { it.id == task.id } }
                            .map { it.taskList }
                    },
                    onRename = phoneViewModel::renameTask,
                    onMove = phoneViewModel::moveTaskToList,
                )
            },
            onSetPurchaseOrdered = phoneViewModel::setPurchaseOrdered,
            onUpdatePurchaseDetails = phoneViewModel::updatePurchaseDetails,
            onSetPurchasesBought = phoneViewModel::setPurchasesBought,
            onUndoCompletion = phoneViewModel::undoCompletion,
            onUndoDayPlan = phoneViewModel::undoDayPlan,
            onRetryPendingCapture = phoneViewModel::retryPendingCapture,
            onRemovePendingCapture = phoneViewModel::removePendingCapture,
            onCameraClick = onCameraClick,
            onVoiceClick = onVoiceClickWithPermission,
            onPlanDayClick = onPlanDayClickWithPermission,
            onRefreshClick = phoneViewModel::refreshTaskListsWithIndicator,
            onSaveCaptureForRetry = phoneViewModel::saveLastCaptureForRetry,
            onDismissMessage = phoneViewModel::clearMessage,
            settingsContent = { settingsModifier ->
                PhoneSettingsScreen(
                    themeMode = themeMode,
                    syncIntervalMinutes = syncIntervalMinutes,
                    claudeKeyPresent = phoneUiState.claudeKeyPresent,
                    isValidatingKey = phoneUiState.isValidatingKey,
                    error = phoneUiState.error,
                    onThemeModeChange = onThemeModeChange,
                    onSyncIntervalChange = onSyncIntervalChange,
                    wakeHour = phoneUiState.wakeHour,
                    sleepHour = phoneUiState.sleepHour,
                    onDayHoursChange = phoneViewModel::updateDayHours,
                    energyProfile = phoneUiState.energyProfile,
                    onEnergyProfileChange = phoneViewModel::setEnergyProfile,
                    onSaveClaudeKey = phoneViewModel::validateAndSaveClaudeKey,
                    onClearClaudeKey = phoneViewModel::clearClaudeKey,
                    onSwitchMode = onSwitchMode,
                    onSignOut = onSignOut,
                    modifier = settingsModifier,
                    accountEmail = accountEmail,
                    nightlyLog = nightlyLogState,
                    onOpenNightlyLog = nightlyLogViewModel::open,
                    onRetryNightlyLog = nightlyLogViewModel::retry,
                    onPutBackNightlyMove = { entryId, move ->
                        // A put-back moves a task between lists, so the phone reads its lists again.
                        nightlyLogViewModel.putBack(entryId, move) { phoneViewModel.refreshTaskListsWithIndicator() }
                    },
                    onNightlyMessageShown = nightlyLogViewModel::messageShown
                )
            }
        )
    }

    // Read only inside the waveform's draw, so the level does not recompose this screen.
    val phoneAmplitude = phoneViewModel.voiceAmplitude.collectAsStateWithLifecycle()
    PhoneVoiceBottomSheet(
        visible = phoneUiState.showVoiceSheet,
        voiceState = phoneVoiceState,
        onDismiss = phoneViewModel::hideVoiceSheet,
        onStartListening = phoneViewModel::startVoiceInput,
        onStopListening = phoneViewModel::stopVoiceInput,
        onCancelListening = phoneViewModel::cancelVoiceInput,
        onConfirm = { listId -> phoneViewModel.confirmVoiceTasks(listId) },
        onRetryParse = phoneViewModel::retryVoiceParse,
        onDismissError = phoneViewModel::dismissVoiceError,
        calendarAvailable = calendarAvailable,
        onRequestCalendarAccess = onRequestCalendarAccess,
        amplitudeLevel = { phoneAmplitude.value },
        onToggleNewList = phoneViewModel::toggleVoiceNewListOffer,
        onConfirmAndPlan = { listId -> phoneViewModel.confirmVoiceTasksAndPlan(listId) },
        taskLists = phoneUiState.taskLists,
        onEditTitles = phoneViewModel::editVoiceTaskTitles
    )

    val dayPlanState by phoneViewModel.dayOrganizerState.collectAsStateWithLifecycle()
    PhoneDayPlanSheet(
        visible = phoneUiState.showDayPlanSheet,
        organizerState = dayPlanState,
        voiceState = phoneVoiceState,
        needsCalendarAccess = phoneUiState.dayPlanNeedsCalendar,
        notice = phoneUiState.dayPlanNotice,
        onRequestCalendarAccess = onRequestCalendarAccess,
        onListenAgain = phoneViewModel::listenAgainForDayPlan,
        onStopListening = phoneViewModel::stopVoiceInput,
        onAnswer = phoneViewModel::answerDayPlanQuestion,
        onJustPlan = phoneViewModel::planDayWithoutAnswer,
        onAdjust = phoneViewModel::adjustDayPlan,
        onTapBlock = phoneViewModel::tapDayPlanBlock,
        onAccept = phoneViewModel::acceptDayPlan,
        onRetryFailed = phoneViewModel::retryFailedDayPlanBlocks,
        onStartOver = phoneViewModel::startDayPlanOver,
        onTryCalendarAgain = phoneViewModel::retryDayPlanStep,
        onPlanAnyway = phoneViewModel::planDayAnyway,
        onCancel = phoneViewModel::cancelDayPlan,
        onCancelListening = phoneViewModel::cancelDayPlanListening,
        onRetry = phoneViewModel::retryDayPlan,
        taskNames = remember(phoneUiState.taskLists) {
            phoneUiState.taskLists.flatMap { it.tasks }.associate { it.id to it.title }
        },
        amplitudeLevel = { phoneAmplitude.value }
    )
}

/** The two page dots. Reads the pager's page here, so a page flip recomposes only the dots. */
@Composable
private fun WallPageIndicator(
    pagerState: PagerState,
    dimmed: Boolean,
    onPageSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    PageIndicator(
        pageCount = 2,
        currentPage = pagerState.currentPage,
        dimmed = dimmed,
        onPageSelected = onPageSelected,
        modifier = modifier
    )
}

/**
 * The dim veil over the calendar page, and the tap-to-wake layer that goes with it. The animated
 * colour and strength are read when the veil is drawn, so the one-second fade redraws one box
 * and does not recompose the page host. One fill, so it needs no offscreen layer.
 */
@Composable
private fun CalendarVeilLayer(
    pagerState: PagerState,
    tier: AmbientTier,
    asleep: Boolean,
    onWake: () -> Unit
) {
    val wallColors = LocalWallColors.current
    val veilColor = animateColorAsState(
        targetValue = if (asleep) Color.Black else wallColors.surfaceBackground,
        animationSpec = tween(durationMillis = 1000),
        label = "calendarVeilColor"
    )
    val veilShown = WallIdleRules.showsCalendarVeil(tier, pagerState.currentPage)
    val veilAlpha = animateFloatAsState(
        targetValue = when {
            !veilShown -> 0f
            asleep -> 1f
            wallColors.isDark -> 0.58f
            else -> 0.2f
        },
        animationSpec = tween(durationMillis = 1000),
        label = "calendarVeilAlpha"
    )
    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawBehind {
                val alpha = veilAlpha.value
                if (alpha > 0f) drawRect(veilColor.value.copy(alpha = alpha))
            }
    )

    // Tap-to-wake over the dimmed calendar page, covering the page dots too: the first touch
    // only wakes, as on the tasks page (which has its own overlay). Keys are handled by the
    // wrapper around CalendarScreen, under the same condition, so input is swallowed only
    // while the veil above shows it.
    if (veilShown) {
        val currentOnWake by rememberUpdatedState(onWake)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            event.changes.forEach { it.consume() }
                            if (event.type == PointerEventType.Press) {
                                currentOnWake()
                            }
                        }
                    }
                }
        )
    }
}
