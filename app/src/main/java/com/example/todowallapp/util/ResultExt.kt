package com.example.todowallapp.util

import kotlin.coroutines.cancellation.CancellationException

/**
 * Like [runCatching], but for suspend code: a [CancellationException] is rethrown instead of
 * being wrapped in a failed [Result]. Catching it would swallow a coroutine cancel, so the
 * caller would carry on as if nothing had happened.
 *
 * Only [Exception] is caught. An [Error] such as an out-of-memory failure still propagates.
 */
suspend inline fun <T> suspendRunCatching(block: suspend () -> T): Result<T> {
    return try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
}
