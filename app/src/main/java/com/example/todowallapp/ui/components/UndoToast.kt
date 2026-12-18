package com.example.todowallapp.ui.components

import com.example.todowallapp.ui.theme.LocalWallColors

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.todowallapp.ui.theme.LedgerTheme
import com.example.todowallapp.ui.theme.Spacing
import com.example.todowallapp.ui.theme.WallAnimations

@Composable
fun UndoToast(
    visible: Boolean,
    modifier: Modifier = Modifier,
    taskTitle: String? = null,
    overrideMessage: String? = null,
    /** The first action. "Undo" unless the toast offers something else, such as "Try again". */
    actionLabel: String = "Undo",
    /** The encoder has focus on this toast (one detent counter-clockwise from the content): coral glow and edge. */
    focused: Boolean = false,
    onUndo: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalWallColors.current
    val message = overrideMessage ?: taskTitle
        ?.takeIf { it.isNotBlank() }
        ?.let { "Completed \"$it\"" }
        ?: "Task completed"

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.BottomCenter
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(animationSpec = tween(durationMillis = WallAnimations.MEDIUM)),
            exit = fadeOut(animationSpec = tween(durationMillis = WallAnimations.MEDIUM))
        ) {
            val cardShape = MaterialTheme.shapes.large

            Row(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .wallFocusGlow(focused = focused, cornerRadius = 16.dp)
                    .clip(cardShape)
                    .background(colors.surfaceElevated)
                    .border(
                        if (focused) 2.dp else 1.dp,
                        if (focused) colors.accentPrimary else colors.borderColor,
                        cardShape
                    )
                    .semantics { contentDescription = "$message. $actionLabel available." }
                    .padding(start = Spacing.l, end = Spacing.s, top = Spacing.s, bottom = Spacing.s),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )

                Spacer(modifier = Modifier.width(Spacing.m))

                ToastAction(label = actionLabel, color = colors.accentPrimary, bold = true, onClick = onUndo)

                Spacer(modifier = Modifier.width(Spacing.xs))

                ToastAction(label = "Dismiss", color = colors.textSecondary, bold = false, onClick = onDismiss)
            }
        }
    }
}

/** A text action on the toast. When it has focus it takes the same tinted row style as menu rows. */
@Composable
private fun ToastAction(
    label: String,
    color: Color,
    bold: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalWallColors.current
    val shape = MaterialTheme.shapes.medium
    var focused by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(if (focused) colors.accentPrimary.copy(alpha = 0.14f) else Color.Transparent)
            .border(1.dp, if (focused) colors.accentPrimary else Color.Transparent, shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = Spacing.m),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0A0A0A, widthDp = 400, heightDp = 100)
@Composable
private fun UndoToastVisiblePreview() {
    LedgerTheme {
        Box(modifier = Modifier.fillMaxSize()) {
            UndoToast(
                visible = true,
                onUndo = {},
                onDismiss = {},
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp)
            )
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0A0A0A, widthDp = 400, heightDp = 100)
@Composable
private fun UndoToastHiddenPreview() {
    LedgerTheme {
        Box(modifier = Modifier.fillMaxSize()) {
            UndoToast(
                visible = false,
                onUndo = {},
                onDismiss = {},
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp)
            )
        }
    }
}


