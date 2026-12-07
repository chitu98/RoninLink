package dev.roninlink.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/** One corner radius for cards and buttons. */
val Corner = RoundedCornerShape(16.dp)    // 0.23.0: rounder, like the reference

val AppShapes = Shapes(small = Corner, medium = Corner, large = Corner, extraLarge = Corner)
