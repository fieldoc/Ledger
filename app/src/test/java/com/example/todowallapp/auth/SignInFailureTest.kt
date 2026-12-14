package com.example.todowallapp.auth

import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Status
import kotlinx.coroutines.TimeoutCancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SignInFailureTest {

    private fun api(code: Int) = ApiException(Status(code))

    @Test
    fun `an offline device is never a refusal`() {
        assertTrue(isTransientSignInFailure(api(CommonStatusCodes.SIGN_IN_REQUIRED), deviceOnline = false))
    }

    @Test
    fun `network errors from Google are transient`() {
        assertTrue(isTransientSignInFailure(api(CommonStatusCodes.NETWORK_ERROR), deviceOnline = true))
        assertTrue(isTransientSignInFailure(api(CommonStatusCodes.TIMEOUT), deviceOnline = true))
        assertTrue(isTransientSignInFailure(api(CommonStatusCodes.INTERNAL_ERROR), deviceOnline = true))
    }

    @Test
    fun `a refusal from Google is not transient`() {
        assertFalse(isTransientSignInFailure(api(CommonStatusCodes.SIGN_IN_REQUIRED), deviceOnline = true))
        assertFalse(isTransientSignInFailure(api(CommonStatusCodes.INVALID_ACCOUNT), deviceOnline = true))
        assertFalse(isTransientSignInFailure(api(12500), deviceOnline = true))
    }

    @Test
    fun `a refusal inside a wrapper is still a refusal`() {
        val wrapped = RuntimeException("wrapped", api(CommonStatusCodes.SIGN_IN_REQUIRED))
        assertFalse(isTransientSignInFailure(wrapped, deviceOnline = true))
    }

    @Test
    fun `io errors and unknown errors are transient`() {
        assertTrue(isTransientSignInFailure(IOException("reset"), deviceOnline = true))
        assertTrue(isTransientSignInFailure(IllegalStateException("odd"), deviceOnline = true))
    }

    @Test
    fun `backing out of the picker is a cancel, not a failure with a code`() {
        val error = signInFailureFor(statusCode = 12501, message = "12501: ")

        assertTrue(error is SignInCancelledException)
        assertEquals("Sign-in was cancelled.", signInFailureText(error, calendarGrant = false, fallback = "x"))
    }

    @Test
    fun `a cancelled calendar grant says access was not granted`() {
        val error = signInFailureFor(statusCode = 12501, message = null)

        assertEquals("Calendar access wasn't granted.", signInFailureText(error, calendarGrant = true, fallback = "x"))
    }

    @Test
    fun `another failure keeps its own text`() {
        val error = signInFailureFor(statusCode = 7, message = "network")

        assertEquals("Sign-in failed: 7 - network", signInFailureText(error, calendarGrant = false, fallback = "x"))
        assertEquals("fallback", signInFailureText(RuntimeException(null as String?), calendarGrant = false, fallback = "fallback"))
    }
}
