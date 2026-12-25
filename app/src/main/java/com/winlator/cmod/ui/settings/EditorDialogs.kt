package com.winlator.cmod.ui.settings

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.runtime.remember
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.winlator.cmod.R
import com.winlator.cmod.ui.theme.ThemedDialogSurface
import com.winlator.cmod.ui.theme.WinZShapes
import com.winlator.cmod.ui.theme.dividerColor
import com.winlator.cmod.ui.uiStr

/** Use Ludashi's existing themed card/motion, with a fixed heading and actions.
 * The scrollable body alone consumes remaining height (including landscape/IME). */
@Composable
internal fun EditorAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    scrollBody: Boolean = false
) {
    Dialog(onDismissRequest = onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val compact = LocalConfiguration.current.screenHeightDp < 480
        Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
            ThemedDialogSurface(Modifier.widthIn(max = if (compact) 540.dp else 400.dp).fillMaxWidth()) {
                ProvideTextStyle(MaterialTheme.typography.titleLarge) { title() }
                HorizontalDivider(Modifier.padding(vertical = if (compact) 6.dp else 10.dp), color = dividerColor())
                Box(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
                        if (scrollBody) Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) { text() }
                        else text()
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = if (compact) 6.dp else 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically) {
                    dismissButton?.invoke()
                    confirmButton()
                }
            }
        }
    }
}

/** A compact anchored menu, including large downloadable component catalogs.
 * Only visible rows are composed; refreshing the catalog never switches the popup to a dialog. */
@Composable
internal fun <T> EditorOptionMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier,
    title: String,
    options: List<T>,
    catalogMenu: Boolean = false,
    searchText: ((T) -> String)? = null,
    itemKey: ((T) -> Any)? = null,
    row: @Composable (T) -> Unit
) {
    if (!expanded) return
    val config = LocalConfiguration.current
    val compact = config.screenHeightDp < 480
    val density = LocalDensity.current
    val margin = with(density) { 8.dp.roundToPx() }
    val position = remember(margin, config.orientation) {
        object : PopupPositionProvider {
            private var aboveAnchor: Boolean? = null
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
                layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val maxX = (windowSize.width - popupContentSize.width - margin).coerceAtLeast(margin)
                val x = (if (layoutDirection == LayoutDirection.Ltr) anchorBounds.right - popupContentSize.width else anchorBounds.left)
                    .coerceIn(margin, maxX)
                val below = windowSize.height - anchorBounds.bottom - margin
                val above = anchorBounds.top - margin
                val openAbove = aboveAnchor ?: (below < popupContentSize.height && above > below).also { aboveAnchor = it }
                val desired = if (openAbove) anchorBounds.top - popupContentSize.height else anchorBounds.bottom
                val y = desired.coerceIn(margin, (windowSize.height - popupContentSize.height - margin).coerceAtLeast(margin))
                return IntOffset(x, y)
            }
        }
    }
    var query by remember { mutableStateOf("") }
    val visible = remember(options, query, searchText, itemKey) {
        val filtered = if (query.isBlank() || searchText == null) options else options.filter { searchText(it).contains(query.trim(), ignoreCase = true) }
        if (itemKey != null) filtered.distinctBy(itemKey) else filtered
    }
    val listState = rememberLazyListState()
    val maxHeight = (config.screenHeightDp * if (compact) .72f else .48f).dp.coerceAtMost(360.dp)
    // Snapshot size while the popup is open, even if downloading changes row metadata.
    val catalogHeight = remember(config.orientation, maxHeight) {
        minOf(maxHeight, (options.size.coerceAtLeast(3) * 58 + if (searchText != null) 76 else 36).dp)
    }
    val menuWidth = minOf((config.screenWidthDp - 24).coerceAtLeast(100).dp,
        if (catalogMenu) 336.dp else 250.dp)
    val popupSize = if (catalogMenu) Modifier.height(catalogHeight) else Modifier.heightIn(max = maxHeight)
    Popup(popupPositionProvider = position, onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = true)) {
        Surface(
            modifier = Modifier.width(menuWidth).then(popupSize).then(modifier),
            shape = RoundedCornerShape(16.dp),
            color = androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.surfaceVariant, .55f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shadowElevation = 4.dp
        ) {
            Column(Modifier.padding(4.dp)) {
                if (catalogMenu) Text(title, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (searchText != null) {
                    val searchLabel = uiStr(R.string.ui_editor_search_options)
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp)
                            .semantics { contentDescription = searchLabel },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        decorationBox = { inner ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Outlined.Search, null, Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Box(Modifier.weight(1f)) {
                                        if (query.isEmpty()) Text(searchLabel, style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        inner()
                                    }
                                }
                            }
                        }
                    )
                }
                LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = catalogMenu), state = listState) {
                    items(visible, key = itemKey) { row(it) }
                }
            }
        }
    }
}
