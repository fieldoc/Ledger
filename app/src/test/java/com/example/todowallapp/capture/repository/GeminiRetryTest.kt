package com.example.todowallapp.capture.repository

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class GeminiRetryTest {

    private val delays = listOf(0L, 2000L, 4000L)

    @Test
    fun `Overloaded is retried once per delay then rethrown`() = runTest {
        var calls = 0
        val thrown = mutableListOf<GeminiError.Overloaded>()

        try {
            retryGeminiCall(delays) {
                calls++
                throw GeminiError.Overloaded(503, "busy $calls").also { thrown += it }
            }
            fail("expected Overloaded")
        } catch (e: GeminiError.Overloaded) {
            assertSame("the last attempt's error is rethrown as is", thrown.last(), e)
        }

        assertEquals(delays.size, calls)
    }

    @Test
    fun `NoNetwork and Unknown are retried`() = runTest {
        var noNetworkCalls = 0
        var unknownCalls = 0

        val offline = runCatching { retryGeminiCall(delays) { noNetworkCalls++; throw GeminiError.NoNetwork("offline") } }
        val odd = runCatching { retryGeminiCall(delays) { unknownCalls++; throw GeminiError.Unknown("odd") } }

        assertTrue(offline.exceptionOrNull() is GeminiError.NoNetwork)
        assertTrue(odd.exceptionOrNull() is GeminiError.Unknown)

        assertEquals(delays.size, noNetworkCalls)
        assertEquals(delays.size, unknownCalls)
    }

    @Test
    fun `BadApiKey and BadResponse are not retried and keep their identity`() = runTest {
        val badKey = GeminiError.BadApiKey("bad key")
        var keyCalls = 0
        try {
            retryGeminiCall(delays) { keyCalls++; throw badKey }
            fail("expected BadApiKey")
        } catch (e: GeminiError.BadApiKey) {
            assertSame(badKey, e)
        }
        assertEquals(1, keyCalls)

        val badResponse = GeminiError.BadResponse("malformed")
        var responseCalls = 0
        try {
            retryGeminiCall(delays) { responseCalls++; throw badResponse }
            fail("expected BadResponse")
        } catch (e: GeminiError.BadResponse) {
            assertSame(badResponse, e)
        }
        assertEquals(1, responseCalls)
    }

    @Test
    fun `a later success is returned and stops the loop`() = runTest {
        var calls = 0
        val result = retryGeminiCall(delays) {
            calls++
            if (calls < 3) throw GeminiError.Overloaded(429, "slow down")
            "ok"
        }
        assertEquals("ok", result)
        assertEquals(3, calls)
    }

    @Test
    fun `IOException becomes NoNetwork and other exceptions become Unknown`() = runTest {
        val io = runCatching { retryGeminiCall(delays) { throw IOException("reset") } }.exceptionOrNull()
        assertTrue("got $io", io is GeminiError.NoNetwork)

        val other = runCatching { retryGeminiCall(delays) { throw IllegalStateException("boom") } }.exceptionOrNull()
        assertTrue("got $other", other is GeminiError.Unknown)
    }

    @Test
    fun `waits use the given delays`() = runTest {
        var calls = 0
        val job = launch {
            try {
                retryGeminiCall(delays) { calls++; throw GeminiError.Overloaded(503, "busy") }
            } catch (_: GeminiError.Overloaded) {
                // Expected once the third attempt fails.
            }
        }

        runCurrent()
        assertEquals("first attempt has no wait", 1, calls)
        advanceTimeBy(1999)
        runCurrent()
        assertEquals(1, calls)
        advanceTimeBy(1)
        runCurrent()
        assertEquals("second attempt after 2 s", 2, calls)
        advanceTimeBy(4000)
        runCurrent()
        assertEquals("third attempt 4 s later", 3, calls)
        job.join()
    }

    @Test
    fun `cancelling during a delay stops further attempts`() = runTest {
        var calls = 0
        val job = launch {
            retryGeminiCall(delays) { calls++; throw GeminiError.Overloaded(503, "busy") }
        }

        runCurrent()
        assertEquals(1, calls)

        // The loop is now waiting 2 s before attempt two.
        job.cancel()
        advanceUntilIdle()

        assertTrue(job.isCancelled)
        assertEquals("no attempt may start after the cancel", 1, calls)
    }

    @Test
    fun `CancellationException from the block is not counted as a failed attempt`() = runTest {
        var calls = 0
        try {
            retryGeminiCall(delays) { calls++; throw CancellationException("stop") }
            fail("expected CancellationException")
        } catch (_: CancellationException) {
        }
        assertEquals(1, calls)
    }
}
