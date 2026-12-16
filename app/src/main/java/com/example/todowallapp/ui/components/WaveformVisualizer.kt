package com.example.todowallapp.ui.components

import com.example.todowallapp.ui.theme.LocalWallColors

import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.todowallapp.ui.theme.LedgerTheme
import com.example.todowallapp.ui.theme.WallAnimations
import kotlinx.coroutines.flow.collectLatest

@Composable
fun WaveformVisualizer(
    // A lambda, so the level (many updates a second) is read only here and in the draw below,
    // and the screen holding the waveform never re-runs for it.
    amplitudeLevel: () -> Float,
    isActive: Boolean,
    modifier: Modifier = Modifier,
    // Drawn on the dim behind voice capture the wall passes WallColors.onScrim, because that dim is
    // the same in both themes and the theme's coral is nearly invisible on it in light theme.
    color: Color? = null
) {
    val colors = LocalWallColors.current
    val tint = color ?: colors.accentPrimary
    val infiniteTransition = rememberInfiniteTransition(label = "voice-pulse")

    // Breathing animation for inner dot
    val breathe by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.2f,
        animationSpec = infiniteRepeatable(
            animation = tween(1500, easing = EaseInOut),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breathe"
    )

    // Three pulse rings, staggered 600ms apart
    val ring1 by infiniteTransition.animateFloat(
        initialValue = 0.8f,
        targetValue = 2.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = EaseOut)
        ),
        label = "ring1"
    )
    val ring2 by infiniteTransition.animateFloat(
        initialValue = 0.8f,
        targetValue = 2.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = EaseOut),
            initialStartOffset = StartOffset(600)
        ),
        label = "ring2"
    )
    val ring3 by infiniteTransition.animateFloat(
        initialValue = 0.8f,
        targetValue = 2.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = EaseOut),
            initialStartOffset = StartOffset(1200)
        ),
        label = "ring3"
    )

    val activeAlpha by animateFloatAsState(
        targetValue = if (isActive) 1f else 0f,
        animationSpec = tween(WallAnimations.SHORT),
        label = "active"
    )

    // Smooth the raw amplitude so the visual feels organic rather than jumpy.
    val currentAmplitudeLevel by rememberUpdatedState(amplitudeLevel)
    val smoothedAmplitude = remember { Animatable(amplitudeLevel().coerceIn(0f, 1f)) }
    LaunchedEffect(smoothedAmplitude) {
        snapshotFlow { currentAmplitudeLevel().coerceIn(0f, 1f) }.collectLatest { target ->
            smoothedAmplitude.animateTo(target, tween(180, easing = EaseOut))
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(200.dp)
            .graphicsLayer { alpha = activeAlpha }
    ) {
        // Thin pulse rings and a soft centre dot, all in coral at reduced opacity. The caller
        // draws the "Listening" text, because only it knows what the dim behind it looks like.
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2, size.height / 2)
            val baseRadius = 24.dp.toPx()
            val amp = smoothedAmplitude.value

            // Draw 3 expanding pulse rings — voice amplitude boosts ring opacity.
            val ringAmpBoost = 1f + amp * 2f
            for (scale in floatArrayOf(ring1, ring2, ring3)) {
                val normalizedProgress = ((scale - 0.8f) / 1.7f).coerceIn(0f, 1f)
                val ringAlpha = (1f - normalizedProgress) * 0.10f * ringAmpBoost

                drawCircle(
                    color = tint.copy(alpha = ringAlpha.coerceAtMost(0.4f)),
                    radius = baseRadius * scale,
                    center = center,
                    style = Stroke(width = 1.dp.toPx())
                )
            }

            // Center dot — radial gradient background (48dp diameter = 24dp radius)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        tint.copy(alpha = 0.14f + amp * 0.22f),
                        tint.copy(alpha = 0.04f + amp * 0.10f)
                    ),
                    center = center,
                    radius = 24.dp.toPx()
                ),
                radius = 24.dp.toPx(),
                center = center
            )

            // Center dot border — brightens with voice.
            drawCircle(
                color = tint.copy(alpha = 0.35f + amp * 0.35f),
                radius = 24.dp.toPx(),
                center = center,
                style = Stroke(width = 1.dp.toPx())
            )

            // Inner breathing dot (16dp baseline) — amplitude expands radius and alpha.
            val ampScale = 1f + amp * 1.4f
            drawCircle(
                color = tint.copy(
                    alpha = (0.3f * breathe / 1.2f + amp * 0.4f).coerceAtMost(0.7f)
                ),
                radius = 8.dp.toPx() * breathe * ampScale,
                center = center
            )
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0A0A0A)
@Composable
private fun WaveformVisualizerPreview() {
    LedgerTheme {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0A0A0A))
                .padding(16.dp)
        ) {
            WaveformVisualizer(
                amplitudeLevel = { 0.7f },
                isActive = true
            )
            WaveformVisualizer(
                amplitudeLevel = { 0.7f },
                isActive = false
            )
        }
    }
}
