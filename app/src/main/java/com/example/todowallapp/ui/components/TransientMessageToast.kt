package com.example.todowallapp.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.todowallapp.ui.theme.LocalWallColors

/**
 * The wall's short auto-dismissing message ("Moved to Friday", "Removed 5 events from calendar").
 * Both wall pages draw it, so a message shows on whichever page is in front. [bottomGap] sits
 * inside the animated content so it leaves with the toast and a hidden toast takes no height.
 */
@Composable
fun TransientMessageToast(message: String?, bottomGap: Dp = 12.dp) {
    val colors = LocalWallColors.current
    AnimatedVisibility(
        visible = message != null,
        enter = fadeIn(tween(200)) + slideInVertically(tween(200)) { it / 2 },
        exit = fadeOut(tween(200)) + slideOutVertically(tween(200)) { it / 2 }
    ) {
        message?.let { text ->
            Box(modifier = Modifier.padding(bottom = bottomGap)) {
                Box(
                    modifier = Modifier
                        .background(
                            colors.surfaceCard.copy(alpha = 0.95f),
                            MaterialTheme.shapes.medium
                        )
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                ) {
                    Text(
                        text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
