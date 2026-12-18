package com.example.todowallapp.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dialog
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.todowallapp.data.repository.PhotoPickState
import com.example.todowallapp.ui.screens.OneShotClickGuard
import com.example.todowallapp.ui.theme.LedgerTheme
import com.example.todowallapp.ui.theme.LocalWallColors
import com.example.todowallapp.util.qrMatrix
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.floor
import kotlin.math.min

/**
 * What the wall settings need to show and run the daytime photos: how many are saved, whether they
 * show, where a picking run is, and the actions. MainActivity builds it from the wall view model
 * and provides it through [LocalWallPhotos], so the tasks page and the calendar page share one
 * settings panel without every screen passing nine more parameters.
 */
data class WallPhotosPanelModel(
    val photoCount: Int,
    val enabled: Boolean,
    val pickState: PhotoPickState,
    val onStartPicking: () -> Unit,
    /** Stops a picking run and clears a finished or failed one. Safe to call when idle. */
    val onCancelPicking: () -> Unit,
    val onSetEnabled: (Boolean) -> Unit,
    /** Deletes the saved copies on the wall. Google Photos is untouched. */
    val onRemovePhotos: () -> Unit,
    /** Opens Google's screen that asks for Photos access. Needs a finger on the touchscreen. */
    val onRequestPermission: () -> Unit
)

/** Null when there is nothing to show (previews and tests): the settings then have no Photos row. */
val LocalWallPhotos = compositionLocalOf<WallPhotosPanelModel?> { null }

// ---- Pure rules, kept apart from the drawing so they can be tested ---------------------------

/** The settings row's value: "142 photos · On", "12 photos · Off" or "None picked". */
internal fun photosRowValue(photoCount: Int, enabled: Boolean): String = when {
    photoCount <= 0 -> "None picked"
    else -> "${photosCountText(photoCount)} · ${if (enabled) "On" else "Off"}"
}

internal fun photosCountText(count: Int): String = if (count == 1) "1 photo" else "$count photos"

/** The line shown when picking has finished. */
internal fun photosDoneText(savedCount: Int): String =
    if (savedCount == 1) {
        "Saved 1 photo. It'll show on the dimmed screen during the day."
    } else {
        "Saved $savedCount photos. They'll show on the dimmed screen during the day."
    }

/** "The code works until 14:32." in 24-hour time, or null when Google gave no end time. */
internal fun photosCodeExpiryText(expiresAt: Instant?, zone: ZoneId = ZoneId.systemDefault()): String? =
    expiresAt?.let { "The code works until ${DateTimeFormatter.ofPattern("HH:mm").format(it.atZone(zone))}." }

/** Which page of the overlay shows. It follows the picking run, plus the remove question. */
internal enum class PhotosStage { MENU, CONFIRM_REMOVE, PERMISSION, CREATING, CODE, SAVING, DONE, FAILED }

internal fun photosStage(state: PhotoPickState, confirmingRemove: Boolean): PhotosStage = when (state) {
    PhotoPickState.Idle -> if (confirmingRemove) PhotosStage.CONFIRM_REMOVE else PhotosStage.MENU
    PhotoPickState.NeedsPermission -> PhotosStage.PERMISSION
    PhotoPickState.CreatingSession -> PhotosStage.CREATING
    is PhotoPickState.WaitingForPick -> PhotosStage.CODE
    is PhotoPickState.Saving -> PhotosStage.SAVING
    is PhotoPickState.Done -> PhotosStage.DONE
    is PhotoPickState.Failed -> PhotosStage.FAILED
}

/** The rows the encoder can reach. */
internal enum class PhotosItem { PICK, TOGGLE, REMOVE, CLOSE, KEEP, CONFIRM_REMOVE, CANCEL, TRY_AGAIN }

/** The rows on a page, top to bottom. The first one starts with focus. Every page has a way out. */
internal fun photosItems(stage: PhotosStage, photoCount: Int): List<PhotosItem> = when (stage) {
    PhotosStage.MENU -> buildList {
        add(PhotosItem.PICK)
        add(PhotosItem.TOGGLE)
        if (photoCount > 0) add(PhotosItem.REMOVE)
        add(PhotosItem.CLOSE)
    }
    // Keep comes first, so a stray click never deletes anything.
    PhotosStage.CONFIRM_REMOVE -> listOf(PhotosItem.KEEP, PhotosItem.CONFIRM_REMOVE)
    PhotosStage.PERMISSION, PhotosStage.FAILED -> listOf(PhotosItem.TRY_AGAIN, PhotosItem.CLOSE)
    PhotosStage.CREATING, PhotosStage.CODE, PhotosStage.SAVING -> listOf(PhotosItem.CANCEL)
    PhotosStage.DONE -> listOf(PhotosItem.CLOSE)
}

/** Whole modules of white around the code. Four is the standard quiet zone. */
private const val QR_QUIET_ZONE_MODULES = 4

/** The code is this share of the screen's shorter side, border included. */
private const val QR_SCREEN_SHARE = 0.6f

// ---- The overlay ------------------------------------------------------------------------------

/**
 * The Photos page of the wall settings, driven by the dial: turn to move, click to act. It shows
 * the picking run as it goes (a code to scan with the phone, then saving), and every page has a
 * row that leaves it. Closing it while a run is going cancels the run.
 *
 * It sits over the settings panel, which holds the wall awake, so the screen stays lit while the
 * code is up. [clickGuard] is the settings panel's own: the second half of a fast double press
 * must not also run the row that appears under it after the first.
 */
@Composable
internal fun WallPhotosOverlay(
    model: WallPhotosPanelModel,
    clickGuard: OneShotClickGuard,
    onClose: () -> Unit
) {
    val colors = LocalWallColors.current
    val state = model.pickState
    var confirmingRemove by remember { mutableStateOf(false) }
    val stage = photosStage(state, confirmingRemove)
    val items = photosItems(stage, model.photoCount)
    var focusedOrNull by remember(stage) { mutableStateOf<PhotosItem?>(null) }
    val focused = focusedOrNull?.takeIf { it in items } ?: items.first()

    val latestModel by rememberUpdatedState(model)
    val latestOnClose by rememberUpdatedState(onClose)
    val focusRequester = remember { FocusRequester() }
    val scrollState = rememberScrollState()
    val rowRequesters = remember { PhotosItem.entries.associateWith { BringIntoViewRequester() } }

    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    LaunchedEffect(focused, stage) {
        // The row may not be on screen yet in the frame the page changes; then there is nothing to scroll to.
        try {
            rowRequesters.getValue(focused).bringIntoView()
        } catch (e: IllegalStateException) {
            // Not attached yet.
        }
    }

    // Google's consent screen opens by itself, but at most once per picking run: the page then
    // waits with Try again, so a refusal can never loop. Back at the menu (or a fresh Try again
    // after a failure) starts a new run.
    var consentAskedThisRun by remember { mutableStateOf(false) }
    LaunchedEffect(stage) {
        when {
            stage == PhotosStage.MENU -> consentAskedThisRun = false
            stage == PhotosStage.PERMISSION && !consentAskedThisRun -> {
                consentAskedThisRun = true
                latestModel.onRequestPermission()
            }
        }
    }

    // Leaving by any route (a row, the Back key, the settings closing) ends a run in progress.
    DisposableEffect(Unit) { onDispose { latestModel.onCancelPicking() } }

    fun close() {
        latestModel.onCancelPicking()
        latestOnClose()
    }

    fun activate(item: PhotosItem) {
        if (!clickGuard.accept(System.currentTimeMillis())) return
        when (item) {
            PhotosItem.PICK -> model.onStartPicking()
            PhotosItem.TOGGLE -> model.onSetEnabled(!model.enabled)
            PhotosItem.REMOVE -> confirmingRemove = true
            PhotosItem.KEEP -> confirmingRemove = false
            PhotosItem.CONFIRM_REMOVE -> {
                confirmingRemove = false
                model.onRemovePhotos()
            }
            PhotosItem.CANCEL -> model.onCancelPicking()
            PhotosItem.TRY_AGAIN ->
                if (state is PhotoPickState.NeedsPermission) {
                    model.onRequestPermission()
                } else {
                    consentAskedThisRun = false
                    model.onStartPicking()
                }
            PhotosItem.CLOSE -> close()
        }
    }

    fun move(delta: Int) {
        val index = items.indexOf(focused)
        focusedOrNull = items[(index + delta).coerceIn(0, items.lastIndex)]
    }

    // Back leaves this page for the settings, as the Close row does.
    BackHandler(enabled = true) { close() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            // Opaque, so the settings panel behind it does not show through.
            .background(colors.surfaceBackground)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionUp, Key.DirectionLeft -> { move(-1); true }
                    Key.DirectionDown, Key.DirectionRight -> { move(1); true }
                    Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter -> { activate(focused); true }
                    else -> false
                }
            }
            // Takes touches so none fall through to the page underneath.
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
            .padding(vertical = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        val shape = MaterialTheme.shapes.extraLarge
        Column(
            modifier = Modifier
                .widthIn(max = if (stage == PhotosStage.CODE) 1100.dp else 720.dp)
                .fillMaxWidth(0.94f)
                .clip(shape)
                .background(colors.surfaceElevated)
                .border(1.dp, colors.borderColor, shape)
                .semantics(mergeDescendants = true) {
                    dialog()
                    contentDescription = "Photos"
                }
                .verticalScroll(scrollState)
                .padding(24.dp)
        ) {
            Text(
                text = "Photos",
                style = MaterialTheme.typography.headlineSmall,
                color = colors.textPrimary,
                modifier = Modifier.padding(start = 4.dp)
            )
            Spacer(modifier = Modifier.height(16.dp))

            if (stage == PhotosStage.CODE && state is PhotoPickState.WaitingForPick) {
                CodePage(
                    state = state,
                    items = items,
                    focused = focused,
                    requesters = rowRequesters,
                    onItemClick = { item -> focusedOrNull = item; activate(item) }
                )
            } else {
                PageText(stage = stage, state = state, model = model)
                Spacer(modifier = Modifier.height(16.dp))
                ItemRows(
                    items = items,
                    focused = focused,
                    model = model,
                    requesters = rowRequesters,
                    onItemClick = { item -> focusedOrNull = item; activate(item) }
                )
            }
        }
    }
}

/** The words above the rows for every page except the one with the code. */
@Composable
private fun PageText(stage: PhotosStage, state: PhotoPickState, model: WallPhotosPanelModel) {
    val colors = LocalWallColors.current
    val saved = if (model.photoCount > 0) "${photosCountText(model.photoCount)} saved on this wall. " else ""
    val text: Pair<String, String?> = when (stage) {
        PhotosStage.MENU -> "Show your own photos" to
            (saved + "They fade in on the dimmed screen during the day, never at night.")
        PhotosStage.CONFIRM_REMOVE -> "Remove ${photosCountText(model.photoCount)}?" to
            "This deletes the copies saved on this wall. Your photos in Google Photos aren't touched."
        PhotosStage.PERMISSION -> "Allow Google Photos access" to
            "Tap Allow on the screen. The dial can't press Google's button."
        PhotosStage.CREATING -> "Getting a code…" to null
        PhotosStage.SAVING -> {
            val saving = state as? PhotoPickState.Saving
            "Saving ${saving?.done ?: 0} of ${saving?.total ?: 0}…" to "Keep this screen open until it finishes."
        }
        PhotosStage.DONE -> {
            val done = state as? PhotoPickState.Done
            "Done" to photosDoneText(done?.savedCount ?: 0)
        }
        PhotosStage.FAILED -> "That didn't work" to (state as? PhotoPickState.Failed)?.message.orEmpty()
        PhotosStage.CODE -> "" to null
    }
    val (title, body) = text
    Column(modifier = Modifier.padding(horizontal = 4.dp)) {
        Text(text = title, style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
        if (!body.isNullOrBlank()) {
            Text(
                text = body,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textSecondary,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}

/** The code on the left, the instructions and the Cancel row on the right (stacked on a tall screen). */
@Composable
private fun CodePage(
    state: PhotoPickState.WaitingForPick,
    items: List<PhotosItem>,
    focused: PhotosItem,
    requesters: Map<PhotosItem, BringIntoViewRequester>,
    onItemClick: (PhotosItem) -> Unit
) {
    val colors = LocalWallColors.current
    val windowSize = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val qrSide = with(density) { (min(windowSize.width, windowSize.height) * QR_SCREEN_SHARE).toDp() }
    val wide = windowSize.width >= windowSize.height

    val instructions: @Composable () -> Unit = {
        Text(
            text = "Scan with your phone, tick the photos for the wall, then tap Done.",
            style = MaterialTheme.typography.titleLarge,
            color = colors.textPrimary
        )
        photosCodeExpiryText(state.expiresAt)?.let { expiry ->
            Text(
                text = expiry,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textSecondary,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
        Spacer(modifier = Modifier.height(24.dp))
        ItemRows(
            items = items,
            focused = focused,
            model = null,
            requesters = requesters,
            onItemClick = onItemClick
        )
    }

    if (wide) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            QrCode(text = state.pickerUri, side = qrSide)
            Spacer(modifier = Modifier.width(32.dp))
            Column(modifier = Modifier.weight(1f)) { instructions() }
        }
    } else {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            QrCode(text = state.pickerUri, side = qrSide)
            Spacer(modifier = Modifier.height(24.dp))
            Column(modifier = Modifier.fillMaxWidth()) { instructions() }
        }
    }
}

@Composable
private fun ItemRows(
    items: List<PhotosItem>,
    focused: PhotosItem,
    model: WallPhotosPanelModel?,
    requesters: Map<PhotosItem, BringIntoViewRequester>,
    onItemClick: (PhotosItem) -> Unit
) {
    val colors = LocalWallColors.current
    SettingsGroup {
        items.forEachIndexed { index, item ->
            if (index > 0) SettingsGroupDivider()
            val rowModifier = Modifier.bringIntoViewRequester(requesters.getValue(item))
            val isFocused = item == focused
            val click = { onItemClick(item) }
            when (item) {
                PhotosItem.PICK -> SettingsRow(
                    modifier = rowModifier,
                    label = "Pick photos",
                    description = "Choose them in Google Photos on your phone",
                    isFocused = isFocused,
                    onClick = click
                )
                PhotosItem.TOGGLE -> SettingsRow(
                    modifier = rowModifier,
                    label = "Show photos",
                    description = "On the dimmed screen during the day",
                    isFocused = isFocused,
                    onClick = click
                ) {
                    val on = model?.enabled == true
                    SettingsStatusChip(text = if (on) "On" else "Off", isOn = on)
                }
                PhotosItem.REMOVE -> SettingsRow(
                    modifier = rowModifier,
                    label = "Remove photos",
                    description = "Deletes the copies on this wall. Google Photos isn't touched.",
                    labelColor = colors.danger,
                    isFocused = isFocused,
                    onClick = click
                )
                PhotosItem.KEEP -> SettingsRow(modifier = rowModifier, label = "Keep them", isFocused = isFocused, onClick = click)
                PhotosItem.CONFIRM_REMOVE -> SettingsRow(
                    modifier = rowModifier,
                    label = "Yes, remove them",
                    labelColor = colors.danger,
                    isFocused = isFocused,
                    onClick = click
                )
                PhotosItem.CANCEL -> SettingsRow(modifier = rowModifier, label = "Cancel", isFocused = isFocused, onClick = click)
                PhotosItem.TRY_AGAIN -> SettingsRow(modifier = rowModifier, label = "Try again", isFocused = isFocused, onClick = click)
                PhotosItem.CLOSE -> SettingsRow(modifier = rowModifier, label = "Close", isFocused = isFocused, onClick = click)
            }
        }
    }
}

/**
 * [text] as a QR code: dark modules on white with a four-module white border, [side] square in
 * all. Modules are whole pixels, so the edges stay sharp enough for a phone to read from across
 * the room. White and black are fixed (not theme colours) because a scanner needs the contrast.
 */
@Composable
private fun QrCode(text: String, side: Dp) {
    val matrix = remember(text) { runCatching { qrMatrix(text) }.getOrNull() }
    if (matrix == null) {
        Text(
            text = "The code couldn't be drawn. Cancel and try again.",
            style = MaterialTheme.typography.bodyLarge,
            color = LocalWallColors.current.danger,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(side)
        )
        return
    }
    Canvas(modifier = Modifier.size(side).semantics { contentDescription = "Code to scan with your phone" }) {
        drawRect(Color.White)
        val modules = matrix.size + 2 * QR_QUIET_ZONE_MODULES
        val cell = floor(size.minDimension / modules).coerceAtLeast(1f)
        val origin = (size.minDimension - cell * modules) / 2f
        for (y in matrix.indices) {
            for (x in matrix[y].indices) {
                if (matrix[y][x]) {
                    drawRect(
                        color = Color.Black,
                        topLeft = Offset(origin + (x + QR_QUIET_ZONE_MODULES) * cell, origin + (y + QR_QUIET_ZONE_MODULES) * cell),
                        size = Size(cell, cell)
                    )
                }
            }
        }
    }
}

// ---- Previews -----------------------------------------------------------------------------------

private fun previewModel(state: PhotoPickState, count: Int = 142) = WallPhotosPanelModel(
    photoCount = count,
    enabled = true,
    pickState = state,
    onStartPicking = {},
    onCancelPicking = {},
    onSetEnabled = {},
    onRemovePhotos = {},
    onRequestPermission = {}
)

@Preview(showBackground = true, backgroundColor = 0xFF0A0A0A, widthDp = 960, heightDp = 600)
@Composable
private fun WallPhotosOverlayMenuPreview() {
    LedgerTheme {
        WallPhotosOverlay(previewModel(PhotoPickState.Idle), OneShotClickGuard(), onClose = {})
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0A0A0A, widthDp = 960, heightDp = 600)
@Composable
private fun WallPhotosOverlayCodePreview() {
    LedgerTheme {
        WallPhotosOverlay(
            previewModel(
                PhotoPickState.WaitingForPick("https://photos.google.com/picker/preview-only", Instant.now().plusSeconds(600))
            ),
            OneShotClickGuard(),
            onClose = {}
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFFE6DFDB, widthDp = 960, heightDp = 600)
@Composable
private fun WallPhotosOverlaySavingLightPreview() {
    LedgerTheme(darkTheme = false) {
        WallPhotosOverlay(previewModel(PhotoPickState.Saving(12, 140)), OneShotClickGuard(), onClose = {})
    }
}
