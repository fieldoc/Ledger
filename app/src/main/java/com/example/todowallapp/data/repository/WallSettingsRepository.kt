package com.example.todowallapp.data.repository

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.todowallapp.data.model.CalendarViewMode
import com.example.todowallapp.data.model.EnergyProfile
import com.example.todowallapp.data.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * The wall display's saved settings, with the value each one has before anything is stored.
 *
 * [hasSeenPlanDayHint] is false here (the hint has not been seen yet). The ViewModel starts its
 * own flow at true so the hint stays hidden until the stored value has loaded.
 *
 * [selectedCalendarDate] is null when nothing valid is stored; the caller falls back to today.
 */
data class WallSettings(
    val sleepStartHour: Int = 23,
    val sleepEndHour: Int = 7,
    val syncIntervalMinutes: Int = 5,
    val themeMode: ThemeMode = ThemeMode.AUTO,
    val lightStartHour: Int = 8,
    val lightEndHour: Int = 19,
    val hasSeenPlanDayHint: Boolean = false,
    val groundingEnabled: Boolean = false,
    val energyProfile: EnergyProfile = EnergyProfile.BALANCED,
    val selectedCalendarDate: LocalDate? = null,
    /** The calendar view the user last chose. Read once at start; written only when the user picks one. */
    val calendarViewMode: CalendarViewMode = CalendarViewMode.MONTH,
    /** Whether the quiet daytime screen mixes in the owner's picked photos. On until turned off. */
    val wallPhotosEnabled: Boolean = true
)

/**
 * The preference keys for the wall settings. The strings are what is already on users' devices,
 * so renaming one silently resets that setting.
 */
internal object WallSettingsKeys {
    val selectedTaskListId = stringPreferencesKey("selected_task_list_id")
    val sleepStartHour = intPreferencesKey("sleep_start_hour")
    val sleepEndHour = intPreferencesKey("sleep_end_hour")
    val syncIntervalMinutes = intPreferencesKey("sync_interval_minutes")
    val selectedCalendarDate = stringPreferencesKey("selected_calendar_date")
    val themeMode = stringPreferencesKey("theme_mode")
    val lightStartHour = intPreferencesKey("light_start_hour")
    val lightEndHour = intPreferencesKey("light_end_hour")
    val hasSeenPlanDayHint = booleanPreferencesKey("has_seen_plan_day_hint")
    // Stored name kept from the Gemini days so an existing on/off choice survives the move to Claude.
    val groundingEnabled = booleanPreferencesKey("gemini_grounding_enabled")
    val energyProfile = stringPreferencesKey("energy_profile")
    val calendarViewMode = stringPreferencesKey("calendar_view_mode")
    val wallPhotosEnabled = booleanPreferencesKey("wall_photos_enabled")
}

/**
 * Maps stored preferences to [WallSettings]. A missing key, an unknown enum name or an
 * unparseable date falls back to the default.
 */
internal fun Preferences.toWallSettings(): WallSettings {
    val defaults = WallSettings()
    return WallSettings(
        sleepStartHour = this[WallSettingsKeys.sleepStartHour] ?: defaults.sleepStartHour,
        sleepEndHour = this[WallSettingsKeys.sleepEndHour] ?: defaults.sleepEndHour,
        syncIntervalMinutes = this[WallSettingsKeys.syncIntervalMinutes]
            ?: defaults.syncIntervalMinutes,
        themeMode = this[WallSettingsKeys.themeMode]
            ?.let { saved -> ThemeMode.entries.firstOrNull { it.name == saved } }
            ?: defaults.themeMode,
        lightStartHour = this[WallSettingsKeys.lightStartHour] ?: defaults.lightStartHour,
        lightEndHour = this[WallSettingsKeys.lightEndHour] ?: defaults.lightEndHour,
        hasSeenPlanDayHint = this[WallSettingsKeys.hasSeenPlanDayHint]
            ?: defaults.hasSeenPlanDayHint,
        groundingEnabled = this[WallSettingsKeys.groundingEnabled]
            ?: defaults.groundingEnabled,
        energyProfile = this[WallSettingsKeys.energyProfile]
            ?.let { saved -> EnergyProfile.entries.firstOrNull { it.name == saved } }
            ?: defaults.energyProfile,
        selectedCalendarDate = this[WallSettingsKeys.selectedCalendarDate]?.let(::parseLocalDate),
        calendarViewMode = this[WallSettingsKeys.calendarViewMode]
            ?.let { saved -> CalendarViewMode.entries.firstOrNull { it.name == saved } }
            ?: defaults.calendarViewMode,
        wallPhotosEnabled = this[WallSettingsKeys.wallPhotosEnabled] ?: defaults.wallPhotosEnabled
    )
}

private fun parseLocalDate(rawDate: String): LocalDate? {
    return try {
        LocalDate.parse(rawDate)
    } catch (e: DateTimeParseException) {
        null
    }
}

/**
 * Reads and writes the wall display's settings in the app's shared "settings" DataStore.
 * It uses the existing [dataStore] on purpose: a second DataStore on the same file crashes.
 */
class WallSettingsRepository(private val context: Context) {

    /** Reads every stored setting once. A failed read throws, so the caller can keep its defaults. */
    suspend fun load(): WallSettings = context.dataStore.data.first().toWallSettings()

    /** The task list that was selected last, or null when none was saved. */
    suspend fun selectedTaskListId(): String? {
        return context.dataStore.data
            .map { preferences -> preferences[WallSettingsKeys.selectedTaskListId] }
            .first()
    }

    suspend fun setSelectedTaskListId(taskListId: String) {
        context.dataStore.edit { prefs -> prefs[WallSettingsKeys.selectedTaskListId] = taskListId }
    }

    suspend fun setSelectedCalendarDate(date: LocalDate) {
        context.dataStore.edit { prefs ->
            prefs[WallSettingsKeys.selectedCalendarDate] = date.toString()
        }
    }

    suspend fun setCalendarViewMode(mode: CalendarViewMode) {
        context.dataStore.edit { prefs -> prefs[WallSettingsKeys.calendarViewMode] = mode.name }
    }

    /** Whether picked photos show on the quiet daytime screen. True until the owner turns it off. */
    val wallPhotosEnabledFlow: Flow<Boolean> = context.dataStore.data
        .map { preferences -> preferences.toWallSettings().wallPhotosEnabled }
        .distinctUntilChanged()

    suspend fun setWallPhotosEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs -> prefs[WallSettingsKeys.wallPhotosEnabled] = enabled }
    }

    suspend fun setSleepSchedule(startHour: Int, endHour: Int) {
        context.dataStore.edit { prefs ->
            prefs[WallSettingsKeys.sleepStartHour] = startHour
            prefs[WallSettingsKeys.sleepEndHour] = endHour
        }
    }

    suspend fun setThemeSettings(mode: ThemeMode, lightStartHour: Int, lightEndHour: Int) {
        context.dataStore.edit { prefs ->
            prefs[WallSettingsKeys.themeMode] = mode.name
            prefs[WallSettingsKeys.lightStartHour] = lightStartHour
            prefs[WallSettingsKeys.lightEndHour] = lightEndHour
        }
    }

    suspend fun markPlanDayHintSeen() {
        context.dataStore.edit { prefs -> prefs[WallSettingsKeys.hasSeenPlanDayHint] = true }
    }

    suspend fun setGroundingEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[WallSettingsKeys.groundingEnabled] = enabled
        }
    }

    suspend fun setSyncIntervalMinutes(minutes: Int) {
        context.dataStore.edit { prefs -> prefs[WallSettingsKeys.syncIntervalMinutes] = minutes }
    }

    suspend fun setEnergyProfile(profile: EnergyProfile) {
        context.dataStore.edit { prefs -> prefs[WallSettingsKeys.energyProfile] = profile.name }
    }
}
