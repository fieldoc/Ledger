package com.example.todowallapp.auth

import android.content.Intent

/**
 * Sign-in operations the app needs, without exposing which sign-in library does the work.
 * [GoogleAuthManager] is the only implementation.
 */
interface AuthManager {

    /** True when a non-expired account is cached and, if asked, it holds the Calendar scope. */
    fun isSignedIn(requireCalendarScope: Boolean = false): Boolean

    /** The cached signed-in account, or null if there is none. */
    fun getCurrentAccount(): SignedInAccount?

    fun getSignInIntent(includeCalendarScope: Boolean = false): Intent

    /** Intent that asks an already signed-in user to grant the Calendar scope. */
    fun getCalendarReconsentIntent(): Intent

    /** Whether [account] holds the Calendar Events scope. A null account never does. */
    fun hasCalendarScope(account: SignedInAccount? = getCurrentAccount()): Boolean

    /** Whether [account] holds the Google Photos Picker scope. A null account never does. */
    fun hasPhotosScope(account: SignedInAccount? = getCurrentAccount()): Boolean

    /**
     * Intent that asks the signed-in user to grant the Google Photos Picker scope. It also asks for
     * Tasks, and for Calendar when the account already holds it, so nothing already granted is lost.
     */
    fun getPhotosConsentIntent(): Intent

    /**
     * An OAuth access token for the Photos Picker API, fetched off the main thread. It fails with
     * [PhotosAccessException] when nobody is signed in or the user has not granted the scope, and
     * with an [java.io.IOException] when the network is down. Never log the token.
     */
    suspend fun getPhotosAccessToken(): Result<String>

    /** Tells Google to drop a token the Photos API rejected, so the next fetch gets a fresh one. */
    suspend fun invalidatePhotosToken(token: String)

    fun handleSignInResult(data: Intent?): Result<SignedInAccount>

    /** Tries to sign a returning user in without showing any UI. */
    suspend fun silentSignIn(requireCalendarScope: Boolean = false): Result<SignedInAccount>

    suspend fun signOut()
}

/**
 * Authentication state for the app
 */
sealed class AuthState {
    data object Loading : AuthState()
    data object NotAuthenticated : AuthState()
    data class Authenticated(val account: SignedInAccount) : AuthState()
    data class Error(val message: String) : AuthState()
}

/**
 * The Photos access token could not be had without the user: nobody is signed in, the scope was
 * never granted, or Google needs the user to approve it again.
 */
class PhotosAccessException(message: String, cause: Throwable? = null) : Exception(message, cause)
