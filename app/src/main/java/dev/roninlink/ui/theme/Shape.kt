package dev.roninlink.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/** One corner radius for cards and buttons. */
val Corner = RoundedCornerShape(12.dp)

val AppShapes = Shapes(small = Corner, medium = Corner, large = Corner, extraLarge = Corner)
