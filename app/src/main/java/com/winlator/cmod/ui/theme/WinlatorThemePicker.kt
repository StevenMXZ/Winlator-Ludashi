package com.winlator.cmod.ui.theme

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Tune
import com.winlator.cmod.R
import com.winlator.cmod.ui.uiStr
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private val selectableThemes = listOf(WinlatorThemeType.BLACK, WinlatorThemeType.AMOLED,
    WinlatorThemeType.WHITE, WinlatorThemeType.SYSTEM)

@Composable
fun WinlatorThemeChoices(selected: WinlatorThemeType, onSelected: (WinlatorThemeType) -> Unit,
                        modifier: Modifier = Modifier, compact: Boolean = false) {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    var editing by remember { mutableStateOf(false) }
    val slots = WinlatorThemeManager.customSlots()
    val activeSlot = WinlatorThemeManager.activeCustomSlot()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    if (compact) {
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(4.dp).selectableGroup()) {
                selectableThemes.forEach { theme ->
                    val colors = rememberThemeColors(theme, context, config.uiMode)
                    val chosen = theme == selected
                    Surface(Modifier.fillMaxWidth().selectable(chosen, role = Role.RadioButton, onClick = {
                        if (theme == WinlatorThemeType.CUSTOM) editing = true else onSelected(theme)
                    }), shape = MaterialTheme.shapes.medium,
                        color = if (chosen) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Surface(Modifier.size(44.dp), shape = RoundedCornerShape(8.dp), color = colors.background,
                                border = BorderStroke(1.dp, colors.outlineVariant)) {
                                Column(Modifier.padding(4.dp), verticalArrangement = Arrangement.Bottom) {
                                    Box(Modifier.fillMaxWidth().height(18.dp).background(colors.surface, RoundedCornerShape(3.dp)), contentAlignment = Alignment.Center) {
                                        if (theme == WinlatorThemeType.SYSTEM) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                                listOf(colors.primary, colors.secondary, colors.tertiary).forEach { tone ->
                                                    Box(Modifier.size(8.dp).background(tone, CircleShape))
                                                }
                                            }
                                        } else Box(Modifier.width(18.dp).height(5.dp).background(colors.primary, CircleShape))
                                    }
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Text(theme.displayName, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            if (theme == WinlatorThemeType.CUSTOM) Icon(Icons.Outlined.Tune, null, Modifier.size(18.dp))
                            else if (chosen) Icon(Icons.Outlined.Check, null, Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    } else BoxWithConstraints(Modifier.fillMaxWidth()) {
    val columns = if (maxWidth >= 540.dp) 3 else 2
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        selectableThemes.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { theme ->
                    val colors = rememberThemeColors(theme, context, config.uiMode)
                    ThemeChoiceCard(theme, colors, theme == selected, Modifier.weight(1f)) {
                        if (theme == WinlatorThemeType.CUSTOM) editing = true else onSelected(theme)
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    }
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                listOf(WinlatorThemeType.BLUE, WinlatorThemeType.RED, WinlatorThemeType.PURPLE).forEach { theme ->
                    val colors = rememberThemeColors(theme, context, config.uiMode)
                    ThemeSwatch(theme.displayName, colors.primary, selected == theme) { onSelected(theme) }
                }
                val label = uiStr(R.string.ui_ludashi_custom)
                Column(Modifier.clickable { editing = true }.padding(horizontal = 4.dp, vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(40.dp).clip(CircleShape).background(Brush.sweepGradient(listOf(
                        Color(0xFFF45151), Color(0xFFF5D55E), Color(0xFF64CE83), Color(0xFF54C8E8),
                        Color(0xFF6688F0), Color(0xFFD577D7), Color(0xFFF45151)
                    ))), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Tune, label, tint = Color.Black, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.height(5.dp))
                    Text(label, style = MaterialTheme.typography.labelSmall)
                }
            }
            if (slots.any { it != null }) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    slots.forEachIndexed { slot, appearance ->
                        if (appearance != null) ThemeSwatch(uiStr(R.string.ui_ludashi_custom_slot, slot + 1),
                            Color(appearance.accent), selected == WinlatorThemeType.CUSTOM && activeSlot == slot) {
                            WinlatorThemeManager.selectCustomSlot(context, slot)
                            onSelected(WinlatorThemeType.CUSTOM)
                        }
                    }
                }
            }
        }
    }
    }
    if (editing) CustomAppearanceDialog(
        slots = slots,
        initialSlot = slots.indexOfFirst { it == null }.takeIf { it >= 0 } ?: activeSlot,
        onDismiss = { editing = false },
        onApply = { slot, appearance ->
            WinlatorThemeManager.setCustomAppearance(context, appearance, slot)
            onSelected(WinlatorThemeType.CUSTOM)
            editing = false
        }
    )
}

@Composable
private fun ThemeSwatch(label: String, color: Color, selected: Boolean, onClick: () -> Unit) {
    Column(Modifier.selectable(selected, role = Role.RadioButton, onClick = onClick)
        .padding(horizontal = 3.dp, vertical = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(Modifier.size(40.dp), shape = CircleShape, color = color,
            border = BorderStroke(if (selected) 2.dp else 1.dp, MaterialTheme.colorScheme.outline)) {
            Box(contentAlignment = Alignment.Center) {
                if (selected) Icon(Icons.Outlined.Check, null, tint = contrastText(color), modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

@Composable
private fun ThemeChoiceCard(theme: WinlatorThemeType, colors: androidx.compose.material3.ColorScheme,
                            selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Surface(modifier = modifier.selectable(selected, role = Role.RadioButton, onClick = onClick),
        shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(if (selected) 2.dp else 1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            AppearancePreview(colors, Modifier.fillMaxWidth().height(88.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(theme.displayName, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
                if (theme == WinlatorThemeType.CUSTOM) Icon(Icons.Outlined.Tune, null, Modifier.size(16.dp))
                else if (selected) Icon(Icons.Outlined.Check, null, Modifier.size(16.dp))
            }
        }
    }
}

@Composable
internal fun AppearancePreview(colors: androidx.compose.material3.ColorScheme, modifier: Modifier = Modifier) {
    Surface(modifier, color = colors.background, contentColor = colors.onBackground,
        shape = RoundedCornerShape(9.dp), border = BorderStroke(1.dp, colors.outlineVariant)) {
        Column(Modifier.padding(7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(uiStr(R.string.settings), style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                Icon(Icons.Outlined.Settings, null, Modifier.size(12.dp), tint = colors.onBackground)
            }
            Surface(Modifier.fillMaxWidth().weight(1f), color = colors.surface, shape = RoundedCornerShape(5.dp)) {
                Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).height(5.dp).background(colors.onSurfaceVariant, RoundedCornerShape(3.dp)))
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.size(22.dp, 11.dp).background(colors.primary, CircleShape).padding(2.dp)) {
                        Box(Modifier.align(Alignment.CenterEnd).size(7.dp).background(colors.onPrimary, CircleShape))
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Home, null, Modifier.size(12.dp), tint = colors.onBackground)
                Box(Modifier.width(30.dp).height(9.dp).background(colors.primary, RoundedCornerShape(4.dp)))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WinlatorThemePreferenceRow(modifier: Modifier = Modifier) {
    val current = WinlatorThemeManager.currentTheme()
    var expanded by remember { mutableStateOf(false) }

    Surface(
        onClick = { expanded = true },
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = androidx.compose.ui.graphics.Color.Transparent
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(36.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Outlined.Palette, contentDescription = null, modifier = Modifier.size(21.dp))
            }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(uiStr(R.string.theme), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Text(current.displayName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    if (expanded) {
        WinlatorThemePickerSheet(onDismiss = { expanded = false })
    }
}

@Composable
fun WinlatorThemePreferenceCard(modifier: Modifier = Modifier) {
    val current = WinlatorThemeManager.currentTheme()
    var expanded by remember { mutableStateOf(false) }

    Surface(
        onClick = { expanded = true },
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 0.dp
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.58f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Outlined.Palette, contentDescription = null, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(uiStr(R.string.theme), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                Text(current.displayName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    if (expanded) {
        WinlatorThemePickerSheet(onDismiss = { expanded = false })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WinlatorThemePickerSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val current = WinlatorThemeManager.currentTheme()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.background,
            tonalElevation = 0.dp
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 24.dp)
            ) {
                Text(uiStr(R.string.ui_text_41def7a0febe), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    uiStr(R.string.ui_choose_the_winlator_theme_changes_are_applied_immediately),
                    modifier = Modifier.padding(top = 4.dp, bottom = 14.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.size(12.dp))
                WinlatorThemeChoices(
                    selected = current,
                    onSelected = { WinlatorThemeManager.setTheme(context, it) }
                )
            }
        }
}

internal data class ThemePreviewColors(
    val background: Color,
    val surface: Color,
    val accent: Color,
    val outline: Color
)

internal fun winlatorThemePreview(theme: WinlatorThemeType): ThemePreviewColors {
    val colors = winlatorColorScheme(theme)
    return ThemePreviewColors(colors.background, colors.surface, colors.primary, colors.outlineVariant)
}
