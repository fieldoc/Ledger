@file:Suppress("DEPRECATION") // GoogleSignIn is deprecated; the pin to play-services-auth 21.6.0 is the owner's call.

package com.example.todowallapp.auth

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import com.example.todowallapp.util.suspendRunCatching
import kotlinx.coroutines.CancellationException
import com.google.android.gms.auth.GoogleAuthException
import com.google.android.gms.auth.GoogleAuthUtil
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
    private val photosPickerScope = Scope(PHOTOS_PICKER_SCOPE)

    /**
     * The sign-in clients are built on each use rather than kept, because what they ask for depends
     * on what the cached account already holds. A silent sign-in that did not ask for the Photos
     * scope could hand back an account without it, and the wall would then ask for permission it
     * already has.
     */
    private val googleSignInClient: GoogleSignInClient
        get() = GoogleSignIn.getClient(context, createSignInOptions(includeCalendarScope = false))

    private val googleSignInWithCalendarClient: GoogleSignInClient
        get() = GoogleSignIn.getClient(context, createSignInOptions(includeCalendarScope = true))

    /**
     * The web client ID is looked up by name because `default_web_client_id` only exists when
     * the Google services plugin generated it, and this build does not use that plugin.
     */
    @SuppressLint("DiscouragedApi")
    private fun webClientId(): String? {
        val resId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
        return if (resId == 0) null else context.getString(resId)
    }

    private fun createSignInOptions(
        includeCalendarScope: Boolean,
        includePhotosScope: Boolean = hasPhotosScope()
    ): GoogleSignInOptions {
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
                if (includePhotosScope) {
                    requestScopes(photosPickerScope)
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

    override fun hasPhotosScope(account: SignedInAccount?): Boolean {
        return account != null && GoogleSignIn.hasPermissions(account.google, photosPickerScope)
    }

    override fun getPhotosConsentIntent(): Intent {
        val options = createSignInOptions(
            includeCalendarScope = hasCalendarScope(),
            includePhotosScope = true
        )
        return GoogleSignIn.getClient(context, options).signInIntent
    }

    override suspend fun getPhotosAccessToken(): Result<String> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val account = getCurrentAccount()?.androidAccount
                ?: throw PhotosAccessException("Not signed in to Google.")
            if (!hasPhotosScope()) {
                throw PhotosAccessException("Google Photos access has not been granted.")
            }
            try {
                GoogleAuthUtil.getToken(context, account, "oauth2:$PHOTOS_PICKER_SCOPE")
            } catch (e: GoogleAuthException) {
                // Includes UserRecoverableAuthException: Google wants the user to approve again.
                throw PhotosAccessException("Google Photos access needs to be approved again.", e)
            }
        }
    }

    override suspend fun invalidatePhotosToken(token: String) {
        withContext(Dispatchers.IO) {
            // Best effort: if clearing fails, the next fetch may hand back the same token and the
            // caller's single retry will fail the same way, which is reported as a permission error.
            runCatching { GoogleAuthUtil.clearToken(context, token) }
        }
    }

    override fun handleSignInResult(data: Intent?): Result<SignedInAccount> {
        return try {
            val task = GoogleSignIn.getSignedInAccountFromIntent(data)
            val account = task.getResult(ApiException::class.java)
            Result.success(SignedInAccount(account))
        } catch (e: ApiException) {
            Result.failure(signInFailureFor(e.statusCode, e.message))
        }
    }

    override suspend fun silentSignIn(requireCalendarScope: Boolean): Result<SignedInAccount> =
        withContext(Dispatchers.IO) {
            suspendRunCatching {
                val askForPhotos = hasPhotosScope()
                try {
                    SignedInAccount(signInClient(requireCalendarScope, askForPhotos).silentSignIn().await())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // If the owner took the Photos permission back at Google, asking for it again can
                    // fail the whole sign-in and lose Tasks too. Try once more without it.
                    if (!askForPhotos) throw e
                    SignedInAccount(signInClient(requireCalendarScope, includePhotosScope = false).silentSignIn().await())
                }
            }
        }

    private fun signInClient(includeCalendarScope: Boolean, includePhotosScope: Boolean): GoogleSignInClient =
        GoogleSignIn.getClient(context, createSignInOptions(includeCalendarScope, includePhotosScope))

    override suspend fun signOut() {
        withContext(Dispatchers.IO) {
            googleSignInClient.signOut().await()
        }
    }
}

/** The only Photos scope the picker needs: it reads just the items the user picked. */
internal const val PHOTOS_PICKER_SCOPE = "https://www.googleapis.com/auth/photospicker.mediaitems.readonly"
