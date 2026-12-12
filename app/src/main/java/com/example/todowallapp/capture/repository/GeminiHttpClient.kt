package com.example.todowallapp.capture.repository

import android.util.Log
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.IOException
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

private const val GEMINI_API_BASE =
    "https://generativelanguage.googleapis.com/v1beta/models"

/**
 * Pause before each attempt of one Gemini call: no wait, then 2 s, then 4 s.
 * The list size is also the number of attempts.
 */
private val GEMINI_RETRY_DELAYS_MS = listOf(0L, 2000L, 4000L)

/**
 * Maps an HTTP response code from the Gemini API to a typed [GeminiError].
 * Lifted to file scope (and marked `internal`) so the response-code branches
 * are testable without going through a real HTTP call. 429/500/503 all route
 * to [GeminiError.Overloaded] because 5xx and rate-limit responses are
 * usually transient and worth retrying.
 */
internal fun mapResponseCodeToError(responseCode: Int, sanitized: String): GeminiError = when (responseCode) {
    400 -> GeminiError.BadResponse("Invalid request to Gemini API: $sanitized")
    401, 403 -> GeminiError.BadApiKey("Gemini API key or permission error: $sanitized")
    429, 503, 500 -> GeminiError.Overloaded(responseCode, "Gemini rate limit or unavailable ($responseCode): $sanitized")
    else -> GeminiError.Unknown("Gemini request failed ($responseCode): $sanitized")
}

/** Hides the API key if Gemini echoes it back inside an error message. */
internal fun sanitizeErrorMessage(message: String, apiKey: String): String {
    if (apiKey.isBlank()) return message
    return message.replace(apiKey, "***")
}

/**
 * Runs [block] once per entry in [delaysMs], waiting that many milliseconds
 * before the attempt (so the first entry is normally 0), and returns the first
 * success.
 *
 * [GeminiError.BadApiKey] and [GeminiError.BadResponse] are rethrown at once,
 * because a second try cannot fix them. [GeminiError.Overloaded],
 * [GeminiError.NoNetwork] and [GeminiError.Unknown] are retried; so is any other
 * exception, which is wrapped as [GeminiError.Unknown] (or [GeminiError.NoNetwork]
 * for an [IOException]) so callers see one consistent type. When every attempt
 * fails, the error from the last attempt is thrown.
 *
 * The waits use [delay], so cancelling the caller stops the loop straight away.
 * [CancellationException] is never treated as a failed attempt.
 *
 * [log] receives an [android.util.Log] priority and a message. It does nothing
 * by default so the retry rules can be unit-tested without Android.
 */
internal suspend fun <T> retryGeminiCall(
    delaysMs: List<Long>,
    log: (priority: Int, message: String) -> Unit = { _, _ -> },
    block: suspend () -> T
): T {
    val attempts = delaysMs.size
    var lastError: GeminiError? = null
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
            log(Log.DEBUG, "Gemini request succeeded on attempt $attempt/$attempts in ${elapsed}ms")
            return result
        } catch (e: CancellationException) {
            throw e
        } catch (e: GeminiError.BadApiKey) {
            log(Log.WARN, "Gemini request failed (BadApiKey, not retrying): ${e.message}")
            throw e
        } catch (e: GeminiError.BadResponse) {
            log(Log.WARN, "Gemini request failed (BadResponse, not retrying): ${e.message}")
            throw e
        } catch (e: GeminiError) {
            // Overloaded / NoNetwork / Unknown — retryable
            val elapsed = System.currentTimeMillis() - attemptStart
            lastError = e
            log(Log.WARN, "Gemini request attempt $attempt/$attempts failed after ${elapsed}ms (retryable): ${e.message}")
        } catch (e: IOException) {
            // Network-layer failure that escaped the client's own wrapping.
            val elapsed = System.currentTimeMillis() - attemptStart
            lastError = GeminiError.NoNetwork("Network failure: ${e.message}")
            log(Log.WARN, "Gemini request attempt $attempt/$attempts failed after ${elapsed}ms (network): ${e.message}")
        } catch (e: Exception) {
            // Backstop: any other unexpected throwable (NPE, RuntimeException,
            // JsonIOException, etc.) is wrapped as GeminiError.Unknown and
            // treated as retryable so callers always see one consistent type.
            val elapsed = System.currentTimeMillis() - attemptStart
            lastError = GeminiError.Unknown("Unexpected error: ${e.message}")
            log(Log.WARN, "Gemini request attempt $attempt/$attempts failed after ${elapsed}ms (unexpected): ${e.message}")
        }
    }
    val totalElapsed = System.currentTimeMillis() - callStart
    log(Log.ERROR, "Gemini request failed after all retries (total ${totalElapsed}ms): ${lastError?.message}")
    throw lastError ?: GeminiError.Unknown("Gemini request failed after retries")
}

/**
 * Plain `HttpURLConnection` client for the Gemini `generateContent` endpoint,
 * with up to three attempts per call (see [retryGeminiCall]).
 *
 * The request itself is a blocking call, so callers run it on `Dispatchers.IO`.
 * Cancelling stops the retry waits, but not a request that is already in flight.
 */
internal class HttpGeminiApiClient(
    private val gson: Gson
) : GeminiApiClient {

    override suspend fun generateContent(
        apiKey: String,
        requestBody: JsonObject,
        config: GeminiRequestConfig
    ): String = retryGeminiCall(
        delaysMs = GEMINI_RETRY_DELAYS_MS,
        log = { priority, message -> Log.println(priority, TAG, message) }
    ) {
        doRequest(apiKey, requestBody, config)
    }

    private fun doRequest(
        apiKey: String,
        requestBody: JsonObject,
        config: GeminiRequestConfig
    ): String = try {
        val endpoint = "$GEMINI_API_BASE/${config.model}:generateContent?key=$apiKey"
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = config.connectTimeoutMs
            readTimeout = config.readTimeoutMs
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
        }

        connection.useAndDisconnect {
            OutputStreamWriter(outputStream).use { writer ->
                writer.write(gson.toJson(requestBody))
            }

            val responseCode = responseCode
            val body = if (responseCode in 200..299) {
                inputStream.bufferedReader().use { it.readText() }
            } else {
                errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            }

            if (responseCode !in 200..299) {
                val errorMessage = runCatching {
                    JsonParser.parseString(body).asJsonObject
                        .getAsJsonObject("error")
                        ?.get("message")
                        ?.asString
                }.getOrNull().orEmpty().ifBlank { "Unknown error" }

                val sanitized = sanitizeErrorMessage(errorMessage, apiKey)
                throw mapResponseCodeToError(responseCode, sanitized)
            }

            body
        }
    } catch (e: UnknownHostException) {
        throw GeminiError.NoNetwork("No connection: ${e.message}")
    } catch (e: SocketTimeoutException) {
        throw GeminiError.NoNetwork("Connection timed out: ${e.message}")
    } catch (e: IOException) {
        throw GeminiError.NoNetwork("Network error: ${e.message}")
    }

    private inline fun <T> HttpURLConnection.useAndDisconnect(block: HttpURLConnection.() -> T): T {
        return try {
            block()
        } finally {
            disconnect()
        }
    }

    companion object {
        private const val TAG = "GeminiApiClient"
    }
}
