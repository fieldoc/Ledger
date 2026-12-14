package com.example.todowallapp.auth

import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes

/** Google status codes that mean "could not reach Google or it did not answer", not "no". */
private val TRANSIENT_STATUS_CODES = setOf(
    CommonStatusCodes.NETWORK_ERROR,
    CommonStatusCodes.INTERNAL_ERROR,
    CommonStatusCodes.INTERRUPTED,
    CommonStatusCodes.TIMEOUT,
    CommonStatusCodes.API_NOT_CONNECTED,
    CommonStatusCodes.REMOTE_EXCEPTION,
    CommonStatusCodes.CONNECTION_SUSPENDED_DURING_CALL,
    CommonStatusCodes.RECONNECTION_TIMED_OUT_DURING_UPDATE,
    CommonStatusCodes.RECONNECTION_TIMED_OUT,
)

/**
 * True when a failed silent sign-in says nothing about the saved account: the device was offline,
 * the call timed out, or Google could not be reached. The wall keeps the account and tries again.
 * False when Google answered and refused (sign-in required, account invalid and so on), and also
 * for an unrecognised Google status code, so a real refusal is never mistaken for bad Wi-Fi.
 *
 * Any other kind of error (a timeout, an I/O error, something unrecognised) counts as transient:
 * signing out costs a visit to the wall, while keeping the account costs only a stale screen,
 * which the header shows.
 */
internal fun isTransientSignInFailure(error: Throwable, deviceOnline: Boolean): Boolean {
    if (!deviceOnline) return true
    val chain = generateSequence(error) { it.cause }.take(6).toList()
    chain.firstNotNullOfOrNull { it as? ApiException }?.let { api ->
        return api.statusCode in TRANSIENT_STATUS_CODES
    }
    // Timeouts, I/O errors and anything unrecognised: not a refusal from Google.
    return true
}

/** The user backed out of Google's account picker or consent screen. Not a failure to report. */
class SignInCancelledException : Exception("Sign-in was cancelled.")

/** Google's status for a sign-in the user backed out of (GoogleSignInStatusCodes.SIGN_IN_CANCELLED). */
private const val SIGN_IN_CANCELLED_STATUS = 12501

/** What a failed sign-in or consent result becomes: a cancel is its own type, not "failed: 12501". */
internal fun signInFailureFor(statusCode: Int, message: String?): Exception =
    if (statusCode == SIGN_IN_CANCELLED_STATUS) {
        SignInCancelledException()
    } else {
        Exception("Sign-in failed: $statusCode - $message")
    }

/**
 * The plain line to show for a failed sign-in or calendar grant. A cancelled grant says calendar
 * access was not granted; a cancelled sign-in says so; anything else keeps its own text.
 */
internal fun signInFailureText(error: Throwable, calendarGrant: Boolean, fallback: String): String = when {
    error is SignInCancelledException ->
        if (calendarGrant) "Calendar access wasn't granted." else "Sign-in was cancelled."
    else -> error.message ?: fallback
}
