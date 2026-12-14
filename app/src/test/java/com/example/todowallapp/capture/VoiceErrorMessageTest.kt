package com.example.todowallapp.capture

import com.example.todowallapp.capture.repository.ClaudeError
import org.junit.Assert.assertEquals
import org.junit.Test

/** Pins the user-facing text for each Claude failure, as listed in docs/claude/voice-pipeline.md. */
class VoiceErrorMessageTest {

    @Test
    fun `overloaded asks the user to wait a minute`() {
        assertEquals(
            "Claude's busy \u2014 try again in a minute",
            VoiceParsingCoordinator.errorToMessage(ClaudeError.Overloaded(429, "rate limited"))
        )
    }

    @Test
    fun `bad api key points at settings`() {
        assertEquals(
            "Claude API key looks wrong \u2014 check Settings",
            VoiceParsingCoordinator.errorToMessage(ClaudeError.BadApiKey("403"))
        )
    }

    @Test
    fun `no network asks to check the wall is online`() {
        assertEquals(
            "No connection \u2014 check the wall is online",
            VoiceParsingCoordinator.errorToMessage(ClaudeError.NoNetwork("timeout"))
        )
    }

    @Test
    fun `on the phone no network asks to check your connection, not the wall`() {
        assertEquals(
            "No connection \u2014 check your connection",
            VoiceParsingCoordinator.errorToMessage(ClaudeError.NoNetwork("timeout"), onPhone = true)
        )
    }

    @Test
    fun `bad response says Claude sent something unexpected`() {
        assertEquals(
            "Claude sent something unexpected \u2014 try again",
            VoiceParsingCoordinator.errorToMessage(ClaudeError.BadResponse("not json"))
        )
    }

    @Test
    fun `unknown claude error and non-claude errors use the generic message`() {
        val generic = "Couldn't reach Claude \u2014 try again"
        assertEquals(generic, VoiceParsingCoordinator.errorToMessage(ClaudeError.Unknown("boom")))
        assertEquals(generic, VoiceParsingCoordinator.errorToMessage(IllegalStateException("boom")))
    }
}
