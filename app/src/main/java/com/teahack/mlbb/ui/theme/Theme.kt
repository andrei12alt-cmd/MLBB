package com.teahack.mlbb.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

object Mei {
    val Black = Color(0xFF07070A)
    val Panel = Color(0xFF121115)
    val PanelHigh = Color(0xFF1B1912)
    val Gold = Color(0xFFD6B15E)
    val GoldBright = Color(0xFFF3D88B)
    val GoldDim = Color(0xFF8A7340)
    val Line = Color(0xFF3A3220)
    val Text = Color(0xFFF2ECDD)
    val Muted = Color(0xFF9C978A)
    val Ally = Color(0xFFE9C46A)
    val Enemy = Color(0xFFE0525F)
    val Good = Color(0xFF6FCF97)
    val Bad = Color(0xFFE0525F)
    val GoldGradient = Brush.horizontalGradient(listOf(Color(0xFFB8913F), Color(0xFFF3D88B), Color(0xFFB8913F)))
    val PanelGradient = Brush.verticalGradient(listOf(Color(0xFF1A1710), Color(0xFF0E0D10)))
}

@Composable
fun MeiHubTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Mei.Gold, onPrimary = Mei.Black, secondary = Mei.GoldBright, onSecondary = Mei.Black,
            background = Mei.Black, onBackground = Mei.Text, surface = Mei.Panel, onSurface = Mei.Text,
            surfaceVariant = Mei.PanelHigh, onSurfaceVariant = Mei.Muted, outline = Mei.Line,
            secondaryContainer = Mei.PanelHigh, onSecondaryContainer = Mei.GoldBright, error = Mei.Bad
        ),
        content = content
    )
}
