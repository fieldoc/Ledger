package com.example.todowallapp.data.repository

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import com.example.todowallapp.data.model.CalendarViewMode
import com.example.todowallapp.data.model.EnergyProfile
import com.example.todowallapp.data.model.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class WallSettingsMappingTest {

    @Test
    fun `empty preferences give the defaults the wall has always used`() {
        val settings = emptyPreferences().toWallSettings()

        assertEquals(23, settings.sleepStartHour)
        assertEquals(7, settings.sleepEndHour)
        assertEquals(5, settings.syncIntervalMinutes)
        assertEquals(ThemeMode.AUTO, settings.themeMode)
        assertEquals(8, settings.lightStartHour)
        assertEquals(19, settings.lightEndHour)
        assertEquals(false, settings.groundingEnabled)
        assertEquals(EnergyProfile.BALANCED, settings.energyProfile)
        assertNull(settings.selectedCalendarDate)
    }

    @Test
    fun `wall photos are on until the owner turns them off`() {
        assertEquals(true, emptyPreferences().toWallSettings().wallPhotosEnabled)
        val off: Preferences = mutablePreferencesOf(WallSettingsKeys.wallPhotosEnabled to false)
        assertEquals(false, off.toWallSettings().wallPhotosEnabled)
    }

    @Test
    fun `plan day hint counts as unseen when nothing is stored`() {
        // The ViewModel's own flow starts at true until this value loads; the stored default is false.
        assertEquals(false, emptyPreferences().toWallSettings().hasSeenPlanDayHint)
    }

    @Test
    fun `stored values are read back`() {
        val prefs: Preferences = mutablePreferencesOf(
            WallSettingsKeys.sleepStartHour to 22,
            WallSettingsKeys.sleepEndHour to 6,
            WallSettingsKeys.syncIntervalMinutes to 15,
            WallSettingsKeys.themeMode to "DARK",
            WallSettingsKeys.lightStartHour to 9,
            WallSettingsKeys.lightEndHour to 17,
            WallSettingsKeys.hasSeenPlanDayHint to true,
            WallSettingsKeys.groundingEnabled to true,
            WallSettingsKeys.energyProfile to "NIGHT_OWL",
            WallSettingsKeys.selectedCalendarDate to "2026-03-29"
        )

        val settings = prefs.toWallSettings()

        assertEquals(22, settings.sleepStartHour)
        assertEquals(6, settings.sleepEndHour)
        assertEquals(15, settings.syncIntervalMinutes)
        assertEquals(ThemeMode.DARK, settings.themeMode)
        assertEquals(9, settings.lightStartHour)
        assertEquals(17, settings.lightEndHour)
        assertEquals(true, settings.hasSeenPlanDayHint)
        assertEquals(true, settings.groundingEnabled)
        assertEquals(EnergyProfile.NIGHT_OWL, settings.energyProfile)
        assertEquals(LocalDate.of(2026, 3, 29), settings.selectedCalendarDate)
    }

    @Test
    fun `unknown enum names and a bad date fall back to the defaults`() {
        val prefs: Preferences = mutablePreferencesOf(
            WallSettingsKeys.themeMode to "SEPIA",
            WallSettingsKeys.energyProfile to "NAP_TIME",
            WallSettingsKeys.selectedCalendarDate to "not-a-date"
        )

        val settings = prefs.toWallSettings()

        assertEquals(ThemeMode.AUTO, settings.themeMode)
        assertEquals(EnergyProfile.BALANCED, settings.energyProfile)
        assertNull(settings.selectedCalendarDate)
    }

    @Test
    fun `key names match what is already stored on devices`() {
        assertEquals("selected_task_list_id", WallSettingsKeys.selectedTaskListId.name)
        assertEquals("sleep_start_hour", WallSettingsKeys.sleepStartHour.name)
        assertEquals("sleep_end_hour", WallSettingsKeys.sleepEndHour.name)
        assertEquals("sync_interval_minutes", WallSettingsKeys.syncIntervalMinutes.name)
        assertEquals("selected_calendar_date", WallSettingsKeys.selectedCalendarDate.name)
        assertEquals("theme_mode", WallSettingsKeys.themeMode.name)
        assertEquals("light_start_hour", WallSettingsKeys.lightStartHour.name)
        assertEquals("light_end_hour", WallSettingsKeys.lightEndHour.name)
        assertEquals("has_seen_plan_day_hint", WallSettingsKeys.hasSeenPlanDayHint.name)
        assertEquals("gemini_grounding_enabled", WallSettingsKeys.groundingEnabled.name)
        assertEquals("energy_profile", WallSettingsKeys.energyProfile.name)
    }

    @Test
    fun `calendar view starts as month when nothing is stored`() {
        assertEquals(CalendarViewMode.MONTH, emptyPreferences().toWallSettings().calendarViewMode)
    }

    @Test
    fun `stored calendar view is read back`() {
        val prefs: Preferences = mutablePreferencesOf(WallSettingsKeys.calendarViewMode to "WEEK")

        assertEquals(CalendarViewMode.WEEK, prefs.toWallSettings().calendarViewMode)
    }

    @Test
    fun `unknown stored calendar view falls back to month`() {
        val prefs: Preferences = mutablePreferencesOf(WallSettingsKeys.calendarViewMode to "AGENDA")

        assertEquals(CalendarViewMode.MONTH, prefs.toWallSettings().calendarViewMode)
    }

    @Test
    fun `calendar view key name is fixed`() {
        assertEquals("calendar_view_mode", WallSettingsKeys.calendarViewMode.name)
    }
}
