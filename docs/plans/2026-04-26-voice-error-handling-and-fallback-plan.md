> Status on 15 Dec 2026: built differently, now uses Claude. Historical; see docs/claude/ for how it works now.

# Voice Error Handling & Model Fallback — Implementation Plan

> **For Claude:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Replace the silent literal-task fallback on Gemini parse failure with categorized error messages and a Retry-without-rerecord button, and protect against preview-model 503s with a single fallback to `gemini-2.5-flash`.

**Architecture:** Introduce a sealed `GeminiError` hierarchy thrown by `HttpGeminiApiClient`. Wrap voice parses in `GeminiCaptureRepository` with a fallback chain that retries once on `Overloaded` against `gemini-2.5-flash`. `VoiceParsingCoordinator` stashes the raw transcript and exposes `retryLastParse()`; the UI renders Retry+Dismiss when a transcript is stashed, and Retry re-runs parsing on the same text without re-recording.

**Tech Stack:** Kotlin, Android (compileSdk 35), Jetpack Compose, JUnit 4, kotlinx.coroutines, Gson.

**Reference design:** [`docs/plans/2026-04-26-voice-error-handling-and-fallback-design.md`](2026-04-26-voice-error-handling-and-fallback-design.md)

**Pre-flight:** Run `./gradlew test` once before starting to confirm current green baseline.

---

## Task 1: Sealed `GeminiError` type and HTTP client typed throws

**Files:**
- Create: `app/src/main/java/com/example/todowallapp/capture/repository/GeminiError.kt`
- Modify: `app/src/main/java/com/example/todowallapp/capture/repository/GeminiCaptureRepository.kt:1380-1415`
- Test: `app/src/test/java/com/example/todowallapp/capture/repository/GeminiErrorMappingTest.kt` (new)

### Step 1.1: Write failing test

Create `app/src/test/java/com/example/todowallapp/capture/repository/GeminiErrorMappingTest.kt`:

```kotlin
package com.example.todowallapp.capture.repository

import com.google.gson.JsonObject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class GeminiErrorMappingTest {

    private fun repo(client: GeminiApiClient) = GeminiCaptureRepository(
        apiClient = client,
        imageEncoder = { "x" }
    )

    private fun voiceCall(repo: GeminiCaptureRepository) = runBlocking {
        repo.parseVoiceInputV2(
            apiKey = "k",
            rawText = "hello",
            existingLists = emptyList(),
            existingTasks = emptyList(),
            todayDate = LocalDate.parse("2026-04-26"),
            currentTime = LocalTime.NOON
        )
    }

    @Test
    fun `503 surfaces as GeminiError Overloaded after retries`() {
        val client = object : GeminiApiClient {
            override fun generateContent(apiKey: String, requestBody: JsonObject, config: GeminiRequestConfig): String {
                throw GeminiError.Overloaded(503, "model overloaded")
            }
        }
        val result = voiceCall(repo(client))
        assertTrue(result.isFailure)
        val ex = result.exceptionOrNull()
        assertTrue("expected Overloaded but got $ex", ex is GeminiError.Overloaded)
    }

    @Test
    fun `401 surfaces as GeminiError BadApiKey without retries`() {
        var calls = 0
        val client = object : GeminiApiClient {
            override fun generateContent(apiKey: String, requestBody: JsonObject, config: GeminiRequestConfig): String {
                calls++
                throw GeminiError.BadApiKey("bad key")
            }
        }
        val result = voiceCall(repo(client))
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is GeminiError.BadApiKey)
        assertEquals("BadApiKey must NOT retry", 1, calls)
    }
}
```

### Step 1.2: Run test to verify it fails to compile

Run: `./gradlew :app:compileDebugUnitTestKotlin`
Expected: FAIL with `unresolved reference: GeminiError`.

### Step 1.3: Create `GeminiError.kt`

Create `app/src/main/java/com/example/todowallapp/capture/repository/GeminiError.kt`:

```kotlin
package com.example.todowallapp.capture.repository

/**
 * Categorized errors from a Gemini API call. Thrown by [GeminiApiClient]
 * implementations and surfaced (after the per-call retry loop) by
 * [GeminiCaptureRepository] callers.
 *
 * Categories:
 * - [Overloaded] (429/503): server is at capacity or per-minute rate limit hit.
 *   Retryable; also triggers the model fallback chain in voice paths.
 * - [BadApiKey] (401/403): the supplied API key is missing/invalid/lacks scope.
 *   Not retryable; user must fix in Settings.
 * - [NoNetwork]: connection failed (DNS, TCP, connect/read timeout). Retryable.
 * - [BadResponse] (400/500/non-JSON body): Gemini returned something we couldn't
 *   parse or rejected our request. Retry is unlikely to help.
 * - [Unknown]: any other failure. Retryable in case it's transient.
 */
sealed class GeminiError(message: String) : Exception(message) {
    class Overloaded(val httpCode: Int, msg: String) : GeminiError(msg)
    class BadApiKey(msg: String) : GeminiError(msg)
    class NoNetwork(msg: String) : GeminiError(msg)
    class BadResponse(msg: String) : GeminiError(msg)
    class Unknown(msg: String) : GeminiError(msg)
}
```

### Step 1.4: Update `HttpGeminiApiClient` to throw `GeminiError`

In `GeminiCaptureRepository.kt`:

**a)** Replace the `when (responseCode)` block at lines 1389-1395 with:

```kotlin
when (responseCode) {
    400 -> throw GeminiError.BadResponse("Invalid request to Gemini API: $sanitized")
    401, 403 -> throw GeminiError.BadApiKey("Gemini API key or permission error: $sanitized")
    429, 503 -> throw GeminiError.Overloaded(responseCode, "Gemini rate limit or unavailable ($responseCode): $sanitized")
    500 -> throw GeminiError.BadResponse("Gemini server error ($responseCode): $sanitized")
    else -> throw GeminiError.Unknown("Gemini request failed ($responseCode): $sanitized")
}
```

**b)** Replace the retry loop in `generateContent` (lines 1318-1351) — change the catch block to retry only `Overloaded`, `NoNetwork`, `Unknown`:

```kotlin
override fun generateContent(
    apiKey: String,
    requestBody: JsonObject,
    config: GeminiRequestConfig
): String {
    val retryDelays = listOf(0L, 2000L, 4000L)
    var lastException: GeminiError? = null
    val callStart = System.currentTimeMillis()

    for (attempt in 0..2) {
        if (retryDelays[attempt] > 0) {
            Thread.sleep(retryDelays[attempt])
        }
        val attemptStart = System.currentTimeMillis()
        try {
            val result = doRequest(apiKey, requestBody, config)
            val elapsed = System.currentTimeMillis() - attemptStart
            Log.d(TAG, "Gemini request succeeded on attempt ${attempt + 1}/3 in ${elapsed}ms")
            return result
        } catch (e: GeminiError.BadApiKey) {
            Log.w(TAG, "Gemini request failed (BadApiKey, not retrying): ${e.message}")
            throw e
        } catch (e: GeminiError.BadResponse) {
            Log.w(TAG, "Gemini request failed (BadResponse, not retrying): ${e.message}")
            throw e
        } catch (e: GeminiError) {
            // Overloaded / NoNetwork / Unknown — retryable
            val elapsed = System.currentTimeMillis() - attemptStart
            lastException = e
            Log.w(TAG, "Gemini request attempt ${attempt + 1}/3 failed after ${elapsed}ms (retryable): ${e.message}")
            if (attempt == 2) break
        } catch (e: java.io.IOException) {
            // Network-layer failure that escaped doRequest's wrapping.
            val elapsed = System.currentTimeMillis() - attemptStart
            lastException = GeminiError.NoNetwork("Network failure: ${e.message}")
            Log.w(TAG, "Gemini request attempt ${attempt + 1}/3 failed after ${elapsed}ms (network): ${e.message}")
            if (attempt == 2) break
        }
    }
    val totalElapsed = System.currentTimeMillis() - callStart
    Log.e(TAG, "Gemini request failed after all retries (total ${totalElapsed}ms): ${lastException?.message}")
    throw lastException ?: GeminiError.Unknown("Gemini request failed after retries")
}
```

**c)** Wrap the network call in `doRequest` to translate `IOException` into `GeminiError.NoNetwork` BEFORE it propagates as a non-Gemini exception. Find the `try { ... }` around `URL(endpoint).openConnection()` (lines ~1359-1399). Wrap the entire body of `doRequest` in:

```kotlin
private fun doRequest(
    apiKey: String,
    requestBody: JsonObject,
    config: GeminiRequestConfig
): String = try {
    // ... existing body unchanged ...
} catch (e: java.net.UnknownHostException) {
    throw GeminiError.NoNetwork("No connection: ${e.message}")
} catch (e: java.net.SocketTimeoutException) {
    throw GeminiError.NoNetwork("Connection timed out: ${e.message}")
} catch (e: java.io.IOException) {
    throw GeminiError.NoNetwork("Network error: ${e.message}")
} catch (e: GeminiError) {
    throw e // re-throw typed errors from the response-code mapping
}
```

**d)** Delete the now-unused `private class RetryableGeminiException` (line 1415).

### Step 1.5: Run tests

Run: `./gradlew :app:testDebugUnitTest --tests "*.GeminiErrorMappingTest"`
Expected: PASS, both test cases.

Run: `./gradlew :app:testDebugUnitTest --tests "*.GeminiCaptureRepositoryTest"`
Expected: PASS — existing tests still green (the response-code mapping change is API-equivalent for the happy path).

### Step 1.6: Commit

```bash
git add app/src/main/java/com/example/todowallapp/capture/repository/GeminiError.kt \
        app/src/main/java/com/example/todowallapp/capture/repository/GeminiCaptureRepository.kt \
        app/src/test/java/com/example/todowallapp/capture/repository/GeminiErrorMappingTest.kt
git commit -m "$(cat <<'EOF'
feat(voice): typed GeminiError categories from HTTP client

Replace the private RetryableGeminiException with a public sealed
GeminiError hierarchy: Overloaded (429/503), BadApiKey (401/403),
NoNetwork (IO/timeout), BadResponse (400/500/non-JSON), Unknown.
HttpGeminiApiClient throws the right subtype; retry loop only retries
Overloaded/NoNetwork/Unknown — BadApiKey and BadResponse propagate
immediately. Translates IOException to GeminiError.NoNetwork at the
doRequest boundary so callers see one consistent type.

Co-Authored-By: Claude Opus 4.7 <noreply@anthropic.com>
EOF
)"
```

---

## Task 2: Model fallback chain in `GeminiCaptureRepository`

**Files:**
- Modify: `app/src/main/java/com/example/todowallapp/capture/repository/GeminiCaptureRepository.kt`
- Test: `app/src/test/java/com/example/todowallapp/capture/repository/GeminiFallbackChainTest.kt` (new)

### Step 2.1: Write failing test

Create `app/src/test/java/com/example/todowallapp/capture/repository/GeminiFallbackChainTest.kt`:

```kotlin
package com.example.todowallapp.capture.repository

import com.google.gson.JsonObject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class GeminiFallbackChainTest {

    private val happyResponse = """
        {
          "candidates": [
            {"content": {"parts": [{"text": "{\"intent\":\"ADD\",\"tasks\":[{\"title\":\"hi\",\"dueDate\":null,\"preferredTime\":null,\"targetListId\":null,\"newListName\":null,\"parentTaskId\":null,\"confidence\":1.0,\"duplicateOf\":null}],\"clarification\":null,\"rawTranscript\":\"hi\"}"}]}}
          ]
        }
    """.trimIndent()

    @Test
    fun `Overloaded on primary triggers fallback to gemini-2.5-flash`() = runBlocking {
        val modelsCalled = mutableListOf<String>()
        val client = object : GeminiApiClient {
            override fun generateContent(apiKey: String, requestBody: JsonObject, config: GeminiRequestConfig): String {
                modelsCalled += config.model
                return if (config.model == "gemini-3.1-flash-lite-preview") {
                    throw GeminiError.Overloaded(503, "busy")
                } else {
                    happyResponse
                }
            }
        }
        val repo = GeminiCaptureRepository(apiClient = client, imageEncoder = { "x" })
        val result = repo.parseVoiceInputV2(
            apiKey = "k",
            rawText = "hi",
            existingLists = emptyList(),
            existingTasks = emptyList(),
            todayDate = LocalDate.parse("2026-04-26"),
            currentTime = LocalTime.NOON
        )
        assertTrue("expected success, got ${result.exceptionOrNull()}", result.isSuccess)
        assertEquals(listOf("gemini-3.1-flash-lite-preview", "gemini-2.5-flash"), modelsCalled)
    }

    @Test
    fun `BadApiKey on primary does NOT trigger fallback`() = runBlocking {
        val modelsCalled = mutableListOf<String>()
        val client = object : GeminiApiClient {
            override fun generateContent(apiKey: String, requestBody: JsonObject, config: GeminiRequestConfig): String {
                modelsCalled += config.model
                throw GeminiError.BadApiKey("bad key")
            }
        }
        val repo = GeminiCaptureRepository(apiClient = client, imageEncoder = { "x" })
        val result = repo.parseVoiceInputV2(
            apiKey = "k",
            rawText = "hi",
            existingLists = emptyList(),
            existingTasks = emptyList(),
            todayDate = LocalDate.parse("2026-04-26"),
            currentTime = LocalTime.NOON
        )
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is GeminiError.BadApiKey)
        assertEquals(listOf("gemini-3.1-flash-lite-preview"), modelsCalled)
    }

    @Test
    fun `Overloaded on both primary and fallback surfaces primary error`() = runBlocking {
        val client = object : GeminiApiClient {
            override fun generateContent(apiKey: String, requestBody: JsonObject, config: GeminiRequestConfig): String {
                throw GeminiError.Overloaded(503, "busy on ${config.model}")
            }
        }
        val repo = GeminiCaptureRepository(apiClient = client, imageEncoder = { "x" })
        val result = repo.parseVoiceInputV2(
            apiKey = "k",
            rawText = "hi",
            existingLists = emptyList(),
            existingTasks = emptyList(),
            todayDate = LocalDate.parse("2026-04-26"),
            currentTime = LocalTime.NOON
        )
        assertTrue(result.isFailure)
        val ex = result.exceptionOrNull() as? GeminiError.Overloaded
        assertTrue("expected Overloaded, got $ex", ex != null)
        // The primary's error message should win (more recognizable)
        assertTrue(ex!!.message!!.contains("gemini-3.1-flash-lite-preview"))
    }
}
```

### Step 2.2: Run test to verify it fails

Run: `./gradlew :app:testDebugUnitTest --tests "*.GeminiFallbackChainTest"`
Expected: FAIL — likely `gemini-3.1-flash-lite-preview` is being called twice (current behaviour: per-call retry, no fallback chain).

### Step 2.3: Add model constants and fallback wrapper

In `GeminiCaptureRepository.kt`, find the existing `GeminiRequestConfig` and replace the default model string:

```kotlin
data class GeminiRequestConfig(
    val model: String = MODEL_PRIMARY,
    val connectTimeoutMs: Int = 20_000,
    val readTimeoutMs: Int = 35_000
)
```

Add a `companion object` (or extend the existing one if there is one near the class top) with the model constants:

```kotlin
class GeminiCaptureRepository(
    // ... existing constructor params unchanged ...
) {
    companion object {
        /** Free-tier preview model with most generous limits (15 RPM / 500 RPD). */
        const val MODEL_PRIMARY = "gemini-3.1-flash-lite-preview"
        /** Stable free-tier fallback used when primary returns Overloaded. */
        const val MODEL_FALLBACK = "gemini-2.5-flash"
    }
    // ...
}
```

(Note: there's an existing private `companion object` at line ~109 with `private const val GEMINI_API_BASE`. Add `MODEL_PRIMARY` and `MODEL_FALLBACK` as `const val` (no `private`) into that same companion.)

Also update `GeminiRequestConfig.model` default to reference `GeminiCaptureRepository.MODEL_PRIMARY` — since `GeminiRequestConfig` is at file scope above the class, hoist the constants instead to file-scope private vals declared above `GeminiRequestConfig`:

```kotlin
/** Free-tier preview model with most generous limits (15 RPM / 500 RPD). */
internal const val GEMINI_MODEL_PRIMARY = "gemini-3.1-flash-lite-preview"
/** Stable free-tier fallback used when primary returns Overloaded. */
internal const val GEMINI_MODEL_FALLBACK = "gemini-2.5-flash"

data class GeminiRequestConfig(
    val model: String = GEMINI_MODEL_PRIMARY,
    val connectTimeoutMs: Int = 20_000,
    val readTimeoutMs: Int = 35_000
)
```

Now wrap `parseVoiceInputV2` with the fallback chain. Locate the function (around line 388) and add a private helper `withVoiceModelFallback` then call it. Replace the existing `parseVoiceInputV2` body:

```kotlin
suspend fun parseVoiceInputV2(
    apiKey: String,
    rawText: String,
    existingLists: List<ExistingListRef>,
    existingTasks: List<ExistingTaskRef> = emptyList(),
    todayDate: LocalDate = LocalDate.now(),
    currentTime: LocalTime = LocalTime.now(),
    calendarEvents: List<String> = emptyList(),
    weatherSummary: String? = null,
    wakeHour: Int = 7,
    sleepHour: Int = 23
): Result<ParsedVoiceResponse> = withContext(Dispatchers.IO) {
    runCatching {
        withVoiceModelFallback { config ->
            val prompt = buildVoiceGeminiPrompt(
                rawText = rawText,
                existingLists = existingLists,
                existingTasks = existingTasks,
                todayDate = todayDate,
                currentTime = currentTime,
                calendarEvents = calendarEvents,
                weatherSummary = weatherSummary,
                wakeHour = wakeHour,
                sleepHour = sleepHour
            )
            val requestBody = buildRequestBody(prompt)
            val response = apiClient.generateContent(apiKey, requestBody, config)
            val responseText = extractTextFromGeminiResponse(response)
            parseVoiceResponseJson(responseText, rawText, existingLists, existingTasks)
        }
    }
}
```

Add the helper as a private method on `GeminiCaptureRepository` (place it near the end of the class body, before `companion object`):

```kotlin
/**
 * Run [block] against the primary model. If the primary throws
 * [GeminiError.Overloaded] (after its own retry loop), retry once
 * against the fallback model. All other [GeminiError] subtypes propagate
 * immediately — switching models won't fix bad keys or malformed responses.
 *
 * If the fallback also fails, the PRIMARY error is rethrown — its message
 * mentions the user-visible model and is more recognizable in logs.
 */
private suspend fun <T> withVoiceModelFallback(block: suspend (GeminiRequestConfig) -> T): T {
    val primaryConfig = GeminiRequestConfig(model = GEMINI_MODEL_PRIMARY)
    return try {
        block(primaryConfig)
    } catch (primary: GeminiError.Overloaded) {
        try {
            block(GeminiRequestConfig(model = GEMINI_MODEL_FALLBACK))
        } catch (_: GeminiError) {
            throw primary
        }
    }
}
```

Apply the same wrapper to `parseRescheduleRetry` (around line 426). Replace its `apiClient.generateContent(...)` call site with the wrapper:

```kotlin
suspend fun parseRescheduleRetry(
    // ... existing params unchanged ...
): Result<ParsedVoiceResponse> = withContext(Dispatchers.IO) {
    runCatching {
        withVoiceModelFallback { config ->
            val prompt = buildRescheduleRetryGeminiPrompt(
                // ... existing args ...
            )
            val requestBody = buildRequestBody(prompt)
            val response = apiClient.generateContent(apiKey, requestBody, config)
            val responseText = extractTextFromGeminiResponse(response)
            parseVoiceResponseJson(responseText, originalTranscript, existingLists, existingTasks)
        }
    }
}
```

(Read the existing function at lines 426-460 to map the args correctly — keep the prompt builder, `buildRequestBody`, response extraction unchanged.)

### Step 2.4: Run tests

Run: `./gradlew :app:testDebugUnitTest --tests "*.GeminiFallbackChainTest"`
Expected: PASS — all three test cases.

Run: `./gradlew :app:testDebugUnitTest`
Expected: PASS — full unit test suite green.

### Step 2.5: Commit

```bash
git add app/src/main/java/com/example/todowallapp/capture/repository/GeminiCaptureRepository.kt \
        app/src/test/java/com/example/todowallapp/capture/repository/GeminiFallbackChainTest.kt
git commit -m "$(cat <<'EOF'
feat(voice): fall back to gemini-2.5-flash on Overloaded

Wrap parseVoiceInputV2 and parseRescheduleRetry in a fallback helper
that retries once against gemini-2.5-flash if the primary
gemini-3.1-flash-lite-preview returns Overloaded after its 3-attempt
retry loop. Other GeminiError subtypes (BadApiKey, BadResponse,
NoNetwork, Unknown) propagate immediately — switching models won't
fix them. If the fallback also fails, the primary error is rethrown.

Model identifiers live as internal const vals at file scope so
GeminiRequestConfig can default to MODEL_PRIMARY without a circular
ordering dependency.

Co-Authored-By: Claude Opus 4.7 <noreply@anthropic.com>
EOF
)"
```

---

## Task 3: `VoiceParsingCoordinator` — stash transcript, retry, error mapping

**Files:**
- Modify: `app/src/main/java/com/example/todowallapp/capture/VoiceParsingCoordinator.kt`
- Modify: `app/src/main/java/com/example/todowallapp/voice/VoiceCaptureManager.kt`

### Step 3.1: Add `canRetry` to `VoiceInputState.Error` and `setRetryableError` helper

In `VoiceCaptureManager.kt`, line 37, change:

```kotlin
data class Error(val message: String) : VoiceInputState()
```

to:

```kotlin
data class Error(val message: String, val canRetry: Boolean = false) : VoiceInputState()
```

Add a helper method on `VoiceCaptureManager` (next to `setError` at line 421):

```kotlin
fun setRetryableError(message: String) {
    _state.value = VoiceInputState.Error(message, canRetry = true)
}
```

### Step 3.2: Stash `lastTranscript` and add `retryLastParse`, error mapping

In `VoiceParsingCoordinator.kt`:

Add a private field at the top of the class (near `parseJob`):

```kotlin
private var lastTranscript: String? = null
```

In `handleRawTranscription`, set it at the very top (just after the empty-text guard at line 105):

```kotlin
private fun handleRawTranscription(
    rawText: String,
    scope: CoroutineScope,
    listProvider: () -> List<ExistingListRef>,
    taskProvider: () -> List<ExistingTaskRef>,
    listIdValidator: (String?) -> String?
) {
    val normalizedText = rawText.trim()
    if (normalizedText.isEmpty()) {
        voiceCaptureManager.setError("Didn't catch that")
        return
    }
    lastTranscript = normalizedText  // ← NEW
    // ... rest unchanged through to the parseResult.fold(...) block ...
```

Replace the existing `onFailure` lambda (lines 175-181) with:

```kotlin
onFailure = { error ->
    clearMetadata()
    voiceCaptureManager.setRetryableError(errorToMessage(error))
}
```

On `onSuccess`, clear the transcript:

```kotlin
onSuccess = { response ->
    lastTranscript = null  // ← NEW (clear on successful parse)
    val validatedResponse = response.copy(/* ... */)
    lastResponse = validatedResponse
    voiceCaptureManager.showPreview(validatedResponse)
}
```

Also clear `lastTranscript` in `clearMetadata`:

```kotlin
fun clearMetadata() {
    lastResponse = null
    rescheduleRetryContext = null
    lastTranscript = null  // ← NEW
}
```

Add the `errorToMessage` private function and the `retryLastParse` public function:

```kotlin
private fun errorToMessage(error: Throwable): String = when (error) {
    is com.example.todowallapp.capture.repository.GeminiError.Overloaded ->
        "Gemini's busy — try again in a minute"
    is com.example.todowallapp.capture.repository.GeminiError.BadApiKey ->
        "Gemini API key looks wrong — check Settings"
    is com.example.todowallapp.capture.repository.GeminiError.NoNetwork ->
        "No connection — check the wall is online"
    is com.example.todowallapp.capture.repository.GeminiError.BadResponse ->
        "Gemini sent something unexpected — try again"
    else ->
        "Couldn't reach Gemini — try again"
}

/**
 * Re-run parsing on the last buffered transcript without re-recording.
 * No-op if there's no transcript (e.g. user already cancelled).
 *
 * Caller must supply the current scope/providers/validator since the
 * coordinator doesn't keep them across invocations of `configure()`.
 */
fun retryLastParse(
    scope: CoroutineScope,
    listProvider: () -> List<ExistingListRef>,
    taskProvider: () -> List<ExistingTaskRef> = { emptyList() },
    listIdValidator: (String?) -> String?
) {
    val text = lastTranscript ?: return
    handleRawTranscription(
        rawText = text,
        scope = scope,
        listProvider = listProvider,
        taskProvider = taskProvider,
        listIdValidator = listIdValidator
    )
}
```

(Note: `configure()` already takes these closures and stashes them in the lambda assigned to `rawResultCallback`. To avoid duplicating capture logic, also stash the closures as fields and have both `configure` and `retryLastParse` use them. Refactor `configure`:)

```kotlin
private var captureScope: CoroutineScope? = null
private var captureListProvider: (() -> List<ExistingListRef>)? = null
private var captureTaskProvider: (() -> List<ExistingTaskRef>)? = null
private var captureListIdValidator: ((String?) -> String?)? = null

fun configure(
    scope: CoroutineScope,
    listProvider: () -> List<ExistingListRef>,
    taskProvider: () -> List<ExistingTaskRef> = { emptyList() },
    listIdValidator: (String?) -> String?
) {
    captureScope = scope
    captureListProvider = listProvider
    captureTaskProvider = taskProvider
    captureListIdValidator = listIdValidator
    voiceCaptureManager.rawResultCallback = { rawText ->
        handleRawTranscription(rawText, scope, listProvider, taskProvider, listIdValidator)
    }
}

fun retryLastParse() {
    val scope = captureScope ?: return
    val listProvider = captureListProvider ?: return
    val taskProvider = captureTaskProvider ?: { emptyList() }
    val listIdValidator = captureListIdValidator ?: return
    val text = lastTranscript ?: return
    handleRawTranscription(text, scope, listProvider, taskProvider, listIdValidator)
}
```

Use the no-arg form throughout — the caller (ViewModel) doesn't need to repass closures.

### Step 3.3: Compile and run all tests

Run: `./gradlew :app:compileDebugKotlin`
Expected: BUILD SUCCESSFUL.

Run: `./gradlew :app:testDebugUnitTest`
Expected: PASS — note the `data class` change to `Error` is binary-compatible because `canRetry` has a default value.

### Step 3.4: Commit

```bash
git add app/src/main/java/com/example/todowallapp/capture/VoiceParsingCoordinator.kt \
        app/src/main/java/com/example/todowallapp/voice/VoiceCaptureManager.kt
git commit -m "$(cat <<'EOF'
feat(voice): stash transcript and surface typed error messages

VoiceParsingCoordinator now buffers the last transcript across a parse
failure and exposes retryLastParse() to re-run parsing on the same text.
Error category → user-visible message lives in errorToMessage() and
maps each GeminiError subtype to a short actionable line.

VoiceInputState.Error gains canRetry: Boolean (default false). The new
setRetryableError(msg) helper sets canRetry=true; UI uses the flag to
decide whether to render a Retry control.

Co-Authored-By: Claude Opus 4.7 <noreply@anthropic.com>
EOF
)"
```

---

## Task 4: ViewModel `retryVoiceParse` delegates

**Files:**
- Modify: `app/src/main/java/com/example/todowallapp/viewmodel/TaskWallViewModel.kt`
- Modify: `app/src/main/java/com/example/todowallapp/viewmodel/PhoneCaptureViewModel.kt`

### Step 4.1: Add `retryVoiceParse` to both ViewModels

In `TaskWallViewModel.kt`, near `stopVoiceInput` (around line 875):

```kotlin
fun retryVoiceParse() {
    voiceParsingCoordinator.retryLastParse()
}
```

In `PhoneCaptureViewModel.kt`, near `stopVoiceInput` (around line 304):

```kotlin
fun retryVoiceParse() {
    voiceParsingCoordinator.retryLastParse()
}
```

### Step 4.2: Compile

Run: `./gradlew :app:compileDebugKotlin`
Expected: BUILD SUCCESSFUL.

### Step 4.3: Commit

```bash
git add app/src/main/java/com/example/todowallapp/viewmodel/TaskWallViewModel.kt \
        app/src/main/java/com/example/todowallapp/viewmodel/PhoneCaptureViewModel.kt
git commit -m "$(cat <<'EOF'
feat(voice): retryVoiceParse delegates on both ViewModels

Thin pass-throughs to VoiceParsingCoordinator.retryLastParse() so the
UI can trigger a re-parse of the stashed transcript without
re-recording.

Co-Authored-By: Claude Opus 4.7 <noreply@anthropic.com>
EOF
)"
```

---

## Task 5: Wall UI — Error overlay Retry+Dismiss focus toggle

**Files:**
- Modify: `app/src/main/java/com/example/todowallapp/ui/screens/TaskWallScreen.kt`
- Modify: `app/src/main/java/com/example/todowallapp/ui/screens/CalendarScreen.kt`

### Step 5.1: Add `onRetryVoice` parameter to `TaskWallScreen`

Locate the `TaskWallScreen` composable parameter list (around line 263). After `onStopVoice: () -> Unit = {}`, add:

```kotlin
onRetryVoice: () -> Unit = {},
```

### Step 5.2: Update Error key handler and overlay in `TaskWallScreen`

Locate the existing Error key handler at line 912-917:

```kotlin
if (voiceState is VoiceInputState.Error) {
    if (keyEvent.type == KeyEventType.KeyDown && keyEvent.key in CONFIRM_KEYS) {
        onDismissVoiceError()
    }
    return@onKeyEvent true
}
```

Replace with focus-toggle handling matching the Preview overlay pattern. Just above the line `if (voiceState is VoiceInputState.Preview) {`, add a remembered state hoisted alongside `voicePreviewFocus`:

```kotlin
var voiceErrorFocus by remember { mutableStateOf(0) }  // 0 = Retry, 1 = Dismiss
```

(Search for the existing `voicePreviewFocus` declaration to find the right scope. Add `voiceErrorFocus` next to it.)

Then change the Error key handler to:

```kotlin
if (voiceState is VoiceInputState.Error) {
    if (keyEvent.type == KeyEventType.KeyDown) {
        val errorState = voiceState as VoiceInputState.Error
        when (keyEvent.key) {
            Key.DirectionRight, Key.DirectionDown, Key.DirectionLeft, Key.DirectionUp -> {
                if (errorState.canRetry) {
                    voiceErrorFocus = if (voiceErrorFocus == 0) 1 else 0
                    performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
                }
            }
            Key.Enter, Key.NumPadEnter -> {
                if (errorState.canRetry && voiceErrorFocus == 0) {
                    onRetryVoice()
                } else {
                    onDismissVoiceError()
                }
                performAppHaptic(view, context, AppHapticPattern.CONFIRM)
            }
        }
    }
    return@onKeyEvent true
}
```

Now update the Error overlay rendering. Locate the `is VoiceInputState.Error -> { ... }` branch in the voice overlay `when` (search for `is VoiceInputState.Error` inside the overlay Box around line 1444+). The current implementation likely shows a single message. Replace with:

```kotlin
is VoiceInputState.Error -> {
    Card(
        modifier = Modifier
            .fillMaxWidth(0.7f)
            .padding(32.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surfaceCard),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(24.dp)) {
            Text(
                text = state.message,
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary
            )
            if (state.canRetry) {
                Spacer(modifier = Modifier.height(20.dp))
                // Retry row
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onRetryVoice() },
                    color = if (voiceErrorFocus == 0) colors.accentPrimary.copy(alpha = 0.18f) else Color.Transparent,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "Retry",
                        modifier = Modifier.padding(12.dp),
                        color = if (voiceErrorFocus == 0) colors.accentPrimary else colors.textPrimary,
                        style = MaterialTheme.typography.titleSmall
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                // Dismiss row
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onDismissVoiceError() },
                    color = if (voiceErrorFocus == 1) colors.accentPrimary.copy(alpha = 0.18f) else Color.Transparent,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "Dismiss",
                        modifier = Modifier.padding(12.dp),
                        color = if (voiceErrorFocus == 1) colors.accentPrimary else colors.textSecondary,
                        style = MaterialTheme.typography.titleSmall
                    )
                }
            }
        }
    }
}
```

### Step 5.3: Mirror in `CalendarScreen`

Repeat steps 5.1 and 5.2 in `CalendarScreen.kt`. Param list is around line 187, key handler around line 320, overlay around line 1095.

### Step 5.4: Reset focus when entering Error state

Add a `LaunchedEffect(voiceState)` in both screens (near the existing one around line 847 in TaskWallScreen) to reset focus to 0 when transitioning into Error:

```kotlin
LaunchedEffect(voiceState) {
    if (voiceState is VoiceInputState.Error) {
        voiceErrorFocus = 0
    }
    // ... existing effect body if any unchanged ...
}
```

### Step 5.5: Compile

Run: `./gradlew :app:compileDebugKotlin`
Expected: BUILD SUCCESSFUL.

### Step 5.6: Commit

```bash
git add app/src/main/java/com/example/todowallapp/ui/screens/TaskWallScreen.kt \
        app/src/main/java/com/example/todowallapp/ui/screens/CalendarScreen.kt
git commit -m "$(cat <<'EOF'
feat(voice): wall Error overlay shows Retry + Dismiss when retryable

Renders two stacked rows (Retry / Dismiss) in the Error overlay when
canRetry=true. Encoder rotation toggles focus, click confirms; both
rows are individually tappable for the touch-fallback period.
Non-retryable errors keep the single-line dismiss-on-confirm
behaviour.

Co-Authored-By: Claude Opus 4.7 <noreply@anthropic.com>
EOF
)"
```

---

## Task 6: Phone UI — Retry pill behaviour switch

**Files:**
- Modify: `app/src/main/java/com/example/todowallapp/ui/components/PhoneVoiceBottomSheet.kt`

### Step 6.1: Add `onRetryParse` parameter

Add a parameter to `PhoneVoiceBottomSheet` (around line 43, alongside `onStopListening`):

```kotlin
onRetryParse: () -> Unit = {},
```

### Step 6.2: Switch Retry pill behaviour for retryable errors

Locate the `is VoiceInputState.Error -> { ... }` branch in the action pill `Row` (around line 252). The current behaviour: Retry pill calls `onStartListening`. Update to:

```kotlin
is VoiceInputState.Error -> {
    ActionPill(
        label = "Retry",
        onClick = if (voiceState.canRetry) onRetryParse else onStartListening,
        primary = true,
        modifier = Modifier.weight(1f)
    )
    ActionPill(
        label = "Dismiss",
        onClick = onDismissError,
        modifier = Modifier.weight(0.6f)
    )
}
```

### Step 6.3: Compile

Run: `./gradlew :app:compileDebugKotlin`
Expected: BUILD SUCCESSFUL.

### Step 6.4: Commit

```bash
git add app/src/main/java/com/example/todowallapp/ui/components/PhoneVoiceBottomSheet.kt
git commit -m "$(cat <<'EOF'
feat(voice): phone Retry pill re-parses when transcript is stashed

When VoiceInputState.Error.canRetry is true, the Retry pill calls the
new onRetryParse callback instead of onStartListening, so the user
gets a re-parse of the same transcript rather than a forced
re-recording. Falls back to onStartListening for non-retryable errors.

Co-Authored-By: Claude Opus 4.7 <noreply@anthropic.com>
EOF
)"
```

---

## Task 7: Wire `onRetryVoice` / `onRetryParse` through `MainActivity`

**Files:**
- Modify: `app/src/main/java/com/example/todowallapp/MainActivity.kt`

### Step 7.1: Pass through to wall and calendar screens

Locate `TaskWallScreen(...)` invocations (around lines 493 and 688). Add immediately after `onStopVoice = viewModel::stopVoiceInput,`:

```kotlin
onRetryVoice = viewModel::retryVoiceParse,
```

Locate the `CalendarScreen(...)` invocation (around line 597). Same addition.

### Step 7.2: Pass through to phone bottom sheet

Locate `PhoneVoiceBottomSheet(...)` invocation (around line 873). Add:

```kotlin
onRetryParse = phoneViewModel::retryVoiceParse,
```

### Step 7.3: Compile

Run: `./gradlew :app:compileDebugKotlin`
Expected: BUILD SUCCESSFUL.

### Step 7.4: Commit

```bash
git add app/src/main/java/com/example/todowallapp/MainActivity.kt
git commit -m "$(cat <<'EOF'
feat(voice): wire retry callbacks from MainActivity

Connects TaskWallScreen.onRetryVoice / CalendarScreen.onRetryVoice /
PhoneVoiceBottomSheet.onRetryParse to the corresponding ViewModel
delegates so tapping Retry re-runs parsing on the stashed transcript.

Co-Authored-By: Claude Opus 4.7 <noreply@anthropic.com>
EOF
)"
```

---

## Task 8: Update `voice-pipeline.md`

**Files:**
- Modify: `docs/claude/voice-pipeline.md`

### Step 8.1: Add fallback chain + retry UX sections

Insert after the existing "Pipeline" paragraph:

```markdown
## Model fallback chain

`GeminiCaptureRepository` runs voice parses through `withVoiceModelFallback`:

1. Try the primary `gemini-3.1-flash-lite-preview` (free-tier preview, 15 RPM / 500 RPD on the user's account).
2. If the per-call retry loop exhausts on `GeminiError.Overloaded` (429/503), retry once against the stable `gemini-2.5-flash` (5 RPM / 20 RPD).
3. If the fallback also fails, the **primary** error is rethrown — its message is more recognizable to the user.

Other `GeminiError` subtypes (`BadApiKey`, `BadResponse`, `NoNetwork`, `Unknown`) propagate immediately without trying the fallback — switching models won't fix them.

Model identifiers live as `internal const val` at file scope (`GEMINI_MODEL_PRIMARY`, `GEMINI_MODEL_FALLBACK`) so `GeminiRequestConfig.model` can default to the primary without a circular ordering dependency.

## Error categorization

`HttpGeminiApiClient` throws subclasses of the sealed `GeminiError`:

| Subclass | HTTP / cause | User-facing message |
|---|---|---|
| `Overloaded(httpCode)` | 429, 503 | "Gemini's busy — try again in a minute" |
| `BadApiKey` | 401, 403 | "Gemini API key looks wrong — check Settings" |
| `NoNetwork` | IOException, timeout | "No connection — check the wall is online" |
| `BadResponse` | 400, 500, malformed JSON | "Gemini sent something unexpected — try again" |
| `Unknown` | anything else | "Couldn't reach Gemini — try again" |

The retry loop in `HttpGeminiApiClient.generateContent` retries `Overloaded`, `NoNetwork`, and `Unknown`; `BadApiKey` and `BadResponse` propagate after the first attempt.

`VoiceParsingCoordinator.errorToMessage` maps the typed error to the user-facing string above and calls `voiceCaptureManager.setRetryableError(msg)`, which sets `VoiceInputState.Error(message, canRetry = true)`.

## Retry-without-rerecord

`VoiceParsingCoordinator` stashes `lastTranscript` on entry to `handleRawTranscription` and clears it on success / `clearMetadata`. `retryLastParse()` re-runs the parse against the stashed text. The wall Error overlay renders Retry + Dismiss rows (focus-toggle pattern matching Preview); the phone's Retry pill switches between "retry parse" (when canRetry) and "re-record" (Idle state) at runtime.
```

### Step 8.2: Commit

```bash
git add docs/claude/voice-pipeline.md
git commit -m "$(cat <<'EOF'
docs(voice): document fallback chain, error categories, retry UX

Adds three sections to the voice-pipeline rules file:
- Model fallback chain (primary -> gemini-2.5-flash on Overloaded)
- Error categorization (sealed GeminiError, retry policy, message map)
- Retry-without-rerecord (lastTranscript stash, UI behaviour)

Co-Authored-By: Claude Opus 4.7 <noreply@anthropic.com>
EOF
)"
```

---

## Task 9: Pre-commit / pre-merge verification

### Step 9.1: Run lint and full test suite

Run in parallel:
- `./gradlew lint`
- `./gradlew test`

Expected: both BUILD SUCCESSFUL. Any new warnings should be triaged before continuing.

### Step 9.2: Build and install

```bash
./gradlew assembleDebug
adb -s 0123456789ABCDEF install -r app/build/outputs/apk/debug/app-debug.apk
```

Expected: `Success`.

### Step 9.3: Manual smoke tests on the Lenovo tablet

For each scenario, capture an `adb shell screencap` for the record:

1. **Happy path**: tap voice button → speak "remind me to take out the trash tomorrow" → tap to stop → preview renders normally with parsed task.
2. **Forced 401**: temporarily set a bogus API key in Settings → tap voice button → speak → stop → expect `"Gemini API key looks wrong — check Settings"` with NO Retry button visible. Restore real key after.
3. **Airplane mode**: enable airplane mode → speak → stop → expect `"No connection — check the wall is online"` with Retry visible. Disable airplane mode → tap Retry → success.
4. **Wall focus toggle**: trigger an error with Retry visible → verify left/right arrows toggle the highlight between Retry and Dismiss → Enter on Retry re-runs → Enter on Dismiss closes overlay.
5. **Touch on wall**: verify both Retry and Dismiss rows are tappable (no encoder needed).
6. **Phone Retry**: open phone mode → trigger an error → verify Retry pill re-parses without re-recording (waveform doesn't reappear).

### Step 9.4: Verify with logcat that fallback fires under simulated 503

Hard to simulate locally without intercepting the network. Acceptable to confirm via unit-test green only; real-world fallback will fire next time the preview model 503s.

### Step 9.5: Final merge to main

From the worktree:
```bash
git log --oneline main..HEAD
```
Expect ~7-9 commits. Then in main:
```bash
git merge --ff-only claude/eloquent-chebyshev-4b8b41
```

---

## Rollback notes

If anything misbehaves after merge:
- `git revert` the last 8 commits in reverse order, OR
- `git revert -m 1 <merge-commit>` if a single revert is preferred.
- The fallback model can be disabled by setting `GEMINI_MODEL_FALLBACK = GEMINI_MODEL_PRIMARY` (one-line change) — primary errors will then propagate without the fallback attempt.
