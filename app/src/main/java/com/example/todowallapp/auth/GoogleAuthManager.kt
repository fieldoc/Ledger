@file:Suppress("DEPRECATION") // GoogleSignIn is deprecated; the pin to play-services-auth 21.6.0 is the owner's call.

package com.example.todowallapp.auth

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import com.example.todowallapp.util.suspendRunCatching
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.api.services.calendar.CalendarScopes
import com.google.api.services.tasks.TasksScopes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * [AuthManager] backed by Google Sign-In. This is the only place that touches the
 * GoogleSignIn types; everything else sees [SignedInAccount].
 */
class GoogleAuthManager(context: Context) : AuthManager {

    private val context = context.applicationContext

    private val tasksScope = Scope(TasksScopes.TASKS)
    private val calendarEventsScope = Scope(CalendarScopes.CALENDAR_EVENTS)

    private val googleSignInClient: GoogleSignInClient by lazy {
        GoogleSignIn.getClient(context, createSignInOptions(includeCalendarScope = false))
    }

    private val googleSignInWithCalendarClient: GoogleSignInClient by lazy {
        GoogleSignIn.getClient(context, createSignInOptions(includeCalendarScope = true))
    }

    /**
     * The web client ID is looked up by name because `default_web_client_id` only exists when
     * the Google services plugin generated it, and this build does not use that plugin.
     */
    @SuppressLint("DiscouragedApi")
    private fun webClientId(): String? {
        val resId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
        return if (resId == 0) null else context.getString(resId)
    }

    private fun createSignInOptions(includeCalendarScope: Boolean): GoogleSignInOptions {
        val webClientId = webClientId()

        return GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .requestScopes(tasksScope)
            .apply {
                if (webClientId != null) {
                    requestIdToken(webClientId)
                }
                if (includeCalendarScope) {
                    requestScopes(calendarEventsScope)
                }
            }
            .build()
    }

    override fun isSignedIn(requireCalendarScope: Boolean): Boolean {
        val account = GoogleSignIn.getLastSignedInAccount(context) ?: return false
        if (account.isExpired) return false
        return !requireCalendarScope || GoogleSignIn.hasPermissions(account, calendarEventsScope)
    }

    override fun getCurrentAccount(): SignedInAccount? {
        return GoogleSignIn.getLastSignedInAccount(context)?.let(::SignedInAccount)
    }

    override fun getSignInIntent(includeCalendarScope: Boolean): Intent {
        return if (includeCalendarScope) {
            googleSignInWithCalendarClient.signInIntent
        } else {
            googleSignInClient.signInIntent
        }
    }

    override fun getCalendarReconsentIntent(): Intent {
        return googleSignInWithCalendarClient.signInIntent
    }

    override fun hasCalendarScope(account: SignedInAccount?): Boolean {
        return account != null && GoogleSignIn.hasPermissions(account.google, calendarEventsScope)
    }

    override fun handleSignInResult(data: Intent?): Result<SignedInAccount> {
        return try {
            val task = GoogleSignIn.getSignedInAccountFromIntent(data)
            val account = task.getResult(ApiException::class.java)
            Result.success(SignedInAccount(account))
        } catch (e: ApiException) {
            Result.failure(Exception("Sign-in failed: ${e.statusCode} - ${e.message}"))
        }
    }

    override suspend fun silentSignIn(requireCalendarScope: Boolean): Result<SignedInAccount> =
        withContext(Dispatchers.IO) {
            suspendRunCatching {
                val client = if (requireCalendarScope) googleSignInWithCalendarClient else googleSignInClient
                SignedInAccount(client.silentSignIn().await())
            }
        }

    override suspend fun signOut() {
        withContext(Dispatchers.IO) {
            googleSignInClient.signOut().await()
        }
    }
}
