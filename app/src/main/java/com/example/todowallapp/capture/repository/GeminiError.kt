package com.example.todowallapp.capture.repository

/**
 * Categorized errors from a Gemini API call. Thrown by [GeminiApiClient]
 * implementations and surfaced (after the per-call retry loop) by
 * [GeminiCaptureRepository] callers.
 *
 * Categories:
 * - [Overloaded] (429/500/503): server is at capacity, transient 5xx, or
 *   per-minute rate limit hit. Retryable; also triggers the model fallback
 *   chain in voice paths.
 * - [BadApiKey] (401/403): the supplied API key is missing/invalid/lacks scope.
 *   Not retryable; user must fix in Settings.
 * - [NoNetwork]: connection failed (DNS, TCP, connect/read timeout). Retryable.
 * - [BadResponse] (400/non-JSON body): Gemini rejected our request as malformed
 *   or returned something we couldn't parse. Retry is unlikely to help.
 * - [Unknown]: any other failure. Retryable in case it's transient.
 */
sealed class GeminiError(message: String) : Exception(message) {
    class Overloaded(val httpCode: Int, msg: String) : GeminiError(msg)
    class BadApiKey(msg: String) : GeminiError(msg)
    class NoNetwork(msg: String) : GeminiError(msg)
    class BadResponse(msg: String) : GeminiError(msg)
    class Unknown(msg: String) : GeminiError(msg)
}
