package com.example.todowallapp.capture.repository

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A request that is stuck in a blocking read must stop the moment the caller is cancelled or its
 * time limit runs out, not when the read finally gives up on its own.
 */
class BlockingCancelTest {

    @Test
    fun `a result comes back as normal`() = runBlocking {
        val value = runBlockingCancellable(onCancel = {}) { 42 }
        assertEquals(42, value)
    }

    @Test
    fun `a failure that is not a cancel is passed on unchanged`() = runBlocking {
        try {
            runBlockingCancellable(onCancel = {}) { throw IOException("connection reset") }
            fail("expected the failure")
        } catch (e: IOException) {
            assertEquals("connection reset", e.message)
        }
    }

    @Test
    fun `cancelling ends a blocked call straight away and closes the connection`() = runBlocking {
        val gate = CountDownLatch(1)
        val closed = AtomicBoolean(false)
        val job = launch(Dispatchers.Default) {
            runBlockingCancellable(onCancel = { closed.set(true); gate.countDown() }) {
                gate.await() // stands in for a read that would wait 90 seconds
                throw IOException("socket closed")
            }
        }
        delay(100)

        val started = System.currentTimeMillis()
        job.cancelAndJoin()

        assertTrue("took ${System.currentTimeMillis() - started} ms", System.currentTimeMillis() - started < 2_000)
        assertTrue(closed.get())
        assertTrue(job.isCancelled)
    }

    @Test
    fun `the time limit ends the wait with a timeout, not a network error`() = runBlocking {
        val gate = CountDownLatch(1)
        val started = System.currentTimeMillis()
        try {
            withTimeout(200) {
                runBlockingCancellable(onCancel = { gate.countDown() }) {
                    gate.await()
                    throw IOException("socket closed")
                }
            }
            fail("expected the timeout")
        } catch (e: TimeoutCancellationException) {
            assertTrue(System.currentTimeMillis() - started < 2_000)
        }
    }

    @Test
    fun `a call that finishes is not cancelled`() = runBlocking {
        val closed = AtomicBoolean(false)
        runBlockingCancellable(onCancel = { closed.set(true) }) { "done" }
        assertFalse(closed.get())
    }
}
