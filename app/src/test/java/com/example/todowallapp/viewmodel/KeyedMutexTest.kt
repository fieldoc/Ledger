package com.example.todowallapp.viewmodel

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class KeyedMutexTest {

    @Test
    fun `a second save for the same task waits for the first to finish`() = runTest {
        val locks = KeyedMutex()
        val log = mutableListOf<String>()
        val firstCanFinish = CompletableDeferred<Unit>()

        launch {
            locks.withLock("t1") {
                log += "complete starts"
                firstCanFinish.await()
                log += "complete ends"
            }
        }
        advanceUntilIdle()
        launch {
            locks.withLock("t1") { log += "undo runs" }
        }
        advanceUntilIdle()
        assertEquals(listOf("complete starts"), log)

        firstCanFinish.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf("complete starts", "complete ends", "undo runs"), log)
    }

    @Test
    fun `saves for different tasks do not wait for each other`() = runTest {
        val locks = KeyedMutex()
        val log = mutableListOf<String>()
        val firstCanFinish = CompletableDeferred<Unit>()

        launch {
            locks.withLock("t1") {
                firstCanFinish.await()
                log += "t1"
            }
        }
        advanceUntilIdle()
        launch { locks.withLock("t2") { log += "t2" } }
        advanceUntilIdle()

        assertEquals(listOf("t2"), log)
        firstCanFinish.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("t2", "t1"), log)
    }

    @Test
    fun `the lock is released when a save throws`() = runTest {
        val locks = KeyedMutex()

        runCatching { locks.withLock("t1") { error("boom") } }
        val ran = locks.withLock("t1") { true }

        assertEquals(true, ran)
    }
}
