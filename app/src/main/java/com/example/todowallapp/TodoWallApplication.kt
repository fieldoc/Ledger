package com.example.todowallapp

import android.app.Application
import com.example.todowallapp.di.AppContainer

/**
 * Application class. It owns the one [AppContainer] that every ViewModel and screen reads its
 * repositories from, so the app has exactly one signed-in account and one set of repositories.
 */
class TodoWallApplication : Application() {

    val container: AppContainer by lazy { AppContainer(this) }
}
