package com.winlator.cmod.ui.theme

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.ui.settings.EditorAlertDialog
import com.winlator.cmod.ui.uiStr
import java.util.Locale

internal fun parseThemeHex(text: String): Int? {
    val hex = text.removePrefix("#")
    if (hex.length != 6 || !hex.all { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' }) return null
    return (hex.toLong(16) or 0xFF000000L).toInt()
}
private fun themeHex(value: Int) = String.format(Locale.ROOT, "#%06X", value and 0xFFFFFF)

@Composable
internal fun CustomAppearanceDialog(slots: List<CustomAppearance?>, initialSlot: Int, onDismiss: () -> Unit,
                                    onApply: (Int, CustomAppearance) -> Unit) {
    var slot by remember { mutableIntStateOf(initialSlot.coerceIn(0, 2)) }
    var draft by remember(slot) { mutableStateOf(slots[slot] ?: CustomAppearance()) }
    var editing by remember(slot) { mutableStateOf<Int?>(null) }
    val labels = listOf(uiStr(R.string.ui_ludashi_background), uiStr(R.string.ui_ludashi_surface), uiStr(R.string.ui_ludashi_accent))
    val values = listOf(draft.background, draft.surface, draft.accent)
    val compact = LocalConfiguration.current.screenHeightDp < 480
    EditorAlertDialog(onDismissRequest = onDismiss, scrollBody = true,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(uiStr(R.string.ui_ludashi_customize))
                val colors = customColorScheme(draft)
                if (compact) AppearancePreview(colors, Modifier.fillMaxWidth().height(72.dp))
                else CustomLivePreview(colors)
            }
        },
        confirmButton = { Button(onClick = { onApply(slot, draft) }) { Text(uiStr(R.string.ui_apply)) } },
        dismissButton = { OutlinedButton(onClick = onDismiss) { Text(uiStr(R.string.cancel)) } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(3) { index ->
                        FilterChip(selected = slot == index, onClick = { slot = index },
                            label = { Text(uiStr(R.string.ui_ludashi_custom_slot, index + 1)) },
                            modifier = Modifier.weight(1f))
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    labels.forEachIndexed { index, label ->
                        Surface(Modifier.weight(1f).clickable { editing = index },
                            shape = MaterialTheme.shapes.small,
                            color = if (editing == index) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface) {
                            Column(Modifier.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Surface(Modifier.size(32.dp), shape = CircleShape, color = Color(values[index]),
                                    border = BorderStroke(if (editing == index) 2.dp else 1.dp, MaterialTheme.colorScheme.outline)) {}
                                Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                        }
                    }
                }
                editing?.let { index ->
                    key(index) {
                        val initialColor = remember { values[index] }
                        ColorPickerControls(initialColor) { color ->
                            draft = when (index) {
                                0 -> draft.copy(background = color)
                                1 -> draft.copy(surface = color)
                                else -> draft.copy(accent = color)
                            }
                        }
                    }
                }
                if (editing == null) TextButton(onClick = { draft = CustomAppearance() }) {
                    Text(uiStr(R.string.ui_ludashi_reset_appearance))
                }
            }
        })
}

@Composable
private fun CustomLivePreview(colors: ColorScheme) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = colors.background,
        contentColor = colors.onBackground, border = BorderStroke(1.dp, colors.outlineVariant)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(uiStr(R.string.settings), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Icon(Icons.Outlined.Settings, null, Modifier.size(18.dp))
            }
            Surface(shape = RoundedCornerShape(9.dp), color = colors.surface, contentColor = colors.onSurface) {
                Column(Modifier.padding(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(uiStr(R.string.ui_animated_artwork), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        Surface(Modifier.size(30.dp, 16.dp), shape = CircleShape, color = colors.primary) {
                            Box(Modifier.padding(2.dp), contentAlignment = Alignment.CenterEnd) {
                                Surface(Modifier.size(12.dp), shape = CircleShape, color = colors.onPrimary) {}
                            }
                        }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 7.dp), color = colors.outlineVariant)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(uiStr(R.string.ui_components), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                listOf(Icons.Outlined.Home, Icons.Outlined.Dns, Icons.Outlined.SportsEsports, Icons.Outlined.Settings).forEachIndexed { i, icon ->
                    Icon(icon, null, Modifier.size(20.dp), tint = if (i == 3) colors.primary else colors.onSurfaceVariant)
                }
            }
        }
    }
}

private fun hsv(color: Int): FloatArray = FloatArray(3).also { android.graphics.Color.colorToHSV(color, it) }
private fun hsvColor(h: Float, s: Float, v: Float): Int =
    android.graphics.Color.HSVToColor(floatArrayOf(h.coerceIn(0f, 359.999f), s.coerceIn(0f, 1f), v.coerceIn(0f, 1f)))

@Composable
private fun ColorPickerControls(initial: Int, onChanged: (Int) -> Unit) {
    val original = remember(initial) { hsv(initial) }
    var hue by remember(initial) { mutableFloatStateOf(original[0]) }
    var saturation by remember(initial) { mutableFloatStateOf(original[1]) }
    var value by remember(initial) { mutableFloatStateOf(original[2]) }
    var hex by remember(initial) { mutableStateOf(themeHex(initial)) }
    val selected = hsvColor(hue, saturation, value)
    val changeColor by rememberUpdatedState(onChanged)
    val compact = LocalConfiguration.current.screenHeightDp < 480
    fun update(h: Float, s: Float, v: Float) {
        hue = h; saturation = s; value = v
        val color = hsvColor(h, s, v)
        hex = themeHex(color)
        changeColor(color)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val hueColor = Color(hsvColor(hue, 1f, 1f))
                val spectrum = remember { (0..6).map { Color(hsvColor(it * 60f, 1f, 1f)) } }
                Canvas(Modifier.fillMaxWidth().height(if (compact) 76.dp else 144.dp)
                    .clip(RoundedCornerShape(8.dp)).pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            fun pick(point: Offset) = update(hue, (point.x / size.width).coerceIn(0f, 1f),
                                (1f - point.y / size.height).coerceIn(0f, 1f))
                            pick(down.position); down.consume()
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                pick(change.position); change.consume()
                            }
                        }
                    }) {
                    drawRect(Brush.horizontalGradient(listOf(Color.White, hueColor)))
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                    val point = Offset(saturation * size.width, (1f - value) * size.height)
                    drawCircle(Color.Black, 8.dp.toPx(), point, style = Stroke(3.dp.toPx()))
                    drawCircle(Color.White, 8.dp.toPx(), point, style = Stroke(1.5.dp.toPx()))
                }
                Canvas(Modifier.fillMaxWidth().height(28.dp).clip(RoundedCornerShape(8.dp))
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            fun pick(point: Offset) = update((point.x / size.width * 359.999f).coerceIn(0f, 359.999f), saturation, value)
                            pick(down.position); down.consume()
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                pick(change.position); change.consume()
                            }
                        }
                    }) {
                    drawRect(Brush.horizontalGradient(spectrum))
                    val point = Offset(hue / 360f * size.width, size.height / 2f)
                    drawCircle(hueColor, 9.dp.toPx(), point)
                    drawCircle(Color.White, 9.dp.toPx(), point, style = Stroke(2.dp.toPx()))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(Modifier.size(44.dp), shape = RoundedCornerShape(8.dp), color = Color(selected),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {}
                    OutlinedTextField(hex, { raw ->
                        hex = raw
                        parseThemeHex(raw)?.let { color ->
                            val parts = hsv(color)
                            hue = parts[0]; saturation = parts[1]; value = parts[2]
                            changeColor(color)
                        }
                    }, Modifier.weight(1f), singleLine = true, isError = parseThemeHex(hex) == null)
                }
    }
}
