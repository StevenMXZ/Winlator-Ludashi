package com.winlator.cmod.steam

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import com.winlator.cmod.ui.theme.WinZTheme

/** Theme-adapted palette helpers for unified Store Hub surfaces. */
internal object SteamOsPalette {
    val Green = Color(0xFF4ADE80)

    val Blue: Color
        @Composable get() = MaterialTheme.colorScheme.primary
    val BlueFocus: Color
        @Composable get() = MaterialTheme.colorScheme.primary
    val BlueContainer: Color
        @Composable get() = MaterialTheme.colorScheme.primaryContainer
    val Background: Color
        @Composable get() = MaterialTheme.colorScheme.background
    val Surface: Color
        @Composable get() = MaterialTheme.colorScheme.surface
    val SurfaceElevated: Color
        @Composable get() = MaterialTheme.colorScheme.surfaceVariant
    val TextPrimary: Color
        @Composable get() = MaterialTheme.colorScheme.onBackground
    val TextSecondary: Color
        @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
    val Outline: Color
        @Composable get() = MaterialTheme.colorScheme.outline
    val OutlineVariant: Color
        @Composable get() = MaterialTheme.colorScheme.outlineVariant
}

/** Adapts Store Hub directly to the user's active Winlator theme instead of forcing blue. */
@Composable
fun StoreTheme(content: @Composable () -> Unit) {
    WinZTheme(content = content)
}

fun Modifier.storeBackground(): Modifier = composed {
    val colors = MaterialTheme.colorScheme
    val isDark = colors.background.luminance() < 0.5f
    val accentTint = colors.primary.copy(alpha = if (isDark) 0.14f else 0.08f).compositeOver(colors.background)
    val midTone = colors.surface.copy(alpha = if (isDark) 0.92f else 0.96f).compositeOver(colors.background)
    background(
        Brush.verticalGradient(
            0.0f to accentTint,
            0.42f to colors.background,
            0.85f to midTone,
            1.0f to colors.background
        )
    )
}

@Composable
internal fun StoreSection(content: @Composable ColumnScope.() -> Unit) {
    OutlinedCard(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = .88f)
        )
    ) {
        content()
    }
}
