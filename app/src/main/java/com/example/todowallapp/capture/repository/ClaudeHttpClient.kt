package com.example.todowallapp.capture.repository

import android.util.Log
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Pause before each attempt of one Claude call: no wait, then 2 s, then 4 s.
 * The list size is also the number of attempts.
 */
private val CLAUDE_RETRY_DELAYS_MS = listOf(0L, 2000L, 4000L)

/**
 * Maps an HTTP response code from the Claude API to a typed [ClaudeError].
 * Lifted to file scope (and marked `internal`) so the response-code branches
 * are testable without going through a real HTTP call. 429/500/503/529 all route
 * to [ClaudeError.Overloaded] because 5xx and rate-limit responses are
 * usually transient and worth retrying (529 is Anthropic's "overloaded").
 */
internal fun mapResponseCodeToError(responseCode: Int, sanitized: String): ClaudeError = when (responseCode) {
    400, 413 -> ClaudeError.BadResponse("Invalid request to Claude API: $sanitized")
    401, 403 -> ClaudeError.BadApiKey("Claude API key or permission error: $sanitized")
    429, 500, 503, 529 -> ClaudeError.Overloaded(responseCode, "Claude rate limit or unavailable ($responseCode): $sanitized")
    else -> ClaudeError.Unknown("Claude request failed ($responseCode): $sanitized")
}

/** Hides the API key if Claude echoes it back inside an error message. */
internal fun sanitizeErrorMessage(message: String, apiKey: String): String {
    if (apiKey.isBlank()) return message
    return message.replace(apiKey, "***")
}

/**
 * Runs [block] once per entry in [delaysMs], waiting that many milliseconds
 * before the attempt (so the first entry is normally 0), and returns the first
 * success.
 *
 * [ClaudeError.BadApiKey] and [ClaudeError.BadResponse] are rethrown at once,
 * because a second try cannot fix them. [ClaudeError.Overloaded],
 * [ClaudeError.NoNetwork] and [ClaudeError.Unknown] are retried; so is any other
 * exception, which is wrapped as [ClaudeError.Unknown] (or [ClaudeError.NoNetwork]
 * for an [IOException]) so callers see one consistent type. When every attempt
 * fails, the error from the last attempt is thrown.
 *
 * The waits use [delay], so cancelling the caller stops the loop straight away.
 * [CancellationException] is never treated as a failed attempt.
 *
 * [log] receives an [android.util.Log] priority and a message. It does nothing
 * by default so the retry rules can be unit-tested without Android.
 */
internal suspend fun <T> retryClaudeCall(
    delaysMs: List<Long>,
    log: (priority: Int, message: String) -> Unit = { _, _ -> },
    block: suspend () -> T
): T {
    val attempts = delaysMs.size
    var lastError: ClaudeError? = null
    val callStart = System.currentTimeMillis()

    for ((index, delayMs) in delaysMs.withIndex()) {
        val attempt = index + 1
        if (delayMs > 0) {
            delay(delayMs)
        }
        val attemptStart = System.currentTimeMillis()
        try {
            val result = block()
            val elapsed = System.currentTimeMillis() - attemptStart
            log(Log.DEBUG, "Claude request succeeded on attempt $attempt/$attempts in ${elapsed}ms")
            return result
        } catch (e: CancellationException) {
            throw e
        } catch (e: ClaudeError.BadApiKey) {
            log(Log.WARN, "Claude request failed (BadApiKey, not retrying): ${e.message}")
            throw e
        } catch (e: ClaudeError.BadResponse) {
            log(Log.WARN, "Claude request failed (BadResponse, not retrying): ${e.message}")
            throw e
        } catch (e: ClaudeError) {
            // Overloaded / NoNetwork / Unknown — retryable
            val elapsed = System.currentTimeMillis() - attemptStart
            lastError = e
            log(Log.WARN, "Claude request attempt $attempt/$attempts failed after ${elapsed}ms (retryable): ${e.message}")
        } catch (e: IOException) {
            // Network-layer failure that escaped the client's own wrapping.
            val elapsed = System.currentTimeMillis() - attemptStart
            lastError = ClaudeError.NoNetwork("Network failure: ${e.message}")
            log(Log.WARN, "Claude request attempt $attempt/$attempts failed after ${elapsed}ms (network): ${e.message}")
        } catch (e: Exception) {
            // Backstop: any other unexpected throwable (NPE, RuntimeException,
            // JsonIOException, etc.) is wrapped as ClaudeError.Unknown and
            // treated as retryable so callers always see one consistent type.
            val elapsed = System.currentTimeMillis() - attemptStart
            lastError = ClaudeError.Unknown("Unexpected error: ${e.message}")
            log(Log.WARN, "Claude request attempt $attempt/$attempts failed after ${elapsed}ms (unexpected): ${e.message}")
        }
    }
    val totalElapsed = System.currentTimeMillis() - callStart
    log(Log.ERROR, "Claude request failed after all retries (total ${totalElapsed}ms): ${lastError?.message}")
    throw lastError ?: ClaudeError.Unknown("Claude request failed after retries")
}

/**
 * Runs the blocking [block] on `Dispatchers.IO` and returns its result, but stops waiting the
 * moment the caller is cancelled (a user Cancel, or `withTimeout` running out). On cancel it calls
 * [onCancel], which must make the blocked call fail (for a request, closing the connection), so
 * the wait ends at once instead of at the read timeout.
 *
 * Whatever [block] throws once it has been cancelled is turned into a plain
 * [CancellationException], so the cancel is not reported as a network failure.
 */
internal suspend fun <T> runBlockingCancellable(onCancel: () -> Unit, block: () -> T): T = coroutineScope {
    val cancelled = AtomicBoolean(false)
    val work = async(Dispatchers.IO) {
        try {
            block()
        } catch (e: Exception) {
            if (cancelled.get()) throw CancellationException("Cancelled while waiting")
            throw e
        }
    }
    try {
        work.await()
    } catch (e: CancellationException) {
        cancelled.set(true)
        onCancel()
        throw e
    }
}

/**
 * Plain `HttpURLConnection` client for the Claude Messages endpoint,
 * with up to three attempts per call (see [retryClaudeCall]).
 *
 * The request itself is a blocking call run through [runBlockingCancellable], so cancelling the
 * caller (a Cancel, or a timeout) closes the connection and ends the wait at once, as well as
 * stopping the retry waits.
 * The key travels only in the `x-api-key` header, and redirects are never followed,
 * so the key cannot be sent anywhere but the Anthropic address.
 */
internal class HttpClaudeApiClient(
    private val gson: Gson
) : ClaudeApiClient {

    override suspend fun sendMessage(
        apiKey: String,
        requestBody: JsonObject,
        config: ClaudeRequestConfig
    ): String = retryClaudeCall(
        delaysMs = CLAUDE_RETRY_DELAYS_MS,
        log = { priority, message -> Log.println(priority, TAG, message) }
    ) {
        doRequest(apiKey, requestBody, config)
    }

    private suspend fun doRequest(
        apiKey: String,
        requestBody: JsonObject,
        config: ClaudeRequestConfig
    ): String {
        val payload = gson.toJson(requestBody).toByteArray(Charsets.UTF_8)
        val connection = (URL(CLAUDE_API_ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = config.connectTimeoutMs
            readTimeout = config.readTimeoutMs
            instanceFollowRedirects = false
            doOutput = true
            setRequestProperty("content-type", "application/json")
            setRequestProperty("x-api-key", apiKey)
            setRequestProperty("anthropic-version", CLAUDE_API_VERSION)
            setFixedLengthStreamingMode(payload.size)
        }
        return runBlockingCancellable(onCancel = { connection.disconnect() }) {
            blockingRequest(connection, payload, apiKey)
        }
    }

    private fun blockingRequest(connection: HttpURLConnection, payload: ByteArray, apiKey: String): String = try {
        connection.useAndDisconnect {
            outputStream.use { it.write(payload) }

            val responseCode = responseCode
            val body = if (responseCode in 200..299) {
                inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else {
                errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            }

            if (responseCode !in 200..299) {
                val errorMessage = runCatching {
                    val error = JsonParser.parseString(body).asJsonObject.getAsJsonObject("error")
                    val type = error?.get("type")?.asString
                    val message = error?.get("message")?.asString
                    listOfNotNull(type, message).joinToString(": ")
                }.getOrNull().orEmpty().ifBlank { "Unknown error" }

                val sanitized = sanitizeErrorMessage(errorMessage, apiKey)
                throw mapResponseCodeToError(responseCode, sanitized)
            }

            body
        }
    } catch (e: UnknownHostException) {
        throw ClaudeError.NoNetwork("No connection: ${e.message}")
    } catch (e: SocketTimeoutException) {
        throw ClaudeError.NoNetwork("Connection timed out: ${e.message}")
    } catch (e: IOException) {
        throw ClaudeError.NoNetwork("Network error: ${e.message}")
    }

    private inline fun <T> HttpURLConnection.useAndDisconnect(block: HttpURLConnection.() -> T): T {
        return try {
            block()
        } finally {
            disconnect()
        }
    }

    companion object {
        private const val TAG = "ClaudeApiClient"
    }
}
