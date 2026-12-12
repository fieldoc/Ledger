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
class ClaudeRetryTest {

    private val delays = listOf(0L, 2000L, 4000L)

    @Test
    fun `Overloaded is retried once per delay then rethrown`() = runTest {
        var calls = 0
        val thrown = mutableListOf<ClaudeError.Overloaded>()

        try {
            retryClaudeCall(delays) {
                calls++
                throw ClaudeError.Overloaded(503, "busy $calls").also { thrown += it }
            }
            fail("expected Overloaded")
        } catch (e: ClaudeError.Overloaded) {
            assertSame("the last attempt's error is rethrown as is", thrown.last(), e)
        }

        assertEquals(delays.size, calls)
    }

    @Test
    fun `NoNetwork and Unknown are retried`() = runTest {
        var noNetworkCalls = 0
        var unknownCalls = 0

        val offline = runCatching { retryClaudeCall(delays) { noNetworkCalls++; throw ClaudeError.NoNetwork("offline") } }
        val odd = runCatching { retryClaudeCall(delays) { unknownCalls++; throw ClaudeError.Unknown("odd") } }

        assertTrue(offline.exceptionOrNull() is ClaudeError.NoNetwork)
        assertTrue(odd.exceptionOrNull() is ClaudeError.Unknown)

        assertEquals(delays.size, noNetworkCalls)
        assertEquals(delays.size, unknownCalls)
    }

    @Test
    fun `BadApiKey and BadResponse are not retried and keep their identity`() = runTest {
        val badKey = ClaudeError.BadApiKey("bad key")
        var keyCalls = 0
        try {
            retryClaudeCall(delays) { keyCalls++; throw badKey }
            fail("expected BadApiKey")
        } catch (e: ClaudeError.BadApiKey) {
            assertSame(badKey, e)
        }
        assertEquals(1, keyCalls)

        val badResponse = ClaudeError.BadResponse("malformed")
        var responseCalls = 0
        try {
            retryClaudeCall(delays) { responseCalls++; throw badResponse }
            fail("expected BadResponse")
        } catch (e: ClaudeError.BadResponse) {
            assertSame(badResponse, e)
        }
        assertEquals(1, responseCalls)
    }

    @Test
    fun `a later success is returned and stops the loop`() = runTest {
        var calls = 0
        val result = retryClaudeCall(delays) {
            calls++
            if (calls < 3) throw ClaudeError.Overloaded(429, "slow down")
            "ok"
        }
        assertEquals("ok", result)
        assertEquals(3, calls)
    }

    @Test
    fun `IOException becomes NoNetwork and other exceptions become Unknown`() = runTest {
        val io = runCatching { retryClaudeCall(delays) { throw IOException("reset") } }.exceptionOrNull()
        assertTrue("got $io", io is ClaudeError.NoNetwork)

        val other = runCatching { retryClaudeCall(delays) { throw IllegalStateException("boom") } }.exceptionOrNull()
        assertTrue("got $other", other is ClaudeError.Unknown)
    }

    @Test
    fun `waits use the given delays`() = runTest {
        var calls = 0
        val job = launch {
            try {
                retryClaudeCall(delays) { calls++; throw ClaudeError.Overloaded(503, "busy") }
            } catch (_: ClaudeError.Overloaded) {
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
            retryClaudeCall(delays) { calls++; throw ClaudeError.Overloaded(503, "busy") }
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
            retryClaudeCall(delays) { calls++; throw CancellationException("stop") }
            fail("expected CancellationException")
        } catch (_: CancellationException) {
        }
        assertEquals(1, calls)
    }
}
