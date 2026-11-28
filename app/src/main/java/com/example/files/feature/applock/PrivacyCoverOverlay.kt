package com.example.files.feature.applock

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.example.files.R
import com.example.files.core.designsystem.FilesTheme
import com.example.files.core.designsystem.FilesTypography

/**
 * Full-screen privacy cover matching `.privacy` in `files-home.html` (`#privacy`).
 * Shown whenever the window loses focus or goes to background while "Hide preview in recent apps" is enabled.
 */
@Composable
fun PrivacyCoverOverlay(
    visible: Boolean,
    onDismissOnTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FilesTheme.colors
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(80)),
        exit = fadeOut(tween(140))
    ) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(colors.bg)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismissOnTap
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.app_name),
                style = FilesTypography.headlineLarge,
                color = colors.mute
            )
        }
    }
}
