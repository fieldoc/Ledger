package com.example.todowallapp.ui.components

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.foundation.LocalIndication
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.todowallapp.ui.theme.LocalWallColors
import com.example.todowallapp.ui.theme.LedgerTheme
import com.example.todowallapp.ui.theme.WallAnimations

@Composable
fun PageIndicator(
    pageCount: Int,
    currentPage: Int,
    onPageSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
    showPageLabel: Boolean = false,
    // True while the wall is in its quiet ambient tier: the dots fade and lose their coral, so
    // they dim with everything else instead of being the brightest thing on screen at night.
    dimmed: Boolean = false
) {
    if (pageCount <= 1) return
    // States, not delegated values: they are read only when drawing, so a tween does not
    // recompose the dots every frame.
    val dimAlpha = animateFloatAsState(
        targetValue = if (dimmed) 0.25f else 1f,
        animationSpec = tween(durationMillis = 1000),
        label = "pageIndicatorDim"
    )
    val safeCurrentPage = currentPage.coerceIn(0, pageCount - 1)

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        repeat(pageCount) { index ->
            val isSelected = safeCurrentPage == index
            val pillWidth = animateDpAsState(
                targetValue = if (isSelected) 28.dp else 14.dp,
                animationSpec = tween(WallAnimations.SHORT),
                label = "pageIndicatorWidth"
            )
            val pillAlpha = animateFloatAsState(
                targetValue = if (isSelected) 1f else 0.85f,
                animationSpec = tween(WallAnimations.SHORT),
                label = "pageIndicatorAlpha"
            )
            val pillColor = animateColorAsState(
                targetValue = when {
                    dimmed -> LocalWallColors.current.textMuted
                    // The current page reads by its longer pill and full strength, not by coral.
                    isSelected -> LocalWallColors.current.textPrimary
                    else -> LocalWallColors.current.textMuted
                },
                animationSpec = tween(WallAnimations.SHORT),
                label = "pageIndicatorColor"
            )

            val rippleClip = rememberRippleClipSource()
            Box(
                modifier = Modifier
                    .layout { measurable, _ ->
                        val width = pillWidth.value.roundToPx()
                        val height = 14.dp.roundToPx()
                        val placeable = measurable.measure(Constraints.fixed(width, height))
                        layout(width, height) { placeable.place(0, 0) }
                    }
                    .clipWhileRippling(rippleClip, CircleShape)
                    .drawBehind {
                        // The fade is folded into the colour, so no offscreen layer is needed.
                        val colour = pillColor.value
                        drawRoundRect(
                            color = colour.copy(alpha = colour.alpha * pillAlpha.value * dimAlpha.value),
                            cornerRadius = CornerRadius(size.minDimension / 2f)
                        )
                    }
                    .semantics {
                        contentDescription = "Page ${index + 1} of $pageCount"
                    }
                    .clickable(
                        interactionSource = rippleClip,
                        indication = LocalIndication.current,
                        role = Role.Button
                    ) {
                        if (!isSelected) onPageSelected(index)
                    }
            )
        }

        if (showPageLabel) {
            Text(
                text = "${safeCurrentPage + 1}/$pageCount",
                style = MaterialTheme.typography.labelMedium,
                color = LocalWallColors.current.textSecondary
            )
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0A0A0A)
@Composable
private fun PageIndicatorPreview() {
    LedgerTheme {
        PageIndicator(
            pageCount = 6,
            currentPage = 2,
            onPageSelected = {},
            showPageLabel = true
        )
    }
}

