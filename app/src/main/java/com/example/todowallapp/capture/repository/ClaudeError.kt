package com.example.todowallapp.capture.repository

/**
 * Categorized errors from a Claude API call. Thrown by [ClaudeApiClient]
 * implementations and surfaced (after the per-call retry loop) by
 * [ClaudeCaptureRepository] callers.
 *
 * Categories:
 * - [Overloaded] (429/500/503/529): server is at capacity, transient 5xx, or
 *   per-minute rate limit hit. Retryable; also triggers the model fallback
 *   in voice paths.
 * - [BadApiKey] (401/403): the supplied API key is missing/invalid/lacks scope.
 *   Not retryable; user must fix in Settings.
 * - [NoNetwork]: connection failed (DNS, TCP, connect/read timeout). Retryable.
 * - [BadResponse] (400/413, non-JSON body, or a reply that stopped early with
 *   `max_tokens` or `refusal`): Claude rejected our request as malformed or
 *   returned something we couldn't use. Retry is unlikely to help.
 * - [Unknown]: any other failure. Retryable in case it's transient.
 */
sealed class ClaudeError(message: String) : Exception(message) {
    class Overloaded(val httpCode: Int, msg: String) : ClaudeError(msg)
    class BadApiKey(msg: String) : ClaudeError(msg)
    class NoNetwork(msg: String) : ClaudeError(msg)
    class BadResponse(msg: String) : ClaudeError(msg)
    class Unknown(msg: String) : ClaudeError(msg)
}
