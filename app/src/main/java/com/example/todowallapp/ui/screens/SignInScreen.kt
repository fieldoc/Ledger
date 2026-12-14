package com.example.todowallapp.ui.screens

import com.example.todowallapp.ui.theme.LedgerTheme
import com.example.todowallapp.ui.theme.Spacing
import com.example.todowallapp.ui.theme.WallAnimations

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** Shown while signed out. [isLoading] swaps the button for a spinner; [error] appears below it. */
@Composable
fun SignInScreen(
    isLoading: Boolean,
    error: String?,
    onSignInClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    var showContent by remember { mutableStateOf(false) }

    // Animate content appearance
    LaunchedEffect(Unit) {
        delay(300)
        showContent = true
    }

    // The wall is driven by an encoder that sends arrow and Enter keys, so the button has to hold
    // focus for a click to press it. Asked for whenever the button is on screen.
    val signInFocus = remember { FocusRequester() }
    var signInFocused by remember { mutableStateOf(false) }
    LaunchedEffect(isLoading) {
        if (!isLoading) {
            delay(350)
            try {
                signInFocus.requestFocus()
            } catch (e: IllegalStateException) {
                // The button was not placed yet; touch still works.
            }
        }
    }

    val contentAlpha by animateFloatAsState(
        targetValue = if (showContent) 1f else 0f,
        animationSpec = tween(WallAnimations.LONG),
        label = "contentAlpha"
    )

    // Centred when the window is tall, scrolls when it is short (a phone held sideways).
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(scheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.gutter, vertical = Spacing.xxl)
            .alpha(contentAlpha),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        // App title: 28 sp bold in either type scale.
        Text(
            text = "Ledger",
            style = MaterialTheme.typography.headlineLarge.copy(
                fontSize = 28.sp,
                lineHeight = 34.sp,
                fontWeight = FontWeight.Bold
            ),
            color = scheme.onBackground,
            maxLines = 1
        )

        Spacer(modifier = Modifier.height(Spacing.s))

        Text(
            text = "Your tasks, held in place",
            style = MaterialTheme.typography.bodyLarge,
            color = scheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(Spacing.xl))

        // One white (light) or raised (dark) card holds the explanation and the main action.
        val cardShape = MaterialTheme.shapes.large
        Column(
            modifier = Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .clip(cardShape)
                .background(scheme.surface)
                .border(1.dp, scheme.outlineVariant, cardShape)
                .padding(Spacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Connect to Google Tasks to sync your tasks automatically.",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(Spacing.xl))

            // Sign in button: the one filled button on this screen.
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(48.dp),
                    color = scheme.primary,
                    strokeWidth = 3.dp
                )
            } else {
                Button(
                    onClick = onSignInClick,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .focusRequester(signInFocus)
                        .onFocusChanged { signInFocused = it.isFocused }
                        // A clear edge while it holds the encoder's focus (0 dp would draw a hairline).
                        .then(
                            if (signInFocused) {
                                Modifier.border(3.dp, scheme.onBackground, MaterialTheme.shapes.medium)
                            } else {
                                Modifier
                            }
                        )
                ) {
                    Text(
                        text = "Sign in with Google",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1
                    )
                }
            }

            // Error message
            if (error != null) {
                Spacer(modifier = Modifier.height(Spacing.l))
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.error,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0A0A0A)
@Composable
private fun SignInScreenPreview() {
    LedgerTheme {
        SignInScreen(
            isLoading = false,
            error = null,
            onSignInClick = {}
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0A0A0A)
@Composable
private fun SignInScreenLoadingPreview() {
    LedgerTheme {
        SignInScreen(
            isLoading = true,
            error = null,
            onSignInClick = {}
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0A0A0A)
@Composable
private fun SignInScreenErrorPreview() {
    LedgerTheme {
        SignInScreen(
            isLoading = false,
            error = "Sign-in failed. Please try again.",
            onSignInClick = {}
        )
    }
}


