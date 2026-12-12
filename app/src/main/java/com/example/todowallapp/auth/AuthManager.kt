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
