package com.example.todowallapp.util

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

class ResultExtTest {

    @Test
    fun `returns success with the block's value`() = runTest {
        val result = suspendRunCatching { 42 }

        assertEquals(42, result.getOrNull())
    }

    @Test
    fun `wraps an ordinary exception in a failed result`() = runTest {
        val boom = IOException("boom")

        val result = suspendRunCatching<Int> { throw boom }

        assertSame(boom, result.exceptionOrNull())
    }

    @Test
    fun `rethrows CancellationException instead of wrapping it`() = runTest {
        try {
            suspendRunCatching<Int> { throw CancellationException("cancelled") }
            fail("CancellationException should have propagated")
        } catch (e: CancellationException) {
            assertEquals("cancelled", e.message)
        }
    }

    @Test
    fun `does not catch an Error`() = runTest {
        try {
            suspendRunCatching<Int> { throw OutOfMemoryError("test") }
            fail("Error should have propagated")
        } catch (e: OutOfMemoryError) {
            assertEquals("test", e.message)
        }
    }

    @Test
    fun `cancelling the caller ends it instead of returning a failed result`() = runTest {
        val started = CompletableDeferred<Unit>()
        val job = async(start = CoroutineStart.UNDISPATCHED) {
            suspendRunCatching<Unit> {
                started.complete(Unit)
                awaitCancellation()
            }
        }
        started.await()

        job.cancelAndJoin()

        assertTrue(job.isCancelled)
    }
}
