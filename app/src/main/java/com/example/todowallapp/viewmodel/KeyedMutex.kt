package com.example.todowallapp.viewmodel

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Runs saves for one key (a task id) one after another, in the order they asked, while saves for
 * different keys still run side by side. This is what makes an Undo clicked while the completion
 * is still saving wait for that save, so the two requests cannot reach Google in the wrong
 * order and leave the task done after Undo.
 *
 * A mutex is kept per key for the life of the object; a key is a task id, so the map stays small.
 */
internal class KeyedMutex {
    private val mutexes = HashMap<String, Mutex>()

    suspend fun <T> withLock(key: String, block: suspend () -> T): T {
        val mutex = synchronized(mutexes) { mutexes.getOrPut(key) { Mutex() } }
        return mutex.withLock { block() }
    }
}
