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
