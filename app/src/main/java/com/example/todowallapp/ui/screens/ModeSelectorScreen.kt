package com.example.todowallapp.ui.screens

import android.content.res.Configuration
import android.graphics.BlurMaskFilter
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.nativePaint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.todowallapp.R
import com.example.todowallapp.data.model.AppMode
import com.example.todowallapp.ui.theme.Spacing
import com.example.todowallapp.ui.theme.WallAnimations

private val FocusHaloEasing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)

/**
 * First-launch choice between WALL and PHONE mode. It is driven by the encoder: rotate moves the
 * focus over Wall, Phone and Sign out, and click confirms. Touch works as well. The page scrolls
 * when the window is too short to show everything (a phone held sideways, for example).
 */
@Composable
fun ModeSelectorScreen(
    onSelectMode: (AppMode) -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedIndex by remember { mutableIntStateOf(0) }
    val focusRequester = remember { FocusRequester() }
    val scheme = MaterialTheme.colorScheme
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    val horizontalPad: Dp = if (isLandscape) Spacing.xxl else Spacing.xl
    val verticalPad: Dp = if (isLandscape) Spacing.xl else Spacing.xxl

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(scheme.background)
            .focusRequester(focusRequester)
            .focusable()
            .onKeyEvent { keyEvent ->
                if (keyEvent.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (keyEvent.key) {
                    Key.DirectionDown, Key.DirectionRight -> {
                        selectedIndex = (selectedIndex + 1).coerceAtMost(2)
                        true
                    }
                    Key.DirectionUp, Key.DirectionLeft -> {
                        selectedIndex = (selectedIndex - 1).coerceAtLeast(0)
                        true
                    }
                    Key.Enter, Key.NumPadEnter, Key.Spacebar -> {
                        when (selectedIndex) {
                            0 -> onSelectMode(AppMode.WALL)
                            1 -> onSelectMode(AppMode.PHONE)
                            2 -> onSignOut()
                        }
                        true
                    }
                    else -> false
                }
            }
            .verticalScroll(rememberScrollState())
            .padding(horizontal = horizontalPad, vertical = verticalPad)
    ) {
        WordmarkRow()

        Spacer(modifier = Modifier.height(if (isLandscape) Spacing.xl else Spacing.xxl))

        Text(
            text = "Choose your mode",
            // 28 sp bold in either type scale (the phone scale's headlineLarge is bigger).
            style = MaterialTheme.typography.headlineLarge.copy(
                fontSize = 28.sp,
                lineHeight = 34.sp,
                fontWeight = FontWeight.Bold
            ),
            color = scheme.onBackground
        )
        Spacer(modifier = Modifier.height(Spacing.s))
        Text(
            text = "You can switch anytime from settings.",
            style = MaterialTheme.typography.bodyLarge,
            color = scheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(Spacing.xl))

        if (isLandscape) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(Spacing.l)
            ) {
                ModeCard(
                    title = "Wall",
                    blurb = "Always-on board. Read from across the room.",
                    glyphRes = R.drawable.ic_mode_wall,
                    isFocused = selectedIndex == 0,
                    onClick = { onSelectMode(AppMode.WALL) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                ModeCard(
                    title = "Phone",
                    blurb = "Capture-first with voice. Speak it once and forget.",
                    glyphRes = R.drawable.ic_mode_phone,
                    isFocused = selectedIndex == 1,
                    onClick = { onSelectMode(AppMode.PHONE) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(Spacing.l)
            ) {
                ModeCard(
                    title = "Wall",
                    blurb = "Always-on board. Read from across the room.",
                    glyphRes = R.drawable.ic_mode_wall,
                    isFocused = selectedIndex == 0,
                    onClick = { onSelectMode(AppMode.WALL) },
                    modifier = Modifier.fillMaxWidth()
                )
                ModeCard(
                    title = "Phone",
                    blurb = "Capture-first with voice. Speak it once and forget.",
                    glyphRes = R.drawable.ic_mode_phone,
                    isFocused = selectedIndex == 1,
                    onClick = { onSelectMode(AppMode.PHONE) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Pushes Sign out to the bottom on a tall window; collapses to nothing on a short one.
        Spacer(modifier = Modifier.weight(1f))
        Spacer(modifier = Modifier.height(Spacing.xl))

        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            SignOutButton(
                isFocused = selectedIndex == 2,
                onClick = onSignOut
            )
        }
    }
}

@Composable
private fun WordmarkRow() {
    val scheme = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        // The Ledger mark: the L in the text colour, its child row in the accent.
        Box(modifier = Modifier.size(22.dp)) {
            Icon(
                painter = painterResource(R.drawable.ic_ledger_mark),
                contentDescription = null,
                tint = scheme.onBackground,
                modifier = Modifier.size(22.dp)
            )
            Icon(
                painter = painterResource(R.drawable.ic_ledger_mark_row),
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(modifier = Modifier.width(Spacing.s))
        Text(
            text = "Ledger",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = scheme.onBackground,
            maxLines = 1
        )
        Spacer(modifier = Modifier.width(Spacing.m))
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(16.dp)
                .background(scheme.outlineVariant)
        )
        Spacer(modifier = Modifier.width(Spacing.m))
        Text(
            text = "A quieter place to keep what's on your mind",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
    }
}

/** A mode choice: icon, title and one line of explanation on a white (light) or raised (dark) card. */
@Composable
private fun ModeCard(
    title: String,
    blurb: String,
    glyphRes: Int,
    isFocused: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val cardShape = MaterialTheme.shapes.large

    Column(
        modifier = modifier
            .heightIn(min = 144.dp)
            // The halo is drawn behind the card, so its corners are given in dp rather than as a shape (16 dp = shapes.large).
            .focusHalo(
                color = scheme.primary,
                cornerRadius = 16.dp,
                radius = 24.dp,
                spread = 2.dp,
                alpha = 0.45f,
                visible = isFocused
            )
            .clip(cardShape)
            .background(scheme.surface)
            // A faint coral wash on the focused card, over its own surface colour.
            .background(if (isFocused) scheme.primary.copy(alpha = 0.10f) else Color.Transparent)
            .border(
                width = 1.dp,
                color = if (isFocused) scheme.primary else scheme.outlineVariant,
                shape = cardShape
            )
            .clickable(onClick = onClick)
            .padding(Spacing.xl)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(MaterialTheme.shapes.medium)
                .background(scheme.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(glyphRes),
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.size(28.dp)
            )
        }
        Spacer(modifier = Modifier.height(Spacing.m))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(Spacing.xs))
        Text(
            text = blurb,
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SignOutButton(
    isFocused: Boolean,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(if (isFocused) scheme.primary.copy(alpha = 0.14f) else Color.Transparent)
            .border(1.dp, if (isFocused) scheme.primary else scheme.outlineVariant, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = Spacing.l, vertical = Spacing.s)
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_signout),
            contentDescription = null,
            tint = if (isFocused) scheme.onBackground else scheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(Spacing.s))
        Text(
            text = "Sign out",
            style = MaterialTheme.typography.labelLarge,
            color = if (isFocused) scheme.onBackground else scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun Modifier.focusHalo(
    color: Color,
    cornerRadius: Dp,
    radius: Dp,
    spread: Dp,
    alpha: Float,
    visible: Boolean
): Modifier {
    val animatedAlpha by animateFloatAsState(
        targetValue = if (visible) alpha else 0f,
        animationSpec = tween(
            durationMillis = WallAnimations.SHORT,
            easing = FocusHaloEasing
        ),
        label = "focusHaloAlpha"
    )
    return this.drawBehind {
        if (animatedAlpha <= 0f) return@drawBehind
        val r = radius.toPx()
        val s = spread.toPx()
        val cornerPx = cornerRadius.toPx()
        drawIntoCanvas { canvas ->
            val paint = Paint().apply {
                this.color = color.copy(alpha = animatedAlpha)
                nativePaint.maskFilter =
                    BlurMaskFilter(r, BlurMaskFilter.Blur.NORMAL)
            }
            canvas.drawRoundRect(
                left = -s,
                top = -s,
                right = size.width + s,
                bottom = size.height + s,
                radiusX = cornerPx,
                radiusY = cornerPx,
                paint = paint
            )
        }
    }
}
