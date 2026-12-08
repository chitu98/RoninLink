package dev.roninlink.ui.theme

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape

/** 0.25.0 (rider's page mockups, 8 Dec 2026): buttons are filled pills, no outlines. */
val Pill = RoundedCornerShape(50)

/** Main action: filled in the accent colour. [shape] is accepted for old call sites and ignored (always a pill). */
@Composable
fun PillButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    @Suppress("UNUSED_PARAMETER") shape: Shape = Pill,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding, content: @Composable RowScope.() -> Unit,
) = androidx.compose.material3.Button(onClick = onClick, modifier = modifier, enabled = enabled, shape = Pill, contentPadding = contentPadding, content = content)

/** Second action: a grey filled pill (was an outlined button). */
@Composable
fun TonalButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    @Suppress("UNUSED_PARAMETER") shape: Shape = Pill,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding, content: @Composable RowScope.() -> Unit,
) = FilledTonalButton(
    onClick = onClick, modifier = modifier, enabled = enabled, shape = Pill, contentPadding = contentPadding,
    colors = ButtonDefaults.filledTonalButtonColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest, contentColor = MaterialTheme.colorScheme.onSurface,
    ),
    content = content,
)
