package com.example.todowallapp.ui.theme

import android.app.Activity
import android.view.Window
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val CoralLight: ColorScheme = lightColorScheme(
    primary = Color(0xFFB83E25),            // deep coral: filled buttons, links
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFE2D9),   // blush
    onPrimaryContainer = Color(0xFF6B1F0E),
    secondary = Color(0xFF8A2C19),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFE2D9), // tonal buttons, nav indicator
    onSecondaryContainer = Color(0xFF8A2C19),
    tertiary = Color(0xFF9A5B00),           // warnings
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFF6E3C8),  // small "Soon" / "Catch up" labels
    onTertiaryContainer = Color(0xFF5A3B00),
    background = Color(0xFFF4EEEB),         // warm grey screen
    onBackground = Color(0xFF1C1715),
    surface = Color(0xFFFFFFFF),            // the white groups
    onSurface = Color(0xFF1C1715),
    surfaceVariant = Color(0xFFE9E0DC),     // segmented control track
    onSurfaceVariant = Color(0xFF6E625D),
    surfaceTint = Color(0xFFB83E25),
    inverseSurface = Color(0xFF2E2623),
    inverseOnSurface = Color(0xFFF6EEEA),
    inversePrimary = Color(0xFFFF8A6F),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    outline = Color(0xFF8F837E),
    outlineVariant = Color(0xFFE3D9D4),     // dividers, card and bubble outlines
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFE6DFDB),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),    // cards and groups (= surface)
    surfaceContainer = Color(0xFFF9F4F2),       // nav bar
    surfaceContainerHigh = Color(0xFFF3EDEA),   // suggested words, dialogs
    surfaceContainerHighest = Color(0xFFEAE2DE), // switch track, used words
)

private val CoralDark: ColorScheme = darkColorScheme(
    primary = Color(0xFFFF8A6F),
    onPrimary = Color(0xFF3A0F05),
    primaryContainer = Color(0xFF4A2118),
    onPrimaryContainer = Color(0xFFFFD9CF),
    secondary = Color(0xFFFFB4A2),
    onSecondary = Color(0xFF3A0F05),
    secondaryContainer = Color(0xFF4A2118),
    onSecondaryContainer = Color(0xFFFFD9CF),
    tertiary = Color(0xFFF2C06B),
    onTertiary = Color(0xFF3A2600),
    tertiaryContainer = Color(0xFF4A3818),
    onTertiaryContainer = Color(0xFFF5DFA8),
    background = Color(0xFF15110F),
    onBackground = Color(0xFFF3EAE6),
    surface = Color(0xFF2A2220),
    onSurface = Color(0xFFF3EAE6),
    surfaceVariant = Color(0xFF3A302C),
    onSurfaceVariant = Color(0xFFC2B5AF),
    surfaceTint = Color(0xFFFF8A6F),
    inverseSurface = Color(0xFFF3EAE6),
    inverseOnSurface = Color(0xFF1C1715),
    inversePrimary = Color(0xFFB83E25),
    error = Color(0xFFFFB4A9),
    onError = Color(0xFF561E18),
    errorContainer = Color(0xFF73332D),
    onErrorContainer = Color(0xFFFFDAD6),
    outline = Color(0xFF9A8C86),
    outlineVariant = Color(0xFF4A3F3B),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF3A302D),
    surfaceDim = Color(0xFF15110F),
    surfaceContainerLowest = Color(0xFF100C0B),
    surfaceContainerLow = Color(0xFF2A2220),    // cards and groups (= surface)
    surfaceContainer = Color(0xFF211A18),       // nav bar
    surfaceContainerHigh = Color(0xFF352C29),   // suggested words, dialogs
    surfaceContainerHighest = Color(0xFF403633), // switch track, used words
)

/** Material 3 corner sizes: 4, 8, 12, 16, 28 dp. Cards use large, groups and tiles medium, chips small. */
private val CoralShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun LedgerTheme(
    darkTheme: Boolean = true,
    phone: Boolean = false,
    content: @Composable () -> Unit
) {
    val wallColors = if (darkTheme) darkWallColors() else lightWallColors()
    val colorScheme = if (darkTheme) CoralDark else CoralLight

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            setSystemBarColors(window, wallColors.surfaceBackground.toArgb())

            val insetsController = WindowCompat.getInsetsController(window, view)
            val isLightBars = !darkTheme
            insetsController.isAppearanceLightStatusBars = isLightBars
            insetsController.isAppearanceLightNavigationBars = isLightBars
        }
    }

    CompositionLocalProvider(LocalWallColors provides wallColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            shapes = CoralShapes,
            typography = if (phone) PhoneTypography else WallTypography,
            content = content
        )
    }
}

/**
 * Paints the status and navigation bars in the wall background colour.
 *
 * The bar-colour setters are deprecated because they have no effect once an app draws edge to edge
 * (the default when targeting SDK 36). targetSdk is still 35, and switching to edge to edge would
 * change how the wall looks, so the calls stay until that move is decided on purpose.
 */
@Suppress("DEPRECATION")
private fun setSystemBarColors(window: Window, color: Int) {
    window.statusBarColor = color
    window.navigationBarColor = color
}

// Custom shape definitions for the app
object WallShapes {
    val CardCornerRadius = 10 // dp
    val SmallCornerRadius = 6 // dp
    val MediumCornerRadius = 12 // dp
    val LargeCornerRadius = 16 // dp
}

// Animation durations for consistent feel
object WallAnimations {
    const val SHORT = 200
    const val MEDIUM = 300
    const val LONG = 350
    const val STAGGER_ENTER = 40
    const val STAGGER_EXIT = 25
}
