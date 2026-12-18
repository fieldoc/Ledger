package com.example.todowallapp.di

import android.content.Context
import com.example.todowallapp.auth.AuthManager
import com.example.todowallapp.auth.GoogleAuthManager
import com.example.todowallapp.capture.repository.ClaudeCaptureRepository
import com.example.todowallapp.capture.repository.PendingCaptureStore
import com.example.todowallapp.capture.repository.ScannerRepository
import com.example.todowallapp.data.repository.GoogleCalendarRepository
import com.example.todowallapp.data.repository.GoogleTasksRepository
import com.example.todowallapp.data.repository.HttpPhotosPickerRepository
import com.example.todowallapp.data.repository.ModePreferenceRepository
import com.example.todowallapp.data.repository.PhotoPickingCoordinator
import com.example.todowallapp.data.repository.PhotosPickerRepository
import com.example.todowallapp.data.repository.PrefsTextStorage
import com.example.todowallapp.data.repository.PurchaseTickQueue
import com.example.todowallapp.data.repository.PurchasesCache
import com.example.todowallapp.data.repository.TasksRepository
import com.example.todowallapp.data.repository.WallPhotoStore
import com.example.todowallapp.data.repository.WallSettingsRepository
import com.example.todowallapp.data.repository.WeatherRepository
import com.example.todowallapp.security.ClaudeKeyStore
import com.example.todowallapp.security.WeatherKeyStore
import com.example.todowallapp.util.ConnectivityMonitor
import com.example.todowallapp.voice.VoiceCaptureManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Hand-written dependency container: one lazy instance of each app-wide object.
 *
 * The wall and phone ViewModels must share [authManager] and [tasksRepository]. The wall ViewModel
 * signs in and initializes the Tasks repository with the chosen account, and the phone ViewModel
 * then relies on that same instance being ready. Nothing outside this class constructs a
 * repository or an auth manager.
 *
 * Voice capture and connectivity monitoring hold platform listeners that a ViewModel releases in
 * `onCleared`, so each ViewModel gets its own through [createVoiceCaptureManager] and
 * [createConnectivityMonitor].
 */
class AppContainer(context: Context) {

    private val appContext: Context = context.applicationContext

    val authManager: AuthManager by lazy { GoogleAuthManager(appContext) }

    val tasksRepository: TasksRepository by lazy { GoogleTasksRepository(appContext) }

    /** Concrete type on purpose: the day planner takes the Google class, not the interface. */
    val calendarRepository: GoogleCalendarRepository by lazy { GoogleCalendarRepository(appContext) }

    val claudeKeyStore: ClaudeKeyStore by lazy { ClaudeKeyStore(appContext) }

    val weatherKeyStore: WeatherKeyStore by lazy { WeatherKeyStore(appContext) }

    val claudeCaptureRepository: ClaudeCaptureRepository by lazy { ClaudeCaptureRepository() }

    val weatherRepository: WeatherRepository by lazy { WeatherRepository(appContext, weatherKeyStore) }

    val scannerRepository: ScannerRepository by lazy { ScannerRepository() }

    val pendingCaptureStore: PendingCaptureStore by lazy { PendingCaptureStore(appContext) }

    /** Purchase ticks waiting to be sent to Google; the phone's offline queue. */
    val purchaseTickQueue: PurchaseTickQueue by lazy {
        PurchaseTickQueue(PrefsTextStorage(appContext, "purchase_tick_queue", "queue"))
    }

    /** The Purchases list as last read, so the phone can open it with no connection. */
    val purchasesCache: PurchasesCache by lazy {
        PurchasesCache(PrefsTextStorage(appContext, "purchases_cache", "list"))
    }

    val modePreferenceRepository: ModePreferenceRepository by lazy { ModePreferenceRepository(appContext) }

    val wallSettingsRepository: WallSettingsRepository by lazy { WallSettingsRepository(appContext) }

    val photosPickerRepository: PhotosPickerRepository by lazy { HttpPhotosPickerRepository(authManager) }

    /** For work that has to outlive any one screen, such as a picking run. */
    private val appScope: CoroutineScope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Default) }

    /**
     * The wall's own copies of the picked photos, in the app's private files folder. The saved
     * list is read from disk in the background, so the first screen is never held up by it.
     */
    val wallPhotoStore: WallPhotoStore by lazy {
        WallPhotoStore(appContext.filesDir).also { store -> appScope.launch { store.load() } }
    }

    /**
     * The one picking run shared by every screen. It lives on the app's own scope so a run
     * survives the screen that started it.
     */
    val photoPickingCoordinator: PhotoPickingCoordinator by lazy {
        PhotoPickingCoordinator(
            scope = appScope,
            repository = photosPickerRepository,
            importer = wallPhotoStore,
            hasPermission = { authManager.hasPhotosScope() }
        )
    }

    fun createVoiceCaptureManager(): VoiceCaptureManager = VoiceCaptureManager(appContext)

    fun createConnectivityMonitor(): ConnectivityMonitor = ConnectivityMonitor(appContext)
}
