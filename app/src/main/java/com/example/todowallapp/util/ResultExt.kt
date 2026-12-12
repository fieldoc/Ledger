package com.example.todowallapp.util

import kotlin.coroutines.cancellation.CancellationException

/**
 * Like [runCatching], but for suspend code: a [CancellationException] is rethrown instead of
 * being wrapped in a failed [Result]. Catching it would swallow a coroutine cancel, so the
 * caller would carry on as if nothing had happened.
 *
 * Everything else, [Error]s included, becomes a failed [Result], exactly as [runCatching] did
 * before this helper existed. The Google client libraries can throw an [Error] (for example
 * a linkage or Play Services failure), and the wall kiosk must show that as a sync error
 * rather than let it escape the ViewModel scope and crash the app.
 */
suspend inline fun <T> suspendRunCatching(block: suspend () -> T): Result<T> {
    return try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e)
    }
}
