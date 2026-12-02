package dev.roninlink.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight

val AppTypography = Typography()

/** Live values (speed, km/l, counters): tabular digits so numbers don't jiggle as they change. */
val Tnum = TextStyle(fontFeatureSettings = "tnum")
val LiveValue = TextStyle(fontFeatureSettings = "tnum", fontWeight = FontWeight.SemiBold)
