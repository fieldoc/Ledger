package com.example.todowallapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import com.example.todowallapp.data.model.ThemeMode
import com.example.todowallapp.ui.components.CollapsibleSection
import com.example.todowallapp.ui.components.ConfirmDialog
import com.example.todowallapp.ui.components.GroupDivider
import com.example.todowallapp.ui.components.Grouped
import com.example.todowallapp.ui.components.ScreenTitle
import com.example.todowallapp.ui.components.SectionHeader
import com.example.todowallapp.ui.components.Segmented
import com.example.todowallapp.ui.components.rememberPhoneTimeFormat
import java.time.LocalTime
import com.example.todowallapp.ui.theme.Spacing
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val PHONE_SYNC_INTERVAL_CHOICES = listOf(1, 2, 5, 10, 15, 30)

private val PHONE_THEME_CHOICES = listOf(
    ThemeMode.AUTO to "Auto",
    ThemeMode.DARK to "Dark",
    ThemeMode.LIGHT to "Light"
)

/**
 * Phone settings as a tab screen: appearance, refresh interval, the Claude key, weather and the
 * device actions. Replaces the old settings bottom sheet; the parameters are the same minus the sheet's own.
 */
@Composable
fun PhoneSettingsScreen(
    themeMode: ThemeMode,
    syncIntervalMinutes: Int,
    claudeKeyPresent: Boolean,
    isValidatingKey: Boolean,
    error: String?,
    weatherLocation: String = "",
    weatherApiKeyPresent: Boolean = false,
    onThemeModeChange: (ThemeMode) -> Unit,
    onSyncIntervalChange: (Int) -> Unit,
    wakeHour: Int = 7,
    sleepHour: Int = 23,
    onDayHoursChange: (wake: Int, sleep: Int) -> Unit = { _, _ -> },
    onSaveClaudeKey: (String) -> Unit,
    onClearClaudeKey: () -> Unit,
    onSaveWeatherLocation: (String) -> Unit = {},
    onSaveWeatherApiKey: (String) -> Unit = {},
    onClearWeatherApiKey: () -> Unit = {},
    onSearchCities: (suspend (String) -> List<String>) = { emptyList() },
    onSwitchMode: () -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier,
    accountEmail: String? = null
) {
    val gutter = Modifier.padding(horizontal = Spacing.gutter)
    val rowPadding = Modifier.padding(horizontal = Spacing.l)

    // Field state lives here, not inside the collapsible sections, so closing a section keeps what was typed.
    var keyInput by remember { mutableStateOf("") }
    var weatherLocationInput by remember(weatherLocation) { mutableStateOf(weatherLocation) }
    var weatherKeyInput by remember { mutableStateOf("") }
    var locationSaved by remember { mutableStateOf(false) }
    var keySaved by remember { mutableStateOf(false) }
    var citySuggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var showSuggestions by remember { mutableStateOf(false) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var confirmSignOut by remember { mutableStateOf(false) }
    val searchScope = rememberCoroutineScope()

    LaunchedEffect(locationSaved) {
        if (locationSaved) {
            delay(2000)
            locationSaved = false
        }
    }
    LaunchedEffect(keySaved) {
        if (keySaved) {
            delay(2000)
            keySaved = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .imePadding()
            .verticalScroll(rememberScrollState())
    ) {
        Column(gutter) { ScreenTitle("Settings") }

        // Appearance
        SectionHeader("Appearance", gutter)
        Grouped {
            Column(
                modifier = Modifier.padding(Spacing.l),
                verticalArrangement = Arrangement.spacedBy(Spacing.s)
            ) {
                Segmented(
                    options = PHONE_THEME_CHOICES.map { it.second },
                    selected = PHONE_THEME_CHOICES.indexOfFirst { it.first == themeMode },
                    onSelect = { onThemeModeChange(PHONE_THEME_CHOICES[it].first) }
                )
                Text(
                    text = "Auto follows the phone's light or dark setting.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Sync
        SectionHeader("Sync", gutter)
        Grouped {
            Column(
                modifier = Modifier.padding(Spacing.l),
                verticalArrangement = Arrangement.spacedBy(Spacing.s)
            ) {
                Text("Refresh every", style = MaterialTheme.typography.bodyLarge)
                Segmented(
                    options = PHONE_SYNC_INTERVAL_CHOICES.map { "$it min" },
                    selected = PHONE_SYNC_INTERVAL_CHOICES.indexOf(syncIntervalMinutes),
                    onSelect = { onSyncIntervalChange(PHONE_SYNC_INTERVAL_CHOICES[it]) }
                )
            }
        }

        // Day planner hours
        SectionHeader("Day planner", gutter)
        Grouped {
            HourRow(
                label = "Day starts at",
                hour = wakeHour,
                onPick = { onDayHoursChange(it, sleepHour) }
            )
            GroupDivider(inset = Spacing.l)
            HourRow(
                label = "Day ends at",
                hour = sleepHour,
                onPick = { onDayHoursChange(wakeHour, it) }
            )
            GroupDivider(inset = Spacing.l)
            Text(
                text = "Plan my day schedules blocks between these hours.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(Spacing.l)
            )
        }

        // Voice and scanning
        SectionHeader("Voice and scanning", gutter)
        Grouped {
            CollapsibleSection(
                title = "Claude API key",
                summary = if (claudeKeyPresent) "Saved" else "Not set",
                modifier = rowPadding
            ) {
                Column(
                    modifier = Modifier.padding(bottom = Spacing.m),
                    verticalArrangement = Arrangement.spacedBy(Spacing.m)
                ) {
                    OutlinedTextField(
                        value = keyInput,
                        onValueChange = { keyInput = it },
                        placeholder = { Text(if (claudeKeyPresent) "Key is active" else "Paste Claude API key") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { onSaveClaudeKey(keyInput) },
                            enabled = !isValidatingKey && keyInput.isNotBlank()
                        ) {
                            Text(if (isValidatingKey) "Checking…" else "Save")
                        }
                        if (claudeKeyPresent) {
                            TextButton(
                                onClick = onClearClaudeKey,
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                            ) {
                                Text("Remove")
                            }
                        }
                    }

                    if (!error.isNullOrBlank()) {
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        // Weather
        SectionHeader("Weather", gutter)
        Grouped {
            Text(
                text = "Add your city and a free OpenWeatherMap key to show the weather. City suggestions work once the key is saved.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(Spacing.l)
            )
            GroupDivider(inset = Spacing.l)

            CollapsibleSection(
                title = "Location",
                summary = weatherLocation.ifBlank { "Not set" },
                modifier = rowPadding
            ) {
                Column(
                    modifier = Modifier.padding(bottom = Spacing.m),
                    verticalArrangement = Arrangement.spacedBy(Spacing.m)
                ) {
                    Box {
                        OutlinedTextField(
                            value = weatherLocationInput,
                            onValueChange = { input ->
                                weatherLocationInput = input
                                locationSaved = false
                                if (weatherApiKeyPresent && input.length >= 2) {
                                    searchJob?.cancel()
                                    searchJob = searchScope.launch {
                                        delay(300) // debounce
                                        val results = onSearchCities(input)
                                        citySuggestions = results
                                        showSuggestions = results.isNotEmpty()
                                    }
                                } else {
                                    citySuggestions = emptyList()
                                    showSuggestions = false
                                }
                            },
                            placeholder = { Text("City, Country (e.g. London, UK)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        DropdownMenu(
                            expanded = showSuggestions && citySuggestions.isNotEmpty(),
                            onDismissRequest = { showSuggestions = false },
                            modifier = Modifier.fillMaxWidth(0.9f)
                        ) {
                            citySuggestions.forEach { suggestion ->
                                DropdownMenuItem(
                                    text = { Text(suggestion, style = MaterialTheme.typography.bodyMedium) },
                                    onClick = {
                                        weatherLocationInput = suggestion
                                        showSuggestions = false
                                        locationSaved = false
                                    }
                                )
                            }
                        }
                    }

                    Button(
                        onClick = {
                            onSaveWeatherLocation(weatherLocationInput)
                            locationSaved = true
                        },
                        enabled = weatherLocationInput.isNotBlank() && !locationSaved
                    ) {
                        Text(if (locationSaved) "Saved" else "Save location")
                    }
                }
            }
            GroupDivider(inset = Spacing.l)

            CollapsibleSection(
                title = "Weather API key",
                summary = if (weatherApiKeyPresent) "Saved" else "Not set",
                modifier = rowPadding
            ) {
                Column(
                    modifier = Modifier.padding(bottom = Spacing.m),
                    verticalArrangement = Arrangement.spacedBy(Spacing.m)
                ) {
                    OutlinedTextField(
                        value = weatherKeyInput,
                        onValueChange = {
                            weatherKeyInput = it
                            keySaved = false
                        },
                        placeholder = { Text(if (weatherApiKeyPresent) "Key is active" else "OpenWeatherMap API key") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Tonal, not filled: the location button above is this group's one filled button.
                        FilledTonalButton(
                            onClick = {
                                onSaveWeatherApiKey(weatherKeyInput)
                                keySaved = true
                            },
                            enabled = weatherKeyInput.isNotBlank() && !keySaved
                        ) {
                            Text(if (keySaved) "Saved" else "Save key")
                        }
                        if (weatherApiKeyPresent) {
                            TextButton(
                                onClick = onClearWeatherApiKey,
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                            ) {
                                Text("Remove")
                            }
                        }
                    }

                    Text(
                        text = "Free key at openweathermap.org/api",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // This device
        SectionHeader("This device", gutter)
        Grouped {
            DeviceRow(
                text = "Switch to wall mode",
                icon = Icons.Outlined.SwapHoriz,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                textColor = MaterialTheme.colorScheme.onSurface,
                onClick = onSwitchMode
            )
            GroupDivider(inset = Spacing.l)
            if (!accountEmail.isNullOrBlank()) {
                Column(Modifier.fillMaxWidth().padding(Spacing.l)) {
                    Text(
                        text = "Signed in as",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(text = accountEmail, style = MaterialTheme.typography.bodyLarge)
                }
                GroupDivider(inset = Spacing.l)
            }
            DeviceRow(
                text = "Sign out",
                icon = Icons.AutoMirrored.Outlined.Logout,
                tint = MaterialTheme.colorScheme.error,
                textColor = MaterialTheme.colorScheme.error,
                onClick = { confirmSignOut = true }
            )
        }

        Spacer(Modifier.height(Spacing.xxl))
    }

    if (confirmSignOut) {
        ConfirmDialog(
            title = "Sign out?",
            text = "You will need to sign in with Google again to see your tasks.",
            confirmLabel = "Sign out",
            destructive = true,
            onConfirm = {
                confirmSignOut = false
                onSignOut()
            },
            onDismiss = { confirmSignOut = false }
        )
    }
}

/** A row with a label and an hour; tapping it opens the 24 hours of the day to pick from. */
@Composable
private fun HourRow(label: String, hour: Int, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val format = rememberPhoneTimeFormat()
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { open = true }
                .padding(Spacing.l),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = label, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = LocalTime.of(hour.coerceIn(0, 23), 0).format(format),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            (0..23).forEach { h ->
                DropdownMenuItem(
                    text = { Text(LocalTime.of(h, 0).format(format), style = MaterialTheme.typography.bodyMedium) },
                    onClick = {
                        open = false
                        onPick(h)
                    }
                )
            }
        }
    }
}

/** One tappable row of the "This device" group. */
@Composable
private fun DeviceRow(
    text: String,
    icon: ImageVector,
    tint: Color,
    textColor: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(Spacing.l),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.l)
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint)
        Text(text = text, style = MaterialTheme.typography.bodyLarge, color = textColor)
    }
}
