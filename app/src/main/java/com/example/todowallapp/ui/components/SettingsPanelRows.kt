package com.example.todowallapp.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.todowallapp.ui.theme.LocalWallColors
import com.example.todowallapp.ui.theme.WallAnimations
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Wall-sized building blocks for the settings panel: inset groups, focusable rows, chips,
// buttons and fields. The phone has its own smaller versions in Shared.kt.

private val RowPaddingHorizontal = 20.dp
private val RowPaddingVertical = 14.dp
private val RowMinHeight = 64.dp

/** The inset group colour: one tone up from the panel (warm grey in dark, white in light). */
@Composable
internal fun settingsGroupColor(): Color {
    val colors = LocalWallColors.current
    return if (colors.isDark) MaterialTheme.colorScheme.surfaceContainerHighest else colors.surfaceCard
}

/** A heading above a group, in sentence case. */
@Composable
internal fun SettingsSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = LocalWallColors.current.textSecondary,
        modifier = Modifier.padding(start = 4.dp, top = 24.dp, bottom = 8.dp)
    )
}

/** An inset rounded group; put rows inside with [SettingsGroupDivider] between them. */
@Composable
internal fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(settingsGroupColor()),
        content = content
    )
}

/** The thin line between two rows of a group. */
@Composable
internal fun SettingsGroupDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = RowPaddingHorizontal)
            .height(1.dp)
            .background(MaterialTheme.colorScheme.outlineVariant)
    )
}

/**
 * The shared frame of every row, and the one focus treatment: a faint coral fill plus a
 * 2 dp coral edge when the encoder points at it, so it reads from across the room.
 */
@Composable
internal fun SettingsRowFrame(
    isFocused: Boolean,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = LocalWallColors.current
    val shape = MaterialTheme.shapes.large
    val fillTarget = colors.accentPrimary.copy(alpha = if (colors.isDark) 0.12f else 0.08f)
    val fill by animateColorAsState(
        targetValue = if (isFocused) fillTarget else fillTarget.copy(alpha = 0f),
        animationSpec = tween(durationMillis = WallAnimations.SHORT),
        label = "settingsRowFill"
    )
    val edge by animateColorAsState(
        targetValue = if (isFocused) colors.accentPrimary else colors.accentPrimary.copy(alpha = 0f),
        animationSpec = tween(durationMillis = WallAnimations.SHORT),
        label = "settingsRowEdge"
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = RowMinHeight)
            .clip(shape)
            .background(fill)
            .border(2.dp, edge, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = RowPaddingHorizontal, vertical = RowPaddingVertical),
        verticalArrangement = Arrangement.Center,
        content = content
    )
}

/** Label and optional supporting line. Label in textPrimary unless [labelColor] is given. */
@Composable
internal fun SettingsLabel(
    label: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    labelColor: Color? = null
) {
    val colors = LocalWallColors.current
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color = labelColor ?: colors.textPrimary
        )
        if (description != null) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

/** A one-line row: label and supporting line on the left, [trailing] on the right. */
@Composable
internal fun SettingsRow(
    label: String,
    isFocused: Boolean,
    modifier: Modifier = Modifier,
    description: String? = null,
    labelColor: Color? = null,
    leadingIcon: ImageVector? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {}
) {
    SettingsRowFrame(isFocused = isFocused, modifier = modifier, onClick = onClick) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = labelColor ?: LocalWallColors.current.textPrimary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
            }
            SettingsLabel(
                label = label,
                description = description,
                labelColor = labelColor,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(16.dp))
            trailing()
        }
    }
}

/** The current value of a choice (Auto, 5 min, Balanced): quiet and neutral, never coral. */
@Composable
internal fun SettingsValueChip(text: String) {
    val colors = LocalWallColors.current
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = colors.textPrimary,
        modifier = Modifier
            .clip(MaterialTheme.shapes.small)
            .background(colors.textPrimary.copy(alpha = 0.08f))
            .padding(horizontal = 12.dp, vertical = 6.dp)
    )
}

/** On / Active: a quiet sage chip with a dot. Off / Not set: a muted outlined chip. */
@Composable
internal fun SettingsStatusChip(text: String, isOn: Boolean) {
    val colors = LocalWallColors.current
    val shape = MaterialTheme.shapes.small
    if (isOn) {
        Row(
            modifier = Modifier
                .clip(shape)
                .background(colors.planAccent.copy(alpha = 0.12f))
                .border(1.dp, colors.planAccent, shape)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(colors.planAccent)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = text, style = MaterialTheme.typography.labelLarge, color = colors.planAccent)
        }
    } else {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = colors.textSecondary,
            modifier = Modifier
                .border(1.dp, MaterialTheme.colorScheme.outline, shape)
                .padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

/** A status sentence such as "Key is active", with a sage dot when on. Not an input. */
@Composable
internal fun SettingsStatusLine(text: String, isOn: Boolean = true) {
    val colors = LocalWallColors.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(if (isOn) colors.planAccent else MaterialTheme.colorScheme.outline)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = text, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
    }
}

/** Start and end hours. The hour being adjusted is filled coral, since it holds the encoder. */
@Composable
internal fun SettingsTimeRange(
    startHour: Int,
    endHour: Int,
    editingField: Int?,
    onStartClick: () -> Unit,
    onEndClick: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        SettingsTimeChip(hour = startHour, isEditing = editingField == 0, onClick = onStartClick)
        Text(
            text = " → ",
            style = MaterialTheme.typography.titleMedium,
            color = LocalWallColors.current.textSecondary
        )
        SettingsTimeChip(hour = endHour, isEditing = editingField == 1, onClick = onEndClick)
    }
}

@Composable
private fun SettingsTimeChip(hour: Int, isEditing: Boolean, onClick: () -> Unit) {
    val colors = LocalWallColors.current
    val formatted = String.format(LocalLocale.current.platformLocale, "%d:00", hour)
    Text(
        text = formatted,
        style = MaterialTheme.typography.titleMedium,
        color = if (isEditing) colors.onAccent else colors.textPrimary,
        modifier = Modifier
            .clip(MaterialTheme.shapes.small)
            .background(if (isEditing) colors.accentPrimary else colors.textPrimary.copy(alpha = 0.08f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    )
}

/**
 * The one filled coral button of a group. Disabled: a faint fill with readable secondary text.
 * Confirmation ("Saved"): not clickable, drawn as a quiet sage chip.
 */
@Composable
internal fun SettingsPrimaryButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
    isConfirmation: Boolean = false
) {
    val colors = LocalWallColors.current
    val shape = MaterialTheme.shapes.extraLarge
    val (fillColor, textColor) = when {
        isConfirmation -> colors.planAccent.copy(alpha = if (colors.isDark) 0.20f else 0.16f) to colors.textPrimary
        enabled -> colors.accentPrimary to colors.onAccent
        else -> colors.textPrimary.copy(alpha = 0.06f) to colors.textSecondary
    }
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = textColor,
        modifier = Modifier
            .clip(shape)
            .background(fillColor)
            .then(if (enabled && !isConfirmation) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 20.dp, vertical = 10.dp)
    )
}

/**
 * A plain outlined button with danger-coloured text and a delete icon, for removing a saved key.
 * The icon carries the meaning too, so it does not rest on colour alone.
 */
@Composable
internal fun SettingsRemoveButton(onClick: () -> Unit, text: String = "Remove") {
    val shape = MaterialTheme.shapes.extraLarge
    val danger = LocalWallColors.current.danger
    Row(
        modifier = Modifier
            .clip(shape)
            .border(1.dp, MaterialTheme.colorScheme.outline, shape)
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = 20.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = Icons.Outlined.Delete,
            contentDescription = null,
            tint = danger,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = danger
        )
    }
}

/** A small caption above a field. */
@Composable
internal fun SettingsFieldLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = LocalWallColors.current.textSecondary,
        modifier = Modifier.padding(bottom = 6.dp)
    )
}

/** A single-line outlined field at wall size, scrolled clear of the keyboard when focused. */
@Composable
internal fun SettingsTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String
) {
    val colors = LocalWallColors.current
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = {
            Text(placeholder, color = colors.textSecondary, style = MaterialTheme.typography.bodyLarge)
        },
        singleLine = true,
        modifier = Modifier
            .fillMaxWidth()
            .bringIntoViewOnFocus(),
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.textPrimary),
        shape = MaterialTheme.shapes.medium,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = colors.textPrimary,
            unfocusedTextColor = colors.textPrimary,
            focusedBorderColor = colors.accentPrimary,
            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
            cursorColor = colors.accentPrimary
        )
    )
}

/** Claude key: status, paste field, Save and Remove. Typed by touch; the encoder only focuses it. */
@Composable
internal fun SettingsApiKeyItem(
    isFocused: Boolean,
    keyPresent: Boolean,
    isValidating: Boolean,
    error: String?,
    onSave: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    var keyInput by remember { mutableStateOf("") }

    SettingsRowFrame(isFocused = isFocused, modifier = modifier) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SettingsLabel(
                label = "Claude API key",
                description = "Powers voice capture and day planning",
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(16.dp))
            SettingsStatusChip(text = if (keyPresent) "Active" else "Not set", isOn = keyPresent)
        }

        Spacer(modifier = Modifier.height(14.dp))
        if (keyPresent) {
            SettingsStatusLine(text = "Key is active. Paste a new one to replace it.")
            Spacer(modifier = Modifier.height(10.dp))
        }
        SettingsTextField(
            value = keyInput,
            onValueChange = { keyInput = it },
            placeholder = if (keyPresent) "Paste a new key" else "Paste your Claude API key"
        )

        Spacer(modifier = Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsPrimaryButton(
                text = if (isValidating) "Checking…" else "Save",
                enabled = !isValidating && keyInput.isNotBlank(),
                onClick = { onSave(keyInput) }
            )
            if (keyPresent) {
                SettingsRemoveButton(onClick = onClear)
            }
        }

        if (!error.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = error,
                style = MaterialTheme.typography.bodyMedium,
                color = LocalWallColors.current.danger
            )
        }
    }
}

/** Weather: city with suggestions, and the OpenWeatherMap key. Typed by touch. */
@Composable
internal fun SettingsWeatherItem(
    isFocused: Boolean,
    weatherLocation: String,
    weatherApiKeyPresent: Boolean,
    onSaveLocation: (String) -> Unit,
    onSaveApiKey: (String) -> Unit,
    onClearApiKey: () -> Unit,
    onSearchCities: (suspend (String) -> List<String>),
    scrollState: ScrollState,
    modifier: Modifier = Modifier
) {
    val colors = LocalWallColors.current
    var locationInput by remember(weatherLocation) { mutableStateOf(weatherLocation) }
    var weatherKeyInput by remember { mutableStateOf("") }
    var locationSaved by remember { mutableStateOf(false) }
    var keySaved by remember { mutableStateOf(false) }
    var citySuggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var showSuggestions by remember { mutableStateOf(false) }
    val searchScope = rememberCoroutineScope()
    var searchJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(locationSaved) {
        if (locationSaved) { delay(2000); locationSaved = false }
    }
    LaunchedEffect(keySaved) {
        if (keySaved) { delay(2000); keySaved = false }
    }

    SettingsRowFrame(isFocused = isFocused, modifier = modifier) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SettingsLabel(
                label = "Weather tints",
                description = "Tints the calendar to match the forecast",
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(16.dp))
            val active = weatherApiKeyPresent && weatherLocation.isNotBlank()
            SettingsStatusChip(text = if (active) "Active" else "Not set", isOn = active)
        }

        Spacer(modifier = Modifier.height(14.dp))
        SettingsFieldLabel("City")
        SettingsTextField(
            value = locationInput,
            onValueChange = { input ->
                locationInput = input
                locationSaved = false
                if (weatherApiKeyPresent && input.length >= 2) {
                    searchJob?.cancel()
                    searchJob = searchScope.launch {
                        delay(300)
                        val results = onSearchCities(input)
                        citySuggestions = results
                        showSuggestions = results.isNotEmpty()
                    }
                } else {
                    citySuggestions = emptyList()
                    showSuggestions = false
                }
            },
            placeholder = "City, country (for example Victoria, CA)"
        )

        // Inline city suggestions (no popup, which dismisses the keyboard on API 23)
        AnimatedVisibility(visible = showSuggestions && citySuggestions.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(colors.surfaceElevated)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
            ) {
                citySuggestions.forEachIndexed { index, suggestion ->
                    Text(
                        text = suggestion,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                locationInput = suggestion
                                showSuggestions = false
                                locationSaved = false
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    )
                    if (index < citySuggestions.lastIndex) {
                        SettingsGroupDivider()
                    }
                }
            }
        }

        // Extra space so suggestions can be scrolled above the keyboard
        AnimatedVisibility(visible = showSuggestions && citySuggestions.isNotEmpty()) {
            Spacer(modifier = Modifier.height(280.dp))
        }

        // Auto-scroll after the spacer expands the scrollable area
        LaunchedEffect(showSuggestions, citySuggestions.size) {
            if (showSuggestions && citySuggestions.isNotEmpty()) {
                delay(100) // let AnimatedVisibility expand first
                scrollState.animateScrollTo(scrollState.maxValue)
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        SettingsPrimaryButton(
            text = if (locationSaved) "Saved" else "Save city",
            enabled = locationInput.isNotBlank() &&
                locationInput.trim() != weatherLocation.trim() &&
                !locationSaved,
            isConfirmation = locationSaved,
            onClick = {
                onSaveLocation(locationInput)
                locationSaved = true
            }
        )

        Spacer(modifier = Modifier.height(20.dp))
        SettingsFieldLabel("OpenWeatherMap key")
        if (weatherApiKeyPresent) {
            SettingsStatusLine(text = "Key is active. Paste a new one to replace it.")
            Spacer(modifier = Modifier.height(10.dp))
        }
        SettingsTextField(
            value = weatherKeyInput,
            onValueChange = { weatherKeyInput = it; keySaved = false },
            placeholder = if (weatherApiKeyPresent) "Paste a new key" else "Paste your OpenWeatherMap key"
        )

        Spacer(modifier = Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsPrimaryButton(
                text = if (keySaved) "Saved" else "Save key",
                enabled = weatherKeyInput.isNotBlank() && !keySaved,
                isConfirmation = keySaved,
                onClick = {
                    onSaveApiKey(weatherKeyInput)
                    keySaved = true
                }
            )
            if (weatherApiKeyPresent) {
                SettingsRemoveButton(onClick = onClearApiKey)
            }
        }

        if (!weatherApiKeyPresent) {
            Text(
                text = "Free key at openweathermap.org/api. City suggestions start once the key is saved.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
                modifier = Modifier.padding(top = 10.dp)
            )
        }
    }
}

/**
 * Scrolls the settings column so a focused text field sits above the on-screen keyboard.
 * Wall mode has no imePadding and the window does not resize on Android 6, so the request
 * covers the field plus [extraBelow] of room underneath, which matches the keyboard spacer.
 */
@Composable
private fun Modifier.bringIntoViewOnFocus(extraBelow: Dp = 280.dp): Modifier {
    val requester = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    val extraBelowPx = with(LocalDensity.current) { extraBelow.toPx() }
    var fieldSize by remember { mutableStateOf(IntSize.Zero) }
    return this
        .onSizeChanged { fieldSize = it }
        .bringIntoViewRequester(requester)
        .onFocusEvent { focusState ->
            if (focusState.isFocused) {
                scope.launch {
                    requester.bringIntoView(
                        Rect(0f, 0f, fieldSize.width.toFloat(), fieldSize.height + extraBelowPx)
                    )
                }
            }
        }
}
