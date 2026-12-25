package com.winlator.cmod.ui.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Immutable
internal data class EditorCategory(val id: String, val label: String, val icon: ImageVector? = null)

/** Measure the small fixed set of navigation controls, then animate one painted highlight.
 * No outgoing editor content, extra pages or off-screen screens are retained. */
@Composable
internal fun EditorCategoryStrip(
    entries: List<EditorCategory>, selected: String, vertical: Boolean, onSelect: (String) -> Unit
) {
    val positions = remember(vertical) { mutableStateMapOf<String, Rect>() }
    val target = positions[selected]
    val fill = MaterialTheme.colorScheme.surfaceVariant
    val highlight = if (target == null) Modifier else {
        val left = animateFloatAsState(target.left, tween(170), label = "categoryLeft")
        val top = animateFloatAsState(target.top, tween(170), label = "categoryTop")
        val right = animateFloatAsState(target.right, tween(170), label = "categoryRight")
        val bottom = animateFloatAsState(target.bottom, tween(170), label = "categoryBottom")
        Modifier.drawBehind {
            drawRoundRect(fill, topLeft = Offset(left.value, top.value),
                size = Size((right.value - left.value).coerceAtLeast(0f), (bottom.value - top.value).coerceAtLeast(0f)),
                cornerRadius = CornerRadius(10.dp.toPx()))
        }
    }

    val buttons: @Composable () -> Unit = {
        entries.forEach { entry ->
            key(entry.id) {
                val chosen = entry.id == selected
                // The bounds belong to the direct child of the scrolling Row/Column.
                // Keep type weight stable so selecting a label cannot move other targets.
                Box(
                    (if (vertical) Modifier.fillMaxWidth() else Modifier)
                        .onGloballyPositioned { coordinates ->
                            val origin = coordinates.positionInParent()
                            val rect = Rect(origin.x, origin.y, origin.x + coordinates.size.width, origin.y + coordinates.size.height)
                            if (positions[entry.id] != rect) positions[entry.id] = rect
                        }
                ) {
                    Surface(onClick = { onSelect(entry.id) },
                        modifier = (if (vertical) Modifier.fillMaxWidth() else Modifier)
                            .semantics { this.selected = chosen },
                        color = Color.Transparent, shape = RoundedCornerShape(10.dp),
                        contentColor = if (chosen) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            entry.icon?.let { Icon(it, null, Modifier.size(16.dp)) }
                            Text(entry.label, fontWeight = FontWeight.Medium, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
    if (vertical) {
        Column(Modifier.fillMaxWidth().then(highlight), verticalArrangement = Arrangement.spacedBy(4.dp)) { buttons() }
    } else {
        Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(highlight, horizontalArrangement = Arrangement.spacedBy(6.dp)) { buttons() }
        }
    }
}
