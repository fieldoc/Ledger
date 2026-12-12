package com.example.todowallapp.capture.repository

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

class GeminiPromptLocaleTest {

    private lateinit var savedLocale: Locale

    @Before
    fun setUp() {
        savedLocale = Locale.getDefault()
    }

    @After
    fun tearDown() {
        Locale.setDefault(savedLocale)
    }

    @Test
    fun `day plan prompt keeps ASCII digits under an Arabic default locale`() {
        Locale.setDefault(Locale.forLanguageTag("ar"))

        val prompt = createDayPlanGeminiPrompt(
            rawTranscription = "plan my day",
            existingEvents = emptyList(),
            existingTasks = emptyList(),
            targetDate = LocalDate.parse("2026-12-11"),
            currentTime = LocalTime.NOON,
            wakeHour = 7,
            sleepHour = 23
        )

        assertTrue(prompt.systemInstruction.contains("07:00"))
        assertTrue(prompt.systemInstruction.contains("23:00"))
        assertTrue(prompt.systemInstruction.contains("breakfast 07:00–09:00"))
        assertFalse("no Arabic-Indic digits", prompt.systemInstruction.any { it in '\u0660'..'\u0669' })
    }

    @Test
    fun `morning person rule uses ASCII digits under an Arabic default locale`() {
        Locale.setDefault(Locale.forLanguageTag("ar"))

        val prompt = GeminiCaptureRepository().buildDayPlanGeminiPrompt(
            rawTranscription = "plan my day",
            existingEvents = emptyList(),
            existingTasks = emptyList(),
            targetDate = LocalDate.parse("2026-12-11"),
            currentTime = LocalTime.NOON,
            energyProfile = com.example.todowallapp.data.model.EnergyProfile.MORNING_PERSON
        )

        assertTrue(prompt.systemInstruction.contains("peak hours (07:00–12:00)"))
    }
}
