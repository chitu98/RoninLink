package dev.roninlink.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/** Corner radius for small things (fields, tiles); cards use [CardCorner]. */
val Corner = RoundedCornerShape(16.dp)    // 0.23.0: rounder, like the reference
/** 0.25.0: cards as in the page mockups. */
val CardCorner = RoundedCornerShape(22.dp)

// extraSmall is what text fields use (was Material's 4 dp); medium is the Card default
val AppShapes = Shapes(extraSmall = RoundedCornerShape(14.dp), small = Corner, medium = CardCorner, large = CardCorner, extraLarge = CardCorner)
