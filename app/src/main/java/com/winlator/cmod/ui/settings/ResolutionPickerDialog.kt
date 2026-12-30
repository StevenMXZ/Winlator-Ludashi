package com.winlator.cmod.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.content.Context
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.winlator.cmod.R
import kotlin.math.roundToInt

private enum class ResolutionCategory { FULLSCREEN, WIDE_16_9, CLASSIC_4_3, MANUAL }

private data class ResolutionPreset(val width: Int, val height: Int, val label: String) {
    val value: String get() = "${width}x${height}"
}

private val FULLSCREEN_HEIGHTS = listOf(360, 480, 540, 720, 864, 900, 1080)

private val FALLBACK_FULLSCREEN_PRESETS = listOf(
    ResolutionPreset(780, 360, "360p"),
    ResolutionPreset(1280, 576, "576p"),
    ResolutionPreset(1600, 720, "720p"),
    ResolutionPreset(1920, 864, "864p"),
    ResolutionPreset(2400, 1080, "1080p")
)

private fun getRealDisplaySize(context: Context): Pair<Int, Int>? {
    return try {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            val w = bounds.width()
            val h = bounds.height()
            if (w > 0 && h > 0) w to h else null
        } else {
            @Suppress("DEPRECATION")
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay?.getRealMetrics(dm)
            if (dm.widthPixels > 0 && dm.heightPixels > 0) dm.widthPixels to dm.heightPixels else null
        }
    } catch (_: Exception) {
        null
    }
}

private fun buildFullscreenPresets(context: Context): List<ResolutionPreset> {
    val size = getRealDisplaySize(context) ?: return FALLBACK_FULLSCREEN_PRESETS
    val longSide = maxOf(size.first, size.second)
    val shortSide = minOf(size.first, size.second)
    if (longSide <= 0 || shortSide <= 0) return FALLBACK_FULLSCREEN_PRESETS
    val aspect = longSide.toDouble() / shortSide.toDouble()
    return FULLSCREEN_HEIGHTS.map { h ->
        val w = (((h * aspect) / 2.0).roundToInt() * 2).coerceIn(160, 7680)
        ResolutionPreset(w, h, "${h}p")
    }.distinctBy { it.value }
}

private val WIDE_16_9_PRESETS = listOf(
    ResolutionPreset(640, 360, "360p"),
    ResolutionPreset(854, 480, "480p"),
    ResolutionPreset(960, 544, "540p"),
    ResolutionPreset(1280, 720, "720p"),
    ResolutionPreset(1366, 768, "768p"),
    ResolutionPreset(1600, 900, "900p"),
    ResolutionPreset(1920, 1080, "1080p")
)

private val CLASSIC_4_3_PRESETS = listOf(
    ResolutionPreset(640, 480, "480p"),
    ResolutionPreset(800, 600, "600p"),
    ResolutionPreset(1024, 768, "768p"),
    ResolutionPreset(1280, 1024, "1024p"),
    ResolutionPreset(1440, 900, "900p")
)

private fun parseResolutionPair(raw: String): Pair<Int, Int>? {
    val normalized = normalizeResolution(raw)
    val parts = normalized.lowercase().split('x')
    if (parts.size != 2) return null
    val w = parts[0].trim().toIntOrNull() ?: return null
    val h = parts[1].trim().toIntOrNull() ?: return null
    return if (w in 160..7680 && h in 120..4320) w to h else null
}

private fun detectCategory(raw: String, fullscreenPresets: List<ResolutionPreset>): ResolutionCategory {
    val normalized = normalizeResolution(raw)
    if (fullscreenPresets.any { it.value.equals(normalized, true) }) return ResolutionCategory.FULLSCREEN
    if (WIDE_16_9_PRESETS.any { it.value.equals(normalized, true) }) return ResolutionCategory.WIDE_16_9
    if (CLASSIC_4_3_PRESETS.any { it.value.equals(normalized, true) }) return ResolutionCategory.CLASSIC_4_3
    return ResolutionCategory.MANUAL
}

internal fun formatResolutionSummary(raw: String, screenEntries: List<String>): String {
    val normalized = normalizeResolution(raw)
    val match = screenEntries.firstOrNull { normalizeResolution(it).equals(normalized, true) }
    if (match != null && !match.equals("Custom", true)) return match
    val pair = parseResolutionPair(normalized)
    return if (pair != null) "${pair.first}x${pair.second}" else raw
}

@Composable
internal fun ResolutionSettingRow(
    label: String,
    currentResolution: String,
    screenEntries: List<String>,
    onResolutionSelected: (String) -> Unit
) {
    val context = LocalContext.current
    val fullscreenPresets = remember(context) { buildFullscreenPresets(context) }
    var showDialog by remember { mutableStateOf(false) }
    val pair = remember(currentResolution) { parseResolutionPair(currentResolution) }
    val aspectTag = remember(currentResolution, fullscreenPresets) {
        when (detectCategory(currentResolution, fullscreenPresets)) {
            ResolutionCategory.FULLSCREEN -> "Wide"
            ResolutionCategory.WIDE_16_9 -> "16:9"
            ResolutionCategory.CLASSIC_4_3 -> "4:3"
            ResolutionCategory.MANUAL -> "Custom"
        }
    }
    val valueText = remember(currentResolution, pair) {
        if (pair != null) "${pair.first} × ${pair.second}" else formatResolutionSummary(currentResolution, screenEntries)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { showDialog = true }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                ) {
                    Text(
                        text = aspectTag,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        maxLines = 1
                    )
                }
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }

    if (showDialog) {
        ResolutionPickerDialog(
            title = label,
            currentResolution = currentResolution,
            onDismiss = { showDialog = false },
            onSelect = { chosen ->
                onResolutionSelected(chosen)
            }
        )
    }
}

@Composable
internal fun ResolutionPickerDialog(
    title: String,
    currentResolution: String,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    val context = LocalContext.current
    val fullscreenPresets = remember(context) { buildFullscreenPresets(context) }
    val initialPair = remember(currentResolution) { parseResolutionPair(currentResolution) ?: (1280 to 720) }
    var selectedWidth by remember(currentResolution) { mutableStateOf(initialPair.first) }
    var selectedHeight by remember(currentResolution) { mutableStateOf(initialPair.second) }
    var category by remember(currentResolution, fullscreenPresets) { mutableStateOf(detectCategory(currentResolution, fullscreenPresets)) }
    var manualWidth by remember(currentResolution) { mutableStateOf(initialPair.first.toString()) }
    var manualHeight by remember(currentResolution) { mutableStateOf(initialPair.second.toString()) }

    val activePresets = when (category) {
        ResolutionCategory.FULLSCREEN -> fullscreenPresets
        ResolutionCategory.WIDE_16_9 -> WIDE_16_9_PRESETS
        ResolutionCategory.CLASSIC_4_3 -> CLASSIC_4_3_PRESETS
        ResolutionCategory.MANUAL -> emptyList()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.86f)
                .widthIn(max = 460.dp),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header with centered title and close button
                Box(Modifier.fillMaxWidth()) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.align(Alignment.Center)
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.ui_done),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // Current resolution display pill
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = selectedWidth.toString(),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "  ×  ",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = selectedHeight.toString(),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                // Aspect ratio selector strip
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AspectOptionCard(
                            label = stringResource(R.string.ui_aspect_fullscreen),
                            selected = category == ResolutionCategory.FULLSCREEN,
                            fillFraction = 1f,
                            modifier = Modifier.weight(1f)
                        ) { category = ResolutionCategory.FULLSCREEN }

                        AspectOptionCard(
                            label = "16:9",
                            selected = category == ResolutionCategory.WIDE_16_9,
                            fillFraction = 0.78f,
                            modifier = Modifier.weight(1f)
                        ) { category = ResolutionCategory.WIDE_16_9 }

                        AspectOptionCard(
                            label = "4:3",
                            selected = category == ResolutionCategory.CLASSIC_4_3,
                            fillFraction = 0.56f,
                            modifier = Modifier.weight(1f)
                        ) { category = ResolutionCategory.CLASSIC_4_3 }

                        AspectOptionCard(
                            label = stringResource(R.string.ui_aspect_manual),
                            selected = category == ResolutionCategory.MANUAL,
                            fillFraction = 0.66f,
                            modifier = Modifier.weight(1f)
                        ) {
                            manualWidth = selectedWidth.toString()
                            manualHeight = selectedHeight.toString()
                            category = ResolutionCategory.MANUAL
                        }
                    }
                }

                // Presets row or Manual W x H inputs
                if (category != ResolutionCategory.MANUAL) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        activePresets.forEach { preset ->
                            val isSelected = selectedWidth == preset.width && selectedHeight == preset.height
                            Surface(
                                onClick = {
                                    selectedWidth = preset.width
                                    selectedHeight = preset.height
                                    onSelect(preset.value)
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                border = BorderStroke(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                )
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = preset.label,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "${preset.width}×${preset.height}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                } else {
                    val parsedW = manualWidth.trim().toIntOrNull()
                    val parsedH = manualHeight.trim().toIntOrNull()
                    val valid = parsedW != null && parsedH != null && parsedW in 160..7680 && parsedH in 120..4320
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = manualWidth,
                            onValueChange = { s -> manualWidth = s.filter { it.isDigit() }.take(4) },
                            label = { Text(stringResource(R.string.width)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "×",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        OutlinedTextField(
                            value = manualHeight,
                            onValueChange = { s -> manualHeight = s.filter { it.isDigit() }.take(4) },
                            label = { Text(stringResource(R.string.height)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                if (valid) {
                                    selectedWidth = parsedW!!
                                    selectedHeight = parsedH!!
                                    onSelect("${parsedW}x${parsedH}")
                                    onDismiss()
                                }
                            },
                            enabled = valid,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(stringResource(R.string.ui_apply))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AspectOptionCard(
    label: String,
    selected: Boolean,
    fillFraction: Float,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    val borderColor = if (selected) accent else Color.Transparent
    val bgColor = if (selected) accent.copy(alpha = 0.14f) else Color.Transparent
    val frameColor = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
    val innerFill = if (selected) accent.copy(alpha = 0.65f) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)

    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
        border = BorderStroke(1.5.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(38.dp)
                    .height(22.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color.Transparent),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier
                        .width(38.dp)
                        .height(22.dp),
                    shape = RoundedCornerShape(5.dp),
                    color = Color.Transparent,
                    border = BorderStroke(1.5.dp, frameColor)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(fillFraction)
                                .height(16.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(innerFill)
                        )
                    }
                }
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
