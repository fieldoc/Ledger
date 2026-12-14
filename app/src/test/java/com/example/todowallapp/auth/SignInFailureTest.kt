package com.example.todowallapp.auth

import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Status
import kotlinx.coroutines.TimeoutCancellationException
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
}
