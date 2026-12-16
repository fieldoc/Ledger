> Status on 15 Dec 2026: built differently, now uses Claude. Historical; see docs/claude/ for how it works now.

# Voice Error Handling & Model Fallback — Design

**Date:** 2026-04-26
**Status:** Approved, ready for implementation plan
**Author:** Claude (Sonnet) with the user

## Why

Tonight's voice capture session demonstrated two compounding problems:

1. The wall's voice listening had no touch-stop affordance (fixed earlier in this session).
2. After the user tapped to stop, Gemini returned 503 (model overloaded) on all three retries. The fallback path silently turned a day-plan utterance ("20 min cleaning, an hour reading, half an hour designing") into one literal ADD task with the generic message "AI parsing failed — task will be added as-is." The user had no signal whether the failure was transient (worth retrying) or permanent (their fault), and no way to retry parsing without re-recording.

Two follow-ups address the residual issues:

- **A.** Categorise Gemini errors and surface the actual reason to the user.
- **B.** Switch off the unreliable preview model OR add a stable fallback so a single-model 503 doesn't strand the user.

## Investigation findings (April 2026)

- The current model is `gemini-3.1-flash-lite-preview`, a preview/experimental model. There is no stable (non-preview) Gemini 3.1 Flash Lite — preview is the only variant.
- The user's Google AI Studio dashboard shows access to two models on free tier:
  - `gemini-3.1-flash-lite-preview` — 15 RPM / 500 RPD (generous; primary)
  - `gemini-2.5-flash` — 5 RPM / 20 RPD (limited; verified working)
- `gemini-2.5-flash-lite` (stable in the 2.5 family) is documented as available on free tier but is *not* on the user's dashboard. Absence isn't proof of denial — dashboards typically only list models the user has called — but it isn't proof of access either. We chose not to probe.
- Tonight's failure (503 on all three retries) is consistent with preview-tier capacity spikes. Switching off the preview entirely would give up the 500 RPD ceiling. A primary-with-fallback chain preserves the limits while removing the single-point-of-failure.

## Design

### Model chain

| Role | Model | Why |
|---|---|---|
| Primary | `gemini-3.1-flash-lite-preview` | User's most generous limits (15 RPM / 500 RPD) |
| Fallback (Overloaded only) | `gemini-2.5-flash` | Verified working on user's account; stable; thin limits acceptable for emergency-only path |

The fallback fires only after the primary's per-call retry loop (3 attempts with 0/2/4 s backoff) has exhausted on `Overloaded`. Other error categories never trigger the fallback — switching models won't fix a bad API key or a malformed response.

### Sealed error type

New file: `app/src/main/java/com/example/todowallapp/capture/repository/GeminiError.kt`

```kotlin
sealed class GeminiError(message: String) : Exception(message) {
    /** 429/503 — server overloaded or per-minute rate limit. Retryable. */
    class Overloaded(val httpCode: Int, msg: String) : GeminiError(msg)
    /** 401/403 — bad/expired API key. User must fix in Settings. */
    class BadApiKey(msg: String) : GeminiError(msg)
    /** Network failure (no internet, DNS, connect/read timeout). Retryable. */
    class NoNetwork(msg: String) : GeminiError(msg)
    /** 500/400 or malformed JSON. Retry probably won't help. */
    class BadResponse(msg: String) : GeminiError(msg)
    /** Anything else. Retryable in case it's transient. */
    class Unknown(msg: String) : GeminiError(msg)
}
```

`HttpGeminiApiClient.doRequest` throws the correct subtype directly. The retry loop in `generateContent` retries `Overloaded`, `NoNetwork`, and `Unknown`; `BadApiKey` and `BadResponse` propagate immediately (no point retrying). The existing private `RetryableGeminiException` is removed.

### Error → message mapping

Centralized in `VoiceParsingCoordinator`:

| Error | User-facing message |
|---|---|
| `Overloaded` | "Gemini's busy — try again in a minute" |
| `BadApiKey` | "Gemini API key looks wrong — check Settings" |
| `NoNetwork` | "No connection — check the wall is online" |
| `BadResponse` | "Gemini sent something unexpected — try again" |
| `Unknown` | "Couldn't reach Gemini — try again" |

### Retry-without-rerecord

`VoiceParsingCoordinator` gains:
- `lastTranscript: String?` — set at top of `handleRawTranscription`, cleared on success or explicit user cancel.
- `fun retryLastParse()` — re-runs `handleRawTranscription` with the stashed text. No-op if `lastTranscript` is null.

`VoiceInputState.Error` gains a `canRetry: Boolean` field, set true whenever a transcript is stashed. UI checks the flag to decide which controls to render.

`VoiceCaptureManager` exposes a `setRetryableError(message)` helper that sets state to `Error(message, canRetry = true)`.

### Data flow on failure

```
SpeechRecognizer onResults
  → rawResultCallback (sets lastTranscript)
  → handleRawTranscription
  → parseVoiceInputV2 (primary model)
  → HttpGeminiApiClient.generateContent (3-attempt retry loop)
    └─ throws GeminiError.Overloaded
  → fallback wrapper
  → parseVoiceInputV2 (fallback model gemini-2.5-flash, 3-attempt retry loop)
    └─ throws GeminiError.Overloaded
  → onFailure: errorToMessage(error)
  → voiceCaptureManager.setRetryableError("Gemini's busy — try again in a minute")
  → UI shows Error overlay with Retry + Dismiss

User taps Retry
  → viewModel.retryVoiceParse()
  → coordinator.retryLastParse()
  → handleRawTranscription(lastTranscript) — same flow, no re-recording
```

### UI

**Wall (`TaskWallScreen` + `CalendarScreen`):**
The existing Error overlay shows a single message and dismisses on Enter. New behaviour: when `canRetry`, render two stacked rows ("Retry" / "Dismiss") with the same focus-toggle pattern the Preview overlay already uses (left/right rotate cycles, Enter confirms, Back dismisses). For the touch-fallback period, both rows are individually tappable.

**Phone (`PhoneVoiceBottomSheet`):**
The Error branch already has a Retry pill that today calls `onStartListening` (re-records). Switch behaviour: when `canRetry`, the pill calls `onRetryVoice`; otherwise it falls back to `onStartListening`. Wording stays "Retry".

### File inventory

| File | Change |
|---|---|
| `capture/repository/GeminiError.kt` | NEW — sealed type |
| `capture/repository/GeminiCaptureRepository.kt` | Throw typed errors from HTTP client; add fallback-chain wrapper for `parseVoiceInputV2` and `parseRescheduleRetry`; declare model constants (PRIMARY, FALLBACK) |
| `capture/VoiceParsingCoordinator.kt` | Stash `lastTranscript`; add `retryLastParse()`; add `errorToMessage(error)` mapping; route to `setRetryableError` |
| `voice/VoiceCaptureManager.kt` | `Error.canRetry` field; `setRetryableError(msg)` helper |
| `viewmodel/TaskWallViewModel.kt` | `retryVoiceParse()` delegate |
| `viewmodel/PhoneCaptureViewModel.kt` | `retryVoiceParse()` delegate |
| `ui/screens/TaskWallScreen.kt` | Error overlay: focus-toggle Retry+Dismiss when `canRetry` |
| `ui/screens/CalendarScreen.kt` | Same |
| `ui/components/PhoneVoiceBottomSheet.kt` | Retry pill behaviour switch |
| `MainActivity.kt` | Pass `onRetryVoice` through to wall + calendar screens |
| `docs/claude/voice-pipeline.md` | Document fallback chain + retry UX |

### Testing

- **Unit (`GeminiCaptureRepositoryTest`):** fake `GeminiApiClient` that throws on first call, succeeds on second → verify fallback model invoked. Throws `BadApiKey` → verify NO fallback, error propagates.
- **Manual on real device (Lenovo YT3-850F):**
  - Happy path with primary working → preview renders normally.
  - Force 401 by corrupting API key → BadApiKey message, no Retry button (or Retry visible but tapping yields same error — acceptable).
  - Airplane mode → NoNetwork message, Retry available; cancel airplane mode and tap Retry → success.
  - 503 simulated by rapid hammering → fallback fires; eventually Retry success.
  - Wall focus-toggle Retry/Dismiss: rotate selects, Enter confirms, both rows tappable.

### Out of scope (YAGNI)

- Per-error-type icon. One message line is enough.
- Exponential backoff between primary and fallback — single attempt on each is sufficient.
- Telemetry on which model served the request — can add later.
- "Use raw transcript anyway" secondary button — user explicitly doesn't want junk tasks.
- Probing `gemini-2.5-flash-lite` to see if user has access — chose verified-working `gemini-2.5-flash` instead.

## Open questions

None — design is approved.
