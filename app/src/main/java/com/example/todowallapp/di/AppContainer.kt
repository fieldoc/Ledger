package com.example.todowallapp.di

import android.content.Context
import com.example.todowallapp.auth.AuthManager
import com.example.todowallapp.auth.GoogleAuthManager
import com.example.todowallapp.capture.repository.ClaudeCaptureRepository
import com.example.todowallapp.capture.repository.PendingCaptureStore
import com.example.todowallapp.capture.repository.ScannerRepository
import com.example.todowallapp.data.repository.GoogleCalendarRepository
import com.example.todowallapp.data.repository.GoogleTasksRepository
import com.example.todowallapp.data.repository.ModePreferenceRepository
import com.example.todowallapp.data.repository.TasksRepository
import com.example.todowallapp.data.repository.WallSettingsRepository
import com.example.todowallapp.data.repository.WeatherRepository
import com.example.todowallapp.security.ClaudeKeyStore
import com.example.todowallapp.security.WeatherKeyStore
import com.example.todowallapp.util.ConnectivityMonitor
import com.example.todowallapp.voice.VoiceCaptureManager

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

    val modePreferenceRepository: ModePreferenceRepository by lazy { ModePreferenceRepository(appContext) }

    val wallSettingsRepository: WallSettingsRepository by lazy { WallSettingsRepository(appContext) }

    fun createVoiceCaptureManager(): VoiceCaptureManager = VoiceCaptureManager(appContext)

    fun createConnectivityMonitor(): ConnectivityMonitor = ConnectivityMonitor(appContext)
}
