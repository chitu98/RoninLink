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
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape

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

/**
 * 0.25.1: text fields are grey and filled, no outline (mockup). Same parameters as the OutlinedTextField calls it
 * replaced; [shape] is ignored. [leading] e.g. the search magnifier.
 */
@Composable
fun SoftField(
    value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier,
    label: (@Composable () -> Unit)? = null, singleLine: Boolean = false,
    keyboardOptions: androidx.compose.foundation.text.KeyboardOptions = androidx.compose.foundation.text.KeyboardOptions.Default,
    textStyle: androidx.compose.ui.text.TextStyle = androidx.compose.material3.LocalTextStyle.current,
    visualTransformation: androidx.compose.ui.text.input.VisualTransformation = androidx.compose.ui.text.input.VisualTransformation.None,
    @Suppress("UNUSED_PARAMETER") shape: Shape = Pill,
    leading: (@Composable () -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    val none = androidx.compose.ui.graphics.Color.Transparent
    androidx.compose.material3.TextField(
        value = value, onValueChange = onValueChange, modifier = modifier, label = label, singleLine = singleLine,
        keyboardOptions = keyboardOptions, textStyle = textStyle, visualTransformation = visualTransformation,
        leadingIcon = leading, shape = RoundedCornerShape(16.dp),
        colors = androidx.compose.material3.TextFieldDefaults.colors(
            focusedContainerColor = c.surfaceContainerHigh, unfocusedContainerColor = c.surfaceContainerHigh,
            disabledContainerColor = c.surfaceContainerHigh,
            focusedIndicatorColor = none, unfocusedIndicatorColor = none, disabledIndicatorColor = none,
            focusedLabelColor = c.primary, cursorColor = c.primary,
        ),
    )
}

/** 0.25.1: a thin track with a round knob (Material's thick bar slider looked heavy, rider 8 Dec). */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun AppSlider(
    value: Float, onValueChange: (Float) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f, steps: Int = 0, onValueChangeFinished: (() -> Unit)? = null,
) {
    val accentC = MaterialTheme.colorScheme.primary
    val rest = MaterialTheme.colorScheme.surfaceContainerHighest
    androidx.compose.material3.Slider(
        value = value, onValueChange = onValueChange, modifier = modifier, enabled = enabled, valueRange = valueRange,
        steps = steps, onValueChangeFinished = onValueChangeFinished,
        thumb = { androidx.compose.foundation.layout.Box(Modifier.size(22.dp).background(accentC, CircleShape)) },
        track = { st ->
            val span = (st.valueRange.endInclusive - st.valueRange.start).takeIf { it > 0f } ?: 1f
            val f = ((st.value - st.valueRange.start) / span).coerceIn(0f, 1f)
            androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                val y = size.height / 2
                drawLine(rest, androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(size.width, y), size.height, androidx.compose.ui.graphics.StrokeCap.Round)
                drawLine(accentC, androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(size.width * f, y), size.height, androidx.compose.ui.graphics.StrokeCap.Round)
            }
        },
    )
}
