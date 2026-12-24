package com.winlator.cmod.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.winlator.cmod.ui.theme.accentSliderColors
import com.winlator.cmod.ui.theme.accentSwitchColors
import com.winlator.cmod.ui.theme.controlAccentColor
import com.winlator.cmod.ui.theme.destructiveColor
import com.winlator.cmod.ui.theme.hairlineColor
import com.winlator.cmod.ui.theme.sidebarCardFillColor

internal object SidebarDimens {
    val CardGap = 8.dp
    val TitleGap = 10.dp
    val CardPaddingH = 12.dp
    val CardPaddingV = 10.dp
    val StandaloneRowHeight = 46.dp
    val InlineRowHeight = 42.dp
    val FieldHeight = 42.dp
}

@Composable internal fun sidebarCardShape() = MaterialTheme.shapes.large
@Composable internal fun sidebarMenuShape() = MaterialTheme.shapes.medium
@Composable internal fun sidebarFieldShape() = MaterialTheme.shapes.small

internal object SidebarText {
    @Composable fun title(): TextStyle =
        MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)

    @Composable fun section(): TextStyle =
        MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)

    @Composable fun row(): TextStyle =
        MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 18.sp)

    @Composable fun value(): TextStyle =
        MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)

    @Composable fun caption(): TextStyle =
        MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp, lineHeight = 16.sp)

    @Composable fun small(): TextStyle =
        MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp, lineHeight = 16.sp)
}

@Composable
internal fun SidebarPanelTitle(text: String) {
    Text(
        text = text,
        style = SidebarText.title(),
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
    Spacer(Modifier.height(SidebarDimens.TitleGap))
}

@Composable
internal fun SidebarSectionTitle(text: String) {
    Text(text = text, style = SidebarText.section(), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun SidebarCaption(text: String) {
    Text(text = text, style = SidebarText.caption(), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun SidebarGap() {
    Spacer(Modifier.height(SidebarDimens.CardGap))
}

@Composable
internal fun Modifier.sidebarCardSurface(): Modifier {
    val shape = sidebarCardShape()
    return this
        .clip(shape)
        .background(sidebarCardFillColor())
        .border(BorderStroke(1.dp, hairlineColor()), shape)
}

@Composable
internal fun SidebarPanelCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .sidebarCardSurface()
            .padding(horizontal = SidebarDimens.CardPaddingH, vertical = SidebarDimens.CardPaddingV),
        content = content
    )
}

@Composable
internal fun SidebarActionRow(
    label: String,
    enabled: Boolean = true,
    accent: Boolean = false,
    trailingIcon: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    val textColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        accent -> controlAccentColor()
        else -> MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = SidebarDimens.StandaloneRowHeight)
            .sidebarCardSurface()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = SidebarDimens.CardPaddingH, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = if (accent) SidebarText.row().copy(fontWeight = FontWeight.SemiBold) else SidebarText.row(),
            color = textColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (trailingIcon != null) {
            Spacer(Modifier.width(8.dp))
            trailingIcon()
        }
    }
}

@Composable
internal fun SidebarInlineToggleRow(
    label: String,
    checked: Boolean,
    enabled: Boolean = true,
    labelStyle: TextStyle = SidebarText.row(),
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = SidebarDimens.InlineRowHeight)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f).padding(end = 8.dp),
            style = labelStyle,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Box(Modifier.width(44.dp), contentAlignment = Alignment.CenterEnd) {
            Switch(
                checked = checked,
                onCheckedChange = null,
                modifier = Modifier.graphicsLayer { scaleX = 0.84f; scaleY = 0.84f },
                enabled = enabled,
                colors = accentSwitchColors()
            )
        }
    }
}

@Composable
internal fun SidebarToggleRow(
    label: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = SidebarDimens.StandaloneRowHeight)
            .sidebarCardSurface()
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(start = SidebarDimens.CardPaddingH, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f).padding(end = 6.dp),
            style = SidebarText.row(),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Box(Modifier.width(44.dp), contentAlignment = Alignment.CenterEnd) {
            Switch(
                checked = checked,
                onCheckedChange = null,
                modifier = Modifier.graphicsLayer { scaleX = 0.84f; scaleY = 0.84f },
                enabled = enabled,
                colors = accentSwitchColors()
            )
        }
    }
}

@Composable
internal fun SidebarSlider(
    label: String,
    valueText: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    enabled: Boolean = true,
    onValueChangeFinished: (() -> Unit)? = null
) {
    val accent = controlAccentColor().copy(alpha = if (enabled) 1f else 0.38f)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = SidebarText.value(),
            color = accent,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (valueText.isNotEmpty()) {
            Spacer(Modifier.width(6.dp))
            Text(text = valueText, style = SidebarText.value(), color = accent)
        }
    }
    Slider(
        value = value,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        valueRange = valueRange,
        enabled = enabled,
        colors = accentSliderColors()
    )
}

@Composable
internal fun SidebarMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier.widthIn(min = 160.dp, max = 300.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier.heightIn(max = 360.dp),
        offset = DpOffset(0.dp, 4.dp),
        shape = sidebarMenuShape(),
        containerColor = MaterialTheme.colorScheme.surface,
        content = content
    )
}

@Composable
internal fun SidebarChoiceItem(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val accent = controlAccentColor()
    val color = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        selected -> accent
        else -> MaterialTheme.colorScheme.onSurface
    }
    DropdownMenuItem(
        enabled = enabled,
        text = {
            Text(
                text = label,
                color = color,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        trailingIcon = { if (selected) Icon(Icons.Outlined.Check, contentDescription = null, tint = accent) },
        onClick = onClick
    )
}

@Composable
internal fun SidebarActionItem(
    label: String,
    leadingIcon: (@Composable () -> Unit)? = null,
    destructive: Boolean = false,
    onClick: () -> Unit
) {
    val tint = if (destructive) destructiveColor() else MaterialTheme.colorScheme.onSurface
    DropdownMenuItem(
        text = { Text(text = label, style = MaterialTheme.typography.bodyMedium, color = tint) },
        leadingIcon = leadingIcon,
        onClick = onClick
    )
}

@Composable
internal fun SidebarDropdownField(
    caption: String?,
    options: List<String>,
    selectedIndex: Int,
    enabled: Boolean = true,
    disabledIndices: Set<Int> = emptySet(),
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = sidebarFieldShape()
    Column(modifier = modifier.fillMaxWidth()) {
        if (caption != null) {
            SidebarCaption(caption)
            Spacer(Modifier.height(6.dp))
        }
        SidebarDropdown(
            options = options,
            selectedIndex = selectedIndex,
            enabled = enabled,
            disabledIndices = disabledIndices,
            onSelect = onSelect,
            anchorModifier = Modifier
                .height(SidebarDimens.FieldHeight)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surface)
                .border(BorderStroke(1.dp, hairlineColor()), shape),
            anchorPadding = PaddingValues(start = 12.dp, end = 8.dp)
        )
    }
}

@Composable
internal fun SidebarDropdownCard(
    caption: String?,
    options: List<String>,
    selectedIndex: Int,
    enabled: Boolean = true,
    disabledIndices: Set<Int> = emptySet(),
    onSelect: (Int) -> Unit
) {
    SidebarDropdown(
        options = options,
        selectedIndex = selectedIndex,
        enabled = enabled,
        disabledIndices = disabledIndices,
        onSelect = onSelect,
        anchorModifier = Modifier
            .heightIn(min = SidebarDimens.StandaloneRowHeight)
            .sidebarCardSurface(),
        anchorPadding = PaddingValues(
            start = SidebarDimens.CardPaddingH, end = 8.dp, top = 6.dp, bottom = 6.dp
        ),
        anchorCaption = caption
    )
}

@Composable
private fun SidebarDropdown(
    options: List<String>,
    selectedIndex: Int,
    enabled: Boolean,
    disabledIndices: Set<Int>,
    onSelect: (Int) -> Unit,
    anchorModifier: Modifier,
    anchorPadding: PaddingValues,
    anchorCaption: String? = null
) {
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(anchorModifier)
                .clickable(enabled = enabled && options.isNotEmpty()) { expanded = true }
                .padding(anchorPadding),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                if (anchorCaption != null) SidebarCaption(anchorCaption)
                Text(
                    text = options.getOrElse(selectedIndex) { options.firstOrNull().orEmpty() },
                    style = SidebarText.row(),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Outlined.KeyboardArrowDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.38f),
                modifier = Modifier.size(20.dp)
            )
        }
        SidebarMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEachIndexed { index, label ->
                SidebarChoiceItem(
                    label = label,
                    selected = index == selectedIndex,
                    enabled = index !in disabledIndices
                ) {
                    expanded = false
                    onSelect(index)
                }
            }
        }
    }
}
