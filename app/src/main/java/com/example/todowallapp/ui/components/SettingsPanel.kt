package com.example.todowallapp.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dialog
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.todowallapp.data.model.EnergyProfile
import com.example.todowallapp.data.model.GoogleCalendar
import com.example.todowallapp.data.model.ThemeMode
import com.example.todowallapp.ui.screens.OneShotClickGuard
import com.example.todowallapp.ui.theme.LedgerTheme
import com.example.todowallapp.ui.theme.LocalWallColors
import com.example.todowallapp.util.currentBuildLabel
import kotlinx.coroutines.delay

private val SYNC_INTERVAL_OPTIONS = listOf(1, 2, 5, 10, 15, 30)

/** Rows in the order they appear on screen, which is also the encoder's focus order. */
private enum class SettingsItemType {
    PLAN_DAY,
    THEME_MODE,
    LIGHT_HOURS,
    SLEEP_SCHEDULE,
    SYNC_INTERVAL,
    CALENDAR,
    ENERGY_PROFILE,
    CLAUDE_KEY,
    WEATHER,
    PHOTOS,
    SWITCH_MODE,
    SIGN_OUT,
    CLOSE
}

/**
 * Wall-mode settings, driven by the encoder (rotate, rotate, click) or by touch.
 *
 * Encoder model: rotation always moves focus one row and never changes a value. Click acts on
 * the focused row: it cycles a choice, toggles a switch, runs an action (Switch mode and Sign out
 * ask for a second click), or, on the two hour rows, enters an adjust mode. Only in that adjust
 * mode does rotation change an hour; click moves from start to end and then leaves it, as the
 * design philosophy describes for value rows. The key and weather rows are typed by touch, so
 * click does nothing there. Any encoder input takes focus back from a text field.
 */
@Composable
fun SettingsPanel(
    themeMode: ThemeMode,
    lightStartHour: Int,
    lightEndHour: Int,
    sleepStartHour: Int,
    sleepEndHour: Int,
    syncIntervalMinutes: Int,
    onThemeSettingsChange: (mode: ThemeMode, lightStart: Int, lightEnd: Int) -> Unit,
    onSleepScheduleChange: (startHour: Int, endHour: Int) -> Unit,
    onSyncIntervalChange: (minutes: Int) -> Unit,
    modifier: Modifier = Modifier,
    claudeKeyPresent: Boolean = false,
    isValidatingClaudeKey: Boolean = false,
    claudeKeyError: String? = null,
    onSaveClaudeKey: (String) -> Unit = {},
    onClearClaudeKey: () -> Unit = {},
    weatherLocation: String = "",
    weatherApiKeyPresent: Boolean = false,
    onSaveWeatherLocation: (String) -> Unit = {},
    onSaveWeatherApiKey: (String) -> Unit = {},
    onClearWeatherApiKey: () -> Unit = {},
    onSearchCities: (suspend (String) -> List<String>) = { emptyList() },
    onSwitchMode: () -> Unit,
    onSignOut: () -> Unit,
    onDismiss: () -> Unit,
    onPlanDay: () -> Unit = {},
    hasCalendarScope: Boolean = false,
    energyProfile: EnergyProfile = EnergyProfile.BALANCED,
    onEnergyProfileChange: (EnergyProfile) -> Unit = {},
    /** Every calendar on the account. The Calendar row shows only with two or more writable ones. */
    calendars: List<GoogleCalendar> = emptyList(),
    selectedCalendarId: String? = null,
    onSelectCalendar: (String) -> Unit = {}
) {
    val colors = LocalWallColors.current
    // The daytime photos. Null (previews, tests) leaves the Photos row out.
    val photosModel = LocalWallPhotos.current
    val hasPhotosRow = photosModel != null
    // New events and day plans go to this calendar. Click moves on to the next writable one.
    val writableCalendars = calendars.filter { it.isWritable }
    val hasCalendarRow = hasCalendarScope && writableCalendars.size > 1
    val selectedCalendarTitle = (writableCalendars.firstOrNull { it.id == selectedCalendarId }
        ?: writableCalendars.firstOrNull { it.isPrimary })?.title ?: "Primary"
    val items = remember(themeMode, claudeKeyPresent, hasCalendarScope, hasPhotosRow, hasCalendarRow) {
        buildList {
            if (claudeKeyPresent && hasCalendarScope) add(SettingsItemType.PLAN_DAY)
            add(SettingsItemType.THEME_MODE)
            if (themeMode == ThemeMode.AUTO) add(SettingsItemType.LIGHT_HOURS)
            add(SettingsItemType.SLEEP_SCHEDULE)
            add(SettingsItemType.SYNC_INTERVAL)
            if (hasCalendarRow) add(SettingsItemType.CALENDAR)
            add(SettingsItemType.ENERGY_PROFILE)
            add(SettingsItemType.CLAUDE_KEY)
            add(SettingsItemType.WEATHER)
            if (hasPhotosRow) add(SettingsItemType.PHOTOS)
            add(SettingsItemType.SWITCH_MODE)
            add(SettingsItemType.SIGN_OUT)
            add(SettingsItemType.CLOSE)
        }
    }

    // Focus is held by row, not by index, so a row appearing or disappearing above it
    // (Plan my day, Light hours, Calendar) does not shift the highlight to a neighbour.
    // Settings opens on the first harmless row, never on Plan my day: one stray click there
    // starts a Claude call. Plan my day stays one turn back, at the top.
    var focusedItem by remember {
        mutableStateOf(items.firstOrNull { it != SettingsItemType.PLAN_DAY } ?: items.first())
    }
    val focusedIndex = items.indexOf(focusedItem).coerceAtLeast(0)
    var sleepFieldFocus by remember { mutableIntStateOf(0) }
    var lightHourFieldFocus by remember { mutableIntStateOf(0) }
    var isEditingValue by remember { mutableStateOf(false) }
    var switchModeConfirmPending by remember { mutableStateOf(false) }
    var signOutConfirmPending by remember { mutableStateOf(false) }
    // The Photos page sits over the whole panel while it is open, and takes the dial's keys.
    var showPhotos by remember { mutableStateOf(false) }
    var panelHasKeyFocus by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val scrollState = rememberScrollState()
    // One requester per row so encoder focus can pull the focused row into view.
    val rowRequesters = remember { SettingsItemType.entries.associateWith { BringIntoViewRequester() } }
    fun rowModifier(type: SettingsItemType): Modifier =
        Modifier.bringIntoViewRequester(rowRequesters.getValue(type))

    LaunchedEffect(items) {
        if (focusedItem !in items) {
            // The focused row went away: move to the next row below it, or the last row.
            focusedItem = items.firstOrNull { it.ordinal > focusedItem.ordinal } ?: items.last()
            isEditingValue = false
        }
    }

    LaunchedEffect(focusedItem) {
        if (focusedItem != SettingsItemType.SWITCH_MODE) switchModeConfirmPending = false
        if (focusedItem != SettingsItemType.SIGN_OUT) signOutConfirmPending = false
    }

    // The encoder only moves focus, so scroll the panel to keep the focused row visible.
    LaunchedEffect(focusedItem, items) {
        when {
            // Include the title above the first row.
            focusedIndex <= 0 -> scrollState.animateScrollTo(0)
            // Include the encoder hint below the last row.
            focusedIndex >= items.lastIndex -> scrollState.animateScrollTo(scrollState.maxValue)
            else -> rowRequesters.getValue(focusedItem).bringIntoView()
        }
    }

    LaunchedEffect(switchModeConfirmPending) {
        if (switchModeConfirmPending) {
            delay(3000)
            switchModeConfirmPending = false
        }
    }

    LaunchedEffect(signOutConfirmPending) {
        if (signOutConfirmPending) {
            delay(3000)
            signOutConfirmPending = false
        }
    }

    val focusedItemDescription = when (focusedItem) {
        SettingsItemType.PLAN_DAY -> "Plan my day selected"
        SettingsItemType.THEME_MODE -> "Theme selected"
        SettingsItemType.LIGHT_HOURS -> {
            val activeField = if (lightHourFieldFocus == 0) "start time" else "end time"
            if (isEditingValue) "Light hours selected, editing $activeField" else "Light hours selected"
        }
        SettingsItemType.SLEEP_SCHEDULE -> {
            val activeField = if (sleepFieldFocus == 0) "start time" else "end time"
            if (isEditingValue) "Sleep hours selected, editing $activeField" else "Sleep hours selected"
        }
        SettingsItemType.CALENDAR -> "Calendar selected"
        SettingsItemType.SYNC_INTERVAL -> "Sync interval selected"
        SettingsItemType.ENERGY_PROFILE -> "Energy profile selected"
        SettingsItemType.CLAUDE_KEY -> "Claude API key selected"
        SettingsItemType.WEATHER -> "Weather settings selected"
        SettingsItemType.PHOTOS -> "Photos selected"
        SettingsItemType.SWITCH_MODE -> "Switch mode selected"
        SettingsItemType.SIGN_OUT -> "Sign out selected"
        SettingsItemType.CLOSE -> "Close settings selected"
    }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    // The dial comes back here when the Photos page closes.
    LaunchedEffect(showPhotos) {
        if (!showPhotos) focusRequester.requestFocus()
    }

    fun nextThemeMode(): ThemeMode {
        val modes = ThemeMode.entries
        val currentIndex = modes.indexOf(themeMode).coerceAtLeast(0)
        return modes[(currentIndex + 1) % modes.size]
    }

    fun adjustLightHours(forward: Boolean) {
        val delta = if (forward) 1 else -1
        if (lightHourFieldFocus == 0) {
            onThemeSettingsChange(themeMode, (lightStartHour + delta + 24) % 24, lightEndHour)
        } else {
            onThemeSettingsChange(themeMode, lightStartHour, (lightEndHour + delta + 24) % 24)
        }
    }

    fun adjustSleepSchedule(forward: Boolean) {
        val delta = if (forward) 1 else -1
        if (sleepFieldFocus == 0) {
            onSleepScheduleChange((sleepStartHour + delta + 24) % 24, sleepEndHour)
        } else {
            onSleepScheduleChange(sleepStartHour, (sleepEndHour + delta + 24) % 24)
        }
    }

    // Click cycles forward and wraps from 30 min back to 1 min.
    fun nextSyncInterval() {
        val next = SYNC_INTERVAL_OPTIONS.firstOrNull { it > syncIntervalMinutes } ?: SYNC_INTERVAL_OPTIONS.first()
        onSyncIntervalChange(next)
    }

    // The two rows below ask for a deliberate second click. A fast double press is one gesture,
    // so its second half must not count as that confirmation.
    val confirmGuard = remember { OneShotClickGuard() }

    fun triggerSwitchMode() {
        if (!confirmGuard.accept(System.currentTimeMillis())) return
        if (switchModeConfirmPending) {
            switchModeConfirmPending = false
            onSwitchMode()
        } else {
            switchModeConfirmPending = true
            signOutConfirmPending = false
        }
    }

    fun triggerSignOut() {
        if (!confirmGuard.accept(System.currentTimeMillis())) return
        if (signOutConfirmPending) {
            signOutConfirmPending = false
            onSignOut()
        } else {
            signOutConfirmPending = true
            switchModeConfirmPending = false
        }
    }

    /** Touch or encoder: put the highlight on [type] and leave any adjust mode. */
    fun select(type: SettingsItemType) {
        if (focusedItem != type) {
            isEditingValue = false
            sleepFieldFocus = 0
            lightHourFieldFocus = 0
        }
        focusedItem = type
    }

    fun moveFocus(delta: Int) {
        select(items[(focusedIndex + delta).coerceIn(0, items.lastIndex)])
    }

    /** Click on the focused row. Never called by rotation. */
    fun activate(type: SettingsItemType) {
        when (type) {
            SettingsItemType.PLAN_DAY -> {
                onPlanDay()
                onDismiss()
            }
            SettingsItemType.THEME_MODE -> onThemeSettingsChange(nextThemeMode(), lightStartHour, lightEndHour)
            SettingsItemType.LIGHT_HOURS -> when {
                !isEditingValue -> { lightHourFieldFocus = 0; isEditingValue = true }
                lightHourFieldFocus == 0 -> lightHourFieldFocus = 1
                else -> { lightHourFieldFocus = 0; isEditingValue = false }
            }
            SettingsItemType.SLEEP_SCHEDULE -> when {
                !isEditingValue -> { sleepFieldFocus = 0; isEditingValue = true }
                sleepFieldFocus == 0 -> sleepFieldFocus = 1
                else -> { sleepFieldFocus = 0; isEditingValue = false }
            }
            SettingsItemType.SYNC_INTERVAL -> nextSyncInterval()
            SettingsItemType.CALENDAR -> if (writableCalendars.isNotEmpty()) {
                val current = writableCalendars.indexOfFirst { it.id == selectedCalendarId }
                    .takeIf { it >= 0 }
                    ?: writableCalendars.indexOfFirst { it.isPrimary }.coerceAtLeast(0)
                onSelectCalendar(writableCalendars[(current + 1) % writableCalendars.size].id)
            }
            SettingsItemType.ENERGY_PROFILE -> onEnergyProfileChange(energyProfile.next())
            SettingsItemType.CLAUDE_KEY -> { /* typed by touch: field and buttons */ }
            SettingsItemType.WEATHER -> { /* typed by touch: fields and buttons */ }
            SettingsItemType.PHOTOS -> {
                // The same guard as Switch mode and Sign out: the second half of a double press
                // must not also act on the Photos page that the first one opened.
                if (confirmGuard.accept(System.currentTimeMillis())) showPhotos = true
            }
            SettingsItemType.SWITCH_MODE -> triggerSwitchMode()
            SettingsItemType.SIGN_OUT -> triggerSignOut()
            SettingsItemType.CLOSE -> onDismiss()
        }
    }

    /** Rotation. Moves focus, except inside an hour row's adjust mode. */
    fun rotate(forward: Boolean) {
        val adjusting = isEditingValue &&
            (focusedItem == SettingsItemType.LIGHT_HOURS || focusedItem == SettingsItemType.SLEEP_SCHEDULE)
        when {
            adjusting && focusedItem == SettingsItemType.LIGHT_HOURS -> adjustLightHours(forward)
            adjusting -> adjustSleepSchedule(forward)
            else -> moveFocus(if (forward) 1 else -1)
        }
    }

    // If a text field holds focus (after a touch), the encoder takes it back and the keyboard closes.
    fun reclaimKeyFocus() {
        if (!panelHasKeyFocus) {
            focusRequester.requestFocus()
            keyboard?.hide()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.surfaceBlack.copy(alpha = 0.9f))
            .focusRequester(focusRequester)
            .onFocusChanged { panelHasKeyFocus = it.isFocused }
            .focusable()
            // Preview, so the encoder still works while a text field (a child) has focus.
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionUp, Key.DirectionLeft -> {
                        reclaimKeyFocus()
                        rotate(forward = false)
                        true
                    }
                    Key.DirectionDown, Key.DirectionRight -> {
                        reclaimKeyFocus()
                        rotate(forward = true)
                        true
                    }
                    Key.Enter, Key.NumPadEnter, Key.Spacebar -> {
                        if (!panelHasKeyFocus) {
                            // Enter from the soft keyboard while typing: just close the keyboard.
                            reclaimKeyFocus()
                        } else {
                            activate(focusedItem)
                        }
                        true
                    }
                    else -> false
                }
            }
            .clickable(onClick = onDismiss)
            // The page dots (drawn over the pager by MainActivity) take the bottom 22 dp: 8 dp
            // margin plus 14 dp dots. A 44 dp bottom margin keeps the panel's edge clear of them.
            .padding(top = 24.dp, bottom = 44.dp),
        contentAlignment = Alignment.Center
    ) {
        val panelShape = MaterialTheme.shapes.extraLarge

        Column(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth(0.94f)
                .clip(panelShape)
                .background(colors.surfaceElevated)
                .border(1.dp, colors.borderColor, panelShape)
                .semantics(mergeDescendants = true) {
                    dialog()
                    contentDescription = "Settings"
                    stateDescription = focusedItemDescription
                }
                // Swallow taps on the panel itself so only the dimmed area outside closes it.
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
                .verticalScroll(scrollState)
                .padding(horizontal = 24.dp, vertical = 24.dp)
        ) {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineSmall,
                color = colors.textPrimary,
                modifier = Modifier.padding(start = 4.dp)
            )

            if (SettingsItemType.PLAN_DAY in items) {
                Spacer(modifier = Modifier.height(16.dp))
                SettingsGroup {
                    val focused = focusedItem == SettingsItemType.PLAN_DAY
                    SettingsRow(
                        modifier = rowModifier(SettingsItemType.PLAN_DAY),
                        label = "Plan my day",
                        isFocused = focused,
                        onClick = {
                            select(SettingsItemType.PLAN_DAY)
                            activate(SettingsItemType.PLAN_DAY)
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Mic,
                            contentDescription = null,
                            tint = if (focused) colors.accentPrimary else colors.textSecondary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }

            SettingsSectionHeader("Appearance")
            SettingsGroup {
                SettingsRow(
                    modifier = rowModifier(SettingsItemType.THEME_MODE),
                    label = "Theme",
                    description = when (themeMode) {
                        ThemeMode.AUTO -> "Light during the hours below, dark the rest of the day"
                        ThemeMode.DARK -> "Always dark"
                        ThemeMode.LIGHT -> "Always light"
                    },
                    isFocused = focusedItem == SettingsItemType.THEME_MODE,
                    onClick = {
                        select(SettingsItemType.THEME_MODE)
                        activate(SettingsItemType.THEME_MODE)
                    }
                ) {
                    SettingsValueChip(
                        text = when (themeMode) {
                            ThemeMode.DARK -> "Dark"
                            ThemeMode.AUTO -> "Auto"
                            ThemeMode.LIGHT -> "Light"
                        }
                    )
                }

                if (SettingsItemType.LIGHT_HOURS in items) {
                    SettingsGroupDivider()
                    val focused = focusedItem == SettingsItemType.LIGHT_HOURS
                    val editing = focused && isEditingValue
                    SettingsRow(
                        modifier = rowModifier(SettingsItemType.LIGHT_HOURS),
                        label = "Light hours",
                        description = hourRowHint(editing, lightHourFieldFocus, "When the light theme is on"),
                        isFocused = focused,
                        onClick = {
                            select(SettingsItemType.LIGHT_HOURS)
                            activate(SettingsItemType.LIGHT_HOURS)
                        }
                    ) {
                        SettingsTimeRange(
                            startHour = lightStartHour,
                            endHour = lightEndHour,
                            editingField = if (editing) lightHourFieldFocus else null,
                            onStartClick = {
                                select(SettingsItemType.LIGHT_HOURS)
                                lightHourFieldFocus = 0
                                isEditingValue = true
                                adjustLightHours(forward = true)
                            },
                            onEndClick = {
                                select(SettingsItemType.LIGHT_HOURS)
                                lightHourFieldFocus = 1
                                isEditingValue = true
                                adjustLightHours(forward = true)
                            }
                        )
                    }
                }
            }

            SettingsSectionHeader("Schedule")
            SettingsGroup {
                val focused = focusedItem == SettingsItemType.SLEEP_SCHEDULE
                val editing = focused && isEditingValue
                SettingsRow(
                    modifier = rowModifier(SettingsItemType.SLEEP_SCHEDULE),
                    label = "Sleep",
                    description = hourRowHint(editing, sleepFieldFocus, "The screen goes dark between these hours"),
                    isFocused = focused,
                    onClick = {
                        select(SettingsItemType.SLEEP_SCHEDULE)
                        activate(SettingsItemType.SLEEP_SCHEDULE)
                    }
                ) {
                    SettingsTimeRange(
                        startHour = sleepStartHour,
                        endHour = sleepEndHour,
                        editingField = if (editing) sleepFieldFocus else null,
                        onStartClick = {
                            select(SettingsItemType.SLEEP_SCHEDULE)
                            sleepFieldFocus = 0
                            isEditingValue = true
                            adjustSleepSchedule(forward = true)
                        },
                        onEndClick = {
                            select(SettingsItemType.SLEEP_SCHEDULE)
                            sleepFieldFocus = 1
                            isEditingValue = true
                            adjustSleepSchedule(forward = true)
                        }
                    )
                }
            }

            SettingsSectionHeader("Sync and planning")
            SettingsGroup {
                SettingsRow(
                    modifier = rowModifier(SettingsItemType.SYNC_INTERVAL),
                    label = "Sync interval",
                    description = "How often to check Google Tasks",
                    isFocused = focusedItem == SettingsItemType.SYNC_INTERVAL,
                    onClick = {
                        select(SettingsItemType.SYNC_INTERVAL)
                        activate(SettingsItemType.SYNC_INTERVAL)
                    }
                ) {
                    SettingsValueChip(text = "$syncIntervalMinutes min")
                }
                SettingsGroupDivider()
                if (hasCalendarRow) {
                    SettingsRow(
                        modifier = rowModifier(SettingsItemType.CALENDAR),
                        label = "Calendar",
                        description = "Where new events and day plans go",
                        isFocused = focusedItem == SettingsItemType.CALENDAR,
                        onClick = {
                            select(SettingsItemType.CALENDAR)
                            activate(SettingsItemType.CALENDAR)
                        }
                    ) {
                        SettingsValueChip(text = selectedCalendarTitle)
                    }
                    SettingsGroupDivider()
                }
                SettingsRow(
                    modifier = rowModifier(SettingsItemType.ENERGY_PROFILE),
                    label = "Energy profile",
                    description = "When the day planner puts your hardest work",
                    isFocused = focusedItem == SettingsItemType.ENERGY_PROFILE,
                    onClick = {
                        select(SettingsItemType.ENERGY_PROFILE)
                        activate(SettingsItemType.ENERGY_PROFILE)
                    }
                ) {
                    SettingsValueChip(text = energyProfile.displayName())
                }
            }

            SettingsSectionHeader("Claude")
            SettingsGroup {
                SettingsApiKeyItem(
                    modifier = rowModifier(SettingsItemType.CLAUDE_KEY),
                    isFocused = focusedItem == SettingsItemType.CLAUDE_KEY,
                    keyPresent = claudeKeyPresent,
                    isValidating = isValidatingClaudeKey,
                    error = claudeKeyError,
                    onSave = onSaveClaudeKey,
                    onClear = onClearClaudeKey
                )
            }

            SettingsSectionHeader("Weather")
            SettingsGroup {
                SettingsWeatherItem(
                    modifier = rowModifier(SettingsItemType.WEATHER),
                    isFocused = focusedItem == SettingsItemType.WEATHER,
                    weatherLocation = weatherLocation,
                    weatherApiKeyPresent = weatherApiKeyPresent,
                    onSaveLocation = onSaveWeatherLocation,
                    onSaveApiKey = onSaveWeatherApiKey,
                    onClearApiKey = onClearWeatherApiKey,
                    onSearchCities = onSearchCities,
                    scrollState = scrollState
                )
            }

            if (photosModel != null) {
                SettingsSectionHeader("Photos")
                SettingsGroup {
                    SettingsRow(
                        modifier = rowModifier(SettingsItemType.PHOTOS),
                        label = "Photos",
                        description = "Your own pictures on the dimmed screen, by day",
                        isFocused = focusedItem == SettingsItemType.PHOTOS,
                        onClick = {
                            select(SettingsItemType.PHOTOS)
                            activate(SettingsItemType.PHOTOS)
                        }
                    ) {
                        SettingsValueChip(text = photosRowValue(photosModel.photoCount, photosModel.enabled))
                    }
                }
            }

            SettingsSectionHeader("Account")
            SettingsGroup {
                SettingsRow(
                    modifier = rowModifier(SettingsItemType.SWITCH_MODE),
                    label = "Switch mode",
                    description = "Change between the wall and phone layouts",
                    isFocused = focusedItem == SettingsItemType.SWITCH_MODE,
                    onClick = {
                        select(SettingsItemType.SWITCH_MODE)
                        activate(SettingsItemType.SWITCH_MODE)
                    }
                ) {
                    AnimatedVisibility(visible = switchModeConfirmPending) {
                        Text(
                            text = "Click again to switch",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textPrimary
                        )
                    }
                }
                SettingsGroupDivider()
                SettingsRow(
                    modifier = rowModifier(SettingsItemType.SIGN_OUT),
                    label = "Sign out",
                    labelColor = colors.danger,
                    leadingIcon = Icons.AutoMirrored.Outlined.Logout,
                    isFocused = focusedItem == SettingsItemType.SIGN_OUT,
                    onClick = {
                        select(SettingsItemType.SIGN_OUT)
                        activate(SettingsItemType.SIGN_OUT)
                    }
                ) {
                    AnimatedVisibility(visible = signOutConfirmPending) {
                        Text(
                            text = "Click again to sign out",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.danger
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            SettingsGroup {
                SettingsRow(
                    modifier = rowModifier(SettingsItemType.CLOSE),
                    label = "Close settings",
                    isFocused = focusedItem == SettingsItemType.CLOSE,
                    onClick = {
                        select(SettingsItemType.CLOSE)
                        activate(SettingsItemType.CLOSE)
                    }
                )
            }

            Text(
                text = "Turn the dial to move, click to change the highlighted setting. Keys and the city are typed by touch.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp)
            )

            // Which build this is. Plain text, not a row, so the encoder never stops on it.
            Text(
                text = remember { currentBuildLabel() },
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            )
        }
    }

    if (showPhotos && photosModel != null) {
        WallPhotosOverlay(
            model = photosModel,
            clickGuard = confirmGuard,
            onClose = { showPhotos = false }
        )
    }
}

/** Supporting line of an hour row: the normal description, or what the encoder does while adjusting. */
private fun hourRowHint(editing: Boolean, field: Int, idle: String): String = when {
    !editing -> idle
    field == 0 -> "Turn to set the start. Click for the end."
    else -> "Turn to set the end. Click when done."
}

@Preview(showBackground = true, backgroundColor = 0xFF0A0A0A, widthDp = 960, heightDp = 600)
@Composable
private fun SettingsPanelPreview() {
    LedgerTheme {
        SettingsPanel(
            themeMode = ThemeMode.AUTO,
            lightStartHour = 8,
            lightEndHour = 19,
            sleepStartHour = 23,
            sleepEndHour = 7,
            syncIntervalMinutes = 5,
            onThemeSettingsChange = { _, _, _ -> },
            onSleepScheduleChange = { _, _ -> },
            onSyncIntervalChange = {},
            claudeKeyPresent = true,
            hasCalendarScope = true,
            onSwitchMode = {},
            onSignOut = {},
            onDismiss = {}
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFFE6DFDB, widthDp = 600, heightDp = 960)
@Composable
private fun SettingsPanelLightPortraitPreview() {
    LedgerTheme(darkTheme = false) {
        SettingsPanel(
            themeMode = ThemeMode.LIGHT,
            lightStartHour = 8,
            lightEndHour = 19,
            sleepStartHour = 22,
            sleepEndHour = 6,
            syncIntervalMinutes = 15,
            onThemeSettingsChange = { _, _, _ -> },
            onSleepScheduleChange = { _, _ -> },
            onSyncIntervalChange = {},
            onSwitchMode = {},
            onSignOut = {},
            onDismiss = {}
        )
    }
}
