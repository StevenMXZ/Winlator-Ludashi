package com.winlator.cmod.ui.theme

import android.content.Context
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

internal data class CustomAppearance(
    val background: Int = 0xFF111214.toInt(),
    val surface: Int = 0xFF202226.toInt(),
    val accent: Int = 0xFF8AB4E6.toInt(),
    val corners: Int = 12,
    val borders: Boolean = true,
    val dialogOpacity: Int = 100
) {
    fun normalized() = copy(
        background = background or 0xFF000000.toInt(),
        surface = surface or 0xFF000000.toInt(),
        accent = accent or 0xFF000000.toInt(),
        corners = corners.coerceIn(3, 22),
        dialogOpacity = dialogOpacity.coerceIn(95, 100)
    )
}

internal fun contrastText(color: Color): Color = if (color.luminance() > .179f) Color.Black else Color.White

internal fun customColorScheme(appearance: CustomAppearance): ColorScheme {
    val value = appearance.normalized()
    val background = Color(value.background)
    val surface = Color(value.surface)
    val accent = Color(value.accent)
    val onBackground = contrastText(background)
    val onSurface = contrastText(surface)
    val onAccent = contrastText(accent)
    val variant = lerp(surface, onSurface, .075f)
    val container = lerp(surface, accent, .22f)
    val secondary = lerp(surface, onSurface, .72f)
    val base = if (background.luminance() > .179f) lightColorScheme() else darkColorScheme()
    return base.copy(
        background = background, onBackground = onBackground,
        surface = surface, onSurface = onSurface,
        surfaceVariant = variant, onSurfaceVariant = lerp(variant, contrastText(variant), .85f),
        primary = accent, onPrimary = onAccent, primaryContainer = container,
        onPrimaryContainer = contrastText(container),
        secondary = secondary, onSecondary = contrastText(secondary),
        secondaryContainer = variant, onSecondaryContainer = contrastText(variant),
        tertiary = accent, onTertiary = onAccent,
        tertiaryContainer = container, onTertiaryContainer = contrastText(container),
        outline = lerp(surface, onSurface, .40f),
        outlineVariant = if (value.borders) lerp(surface, onSurface, .16f) else Color.Transparent,
        surfaceDim = background, surfaceBright = variant,
        surfaceContainerLowest = background, surfaceContainerLow = surface,
        surfaceContainer = variant, surfaceContainerHigh = variant,
        surfaceContainerHighest = lerp(surface, onSurface, .12f),
        surfaceTint = accent
    )
}

@Composable
internal fun rememberThemeColors(theme: WinlatorThemeType, context: Context, uiMode: Int): ColorScheme {
    val custom = WinlatorThemeManager.customAppearance()
    val systemMode = android.content.res.Resources.getSystem().configuration.uiMode
    val systemPalette = if (theme == WinlatorThemeType.SYSTEM && android.os.Build.VERSION.SDK_INT >= 31)
        listOf(android.R.color.system_accent1_500, android.R.color.system_accent2_500,
            android.R.color.system_accent3_500, android.R.color.system_neutral1_500,
            android.R.color.system_neutral2_500).map { context.getColor(it) }
        else emptyList()
    return remember(theme, context, uiMode, systemMode, systemPalette, custom) { winlatorColorScheme(theme, context) }
}

@Composable
internal fun activeThemeShapes(theme: WinlatorThemeType): Shapes {
    val radius = if (theme == WinlatorThemeType.CUSTOM) WinlatorThemeManager.customAppearance().corners else 12
    return remember(radius) {
        if (radius == 12) WinlatorShapes else Shapes(
            extraSmall = RoundedCornerShape((radius / 2).coerceAtLeast(2).dp),
            small = RoundedCornerShape((radius - 2).coerceAtLeast(2).dp),
            medium = RoundedCornerShape(radius.dp),
            large = RoundedCornerShape((radius + 4).dp),
            extraLarge = RoundedCornerShape((radius + 8).dp)
        )
    }
}
