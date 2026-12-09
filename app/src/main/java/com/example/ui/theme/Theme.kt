package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val LazDarkColorScheme = darkColorScheme(
    primary = LazCyanCore,
    onPrimary = LazVoidBlack,
    primaryContainer = LazNavyElevated,
    onPrimaryContainer = LazCyanCore,
    secondary = LazElectricBlue,
    onSecondary = LazTextPrimary,
    secondaryContainer = ColorTokens.SecondaryContainer,
    onSecondaryContainer = LazTextPrimary,
    tertiary = LazPurpleBright,
    onTertiary = LazVoidBlack,
    tertiaryContainer = ColorTokens.TertiaryContainer,
    onTertiaryContainer = LazTextPrimary,
    background = LazNavyDeep,
    onBackground = LazTextPrimary,
    surface = LazNavySurface,
    onSurface = LazTextPrimary,
    surfaceVariant = LazNavyElevated,
    onSurfaceVariant = LazTextSecondary,
    outline = LazNavyBorder,
    outlineVariant = ColorTokens.OutlineVariant,
    error = LazCoralError,
    onError = LazVoidBlack,
    errorContainer = ColorTokens.ErrorContainer,
    onErrorContainer = LazCoralError
)

private object ColorTokens {
    val SecondaryContainer = androidx.compose.ui.graphics.Color(0xFF172554)
    val TertiaryContainer = androidx.compose.ui.graphics.Color(0xFF2E1065)
    val OutlineVariant = androidx.compose.ui.graphics.Color(0xFF162038)
    val ErrorContainer = androidx.compose.ui.graphics.Color(0xFF3B0A18)
}

val LazShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun LazAiTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = LazDarkColorScheme,
        typography = LazTypography,
        shapes = LazShapes,
        content = content
    )
}
