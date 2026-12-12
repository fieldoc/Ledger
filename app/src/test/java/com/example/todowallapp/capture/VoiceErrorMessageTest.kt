package com.example.todowallapp.capture

import com.example.todowallapp.capture.repository.GeminiError
import org.junit.Assert.assertEquals
import org.junit.Test

/** Pins the user-facing text for each Gemini failure, as listed in docs/claude/voice-pipeline.md. */
class VoiceErrorMessageTest {

    @Test
    fun `overloaded asks the user to wait a minute`() {
        assertEquals(
            "Gemini's busy \u2014 try again in a minute",
            VoiceParsingCoordinator.errorToMessage(GeminiError.Overloaded(429, "rate limited"))
        )
    }

    @Test
    fun `bad api key points at settings`() {
        assertEquals(
            "Gemini API key looks wrong \u2014 check Settings",
            VoiceParsingCoordinator.errorToMessage(GeminiError.BadApiKey("403"))
        )
    }

    @Test
    fun `no network asks to check the wall is online`() {
        assertEquals(
            "No connection \u2014 check the wall is online",
            VoiceParsingCoordinator.errorToMessage(GeminiError.NoNetwork("timeout"))
        )
    }

    @Test
    fun `bad response says Gemini sent something unexpected`() {
        assertEquals(
            "Gemini sent something unexpected \u2014 try again",
            VoiceParsingCoordinator.errorToMessage(GeminiError.BadResponse("not json"))
        )
    }

    @Test
    fun `unknown gemini error and non-gemini errors use the generic message`() {
        val generic = "Couldn't reach Gemini \u2014 try again"
        assertEquals(generic, VoiceParsingCoordinator.errorToMessage(GeminiError.Unknown("boom")))
        assertEquals(generic, VoiceParsingCoordinator.errorToMessage(IllegalStateException("boom")))
    }
}
