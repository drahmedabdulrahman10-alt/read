package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

private val QiraaLightColorScheme = lightColorScheme(
    primary = LearnerBlue,
    onPrimary = WarmSurface,
    primaryContainer = LearnerBlueContainer,
    onPrimaryContainer = OnLearnerBlueContainer,
    secondary = DeepNavy,
    onSecondary = WarmSurface,
    secondaryContainer = WarmSurfaceVariant,
    onSecondaryContainer = DeepNavy,
    tertiary = CalmAmber,
    onTertiary = WarmSurface,
    tertiaryContainer = CalmAmberContainer,
    onTertiaryContainer = DeepNavy,
    error = CorrectionRed,
    onError = WarmSurface,
    errorContainer = CorrectionRedContainer,
    onErrorContainer = CorrectionRed,
    background = WarmOffWhite,
    onBackground = DeepNavy,
    surface = WarmSurface,
    onSurface = DeepNavy,
    surfaceVariant = WarmSurfaceVariant,
    onSurfaceVariant = MutedNavy,
    outline = WarmBorder,
    outlineVariant = WarmBorder
)

private val QiraaShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp)
)

@Composable
fun QiraaWaImlaaTheme(
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(
            colorScheme = QiraaLightColorScheme,
            typography = Typography,
            shapes = QiraaShapes,
            content = content
        )
    }
}
